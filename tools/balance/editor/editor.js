'use strict';

const el = id => document.getElementById(id);
const form = el('upgrade');
const viewport = el('viewport');
const board = el('board');
const labels = {
  alternativePaths: 'Alternative paths',
  chamberLevels: 'Chamber levels',
  understandings: 'Understandings',
  tunnelingSpace: 'Tunneling Space',
  idleWorkers: 'Available workers',
  minimumRevealedSites: 'Revealed sites',
  minimumSmallWorkers: 'Small workers',
  completedMissions: 'Completed expeditions',
  matureWorkers: 'Standard workers raised',
  nursery: 'Nursery built',
  outpost: 'Satellite Outpost built',
  aging: 'Aging active',
  proteinDiscovered: 'Protein discovered',
  earlyResearch: 'Early research access',
  beyondWoodland: 'Beyond the Woodland inherited',
  territoryContests: 'Completed territory contests',
};
const labelFor = name => labels[name] ?? name.replace(/([a-z])([A-Z])/g, '$1 $2').replace(/^./, c => c.toUpperCase());
const equal = (a, b) => JSON.stringify(a) === JSON.stringify(b);
const nodeWidth = 206;
const nodeHeight = 101;
const columnGap = 23;
const sidePadding = 28;
const columns = el('tree-columns');
let unit, discoveries, chambers, understandings, icons, bonusKinds, savedRevision, ids, defaults, saved, draft, selected;
let scale = 1;
let layout, drafts, staleDraft, recoveryFailed, saving = false;
const draftHistory = workshopDraftHistory(form, (snapshot, record) => {
  draft = snapshot;
  selected = record ?? selected;
  renderGraph();
  renderForm();
  refreshDraft();
});

function element(tag, value, className) {
  const item = document.createElement(tag);
  if (className) item.className = className;
  if (value !== undefined) item.textContent = value;
  if (tag === 'button') item.type = 'button';
  return item;
}

function resourceIcon(key) { return workshopResourceIcon(icons[key]); }

function status(text, error = false) {
  el('status').textContent = text;
  el('status').classList.toggle('error', error);
}

function formatUnits(amount) {
  const digits = String(unit).length - 1;
  const whole = BigInt(amount) / BigInt(unit);
  const remainder = BigInt(amount) % BigInt(unit);
  return remainder ? String(whole) + '.' + String(remainder).padStart(digits, '0').replace(/0+$/, '') : String(whole);
}

function parseUnits(text) {
  const digits = String(unit).length - 1;
  const match = /^(\d*)(?:\.(\d+))?$/.exec(text.trim());
  if (!match || (match[2]?.length ?? 0) > digits) {
    throw new Error('Use a non-negative amount with at most ' + digits + ' decimal places.');
  }
  const amount = BigInt(match[1] || '0') * BigInt(unit) + BigInt((match[2] ?? '').padEnd(digits, '0'));
  if (amount > BigInt(Number.MAX_SAFE_INTEGER)) throw new Error('Amount is too large to store precisely.');
  return Number(amount);
}

function updateButtons(message) {
  draftHistory.update(saving || staleDraft);
  const changed = ids.filter(id => !equal(saved[id], draft[id])).length;
  el('review-stale').disabled = !staleDraft;
  el('new-upgrade').disabled = saving || staleDraft;
  el('save').disabled = saving || staleDraft || changed === 0 || Boolean(layout?.error);
  el('revert').disabled = saving || (!staleDraft && changed === 0);
  el('rearrange').disabled = Boolean(layout?.error);
  columns.disabled = Boolean(layout?.error);
  if (staleDraft) status('Saved upgrades changed since this draft began. Review the older draft or revert edits.', true);
  else if (layout?.error) showUpgradeProblem(layout.error);
  else status(message ?? (changed ? changed + (changed === 1 ? ' upgrade' : ' upgrades') + ' with unsaved changes' : 'No unsaved changes'));
}

function parentEdges(id) {
  return draft[id].requirements.upgrades.map(parent => ({parent}));
}

