'use strict';

const form = document.querySelector('.chamber-editor');
const chamber = document.getElementById('chamber');
const prices = document.getElementById('prices');
const capacity = document.getElementById('capacity');
const status = document.getElementById('status');
const save = document.getElementById('save');
const revert = document.getElementById('revert');
const resources = {
  sugar: 'Sugar', protein: 'Protein', water: 'Water', tunnelingSpace: 'Tunneling Space',
  knowledge: 'Knowledge', resin: 'Resin',
};
let catalog, saved, unit, revision, selected, bonusFields, icons, drafts, staleDraft, recoveryFailed;
let dirty = false;
let saving = false;
const draftHistory = workshopDraftHistory(form, (snapshot, record) => {
  catalog = snapshot;
  render(record ?? selected);
  refreshDraft();
});

function updateButtons() {
  draftHistory.update(saving || staleDraft);
  document.getElementById('review-stale').disabled = !staleDraft;
  save.disabled = saving || staleDraft || !dirty;
  revert.disabled = saving || (!staleDraft && !dirty);
}

function recordEdit(event) {
  draftHistory.record(catalog, selected, event);
  refreshDraft();
}

function refreshDraft(persist = true) {
  dirty = JSON.stringify(catalog) !== JSON.stringify(saved);
  if (persist) recoveryFailed = !drafts.store(dirty ? {revision, catalog, base: saved} : null);
  status.textContent = staleDraft ? 'Saved chambers changed since this draft began. Review the older draft or revert edits.' :
    (dirty ? 'Unsaved chamber edits.' : 'No unsaved changes.');
  status.classList.toggle('error', staleDraft);
  updateButtons();
}

function field(name, value, step, max, icon, path) {
  const label = document.createElement('label');
  const caption = document.createElement('span');
  caption.className = 'field-name';
  if (icon) caption.append(workshopResourceIcon(icon));
  caption.append(name);
  label.append(caption);
  const input = document.createElement('input');
  input.type = 'number';
  if (path) input.dataset.validationField = path;
  input.required = true;
  input.min = name === 'Multiplier' ? '1' : '0';
  input.max = String(max);
  input.step = String(step);
  input.value = value ?? '';
  label.append(input);
  return label;
}

function sameBonus(bonus, field) {
  return bonus.type === field.kind && (!field.targetKey || bonus[field.targetKey] === field.target);
}

function renderBonuses() {
  const bonuses = catalog[selected].bonuses ?? [];
  const heading = document.createElement('h2');
  heading.textContent = 'Bonuses per level';
  const list = document.createElement('div');
  list.className = 'chamber-bonus-list';
  for (const [index, bonus] of bonuses.entries()) {
    const spec = bonusFields.find(candidate => sameBonus(bonus, candidate));
    const row = document.createElement('div');
    row.className = 'chamber-bonus-row';
    const amount = field(spec.label, bonus[spec.valueKey] / spec.scale, 1 / spec.scale, spec.max / spec.scale, icons[spec.target], bonusPath(spec));
    const input = amount.querySelector('input');
    input.addEventListener('input', () => {
      if (!input.validity.valid) return;
      bonus[spec.valueKey] = Math.round(input.valueAsNumber * spec.scale);
    });
    const remove = document.createElement('button');
    remove.type = 'button';
    remove.textContent = '×';
    remove.setAttribute('aria-label', 'Remove ' + spec.label);
    remove.addEventListener('click', () => {
      if (!form.reportValidity()) return;
      bonuses.splice(index, 1);
      if (!bonuses.length) delete catalog[selected].bonuses;
      renderBonuses().focus();
      recordEdit();
    });
    row.append(amount, remove);
    list.append(row);
  }
  const picker = document.createElement('select');
  picker.setAttribute('aria-label', 'Bonus type and target');
  picker.add(new Option('Choose a bonus', ''));
  for (const [index, spec] of bonusFields.entries()) {
    if (!bonuses.some(bonus => sameBonus(bonus, spec))) picker.add(new Option(spec.label, index));
  }
  const add = document.createElement('button');
  add.type = 'button';
  add.textContent = '+ Add bonus';
  add.disabled = true;
  picker.addEventListener('change', () => { add.disabled = !picker.value; });
  add.addEventListener('click', () => {
    const spec = bonusFields[Number(picker.value)];
    if (!spec || !picker.value || !form.reportValidity()) return;
    catalog[selected].bonuses ??= [];
    catalog[selected].bonuses.push({
      type: spec.kind,
      ...(spec.targetKey ? {[spec.targetKey]: spec.target} : {}),
      [spec.valueKey]: 0,
    });
    renderBonuses();
    recordEdit();
    capacity.querySelector('.chamber-bonus-row:last-child input').focus();
  });
  const controls = document.createElement('div');
  controls.className = 'chamber-bonus-picker';
  controls.append(picker, add);
  capacity.replaceChildren(heading, list, controls);
  return picker;
}

