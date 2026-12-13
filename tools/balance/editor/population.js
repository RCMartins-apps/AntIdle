'use strict';

const castes = {
  small: 'Small worker',
  worker: 'Standard worker',
  scout: 'Scout',
  replete: 'Replete',
  'daughter-queen': 'Daughter queen',
};

function populationFields(caste, metadata) {
  const values = metadata.catalog[caste.id];
  const careScale = metadata.unit * metadata.ticksPerSecond;
  const field = (key, label, min, max, scale = 1, icon, step) => ({
    site: caste.id, record: caste.label, id: caste.id, key, label, min, max, scale, icon, step,
  });
  const result = [field('adultSugarPerSecond', 'Adult upkeep · Sugar/s', 0, 100,
    metadata.unit, 'sugar', metadata.ticksPerSecond / metadata.unit)];
  if (values.eggSugar !== undefined) {
    result.push(field('eggSugar', 'Egg price · Sugar', 1 / metadata.unit, 10000, metadata.unit, 'sugar'));
    if (caste.id === 'scout') result.push(field('eggProtein', 'Egg price · Protein', 0, 10000, metadata.unit, 'protein'));
  }
  if (values.royal) result.push(...royalFields(metadata));
  if (values.eggCare !== undefined) {
    for (const [key, label] of [['eggCare', 'Egg care time (s)'], ['larvaCare', 'Larval care time (s)'], ['pupaCare', 'Pupal care time (s)']]) {
      result.push(field(key, label, 1 / metadata.ticksPerSecond, 3600, careScale, undefined, 0.1));
    }
    if (caste.id !== 'small') {
      result.push(field('larvalSugar', 'Sugar per larva', 0, 10000, metadata.unit, 'sugar'));
      result.push(field('larvalProtein', 'Protein per larva', 0, 10000, metadata.unit, 'protein'));
    }
  }
  if (values.minLifeMinutes !== undefined) {
    result.push(field('minLifeMinutes', 'Minimum adult lifespan (min)', 1, 600));
    result.push(field('maxLifeMinutes', 'Maximum adult lifespan (min)', 1, 600));
  }
  if (caste.id === 'replete') {
    for (const [key, label] of [['sugar', 'Sugar cost'], ['protein', 'Protein cost'], ['water', 'Water per replete']]) {
      result.push({...field(key, label, key === 'water' ? 1 / metadata.unit : 0, 10000, metadata.unit, key),
        group: caste.id, id: 'promotion'});
    }
  }
  return result;
}

function royalFields(metadata) {
  const descriptor = (key, label, min, max, scale = 1, icon) => ({
    group: 'daughter-queen', id: 'royal', site: 'daughter-queen', record: 'Royal Brood',
    key, label, min, max, scale, icon,
  });
  const result = [descriptor('nurses', 'Nurses per slot', 1, 100)];
  for (const stage of ['start', 'egg', 'larva', 'pupa']) {
    const title = stage[0].toUpperCase() + stage.slice(1);
    if (stage !== 'start') result.push(descriptor(stage, title + ' care (nurse-seconds)', 1 / metadata.ticksPerSecond, 86400, metadata.ticksPerSecond));
    for (const resource of ['Sugar', 'Protein', 'Water']) {
      const rate = stage !== 'start';
      result.push(descriptor(stage + resource, title + ' · ' + resource + (rate ? ' / nurse-second' : ''),
        0, rate ? 10000 * metadata.ticksPerSecond : 10000,
        rate ? metadata.unit / metadata.ticksPerSecond : metadata.unit, resource.toLowerCase()));
    }
  }
  return result;
}