function makeLayout() {
  const rowCapacity = Number(columns.value);
  const width = rowCapacity * nodeWidth + (rowCapacity - 1) * columnGap + 2 * sidePadding;
  const depths = new Map();
  const active = new Set();
  const parents = new Map(ids.map(id => [id, parentEdges(id)]));
  function visit(id) {
    if (depths.has(id)) return depths.get(id);
    if (active.has(id)) {
      const members = [...active].slice([...active].indexOf(id));
      throw catalogError({
        error: 'Dependency cycle. Remove a prerequisite before saving.',
        locations: members.map(record => ({record, field: 'requirements.upgrades'})),
      });
    }
    active.add(id);
    const depth = Math.max(-1, ...parents.get(id).map(edge => visit(edge.parent))) + 1;
    active.delete(id);
    depths.set(id, depth);
    return depth;
  }
  let error;
  try {
    ids.forEach(visit);
  } catch (problem) {
    error = problem;
    ids.forEach(id => depths.set(id, 0));
  }

  const bands = new Map();
  for (const id of ids) {
    const depth = depths.get(id);
    if (!bands.has(depth)) bands.set(depth, []);
    bands.get(depth).push(id);
  }
  const positions = new Map();
  let y = 30;
  for (const [, band] of [...bands].sort(([a], [b]) => a - b)) {
    for (let offset = 0; offset < band.length; offset += rowCapacity) {
      const row = band.slice(offset, offset + rowCapacity);
      const rowWidth = row.length * nodeWidth + (row.length - 1) * columnGap;
      row.forEach((id, col) => positions.set(id, {x: (width - rowWidth) / 2 + col * (nodeWidth + columnGap), y}));
      y += nodeHeight + 38;
    }
    y += 15;
  }
  return {parents, positions, width, height: y, error};
}

function paintLinks() {
  const canvas = el('links');
  const ratio = Math.min(2, window.devicePixelRatio || 1);
  canvas.width = Math.round(layout.width * ratio);
  canvas.height = Math.round(layout.height * ratio);
  canvas.style.width = layout.width + 'px';
  canvas.style.height = layout.height + 'px';
  if (layout.error) return;
  const ctx = canvas.getContext('2d');
  ctx.scale(ratio, ratio);
  const draw = focused => {
    for (const [id, edges] of layout.parents) {
      for (const {parent} of edges) {
        const highlighted = parent === selected || id === selected;
        if (highlighted !== focused) continue;
        const from = layout.positions.get(parent);
        const to = layout.positions.get(id);
        const x1 = from.x + nodeWidth / 2;
        const y1 = from.y + nodeHeight;
        const x2 = to.x + nodeWidth / 2;
        const y2 = to.y;
        const bend = Math.min(58, Math.abs(y2 - y1) / 2);
        ctx.beginPath();
        ctx.lineWidth = highlighted ? 2.3 : 1.2;
        ctx.strokeStyle = highlighted ? '#bdd7ab' : '#637f65';
        ctx.moveTo(x1, y1);
        ctx.bezierCurveTo(x1, y1 + bend, x2, y2 - bend, x2, y2);
        ctx.stroke();
      }
    }
  };
  draw(false);
  draw(true);
}

function resizeBoard() {
  if (!layout) return;
  board.style.width = layout.width + 'px';
  board.style.height = layout.height + 'px';
  board.style.transform = 'scale(' + scale + ')';
  el('sheet').style.width = layout.width * scale + 'px';
  el('sheet').style.height = layout.height * scale + 'px';
}

function requirementNames(key, values = []) {
  return values.map(value => key === 'chamberLevels'
    ? (chambers[value.chamber] ?? value.chamber) + ' ≥ ' + value.level
    : understandings[value] ?? value);
}

function describePath(path) {
  return [
    ...path.upgrades.map(id => draft[id]?.title ?? id),
    ...(path.discovery ? [discoveries[path.discovery] ?? path.discovery] : []),
    ...requirementNames('chamberLevels', path.chamberLevels),
    ...requirementNames('understandings', path.understandings),
  ].join(' + ');
}

