'use strict';

const castes = {
  small: 'Small worker',
  worker: 'Standard worker',
  scout: 'Scout',
  replete: 'Replete',
  'daughter-queen': 'Daughter queen',
  'resident-queen': 'Resident queen',
};

function populationFields(caste, metadata) {
  const values = metadata.catalog[caste.id];
  if (!values) return [];
  const careScale = metadata.unit * metadata.ticksPerSecond;
  const field = (key, label, min, max, scale = 1, icon, step) => ({
    site: caste.id, record: caste.label, id: caste.id, key, label, min, max, scale, icon, step,
  });
  const result = [field('adultSugarPerSecond', 'Adult upkeep · Sugar/s', 0, 100,
    metadata.unit, 'sugar', metadata.ticksPerSecond / metadata.unit)];
  if (values.customWorker) {
    for (const [key, label, icon] of [
      ['eggSugar', 'Egg sugar cost', 'sugar'], ['eggProtein', 'Egg protein cost', 'protein']
    ]) result.push({...field(key, label, 0, 10000, metadata.unit, icon), group: caste.id, id: 'customWorker'});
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
  render(catalog, selected, change, select, metadata) {
    const tools = document.getElementById('caste-authoring');
    const custom = catalog[selected]?.customWorker;
    const open = tools.querySelector('details')?.open;
    const details = document.createElement('details');
    details.open = open ?? false;
    const summary = document.createElement('summary');
    summary.textContent = custom ? 'Custom caste identity' : '+ New caste';
    const id = document.createElement('input');
    id.placeholder = 'custom-nursery-attendant';
    id.value = custom ? selected : '';
    id.readOnly = Boolean(custom);
    const name = document.createElement('input');
    name.maxLength = 60;
    name.value = custom?.name ?? '';
    const unlock = document.createElement('select');
    unlock.append(new Option('Choose research', ''));
    for (const [key, title] of Object.entries(metadata.upgradeTitles ?? {}))
      unlock.append(new Option(title, key));
    unlock.value = custom?.unlockUpgrade ?? '';
    const icon = document.createElement('select');
    icon.append(new Option('Worker', 'worker'), new Option('Scout', 'scout'), new Option('Egg', 'egg'));
    icon.value = custom?.icon ?? 'worker';
    const message = document.createElement('output');
    message.setAttribute('role', 'status');
    const save = document.createElement('button');
    save.type = 'button';
    save.textContent = custom ? 'Update caste' : 'Add caste to draft';
    save.onclick = () => {
      const key = id.value.trim();
      if (!/^custom-[a-z0-9]+(-[a-z0-9]+)*$/.test(key) || key.length > 72 || (!custom && Object.hasOwn(catalog, key))) {
        message.textContent = 'Enter a unique custom- ID using lowercase letters, digits and hyphens.';
        return;
      }
      if (!name.value.trim() || !unlock.value) {
        message.textContent = 'Enter a name and select the unlocking research.';
        return;
      }
      change(draft => {
        const base = custom ? draft[key] : structuredClone(draft.worker);
        base.customWorker = {...(custom ?? {eggSugar: 0, eggProtein: 0, canNurse: true}),
          name: name.value.trim(), unlockUpgrade: unlock.value, icon: icon.value};
        draft[key] = base;
        metadata.catalog[key] = base;
      }, key);
    };
    const label = (text, input) => {
      const node = document.createElement('label');
      node.className = 'field';
      input.setAttribute('aria-label', text);
      node.append(text, input);
      return node;
    };
    details.append(summary, label('Stable caste ID', id), label('Display name', name),
      label('Unlocking research', unlock), label('Caste icon', icon), 'Role: Brood Nurse', save, message);
    tools.replaceChildren(details);
  },
  changes(saved, catalog) {
    return Object.entries(catalog).flatMap(([id, caste]) => {
      if (!caste.customWorker) return [];
      const describe = custom => custom ? `${custom.name} · ${custom.unlockUpgrade} · ${custom.icon ?? 'worker'} icon` : 'New caste';
      const before = describe(saved[id]?.customWorker);
      const after = describe(caste.customWorker);
      return before === after ? [] : [{
        site: id, id: 'customWorker', key: 'eggSugar', record: caste.customWorker.name,
        label: 'Caste identity and unlock', before, after
      }];
    });
  },
  extraFields(catalog, site, metadata) {
    if (site.id === 'resident-queen') {
      this.showPromotion = null;
      const role = document.createElement('p');
      role.textContent = 'One resident queen per colony. She has no adult upkeep or lifespan timer. Her emergency brood uses a fixed recovery profile.';
      const laying = document.createElement('a');
      laying.href = '/colony-base#field=laying-earlyLayingTicks';
      laying.textContent = 'Edit queen laying intervals in Colony Base';
      document.getElementById('population-fields').append(role, laying);
      return;
    }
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

workshopRecordEditor({
  structure: royalEditor,
  endpoint: '/api/population',
  formId: 'population-editor',
  pickerId: 'population-caste',
  fieldsId: 'population-fields',
  name: 'Population',
  records: (metadata, catalog) => {
    Object.assign(metadata.catalog, catalog);
    return [
      ...Object.entries(castes).map(([id, label]) => ({id, label})),
      ...Object.entries(catalog).filter(([, caste]) => caste.customWorker)
        .map(([id, caste]) => ({id, label: caste.customWorker.name})),
    ];
  },
  fields: populationFields,
  warningText: catalog => Object.entries(catalog)
    .filter(([, values]) => values.minLifeMinutes > values.maxLifeMinutes)
    .map(([id]) => `${castes[id] ?? catalog[id].customWorker?.name ?? id} minimum lifespan exceeds its maximum.`).join(' '),
});
