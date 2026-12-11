'use strict';

const endpoint = '/api/explore';
const form = document.getElementById('explore-editor');
const sitePicker = document.getElementById('explore-site');
const fieldsPanel = document.getElementById('explore-fields');
const status = document.getElementById('status');
const save = document.getElementById('save');
const revert = document.getElementById('revert');
const warning = document.getElementById('knowledge-warning');
let catalog, saved, revision, metadata, drafts;
let stale = false, saving = false, dirty = false, recoveryFailed = false;
const explorationHistory = workshopDraftHistory(form, (snapshot, site) => {
  catalog = snapshot;
  if (site) sitePicker.value = site;
  render();
  refresh();
});

function position(site) {
  return `Ring ${site.ring} · (${site.q}, ${site.r})`;
}

function fields(site) {
  const field = (group, id, key, label, icon) => ({site: site.id, record: position(site), group, id, key, label, icon});
  return [
    field('sites', site.id, 'searchSeconds', 'Base search time (s)'),
    field('sites', site.id, 'knowledge', 'Finite Knowledge', 'knowledge'),
    ...site.routes.flatMap(route => [
      field('routes', route.id, 'deposit', route.label + ' · Finite deposit', route.resource),
      field('routes', route.id, 'collectionSeconds', route.label + ' · Base trip time (s)'),
    ]),
  ];
}

function scale(field) {
  return field.icon ? metadata.unit : 1;
}

function read(data, field) {
  return data[field.group][field.id][field.key];
}

function inputId(field) {
  return `${field.id}-${field.key}`;
}

function render() {
  const site = metadata.sites.find(entry => entry.id === sitePicker.value);
  const rows = fields(site).map(field => {
    const row = document.createElement('label');
    row.className = 'chamber-bonus-row';
    const caption = document.createElement('span');
    caption.className = 'field-name';
    const icon = metadata.icons[field.icon];
    if (icon) caption.append(workshopResourceIcon(icon));
    caption.append(field.label);
    const input = document.createElement('input');
    const factor = scale(field);
    input.id = inputId(field);
    input.type = 'number';
    input.min = field.key === 'deposit' ? '0' : '1';
    input.max = String(field.icon ? metadata.maxAmount / factor : metadata.maxSeconds);
    input.step = String(1 / factor);
    input.required = true;
    input.value = String(read(catalog, field) / factor);
    input.addEventListener('input', event => {
      if (input.validity.valid) {
        catalog[field.group][field.id][field.key] = Math.round(input.valueAsNumber * factor);
        explorationHistory.record(catalog, site.id, event);
      }
      refresh(input.validity.valid);
    });
    row.append(caption, input);
    return row;
  });
  fieldsPanel.replaceChildren(...rows);
}

function showError(error) {
  status.textContent = error.message;
  status.classList.add('error');
}

async function request(options) {
  const response = await fetch(endpoint, options);
  const result = await response.json();
  if (!response.ok) throw new Error(result.error);
  return result;
}

function refresh(persist = true) {
  dirty = JSON.stringify(catalog) !== JSON.stringify(saved);
  if (persist) recoveryFailed = !drafts.store(dirty ? {revision, catalog, base: saved} : null);
  const invalid = !form.checkValidity();
  const total = metadata.sites.filter(site => site.ring === 1).reduce((sum, site) => {
    const amount = catalog.sites[site.id].knowledge;
    return sum + [50, 30, 20].reduce((yielded, share) => yielded + Math.floor(amount * share / 100), 0);
  }, 0);
  warning.hidden = total >= metadata.knowledgeBudget;
  warning.textContent = warning.hidden ? '' :
    `First-ring studies yield ${reviewAmount(total, metadata.unit)} Knowledge. Research and outpost costs total ${reviewAmount(metadata.knowledgeBudget, metadata.unit)}. Progression may stall.`;
  document.getElementById('review-stale').disabled = !stale;
  form.inert = stale || saving;
  save.disabled = stale || saving || !dirty || invalid;
  revert.disabled = saving || (!stale && !dirty && !invalid);
  explorationHistory.update(stale || saving);
  status.classList.toggle('error', stale || invalid);
  status.textContent = stale ? 'Saved Explore settings changed. Review the older draft or revert edits.' :
    invalid ? 'Enter a value within the field’s allowed range.' : dirty ? 'Unsaved Explore edits.' : 'No unsaved changes.';
}

function reviewChanges() {
  return metadata.sites.flatMap(fields).flatMap(field => {
    const before = reviewAmount(read(saved, field), scale(field));
    const after = reviewAmount(read(catalog, field), scale(field));
    return before === after ? [] : [{...field, before, after, icon: metadata.icons[field.icon]}];
  });
}

async function saveExplore() {
  if (saving || stale || !dirty || !form.reportValidity()) return;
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
    explorationHistory.reset(catalog);
    document.dispatchEvent(new Event('workshop-saved'));
    saving = false;
    refresh(false);
    status.textContent = 'Saved Explore settings. Rebuild the game to apply changes.';
  } catch (error) {
    saving = false;
    refresh(false);
    showError(error);
  }
}

request().then(data => {
  metadata = data;
  ({catalog, revision} = data);
  saved = structuredClone(catalog);
  drafts = workshopDrafts(data.workspace, endpoint);
  const recovered = drafts.recover();
  stale = Boolean(recovered && recovered.revision !== revision);
  if (recovered && !stale) catalog = recovered.catalog;
  explorationHistory.reset(catalog);
  sitePicker.replaceChildren(...data.sites.map(site => new Option(position(site), site.id)));
  const link = new URLSearchParams(location.hash.slice(1));
  if (data.sites.some(site => site.id === link.get('site'))) sitePicker.value = link.get('site');
  render();
  refresh(false);
  form.hidden = false;
  if (!stale) document.getElementById(link.get('field'))?.focus();

  sitePicker.addEventListener('change', () => {
    render();
    refresh(false);
  });
  workshopStaleDraft({
    entry: () => stale ? drafts.recover() : null,
    latest: () => saved,
    format(value, path) {
      const field = data.sites.flatMap(fields).find(f => f.group === path[0] && f.id === path[1] && f.key === path[2]);
      return typeof value === 'number' && field ? reviewAmount(value, scale(field)) : JSON.stringify(value);
    },
    apply(merged) {
      catalog = merged;
      stale = false;
      explorationHistory.reset(catalog);
      render();
      refresh();
    },
  });
  const review = workshopDraftReview(reviewChanges, field => {
    sitePicker.value = field.site;
    render();
    document.getElementById(inputId(field)).focus();
  }, saveExplore);
  form.addEventListener('submit', event => {
    event.preventDefault();
    if (!saving && !stale && dirty) review();
  });
  revert.addEventListener('click', () => {
    if (!drafts.discard()) return;
    stale = false;
    catalog = structuredClone(saved);
    explorationHistory.record(catalog, sitePicker.value);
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