function renderAlternativePaths(row) {
  const paths = row.requirements.alternativePaths ??= [];
  const details = element('details', undefined, 'field wide');
  details.open = paths.length > 0;
  details.append(element('summary', 'Alternative paths'));
  const add = element('button', '+ Add path');
  add.type = 'button';
  add.dataset.validationField = 'requirements.alternativePaths';
  add.disabled = paths.length >= 8;
  const menu = (choices, current, update) => {
    const select = element('select');
    select.append(option('', 'None', !current),
      ...Object.entries(choices).map(([id, label]) => option(id, label, id === current)));
    select.onchange = () => { update(select.value); touch(); };
    return select;
  };
  paths.forEach((path, index) => {
    const group = element('fieldset', undefined, 'field wide');
    group.append(element('legend', 'Path ' + (index + 1)));
    const editList = (name, choices, values, getId, fromId, appendExtra) => {
      const taken = values.map(getId);
      values.forEach((value, index) => {
        const id = getId(value);
        const options = Object.fromEntries(Object.entries(choices)
          .filter(([key]) => key === id || !taken.includes(key)));
        if (!options[id]) options[id] = id;
        group.append(field(name + ' ' + (index + 1), menu(options, id, next => {
          if (next) values[index] = fromId(next, value);
          else values.splice(index, 1);
          renderForm();
        })));
        appendExtra?.(value, index);
      });
      group.append(field('Add ' + name.toLowerCase(), menu(
        Object.fromEntries(Object.entries(choices).filter(([key]) => !taken.includes(key))),
        '', id => {
          if (id) values.push(fromId(id));
          renderForm();
        }
      )));
    };
    editList('Prerequisite upgrade', Object.fromEntries(ids.filter(id => id !== selected)
      .map(id => [id, draft[id].title])), path.upgrades, id => id, id => id);
    group.append(field('Discovery', menu(discoveries, path.discovery, id => { path.discovery = id || null; })));
    editList('Chamber', chambers, path.chamberLevels, c => c.chamber,
      (id, previous) => ({chamber: id, level: previous?.level ?? 1}), (chamber, index) => {
        const level = input('number', chamber.level);
        level.min = '1';
        level.max = '2147483647';
        level.step = '1';
        level.required = true;
        level.oninput = event => {
          if (!level.validity.valid) return;
          chamber.level = level.valueAsNumber;
          touch(event);
        };
        group.append(field('Minimum level ' + (index + 1), level));
      });
    editList('Understanding', understandings, path.understandings, id => id, id => id);
    const remove = element('button', 'Remove path ' + (index + 1));
    remove.type = 'button';
    remove.onclick = () => { paths.splice(index, 1); renderForm(); touch(); };
    group.append(remove);
    details.append(group);
  });
  add.onclick = () => {
    paths.push({upgrades: [], discovery: null, chamberLevels: [], understandings: []});
    renderForm();
    touch();
  };
  details.append(add);
  return details;
}

function shortGates(row) {
  return Object.entries(row.requirements).flatMap(([key, value]) => {
    if (key === 'upgrades' || !value) return [];
    if (key === 'chamberLevels' || key === 'understandings') return requirementNames(key, value);
    if (key === 'alternativePaths') return value.length ? [value.map(describePath).join(' or ')] : [];
    if (key === 'discovery') return [discoveries[value]];
    return [typeof value === 'number' ? value + ' ' + labelFor(key).toLowerCase() : labelFor(key)];
  }).join(' · ');
}

function matches(id) {
  const search = el('search').value.trim().toLowerCase();
  return draft[id].title.toLowerCase().includes(search) || id.toLowerCase().includes(search);
}

function renderGraph(rearrange = false) {
  const nextIds = Object.keys(draft);
  const changedIds = !equal(ids, nextIds);
  ids = nextIds;
  if (!draft[selected]) selected = ids[0];
  const keptFocus = document.activeElement?.dataset.id;
  const next = makeLayout();
  layout = !layout || changedIds || (rearrange && !next.error)
    ? next
    : {...layout, parents: next.parents, error: next.error};
  resizeBoard();
  paintLinks();
  const nodes = el('nodes');
  nodes.replaceChildren();
  const related = new Set([selected, ...layout.parents.get(selected).map(edge => edge.parent)]);
  for (const id of ids) {
    if (layout.parents.get(id).some(edge => edge.parent === selected)) related.add(id);
    const row = draft[id];
    const node = element('button', undefined, 'node');
    const position = layout.positions.get(id);
    node.dataset.id = id;
    node.style.top = position.y + 'px';
    node.style.left = position.x + 'px';
    node.style.width = nodeWidth + 'px';
    node.style.height = nodeHeight + 'px';
    node.setAttribute('aria-pressed', String(id === selected));
    node.classList.toggle('related', related.has(id));
    node.classList.toggle('dimmed', !matches(id) && !related.has(id));
    const costs = Object.entries(row.cost).filter(([, amount]) => amount);
    const price = element('span', costs.length ? undefined : 'Free', 'price');
    for (const [key, amount] of costs) {
      const item = element('span', undefined, 'price-item');
      item.title = formatUnits(amount) + ' ' + labelFor(key);
      item.append(resourceIcon(key), document.createTextNode(formatUnits(amount)),
        element('span', ' ' + labelFor(key), 'visually-hidden'));
      price.append(item);
    }
    const gates = shortGates(row);
    node.append(element('strong', row.title), price);
    if (gates) node.append(element('span', gates, 'gates'));
    node.title = [row.title, costs.map(([key, amount]) => formatUnits(amount) + ' ' + labelFor(key)).join(' · '), gates]
      .filter(Boolean).join('\n');
    node.addEventListener('click', () => select(id));
    nodes.append(node);
  }
  el('matches').textContent = ids.filter(matches).length + ' / ' + ids.length;
  if (keptFocus) nodes.querySelector('[data-id="' + CSS.escape(keptFocus) + '"]')?.focus({preventScroll: true});
}

