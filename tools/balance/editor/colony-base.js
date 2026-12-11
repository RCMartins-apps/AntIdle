'use strict';

const endpoint = '/api/colony-base';
const form = document.getElementById('colony-base-editor');
const status = document.getElementById('status');
const save = document.getElementById('save');
const revert = document.getElementById('revert');
const resources = {
  sugar: 'Sugar', protein: 'Protein', water: 'Water', resin: 'Resin',
  tunnelingSpace: 'Tunneling space', knowledge: 'Knowledge',
};
let catalog, saved, unit, icons, revision, drafts;
let stale = false, saving = false, dirty = false, recoveryFailed = false;
const draftHistory = workshopDraftHistory(form, snapshot => {
  catalog = snapshot;
  render();
  refresh();
});

function showError(error) {
  status.textContent = error.message;
  status.classList.add('error');
}

async function request(options) {
  const response = await fetch(endpoint, options);
  const data = await response.json();
  if (!response.ok) throw new Error(data.error);
  return data;
}

function refresh(persist = true) {
  dirty = JSON.stringify(catalog) !== JSON.stringify(saved);
  if (persist) recoveryFailed = !drafts.store(dirty ? {revision, catalog, base: saved} : null);
  document.getElementById('review-stale').hidden = !stale;
  form.inert = stale || saving;
  save.disabled = stale || saving || !dirty;
  revert.disabled = saving || (!stale && !dirty);
  draftHistory.update(stale || saving);
  status.classList.toggle('error', stale);
  status.textContent = stale ? 'The saved colony base changed. Review the older draft or revert edits.' :
    dirty ? 'Unsaved colony base edits.' : 'No unsaved changes.';
}

function fields() {
  const stock = Object.entries(resources).map(([key, label]) => ({
    record: 'Starting stock', group: 'starting-stock', object: 'startingStock', key, label, scale: unit,
  }));
  const storage = Object.entries(resources).map(([key, name]) => ({
    record: 'Base bonuses', group: 'base-bonuses', object: 'storage', key,
    label: name + ' storage', scale: unit, optional: key === 'knowledge',
  }));
  return [...stock, ...storage,
    {record: 'Base bonuses', group: 'base-bonuses', key: 'broodPlaces', label: 'Brood places', scale: 1},
    {record: 'Base bonuses', group: 'base-bonuses', key: 'colonyPlaces', label: 'Colony places', scale: 1},
  ];
}

function fieldId(field) {
  return `${field.group}-${field.key}`;
}

function valueOf(data, field) {
  return (field.object ? data[field.object] : data)[field.key];
}

function render() {
  for (const id of ['starting-stock', 'base-bonuses']) document.getElementById(id).replaceChildren();
  for (const field of fields()) {
    const row = document.createElement('label');
    row.className = 'chamber-bonus-row';
    const caption = document.createElement('span');
    caption.className = 'field-name';
    const icon = icons[field.key];
    if (icon) caption.append(workshopResourceIcon(icon));
    caption.append(field.label);
    const input = document.createElement('input');
    const value = valueOf(catalog, field);
    input.id = fieldId(field);
    input.type = 'number';
    input.min = '0';
    input.max = String(field.scale === 1 ? 2147483647 : Math.floor(Number.MAX_SAFE_INTEGER / unit));
    input.step = String(1 / field.scale);
    input.required = !field.optional;
    if (field.optional) input.placeholder = 'No limit';
    input.value = value == null && field.optional ? '' : String((value ?? 0) / field.scale);
    input.addEventListener('input', event => {
      if (!input.validity.valid) return;
      const target = field.object ? catalog[field.object] : catalog;
      target[field.key] = input.value === '' ? null : Math.round(input.valueAsNumber * field.scale);
      draftHistory.record(catalog, null, event);
      refresh();
    });
    row.append(caption, input);
    document.getElementById(field.group).append(row);
  }
}

function reviewChanges() {
  function display(value, field) {
    return value == null && field.optional ? 'Unlimited' : reviewAmount(value ?? 0, field.scale);
  }
  return fields().flatMap(field => {
    const before = display(valueOf(saved, field), field);
    const after = display(valueOf(catalog, field), field);
    return before === after ? [] : [{...field, before, after, icon: icons[field.key]}];
  });
}

async function saveBase() {
  if (saving || stale || !dirty) return;
  saving = true;
  refresh(false);
  try {
    const result = await request({
      method: 'PUT',
      headers: {'Content-Type': 'application/json'},
      body: JSON.stringify({catalog, revision}),
    });
    revision = result.revision;
    saved = structuredClone(catalog);
    drafts.store(null);
    draftHistory.reset(catalog);
    document.dispatchEvent(new Event('workshop-saved'));
    saving = false;
    refresh(false);
    status.textContent = 'Saved colony base. Rebuild the game to apply changes.';
  } catch (error) {
    saving = false;
    refresh(false);
    showError(error);
  }
}

request().then(data => {
  ({catalog, unit, icons, revision} = data);
  saved = structuredClone(catalog);
  drafts = workshopDrafts(data.workspace, endpoint);
  const recovered = drafts.recover();
  stale = Boolean(recovered && recovered.revision !== revision);
  if (recovered && !stale) catalog = recovered.catalog;
  draftHistory.reset(catalog);
  render();
  refresh(false);
  form.hidden = false;
  const link = new URLSearchParams(location.hash.slice(1));
  if (!stale) form.querySelector('#' + CSS.escape(link.get('field') ?? 'missing'))?.focus();
  workshopStaleDraft({
    entry: () => stale ? drafts.recover() : null,
    latest: () => saved,
    format: (value, path) => value === null && path[0] === 'storage' ? 'Unlimited' :
      typeof value === 'number' && ['startingStock', 'storage'].includes(path[0]) ?
        reviewAmount(value, unit) : JSON.stringify(value),
    apply(merged) {
      catalog = merged;
      stale = false;
      draftHistory.reset(catalog);
      render();
      refresh();
    },
  });
  const review = workshopDraftReview(reviewChanges, field => document.getElementById(fieldId(field)).focus(), saveBase);
  form.addEventListener('submit', event => {
    event.preventDefault();
    if (!saving && !stale && dirty) review();
  });
  revert.addEventListener('click', () => {
    if (!drafts.discard()) return;
    stale = false;
    catalog = structuredClone(saved);
    draftHistory.record(catalog);
    render();
    refresh();
  });
  comparisonControls(report => {
    if (stale || !(report ? form.reportValidity() : form.checkValidity())) return null;
    return drafts.pair({catalog, revision});
  }, data.scenarios, showError);
  window.addEventListener('beforeunload', event => {
    if (!recoveryFailed || !dirty) return;
    event.preventDefault();
    event.returnValue = '';
  });
}).catch(showError);
