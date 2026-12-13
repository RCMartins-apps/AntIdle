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
let metricTitles, ticksPerSecond;
const result = document.getElementById('laying-result');
let previewVersion = 0;
function clearPreview() {
  previewVersion++;
  result.textContent = '';
}
document.getElementById('laying-panel').oninput = clearPreview;
document.getElementById('preview-laying').onclick = async () => {
  const version = ++previewVersion;
  const samples = ['sample-speed', 'sample-research'].map(id => document.getElementById(id));
  if (![...samples, ...document.querySelectorAll('#laying input')].every(input => input.reportValidity())) return;
  result.textContent = 'Calculating…';
  try {
    const response = await fetch('/api/colony-base/laying', {
      method: 'POST', headers: {'Content-Type': 'application/json'},
      body: JSON.stringify([catalog.earlyLayingTicks, catalog.standardLayingTicks, ...samples.map(input => input.valueAsNumber)]),
    });
    const data = await response.json();
    if (!response.ok) throw new Error(data.error);
    if (version === previewVersion) result.textContent = 'Before ' + data[0] / ticksPerSecond + ' s · After ' + data[1] / ticksPerSecond + ' s';
  } catch (error) {
    if (version === previewVersion) result.textContent = error.message;
  }
};

function focusSetting(input) {
  const panel = input?.closest('details');
  if (panel) panel.open = true;
  input?.focus();
}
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
  document.getElementById('review-stale').disabled = !stale;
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
  const rate = (record, group, key, label, icon) => ({
    record, group, object: 'jobs', key, label, icon, max: 1000, step: 5 / unit, scale: unit,
  });
  const jobs = [
    rate('Sugar Collector', 'sugar-collector', 'sugarPerSecond', 'First worker output / s', 'sugar'),
    rate('Sugar Collector', 'sugar-collector', 'sugarPenaltyPerSecond', 'Marginal output decrease per worker / s', 'sugar'),
    rate('Water Collector', 'water-collector', 'waterPerSecond', 'Output per worker / s', 'water'),
    rate('Aphid Tender', 'aphid-tender', 'aphidSugarPerSecond', 'Sugar produced per worker / s', 'sugar'),
    rate('Aphid Tender', 'aphid-tender', 'aphidProteinPerSecond', 'Protein consumed per worker / s', 'protein'),
    {record: 'Aphid Tender', group: 'aphid-tender', object: 'jobs', key: 'aphidsPerTender',
      label: 'Aphids per worker', scale: 1, min: 1},
  ];
  const intervals = [['earlyLayingTicks', 'Before'], ['standardLayingTicks', 'After']].map(([key, phase]) => ({
    record: 'Queen laying interval', group: 'laying', key, label: phase + ' Standard Worker Development (s)',
    scale: ticksPerSecond, min: 1 / ticksPerSecond, max: 3600,
  }));
  return [...stock, ...storage, ...jobs, ...intervals,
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
  clearPreview();
  renderTiers();
  const entries = fields();
  for (const id of new Set(entries.map(field => field.group))) document.getElementById(id).replaceChildren();
  for (const field of entries) {
    const row = document.createElement('label');
    row.className = 'chamber-bonus-row';
    const caption = document.createElement('span');
    caption.className = 'field-name';
    const icon = icons[field.icon ?? field.key];
    if (icon) caption.append(workshopResourceIcon(icon));
    caption.append(field.label);
    const input = document.createElement('input');
    const value = valueOf(catalog, field);
    input.id = fieldId(field);
    input.type = 'number';
    input.min = String(field.min ?? 0);
    input.max = String(field.max ?? (field.scale === 1 ? 2147483647 : Math.floor(Number.MAX_SAFE_INTEGER / unit)));
    input.step = String(field.step ?? (1 / field.scale));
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
  return tierChanges().concat(fields().flatMap(field => {
    const before = display(valueOf(saved, field), field);
    const after = display(valueOf(catalog, field), field);
    return before === after ? [] : [{...field, before, after, icon: icons[field.icon ?? field.key]}];
  }));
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
  ({catalog, unit, icons, revision, ticksPerSecond} = data);
  metricTitles = Object.fromEntries(data.metrics);
  const picker = document.getElementById('metric');
  for (const [id, label] of data.metrics) picker.append(new Option(label, id));
  picker.onchange = renderTiers;
  saved = structuredClone(catalog);
  drafts = workshopDrafts(data.workspace, endpoint);
  const recovered = drafts.recover();
  stale = Boolean(recovered && recovered.revision !== revision);
  if (recovered && !stale) catalog = {...structuredClone(saved), ...recovered.catalog, jobs: recovered.catalog.jobs ?? structuredClone(saved.jobs)};
  draftHistory.reset(catalog);
  render();
  refresh(false);
  form.hidden = false;
  const link = new URLSearchParams(location.hash.slice(1));
  if (!stale && Object.hasOwn(metricTitles, link.get('metric'))) {
    picker.value = link.get('metric');
    document.getElementById('milestones').open = true;
    renderTiers();
  }
  if (!stale) focusSetting(form.querySelector('#' + CSS.escape(link.get('field') ?? 'missing')));
  workshopStaleDraft({
    entry: () => stale ? drafts.recover() : null,
    latest: () => saved,
    format: (value, path) => {
      if (value === null && path[0] === 'storage') return 'Unlimited';
      const field = fields().find(field => field.object === path[0] && field.key === path[1]);
      return typeof value === 'number' && field ? reviewAmount(value, field.scale) : JSON.stringify(value);
    },
    apply(merged) {
      catalog = {...structuredClone(saved), ...merged, jobs: merged.jobs ?? structuredClone(saved.jobs)};
      stale = false;
      draftHistory.reset(catalog);
      render();
      refresh();
    },
  });
  const review = workshopDraftReview(reviewChanges, field => {
    if (field.metric) {
      document.getElementById('milestones').open = true;
      picker.value = field.metric;
      renderTiers();
    }
    focusSetting(document.getElementById(fieldId(field)));
  }, saveBase);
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

function tierChanges() {
  return Object.entries(catalog.milestones).flatMap(([metric, tiers]) => tiers.flatMap((tier, i) =>
    ['target', 'sugarPercent'].flatMap(key => {
      const old = saved.milestones[metric][i]?.[key] ?? 'New tier';
      return old === tier[key] ? [] : [{record: metricTitles[metric], metric, group: tier.id, key,
        label: 'Tier ' + (i + 1) + (key === 'target' ? ' target' : ' sugar %'),
        before: String(old), after: String(tier[key]), icon: key === 'target' ? null : icons.sugar}];
    })));
}

function renderTiers() {
  const panel = document.getElementById('tiers');
  const metric = document.getElementById('metric').value;
  const tiers = catalog.milestones[metric];
  const sample = document.getElementById('sample-total');
  const output = document.getElementById('tier-preview');
  function preview() {
    const total = sample.valueAsNumber;
    const earned = tiers.filter(tier => total >= tier.target);
    const multiplier = earned.reduce((factor, tier) => factor * (100 + tier.sugarPercent) / 100, 1);
    const next = tiers[earned.length];
    output.textContent = !Number.isFinite(total) ? 'Enter a total.' :
      tiers.some((tier, i) => i && tier.target <= tiers[i - 1].target) ? 'Targets must increase.' :
      earned.length + ' earned · Sugar ×' + Number(multiplier.toFixed(6)) + (next ? ' · Next at ' + next.target : ' · Complete');
  }
  panel.replaceChildren();
  tiers.forEach((tier, i) => {
    for (const key of ['target', 'sugarPercent']) {
      const target = key === 'target';
      const row = document.createElement('label');
      row.className = 'chamber-bonus-row';
      const caption = document.createElement('span');
      if (!target) caption.append(workshopResourceIcon(icons.sugar));
      caption.append('Tier ' + (i + 1) + (target ? ' target' : ' sugar (%)'));
      const input = document.createElement('input');
      Object.assign(input, {type: 'number', required: true, min: target ? 1 : 0, max: target ? 2147483647 : 10,
        id: tier.id + '-' + key, value: tier[key]});
      input.oninput = event => {
        if (!input.validity.valid) return;
        tier[key] = input.valueAsNumber;
        draftHistory.record(catalog, null, event);
        preview();
        refresh();
      };
      row.append(caption, input);
      panel.append(row);
    }
  });
  function commitTiers() {
    draftHistory.record(catalog);
    renderTiers();
    refresh();
  }
  if (tiers.length > saved.milestones[metric].length) {
    const remove = document.createElement('button');
    remove.type = 'button';
    remove.textContent = '× Remove last draft tier';
    remove.onclick = () => { tiers.pop(); commitTiers(); };
    panel.append(remove);
  }
  const add = document.createElement('button');
  add.type = 'button';
  add.textContent = '+ Add tier';
  add.disabled = tiers.length >= 32 || tiers.at(-1).target >= 2147483647;
  add.onclick = () => {
    const target = Math.min(2147483647, tiers.at(-1).target * 2);
    const id = metric + '-custom-' + crypto.randomUUID();
    tiers.push({id, target, sugarPercent: 1});
    commitTiers();
    document.getElementById(id + '-target').focus();
  };
  panel.append(add);
  sample.oninput = preview;
  preview();
}