function centerNode(id, centeredY = true) {
  const {x, y} = layout.positions.get(id);
  viewport.scrollLeft = (x + nodeWidth / 2) * scale - viewport.clientWidth / 2;
  if (centeredY) viewport.scrollTop = (y + nodeHeight / 2) * scale - viewport.clientHeight / 2;
}

function select(id, center = false) {
  if (saving || !form.reportValidity()) return;
  selected = id;
  renderForm();
  renderGraph();
  updateButtons();
  if (center) centerNode(id);
}

function zoom(factor) {
  if (!layout) return;
  scale = Math.max(.38, Math.min(1.5, factor));
  resizeBoard();
  centerNode(selected);
}

function field(name, control, wide = false, icon) {
  const wrapper = element('label', undefined, wide ? 'field wide' : 'field');
  const caption = element('span', name, 'field-name');
  if (icon) caption.prepend(icon);
  control.setAttribute('aria-label', name);
  wrapper.append(caption, control);
  return wrapper;
}

function input(type, value) {
  const control = element('input');
  control.type = type;
  control.value = value;
  return control;
}

function option(value, title, selectedOption = false) {
  const item = element('option', title);
  item.value = value;
  item.selected = selectedOption;
  return item;
}

function section(title, content, isOpen = true) {
  const details = element('details', undefined, 'form-section');
  details.open = isOpen;
  details.append(element('summary', title), content);
  return details;
}

function touch(event) {
  draftHistory.record(draft, selected, event);
  refreshDraft();
}

function persistDraft() {
  recoveryFailed = !drafts.store(equal(saved, draft) ? null : {revision: savedRevision, catalog: draft, base: saved});
}

function refreshDraft() {
  persistDraft();
  el('record-title').textContent = draft[selected].title;
  el('restore-defaults').disabled = !defaults[selected] || equal(draft[selected], defaults[selected]);
  renderGraph();
  renderConnections();
  updateButtons();
}

function renderConnections() {
  const list = el('connections');
  list.replaceChildren();
  const children = new Map(ids.map(id => [id, []]));
  for (const [id, parents] of layout.parents) {
    for (const {parent} of parents) children.get(parent).push(id);
  }
  const direct = children.get(selected);
  if (!direct.length) {
    list.append(element('p', 'No research depends on this upgrade.'));
    return;
  }

  const seen = new Set([selected, ...direct]);
  const downstream = [];
  const queue = [...direct];
  for (const id of queue) {
    for (const child of children.get(id)) {
      if (seen.has(child)) continue;
      seen.add(child);
      downstream.push(child);
      queue.push(child);
    }
  }

  for (const [label, group] of [['Direct', direct], ['Indirect', downstream]]) {
    if (!group.length) continue;
    const heading = element('h3', label, 'field');
    const tags = element('div', undefined, 'tags');
    for (const id of group) {
      const button = element('button', draft[id].title);
      button.addEventListener('click', () => select(id, true));
      tags.append(button);
    }
    list.append(heading, tags);
  }
}

