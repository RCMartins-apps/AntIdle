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
let catalog, saved, unit, revision, selected, bonusFields, icons;
let dirty = false;
let saving = false;

function updateButtons() {
  save.disabled = saving || !dirty;
  revert.disabled = saving || !dirty;
}

function markDirty() {
  dirty = true;
  status.textContent = 'Unsaved chamber edits.';
  status.classList.remove('error');
  updateButtons();
}

function field(name, value, step, max, optional = false, icon) {
  const label = document.createElement('label');
  const caption = document.createElement('span');
  caption.className = 'field-name';
  if (icon) caption.append(workshopResourceIcon(icon));
  caption.append(name);
  label.append(caption);
  const input = document.createElement('input');
  input.type = 'number';
  input.required = !optional;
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
    const amount = field(spec.label, bonus[spec.valueKey] / spec.scale, 1 / spec.scale, spec.max / spec.scale, false, icons[spec.target]);
    const input = amount.querySelector('input');
    input.addEventListener('input', () => {
      bonus[spec.valueKey] = Math.round(input.valueAsNumber * spec.scale);
    });
    const remove = document.createElement('button');
    remove.type = 'button';
    remove.textContent = '×';
    remove.setAttribute('aria-label', 'Remove ' + spec.label);
    remove.addEventListener('click', () => {
      bonuses.splice(index, 1);
      if (!bonuses.length) delete catalog[selected].bonuses;
      renderBonuses().focus();
      markDirty();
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
    if (!spec || !picker.value) return;
    catalog[selected].bonuses ??= [];
    catalog[selected].bonuses.push({
      type: spec.kind,
      ...(spec.targetKey ? {[spec.targetKey]: spec.target} : {}),
      [spec.valueKey]: 0,
    });
    renderBonuses();
    markDirty();
    capacity.querySelector('.chamber-bonus-row:last-child input').focus();
  });
  const controls = document.createElement('div');
  controls.className = 'chamber-bonus-picker';
  controls.append(picker, add);
  capacity.replaceChildren(heading, list, controls);
  return picker;
}

function render() {
  selected = chamber.value;
  const definition = catalog[selected];
  renderBonuses();
  prices.replaceChildren(...Object.entries(resources).map(([key, name]) => {
    const rule = definition.costs[key];
    const row = document.createElement('fieldset');
    row.className = 'fields';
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
      field('Base', (rule?.base ?? 0) / unit, step, max),
      field('Multiplier', rule?.multiplier ?? 1, 'any', 10),
      field('Per level', (rule?.perLevel ?? 0) / unit, step, max),
      field('Cap base', rule?.cap ? rule.cap.base / unit : null, step, max, true),
      field('Cap per level', (rule?.cap?.perLevel ?? 0) / unit, step, max),
    );
    return row;
  }));
}

function storeCurrent() {
  const rules = {};
  for (const row of prices.children) {
    const [base, multiplier, perLevel, capBase, capPerLevel] = row.querySelectorAll('input');
    const fixed = input => Math.round(input.valueAsNumber * unit);
    if (fixed(base) || fixed(perLevel)) {
      const rule = {base: fixed(base)};
      if (multiplier.valueAsNumber !== 1) rule.multiplier = multiplier.valueAsNumber;
      if (fixed(perLevel)) rule.perLevel = fixed(perLevel);
      if (capBase.value !== '') rule.cap = {base: fixed(capBase), perLevel: fixed(capPerLevel)};
      rules[row.dataset.resource] = rule;
    }
  }
  const definition = catalog[selected];
  definition.costs = rules;
}

async function request(options) {
  const response = await fetch('/api/chambers', options);
  const data = await response.json();
  if (!response.ok) throw new Error(data.error);
  return data;
}

chamber.addEventListener('change', () => {
  if (!form.reportValidity()) {
    chamber.value = selected;
    return;
  }
  storeCurrent();
  render();
});

form.addEventListener('input', event => {
  if (event.target.matches('input')) markDirty();
});

revert.addEventListener('click', () => {
  catalog = structuredClone(saved);
  render();
  dirty = false;
  updateButtons();
  status.classList.remove('error');
  status.textContent = 'Reverted chamber edits.';
});

form.addEventListener('submit', async event => {
  event.preventDefault();
  if (!dirty || saving) return;
  storeCurrent();
  saving = true;
  updateButtons();
  form.inert = true;
  try {
    const data = await request({
      method: 'PUT',
      headers: {'Content-Type': 'application/json'},
      body: JSON.stringify({catalog, revision}),
    });
    revision = data.revision;
    saved = structuredClone(catalog);
    dirty = false;
    status.textContent = 'Saved chamber settings. Rebuild the game or simulator to use them.';
  } catch (error) {
    status.textContent = error.message;
    status.classList.add('error');
  } finally {
    form.inert = false;
    saving = false;
    updateButtons();
  }
});

request().then(data => {
  ({catalog, unit, revision, bonusFields, icons} = data);
  saved = structuredClone(catalog);
  for (const id of Object.keys(catalog)) {
    const label = id.replace(/([a-z])([A-Z])/g, '$1 $2');
    chamber.add(new Option(label, id));
  }
  render();
  form.hidden = false;
  comparisonControls(() => {
    if (!form.reportValidity()) return null;
    storeCurrent();
    return {route: '/api/chambers', catalog, revision};
  });
  status.textContent = 'Prices are in game units. Base is the cost of the first level.';
}).catch(error => { status.textContent = error.message; });