const dialog = document.querySelector('#new-chamber');
const newName = document.querySelector('#new-name');
const newId = document.querySelector('#new-id');
const titleInput = document.querySelector('#chamber-name');
const order = document.querySelector('#chamber-order');
const gate = document.querySelector('#chamber-gate');
document.querySelector('#create-chamber').onclick = () => {
  if (!form.reportValidity()) return;
  dialog.querySelector('form').reset();
  newId.setCustomValidity('');
  dialog.showModal();
};
document.querySelector('#cancel-new').onclick = () => dialog.close();
newName.oninput = () => {
  newId.value = 'custom-' + newName.value.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '');
  newId.setCustomValidity('');
};
newId.oninput = () => newId.setCustomValidity('');
dialog.querySelector('form').onsubmit = event => {
  event.preventDefault();
  const id = newId.value;
  if (Object.hasOwn(catalog, id) || !newName.value.trim()) {
    newId.setCustomValidity('Use a unique ID and a non-empty name.');
    newId.reportValidity();
    return;
  }
  catalog[id] = {
    title: newName.value.trim(), order: 0,
    costs: {sugar: {base: 10 * unit, multiplier: 1.5}},
    bonuses: [{type: 'storageCapacity', resource: 'resin', amount: 100 * unit}],
  };
  dialog.close();
  render(id);
  recordEdit();
};
titleInput.oninput = () => {
  catalog[selected].title = titleInput.value;
  chamber.selectedOptions[0].textContent = titleInput.value;
};
order.oninput = () => {
  if (order.validity.valid) catalog[selected].order = order.valueAsNumber;
};
gate.onchange = () => {
  if (gate.value) catalog[selected].requires = gate.value;
  else delete catalog[selected].requires;
  recordEdit();
};

function render(preferred = chamber.value) {
  chamber.replaceChildren(...Object.entries(catalog).map(([id, item]) =>
    new Option(item.title ?? id.replace(/([a-z])([A-Z])/g, '$1 $2'), id)));
  if (Object.hasOwn(catalog, preferred)) chamber.value = preferred;
  selected = chamber.value;
  const custom = selected.startsWith('custom-');
  document.querySelector('#custom-fields').hidden = !custom;
  titleInput.disabled = order.disabled = gate.disabled = !custom;
  titleInput.value = catalog[selected].title ?? '';
  order.value = catalog[selected].order ?? 0;
  gate.value = catalog[selected].requires ?? '';
  const definition = catalog[selected];
  renderBonuses();
  prices.replaceChildren(...Object.entries(resources).map(([key, name]) => {
    const rule = definition.costs[key];
    const row = document.createElement('fieldset');
    row.className = 'chamber-price-fields';
    row.dataset.resource = key;
    const title = document.createElement('legend');
    const caption = document.createElement('span');
    caption.className = 'field-name';
    if (icons[key]) caption.append(workshopResourceIcon(icons[key]));
    caption.append(name);
    title.append(caption);
    const step = 1 / unit;
    const max = Number.MAX_SAFE_INTEGER / unit;
    row.append(title,
      field('Base', (rule?.base ?? 0) / unit, step, max, undefined, `costs.${key}.base`),
      field('Multiplier', rule?.multiplier ?? 1, 'any', 10, undefined, `costs.${key}.multiplier`),
      field('Flat increase per level', (rule?.perLevel ?? 0) / unit, step, max, undefined, `costs.${key}.perLevel`),
    );
    return row;
  }));
}

