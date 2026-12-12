'use strict';

const element = id => document.getElementById(id);
function lineageFields(site, metadata) {
  const limits = {min: 1, max: 1000000, scale: 1};
  const rule = {...limits, site: site.id, record: site.label, group: 'understandings', id: site.id};
  return [
    ...(site.id === Object.keys(metadata.titles)[0] ? [
      {...limits, site: site.id, record: 'Founding', id: 'founding', key: 'reward', label: 'DNA per founding', icon: 'dna'},
    ] : []),
    {...rule, key: 'cost', label: 'DNA cost', icon: 'dna'},
    {...rule, key: 'minimumFoundings', label: 'Minimum foundings'},
  ];
}

const lineageEditor = {
  visibleFields(site, metadata) {
    const reward = lineageFields({id: Object.keys(metadata.titles)[0]}, metadata)[0];
    return [reward, ...lineageFields(site, metadata).filter(field => field.id !== "founding")];
  },
  render(catalog, id, change, select, metadata) {
    const rule = catalog.understandings[id];
    const menu = document.createElement('select');
    menu.id = id + '-requires';
    menu.append(new Option('None', ''));
    for (const [key, title] of Object.entries(metadata.titles)) {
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
      const old = saved.understandings[id].requires;
      return old === rule.requires ? [] : [{id, site: id, record: metadata.titles[id], key: 'requires',
        label: 'Prerequisite', before: metadata.titles[old] ?? 'None', after: metadata.titles[rule.requires] ?? 'None'}];
    });
  },
};

workshopRecordEditor({
  endpoint: '/api/lineage', formId: 'lineage-editor', pickerId: 'lineage-understanding',
  fieldsId: 'lineage-fields', name: 'Lineage', structure: lineageEditor,
  records: metadata => Object.entries(metadata.titles).map(([id, label]) => ({id, label})),
  fields: lineageFields, warningText: () => '',
});