function renderForm() {
  const row = draft[selected];
  const heading = element('header', undefined, 'record');
  const caption = element('div');
  const title = element('h2', row.title);
  title.id = 'record-title';
  caption.append(title, element('code', selected));
  const restore = element('button', 'Restore defaults');
  restore.id = 'restore-defaults';
  restore.disabled = !defaults[selected] || equal(row, defaults[selected]);
  restore.addEventListener('click', () => {
    draft[selected] = structuredClone(defaults[selected]);
    renderForm();
    touch();
  });
  heading.append(caption, restore);

  const costs = element('div', undefined, 'fields');
  for (const [name, amount] of Object.entries(row.cost)) {
    const control = input('text', formatUnits(amount));
    control.inputMode = 'decimal';
    control.dataset.validationField = 'cost.' + name;
    control.addEventListener('input', event => {
      try {
        row.cost[name] = parseUnits(control.value);
        control.setCustomValidity('');
        touch(event);
      } catch (error) {
        control.setCustomValidity(error.message);
        status(error.message, true);
      }
    });
    costs.append(field(labelFor(name), control, false, resourceIcon(name)));
  }

  const requirements = element('div', undefined, 'fields');
  const tags = element('div', undefined, 'tags wide');
  for (const id of row.requirements.upgrades) {
    const link = element('button', draft[id].title);
    link.addEventListener('click', () => select(id, true));
    const remove = element('button', '×');
    remove.setAttribute('aria-label', 'Remove prerequisite ' + draft[id].title);
    remove.addEventListener('click', () => {
      if (!form.reportValidity()) return;
      row.requirements.upgrades = row.requirements.upgrades.filter(parent => parent !== id);
      renderForm();
      touch();
    });
    const group = element('span', undefined, 'tags');
    group.append(link, remove);
    tags.append(group);
  }
  const add = element('select');
  add.append(option('', 'Choose an upgrade'));
  for (const id of ids) {
    if (id !== selected && !row.requirements.upgrades.includes(id)) add.append(option(id, draft[id].title));
  }
  add.addEventListener('change', () => {
    if (!add.value || !form.reportValidity()) return;
    row.requirements.upgrades.push(add.value);
    renderForm();
    touch();
    form.querySelector('select').focus();
  });
  add.dataset.validationField = 'requirements.upgrades';
  requirements.append(field('Add prerequisite upgrade', add, true), tags);

  for (const [key, choices, title] of [
    ['chamberLevels', chambers, 'Chamber level'],
    ['understandings', understandings, 'Understanding'],
  ]) {
    const values = row.requirements[key];
    const chamber = key === 'chamberLevels';
    const addCondition = element('select');
    addCondition.dataset.validationField = 'requirements.' + key;
    addCondition.append(option('', 'Choose condition'));
    const selectedIds = values.map(value => chamber ? value.chamber : value);
    for (const [id, label] of Object.entries(choices)) {
      if (!selectedIds.includes(id)) addCondition.append(option(id, label));
    }
    addCondition.onchange = () => {
      if (!addCondition.value || !form.reportValidity()) return;
      values.push(chamber ? {chamber: addCondition.value, level: 1} : addCondition.value);
      renderForm();
      touch();
    };
    requirements.append(field('Add ' + title, addCondition, true));
    values.forEach((value, index) => {
      const id = chamber ? value.chamber : value;
      const label = choices[id] ?? id;
      const controls = element('div');
      if (chamber) {
        const level = input('number', value.level);
        level.min = '1';
        level.max = '2147483647';
        level.step = '1';
        level.required = true;
        level.setAttribute('aria-label', label + ' minimum level');
        level.addEventListener('input', event => {
          if (!level.validity.valid) return;
          value.level = level.valueAsNumber;
          touch(event);
        });
        controls.append(level);
      }
      const remove = element('button', '×');
      remove.type = 'button';
      remove.setAttribute('aria-label', 'Remove ' + label);
      remove.onclick = () => {
        values.splice(index, 1);
        renderForm();
        touch();
      };
      controls.append(remove);
      requirements.append(field(label, controls, true));
    });
  }
  requirements.append(renderAlternativePaths(row));
  for (const [key, value] of Object.entries(row.requirements)) {
    if (['upgrades', 'chamberLevels', 'understandings', 'alternativePaths'].includes(key)) continue;
    if (key === 'discovery') {
      const menu = element('select');
      menu.dataset.validationField = 'requirements.' + key;
      menu.append(option('', 'None', value === null),
        ...Object.entries(discoveries).sort((a, b) => a[1].localeCompare(b[1]))
          .map(([id, name]) => option(id, name, value === id)));
      menu.addEventListener('change', () => {
        row.requirements[key] = menu.value || null;
        touch();
      });
      requirements.append(field('Discovery', menu, true));
    } else if (typeof value === 'boolean') {
      const control = input('checkbox', '');
      control.checked = value;
      control.dataset.validationField = 'requirements.' + key;
      control.addEventListener('change', () => {
        row.requirements[key] = control.checked;
        touch();
      });
      const toggle = element('label', undefined, 'field toggle wide');
      toggle.append(control, document.createTextNode(labelFor(key)));
      requirements.append(toggle);
    } else if (typeof value === 'number') {
      const control = input('number', value);
      control.dataset.validationField = 'requirements.' + key;
      control.min = '0';
      control.max = '2147483647';
      control.step = '1';
      control.required = true;
      control.addEventListener('input', event => {
        if (!control.validity.valid) return;
        row.requirements[key] = Number(control.value);
        touch(event);
      });
      requirements.append(field(labelFor(key), control));
    }
  }
  const copy = element('div', undefined, 'fields');
  const name = input('text', row.title);
  name.required = true;
  name.dataset.validationField = 'title';
  name.addEventListener('input', event => {
    name.setCustomValidity(name.value.trim() ? '' : 'Enter an upgrade title.');
    if (name.validity.valid) {
      row.title = name.value;
      touch(event);
    }
  });
  const description = element('textarea');
  description.value = row.description;
  description.dataset.validationField = 'description';
  description.addEventListener('input', event => {
    row.description = description.value;
    touch(event);
  });
  copy.append(field('Title', name, true), field('Help text', description, true));

  const bonus = element('div', undefined, 'bonus-list');
  const bonuses = row.bonuses ?? [];
  for (const [index, effect] of bonuses.entries()) {
    const kind = bonusKinds.find(kind => kind.id === effect.type);
    const controls = element('fieldset', undefined, 'fields bonus-fields');
    controls.tabIndex = -1;
    controls.dataset.validationField = 'bonuses.' + index;
    const fixedTarget = kind.fields.find(spec => spec.choices?.length === 1)?.choices[0];
    controls.append(element('legend', fixedTarget ? kind.label + ' · ' + fixedTarget.label : kind.label));
    for (const spec of kind.fields) {
      const choices = spec.choices ?? [];
      const scale = kind.id === 'storageCapacity' && spec.key === 'amount' ? unit : 1;
      const control = choices.length ? element('select') : input('number', effect[spec.key] / scale);
      if (choices.length) {
        control.append(...choices.map(choice =>
          option(choice.value, choice.label, choice.value === effect[spec.key])));
        if (choices.length === 1) continue;
      } else {
        control.min = spec.min / scale;
        control.max = spec.max / scale;
        control.step = 1 / scale;
        control.required = true;
      }
      const targetIcon = value => choices.find(choice => choice.value === value)?.icon ??
        (spec.key === 'resource' ? icons[value] : undefined);
      const hasIcon = spec.key === 'resource' || choices.some(choice => choice.icon);
      const icon = hasIcon ? element('span') : null;
      const updateIcon = value => {
        if (!icon) return;
        const graphic = targetIcon(value);
        icon.replaceChildren(...(graphic ? [workshopResourceIcon(graphic)] : []));
      };
      updateIcon(effect[spec.key]);
      control.addEventListener(choices.length ? 'change' : 'input', event => {
        if (!control.validity.valid) return;
        effect[spec.key] = choices.length ? control.value : Math.round(control.valueAsNumber * scale);
        updateIcon(control.value);
        touch(event);
      });
      controls.append(field(spec.label, control, false, icon));
    }
    const remove = element('button', '×', 'remove-bonus');
    remove.setAttribute('aria-label', `Remove bonus ${index + 1}`);
    remove.addEventListener('click', () => {
      bonuses.splice(index, 1);
      renderForm();
      touch();
    });
    controls.append(remove);
    bonus.append(controls);
  }
  const addBonus = element('select', undefined, 'add-bonus');
  addBonus.append(option('', 'Add bonus…'), ...bonusKinds.map(kind => option(kind.id, kind.label)));
  addBonus.addEventListener('change', () => {
    const kind = bonusKinds.find(kind => kind.id === addBonus.value);
    if (!kind) return;
    if (!form.reportValidity()) {
      addBonus.value = '';
      return;
    }
    const effect = Object.fromEntries(kind.fields.map(spec => [spec.key, spec.defaultValue]));
    row.bonuses = [...bonuses, {type: kind.id, ...effect}];
    renderForm();
    touch();
    form.querySelector('.add-bonus').focus();
  });
  addBonus.setAttribute('aria-label', 'Add bonus');
  addBonus.dataset.validationField = 'bonuses';
  bonus.append(addBonus);

  const neighbours = element('div', undefined, 'connections');
  neighbours.id = 'connections';
  form.replaceChildren(heading, section('Costs', costs), section('Bonuses', bonus), section('Prerequisites', requirements), section('Title and help', copy, !saved[selected]), section('Dependent research', neighbours));
  form.hidden = false;
  if (layout) renderConnections();
}