function storePrice(row) {
  const costs = catalog[selected].costs;
  const resource = row.dataset.resource;
  const [base, multiplier, perLevel] = row.querySelectorAll('input');
  const fixed = input => Math.round(input.valueAsNumber * unit);
  const cap = costs[resource]?.cap;
  if (fixed(base) || fixed(perLevel) || multiplier.valueAsNumber !== 1 || cap) {
    const rule = {base: fixed(base)};
    if (multiplier.valueAsNumber !== 1) rule.multiplier = multiplier.valueAsNumber;
    if (fixed(perLevel)) rule.perLevel = fixed(perLevel);
    if (cap) rule.cap = cap;
    costs[resource] = rule;
  } else {
    delete costs[resource];
  }
}

function bonusPath(spec) {
  return ['bonuses', spec.kind, spec.target].join('.');
}

function chamberReviewChanges() {
  const changes = [];
  for (const [id, after] of Object.entries(catalog)) {
    const before = saved[id] ?? {costs: {}};
    const record = chamber.querySelector('option[value="' + CSS.escape(id) + '"]').text;
    const add = (field, label, oldValue, newValue, icon) => {
      changes.push({id, record, field, label, before: oldValue, after: newValue, icon});
    };
    for (const [key, label] of [['title', 'Name'], ['order', 'Order'], ['requires', 'Requires']]) {
      if (before[key] !== after[key]) add(key, label, String(before[key] ?? 'None'), String(after[key] ?? 'None'));
    }
    for (const [key, resource] of Object.entries(resources)) {
      for (const [name, label, fallback] of [
        ['base', 'Base', 0], ['multiplier', 'Multiplier', 1], ['perLevel', 'Flat increase per level', 0],
      ]) {
        const oldValue = before.costs[key]?.[name] ?? fallback;
        const newValue = after.costs[key]?.[name] ?? fallback;
        if (oldValue !== newValue) {
          const scale = name === 'multiplier' ? 1 : unit;
          add(`costs.${key}.${name}`, resource + ' · ' + label,
            name === 'multiplier' ? String(oldValue) : reviewAmount(oldValue, scale),
            name === 'multiplier' ? String(newValue) : reviewAmount(newValue, scale), icons[key]);
        }
      }
    }
    for (const spec of bonusFields) {
      const value = definition => definition.bonuses?.find(bonus => sameBonus(bonus, spec))?.[spec.valueKey];
      const oldValue = value(before);
      const newValue = value(after);
      const display = amount => amount === undefined ? 'None' : reviewAmount(amount, spec.scale);
      if (oldValue !== newValue) {
        add(bonusPath(spec), spec.label, display(oldValue), display(newValue), icons[spec.target]);
      }
    }
  }
  return changes;
}

function openChamberField(record, field) {
  if (saving || (record !== selected && !form.reportValidity())) return;
  if (record !== selected) {
    chamber.value = record;
    render();
  }
  const target = form.querySelector('[data-validation-field="' + CSS.escape(field) + '"]');
  (target ?? (field.startsWith('bonuses') ? capacity.querySelector('select') : null) ?? chamber).focus();
}

function showChamberProblem(problem) {
  status.classList.add('error');
  showValidation(
    status, problem.message, problem.locations ?? [],
    ({record, field}) => {
      if (!catalog[record]) return null;
      const [, resource, priceField] = field.split('.', 3);
      const section = resources[resource] ?? 'Bonuses';
      const label = {base: 'Base', multiplier: 'Multiplier', perLevel: 'Flat increase per level', cap: 'Price cap'}[priceField];
      return [chamber.querySelector('option[value="' + CSS.escape(record) + '"]').text, section, label].filter(Boolean).join(' · ');
    },
    ({record, field}) => openChamberField(record, field),
  );
}

form.addEventListener('invalid', event => {
  const field = event.target.dataset.validationField;
  if (field) showChamberProblem(catalogError({
    error: event.target.validationMessage,
    locations: [{record: selected, field}],
  }));
}, true);

