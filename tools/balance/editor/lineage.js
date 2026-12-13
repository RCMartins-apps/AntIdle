'use strict';

const element = id => document.getElementById(id);
const resourceNames = {sugar: 'Sugar', protein: 'Protein', water: 'Water', resin: 'Resin', knowledge: 'Knowledge', tunnelingSpace: 'Tunneling space'};
const effects = {stock: 'Starting resource', broodNurseCare: 'Brood Nurse care', scoutDurationReduction: 'Shorter scouting missions'};
function titles(catalog, metadata) {
  return Object.fromEntries(Object.entries(catalog.understandings).map(([id, r]) => [id, r.title ?? metadata.titles[id]]));
}

function lineageFields(site, metadata) {
  const limits = {min: 1, max: 1000000, scale: 1};
  const rule = {...limits, site: site.id, record: site.label, group: 'understandings', id: site.id};
  return [
    ...(site.id === Object.keys(metadata.titles)[0] ? [
      {...limits, site: site.id, record: 'Founding', id: 'founding', key: 'reward', label: 'DNA per founding', icon: 'dna'},
    ] : []),
    ...(site.resource ? [{...rule, key: 'amount', label: 'Starting ' + resourceNames[site.resource], icon: site.resource}] : []),
    {...rule, key: 'cost', label: 'DNA cost', icon: 'dna'},
    {...rule, key: 'minimumFoundings', label: 'Minimum foundings'},
  ];
}

const lineageEditor = {
  normalize: catalog => catalog,
  visibleFields(site, metadata) {
    const reward = lineageFields({id: Object.keys(metadata.titles)[0]}, metadata)[0];
    return [reward, ...lineageFields(site, metadata).filter(field => field.id !== "founding")];
  },
  render(catalog, id, change, select, metadata) {
    const rule = catalog.understandings[id];
    const dialog = element('create-understanding');
    const name = element('rule-name');
    const key = element('rule-id');
    element('new-understanding').onclick = () => {
      element('new-rule').reset();
      key.setCustomValidity('');
      dialog.showModal();
    };
    element('cancel-rule').onclick = () => dialog.close();
    name.oninput = () => {
      key.value = 'custom-' + name.value.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '');
      key.setCustomValidity('');
    };
    key.oninput = () => key.setCustomValidity('');
    element('new-rule').onsubmit = event => {
      event.preventDefault();
      const next = key.value;
      if (Object.hasOwn(catalog.understandings, next)) {
        key.setCustomValidity('Choose a unique ID.');
        key.reportValidity();
        return;
      }
      dialog.close();
      change(() => { catalog.understandings[next] = {title: name.value.trim(), resource: 'protein', amount: 10, cost: 1, minimumFoundings: 1}; }, next);
    };
    const panel = element('custom-understanding');
    panel.replaceChildren();
    if (id.startsWith('custom-')) {
      const title = document.createElement('input');
      title.value = rule.title;
      title.required = true;
      title.maxLength = 64;
      title.id = id + '-title';
      title.onchange = () => change(() => { rule.title = title.value.trim(); });
      const resource = document.createElement('select');
      resource.id = id + '-resource';
      for (const [key, text] of Object.entries(resourceNames)) resource.append(new Option(text, key));
      resource.value = rule.resource ?? 'protein';
      const effect = document.createElement('select');
      effect.id = id + '-effect';
      for (const [type, text] of Object.entries(effects)) effect.append(new Option(text, type));
      effect.value = rule.passive?.type ?? 'stock';
      effect.onchange = () => change(() => {
        if (effect.value === 'stock') {
          delete rule.passive;
          rule.resource = 'protein';
          rule.amount = 10;
        } else {
          const percent = rule.passive?.percent ?? 10;
          delete rule.resource;
          delete rule.amount;
          rule.passive = {type: effect.value, percent};
        }
      });
      const percent = document.createElement('input');
      percent.id = id + '-effect-percent';
      percent.type = 'number';
      percent.min = 1;
      percent.max = 50;
      percent.step = 1;
      percent.required = true;
      percent.value = rule.passive?.percent ?? 10;
      percent.onchange = () => {
        if (percent.validity.valid) change(() => { rule.passive.percent = percent.valueAsNumber; });
      };
      resource.onchange = () => change(() => { rule.resource = resource.value; });
      for (const [text, input] of [['Name', title], ['Effect', effect], ...(rule.passive ? [['Effect (%)', percent]] : [['Starting resource', resource]])]) {
        const label = document.createElement('label');
        label.append(text, input);
        panel.append(label);
      }
    }
    const menu = document.createElement('select');
    menu.id = id + '-requires';
    menu.append(new Option('None', ''));
    for (const [key, title] of Object.entries(titles(catalog, metadata))) {
      if (key !== id) menu.append(new Option(title, key));
    }
    menu.value = rule.requires ?? '';
    menu.onchange = () => change(() => {
      if (menu.value) rule.requires = menu.value;
      else delete rule.requires;
    });
    const label = document.createElement('label');
    label.append('Prerequisite', menu);
    element('dependency').replaceChildren(label);
    element('inherited').hidden = !rule.requires;
    element('owned').checked = false;
    for (const key of ['prior', 'bank', 'owned']) element(key).oninput = () => this.update(catalog, id);
    if (!element('bank-label').querySelector('svg')) element('bank-label').prepend(workshopResourceIcon(metadata.icons.dna));
  },
  update(catalog, id) {
    const rules = catalog.understandings;
    const rule = rules[id];
    const dna = element('bank').valueAsNumber + catalog.founding.reward;
    const generation = element('prior').valueAsNumber + 1;
    const available = generation >= rule.minimumFoundings && (!rule.requires || element('owned').checked);
    const message = !available ? 'Locked' : dna < rule.cost ? 'Insufficient DNA' : 'Available';
    element('eligibility').textContent = Number.isFinite(dna + generation)
      ? 'Founding ' + generation + ' · ' + dna + ' DNA · ' + message : 'Enter both sample values.';
  },
  changes(saved, catalog, metadata) {
    return Object.entries(catalog.understandings).flatMap(([id, rule]) => {
      const names = titles(catalog, metadata);
      const previous = saved.understandings[id];
      return ['title', 'resource', 'requires', 'passive'].flatMap(key => {
        const old = previous?.[key];
        const format = v => key === 'passive' && v ? effects[v.type] + ' · ' + v.percent + '%' : names[v] ?? resourceNames[v] ?? v ?? 'None';
        return JSON.stringify(old) === JSON.stringify(rule[key]) ? [] : [{id, site: id, record: names[id], key,
          label: {title: 'Name', resource: 'Resource', requires: 'Prerequisite', passive: 'Passive effect'}[key],
          before: format(old), after: format(rule[key])}];
      });
    });
  },
};

workshopRecordEditor({
  endpoint: '/api/lineage', formId: 'lineage-editor', pickerId: 'lineage-understanding',
  fieldsId: 'lineage-fields', name: 'Lineage', structure: lineageEditor,
  records: (metadata, catalog) => Object.entries(titles(catalog, metadata)).map(([id, label]) => ({id, label, resource: catalog.understandings[id].resource})),
  fields: lineageFields, warningText: () => '',
});