function loadCatalog(catalog, recover = false) {
  if (!Array.isArray(catalog.bonusKinds)) {
    throw new Error('Rebuild balance/fastOptJS to load the current bonus editor.');
  }
  unit = catalog.unit;
  discoveries = catalog.discoveries;
  chambers = catalog.chambers;
  understandings = catalog.understandings;
  icons = catalog.icons;
  bonusKinds = catalog.bonusKinds;
  savedRevision = catalog.revision;
  ids = catalog.upgrades.map(entry => entry.id);
  defaults = Object.fromEntries(catalog.upgrades.map(entry => [entry.id, entry.base]));
  saved = Object.fromEntries(catalog.upgrades.map(entry => [entry.id, entry.current]));
  const recovered = recover ? drafts.recover() : null;
  staleDraft = Boolean(recovered && recovered.revision !== savedRevision);
  draft = recovered && !staleDraft ? recovered.catalog : structuredClone(saved);
  form.inert = staleDraft;
  draftHistory.reset(draft);
  selected = ids.includes(selected) ? selected : ids[0];
  renderGraph(true);
  columns.disabled = false;
  el('search').disabled = false;
  renderForm();
}

function reviewUpgradeBonus(bonus) {
  if (!bonus) return 'None';
  const kind = bonusKinds.find(spec => spec.id === bonus.type);
  return [kind.label, ...kind.fields.map(field => {
    const value = bonus[field.key];
    const choice = field.choices?.find(option => option.value === value);
    const shown = bonus.type === 'storageCapacity' && field.key === 'amount' ? formatUnits(value) : value;
    return field.label + ' ' + (choice?.label ?? shown);
  })].join(' · ');
}