async function request(options) {
  const response = await fetch('/api/chambers', options);
  const data = await response.json();
  if (!response.ok) throw catalogError(data);
  return data;
}

chamber.addEventListener('change', () => {
  if (!form.reportValidity()) {
    chamber.value = selected;
    return;
  }
  render();
});

form.addEventListener('input', event => {
  if (!event.target.matches('input') || !event.target.validity.valid) return;
  const price = event.target.closest('.chamber-price-fields');
  if (price) {
    if (price.querySelector('input:invalid')) return;
    storePrice(price);
  }
  recordEdit(event);
});

revert.addEventListener('click', () => {
  if (!drafts.discard()) return;
  staleDraft = false;
  form.inert = false;
  catalog = structuredClone(saved);
  draftHistory.record(catalog);
  render();
  dirty = false;
  updateButtons();
  status.classList.remove('error');
  status.textContent = 'Reverted chamber edits.';
});

async function saveChambers() {
  if (!dirty || saving || staleDraft) return;
  saving = true;
  updateButtons();
  form.inert = true;
  try {
    const data = await request({
      method: 'PUT',
      headers: {'Content-Type': 'application/json'},
      body: JSON.stringify({catalog, revision}),
    });
    drafts.store(null);
    revision = data.revision;
    saved = structuredClone(catalog);
    draftHistory.reset(catalog);
    dirty = false;
    document.dispatchEvent(new Event('workshop-saved'));
    status.classList.remove('error');
    status.textContent = 'Saved chamber settings. Rebuild the game or simulator to use them.';
  } catch (error) {
    showChamberProblem(error);
  } finally {
    form.inert = false;
    saving = false;
    updateButtons();
  }
}

window.addEventListener('beforeunload', event => {
  if (!recoveryFailed || !dirty) return;
  event.preventDefault();
  event.returnValue = '';
});

request().then(data => {
  ({catalog, unit, revision, bonusFields, icons} = data);
  saved = structuredClone(catalog);
  drafts = workshopDrafts(data.workspace, '/api/chambers');
  const recovered = drafts.recover();
  staleDraft = Boolean(recovered && recovered.revision !== revision);
  if (recovered && !staleDraft) catalog = recovered.catalog;
  form.inert = staleDraft;
  draftHistory.reset(catalog);
  gate.add(new Option('None', ''));
  for (const [id, title] of Object.entries(data.gates)) gate.add(new Option(title, id));
  render();
  form.hidden = false;
  const link = new URLSearchParams(location.hash.slice(1));
  if (Object.hasOwn(catalog, link.get('chamber')) && !staleDraft) {
    openChamberField(link.get('chamber'), link.get('field') ?? '');
  }
  workshopStaleDraft({
    entry: () => staleDraft ? drafts.recover() : null,
    latest: () => saved,
    format: (value, path) => typeof value === 'number' && path[1] === 'costs' &&
      ['base', 'perLevel'].includes(path.at(-1)) ? reviewAmount(value, unit) : JSON.stringify(value),
    apply(merged) {
      catalog = merged;
      staleDraft = false;
      form.inert = false;
      draftHistory.reset(catalog);
      render();
      refreshDraft();
    },
  });
  const review = workshopDraftReview(chamberReviewChanges, ({id, field}) => openChamberField(id, field), saveChambers);
  form.addEventListener('submit', event => {
    event.preventDefault();
    if (!dirty || saving || staleDraft) return;
    review();
  });
  comparisonControls(report => {
    if (!(report ? form.reportValidity() : !form.querySelector('input:invalid'))) return null;
    return staleDraft ? null : drafts.pair({catalog, revision});
  }, data.scenarios, showChamberProblem);
  chamberPricePreview(resources, icons, () => {
    if (!form.checkValidity()) return null;
    return {
      chamber: selected,
      revision,
      catalog,
    };
  });
  if (recovered) refreshDraft(false);
  else status.textContent = 'Prices are in game units. Base is the cost of the first level.';
}).catch(error => { status.textContent = error.message; });