const royalEditor = {
  render() {},
  changes() { return []; },
  extraFields(catalog, site, metadata) {
    if (site.id === 'replete') {
      const panel = document.getElementById('population-fields');
      const details = document.createElement('details');
      const summary = document.createElement('summary');
      summary.textContent = 'Promotion';
      const count = document.createElement('select');
      for (let i = 0; i <= 100; i++) count.add(new Option(String(i), i));
      count.value = '3';
      const label = document.createElement('label');
      label.append('Repletes ', count);
      const capacity = document.createElement('output');
      capacity.id = 'promotion-preview';
      const show = () => {
        const base = catalog.replete.promotion.water;
        const amount = value => Number(count.value) * value / metadata.unit;
        capacity.replaceChildren(workshopResourceIcon(metadata.icons.water),
          ' Capacity ' + amount(base) + ' · With Dry Season ' + amount(base + metadata.drySeasonBonus));
      };
      count.onchange = show;
      this.showPromotion = show;
      details.append(summary, ...Array.from(panel.children).slice(-3), label, capacity);
      panel.append(details);
      show();
      return;
    }
    this.showPromotion = null;
    if (site.id !== 'daughter-queen' || !catalog[site.id].royal) return;
    const panel = document.getElementById('population-fields');
    const details = document.createElement('details');
    const summary = document.createElement('summary');
    summary.textContent = 'Royal Brood';
    const rows = document.createElement('div');
    rows.className = 'chamber-bonus-list';
    rows.append(...Array.from(panel.children).slice(1));
    const preview = document.createElement('output');
    preview.id = 'royal-preview';
    preview.setAttribute('aria-live', 'polite');
    details.append(summary, preview, rows);
    panel.append(details);
    this.metadata = metadata;
  },
  update(catalog) {
    this.showPromotion?.();
    const preview = document.getElementById('royal-preview');
    if (!preview) return;
    const r = catalog['daughter-queen'].royal;
    const stages = ['egg', 'larva', 'pupa'];
    const ticks = stages.reduce((sum, stage) => sum + Math.ceil(r[stage] / r.nurses), 0);
    preview.replaceChildren('Full staffing · ' + ticks / this.metadata.ticksPerSecond + 's · Total');
    for (const resource of ['Sugar', 'Protein', 'Water']) {
      const amount = stages.reduce((sum, stage) => sum + r[stage] * r[stage + resource], r['start' + resource]);
      const pair = document.createElement('span');
      pair.style.whiteSpace = 'nowrap';
      pair.append(workshopResourceIcon(this.metadata.icons[resource.toLowerCase()]), ' ' + amount / this.metadata.unit);
      preview.append(' ', pair);
    }
  },
};

const populationEditor = {
  ...royalEditor,
  normalize(catalog, metadata) {
    for (const id of ['small', 'worker', 'scout']) catalog[id] = {...metadata.catalog[id], ...catalog[id]};
    return catalog;
  },
  extraFields(catalog, site, metadata) {
    royalEditor.extraFields(catalog, site, metadata);
    if (catalog[site.id].eggSugar === undefined) return;
    const panel = document.getElementById('population-fields');
    const details = document.createElement('details');
    details.innerHTML = `<summary>Egg price</summary>
      <div class="chamber-bonus-list"></div>
      <label>Sample eggs <input type="number" form="sample-only" min="1" max="1000" value="1"></label>
      <output id="egg-bill" aria-live="polite"></output>`;
    const rows = details.querySelector('div');
    for (const key of ['eggSugar', 'eggProtein']) {
      const field = document.getElementById(site.id + '-' + key);
      if (field) rows.append(field.closest('label'));
    }
    const sample = details.querySelector('input[form]');
    const output = details.querySelector('output');
    const values = catalog[site.id];
    const preview = () => {
      const count = sample.valueAsNumber;
      output.replaceChildren();
      if (!sample.validity.valid || !Number.isInteger(count)) return;
      output.append('Upfront');
      for (const [key, resource] of [['eggSugar', 'sugar'], ['eggProtein', 'protein']]) {
        if (values[key] != null) output.append(' ', workshopResourceIcon(metadata.icons[resource]),
          ' ' + count * values[key] / metadata.unit);
      }
      if (site.id === 'small' && values.eggSugar > metadata.startingSugar)
        output.append(' · First egg costs more than starting stock.');
    };
    details.oninput = preview;
    panel.append(details);
    preview();
  },
  update(catalog) { royalEditor.update(catalog); },
};

workshopRecordEditor({
  structure: populationEditor,
  endpoint: '/api/population',
  formId: 'population-editor',
  pickerId: 'population-caste',
  fieldsId: 'population-fields',
  name: 'Population',
  records: () => Object.entries(castes).map(([id, label]) => ({id, label})),
  fields: populationFields,
  warningText: catalog => Object.entries(catalog)
    .filter(([, values]) => values.minLifeMinutes > values.maxLifeMinutes)
    .map(([id]) => `${castes[id]} minimum lifespan exceeds its maximum.`).join(' '),
});