function upgradeReviewChanges() {
  const changes = [];
  for (const id of ids) {
    const after = draft[id];
    const before = saved[id];
    if (!before) {
      const costs = Object.entries(after.cost).filter(([, value]) => value)
        .map(([key, value]) => formatUnits(value) + ' ' + labelFor(key));
      const details = [id, costs.length ? costs.join(', ') : 'Free',
        ...(after.bonuses ?? []).map(reviewUpgradeBonus),
        ...after.requirements.upgrades.map(parent => 'Requires ' + draft[parent].title),
        shortGates(after)].filter(Boolean);
      changes.push({id, record: after.title, field: 'title', label: 'New upgrade',
        before: 'None', after: details.join(' · ')});
      continue;
    }
    const add = (field, label, oldValue, newValue, icon) => {
      changes.push({id, record: after.title, field, label, before: oldValue, after: newValue, icon});
    };
    if (before.title !== after.title) add('title', 'Title', before.title, after.title);
    if (before.description !== after.description) add('description', 'Help text', before.description, after.description);
    const oldBonuses = before.bonuses ?? [];
    const newBonuses = after.bonuses ?? [];
    for (let index = 0; index < Math.max(oldBonuses.length, newBonuses.length); index++) {
      const oldBonus = oldBonuses[index];
      const newBonus = newBonuses[index];
      if (!equal(oldBonus, newBonus)) {
        add(newBonus ? 'bonuses.' + index : 'bonuses', 'Bonus ' + (index + 1),
          reviewUpgradeBonus(oldBonus), reviewUpgradeBonus(newBonus));
      }
    }
    for (const [key, amount] of Object.entries(after.cost)) {
      if (before.cost[key] !== amount) {
        add('cost.' + key, labelFor(key), reviewAmount(before.cost[key], unit), reviewAmount(amount, unit), icons[key]);
      }
    }
    const previous = before.requirements.upgrades;
    const current = after.requirements.upgrades;
    for (const parent of new Set([...previous, ...current])) {
      const had = previous.includes(parent);
      const has = current.includes(parent);
      if (had !== has) {
        add('requirements.upgrades', 'Prerequisite · ' + draft[parent].title, had ? 'Required' : 'None', has ? 'Required' : 'Removed');
      }
    }
    for (const [key, value] of Object.entries(after.requirements)) {
      if (key === 'upgrades' || JSON.stringify(before.requirements[key]) === JSON.stringify(value)) continue;
      const display = v => key === 'alternativePaths' ? (v ?? []).map(describePath).join(' or ') || 'None'
        : ['chamberLevels', 'understandings'].includes(key)
        ? requirementNames(key, v).join(', ') || 'None'
        : key === 'discovery' ? (discoveries[v] ?? 'None')
        : typeof v === 'boolean' ? (v ? 'Yes' : 'No') : String(v);
      add('requirements.' + key, labelFor(key), display(before.requirements[key]), display(value));
    }
  }
  return changes;
}

function openUpgradeField(id, field) {
  if (saving || !form.reportValidity()) return;
  select(id, true);
  const target = form.querySelector('[data-validation-field="' + CSS.escape(field) + '"]');
  if (target) {
    target.closest('details').open = true;
    target.focus();
  }
}

function showUpgradeProblem(problem) {
  const panel = el('status');
  panel.classList.add('error');
  showValidation(
    panel, problem.message, problem.locations ?? [],
    ({record}) => draft[record] && draft[record].title + ' · Prerequisites',
    ({record, field}) => openUpgradeField(record, field),
  );
}

async function api(options) {
  const response = await fetch('/api/catalog', options);
  const data = await response.json();
  if (!response.ok) throw catalogError(data);
  return data;
}

async function saveUpgrades() {
  if (saving) return;
  saving = true;
  form.inert = true;
  updateButtons('Saving…');
  let message = 'Saved to src/main/balance/upgrades.json. Rebuild the game or simulator to use these values.';
  let failure;
  try {
    const catalog = await api({
      method: 'PUT',
      headers: {'Content-Type': 'application/json'},
      body: JSON.stringify({revision: savedRevision, catalog: draft}, (key, value) =>
        key === 'bonuses' && value.length === 0 ? undefined : value),
    });
    drafts.store(null);
    loadCatalog(catalog);
    document.dispatchEvent(new Event('workshop-saved'));
  } catch (error) {
    failure = error;
  } finally {
    saving = false;
    form.inert = false;
    updateButtons(message);
    if (failure) showUpgradeProblem(failure);
  }
}

const newUpgradeDialog = el('new-upgrade-dialog');
const newUpgradeName = el('new-upgrade-name');
const newUpgradeId = el('new-upgrade-id');
el('new-upgrade').addEventListener('click', () => {
  if (saving || staleDraft || !form.reportValidity()) return;
  el('new-upgrade-form').reset();
  newUpgradeId.setCustomValidity('');
  newUpgradeDialog.showModal();
});
el('cancel-new-upgrade').addEventListener('click', () => newUpgradeDialog.close());
newUpgradeName.addEventListener('input', () => {
  const slug = newUpgradeName.value.toLowerCase().replace(/[^a-z0-9]+/g, '-')
    .slice(0, 65).replace(/^-|-$/g, '');
  newUpgradeId.value = slug ? 'custom-' + slug : '';
  newUpgradeId.setCustomValidity('');
});
newUpgradeId.addEventListener('input', () => newUpgradeId.setCustomValidity(''));
el('new-upgrade-form').addEventListener('submit', event => {
  event.preventDefault();
  const id = newUpgradeId.value;
  const title = newUpgradeName.value.trim();
  if (!title) return;
  if (Object.hasOwn(draft, id)) {
    newUpgradeId.setCustomValidity('That upgrade ID already exists.');
    newUpgradeId.reportValidity();
    return;
  }
  const template = saved[ids[0]];
  const requirements = Object.fromEntries(Object.entries(template.requirements).map(([key, value]) =>
    [key, Array.isArray(value) ? [] : typeof value === 'boolean' ? false : value === null ? null : 0]));
  draft[id] = {
    title, description: '', requirements,
    cost: Object.fromEntries(Object.keys(template.cost).map(key => [key, 0])),
    bonuses: [{type: 'storageCapacity', resource: 'protein', amount: 25 * unit}],
  };
  selected = id;
  newUpgradeDialog.close();
  renderGraph(true);
  renderForm();
  touch();
  centerNode(id);
});

el('revert').addEventListener('click', () => {
  if (!drafts.discard()) return;
  staleDraft = false;
  form.inert = false;
  draft = structuredClone(saved);
  draftHistory.record(draft);
  renderGraph(true);
  renderForm();
  updateButtons();
});
el('search').addEventListener('input', () => { if (ids) renderGraph(); });
el('search').addEventListener('keydown', event => {
  if (event.key !== 'Enter' || !ids) return;
  const match = ids.find(matches);
  if (match) select(match, true);
});
el('zoom-in').addEventListener('click', () => zoom(scale * 1.18));
el('zoom-out').addEventListener('click', () => zoom(scale / 1.18));
el('fit').addEventListener('click', () => { if (layout) zoom(viewport.clientWidth / layout.width); });
function rearrangeTree() {
  if (!layout || layout.error) return;
  renderGraph(true);
  centerNode(selected);
}
columns.addEventListener('change', rearrangeTree);
el('rearrange').addEventListener('click', rearrangeTree);
form.addEventListener('submit', event => event.preventDefault());
window.addEventListener('beforeunload', event => {
  if (!recoveryFailed || !saved || equal(saved, draft)) return;
  event.preventDefault();
  event.returnValue = '';
});

api().then(data => {
  drafts = workshopDrafts(data.workspace, '/api/catalog');
  loadCatalog(data, true);
  workshopStaleDraft({
    entry: () => staleDraft ? drafts.recover() : null,
    latest: () => saved,
    format: (value, path) => typeof value === 'number' && path[1] === 'cost' ?
      reviewAmount(value, unit) : JSON.stringify(value),
    apply(merged) {
      draft = merged;
      staleDraft = false;
      form.inert = false;
      draftHistory.reset(draft);
      renderGraph(true);
      renderForm();
      refreshDraft();
    },
  });
  const review = workshopDraftReview(upgradeReviewChanges, ({id, field}) => openUpgradeField(id, field), saveUpgrades);
  el('save').addEventListener('click', () => {
    if (form.reportValidity() && !layout.error && !saving && !staleDraft) review();
  });
  comparisonControls(report => (report ? form.reportValidity() : form.checkValidity()) && !layout.error
    && !staleDraft ? drafts.pair({catalog: draft, revision: savedRevision}) : null, data.scenarios, showUpgradeProblem);
  scale = Math.max(.73, Math.min(1, viewport.clientWidth / layout.width));
  resizeBoard();
  centerNode(selected, false);
  updateButtons();
  const link = new URLSearchParams(location.hash.slice(1));
  if (Object.hasOwn(draft, link.get('upgrade')) && !staleDraft) {
    openUpgradeField(link.get('upgrade'), link.get('field') ?? 'title');
  }
}).catch(error => status(error.message, true));
