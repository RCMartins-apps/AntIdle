'use strict';

const search = document.getElementById('setting-search');
const status = document.getElementById('setting-status');
const results = document.getElementById('setting-results');
const label = key => key.replace(/([a-z])([A-Z])/g, '$1 $2').replace(/^./, char => char.toUpperCase());
const link = (path, fields) => path + '#' + new URLSearchParams(fields);
let groups = [];

async function catalog(path) {
  const response = await fetch(path);
  const data = await response.json();
  if (!response.ok) throw new Error(data.error);
  return data;
}

function render() {
  const query = search.value.trim().toLowerCase().split(/\s+/).filter(Boolean);
  results.replaceChildren();
  status.textContent = '';
  for (const [group, entries] of groups) {
    const matches = entries.filter(entry => {
      const text = [group, entry.title, entry.detail, entry.keywords].join(' ').toLowerCase();
      return query.every(word => text.includes(word));
    });
    if (!matches.length) continue;
    const section = document.createElement('details');
    section.open = query.length > 0;
    const summary = document.createElement('summary');
    summary.textContent = group + ' (' + matches.length + ')';
    const list = document.createElement('ul');
    for (const entry of matches) {
      const row = document.createElement('li');
      const title = document.createElement(entry.url ? 'a' : 'span');
      title.textContent = entry.title;
      if (entry.url) title.href = entry.url;
      row.append(title);
      if (entry.detail) row.append(' · ' + entry.detail);
      list.append(row);
    }
    section.append(summary, list);
    results.append(section);
  }
  if (!results.childElementCount) status.textContent = 'No matching settings.';
}

Promise.all(['/api/colony-base', '/api/chambers', '/api/catalog', '/api/explore', '/api/population', '/api/lineage'].map(catalog)).then(([base, chambers, upgrades, explore, population, lineage]) => {
  const stock = Object.keys(base.catalog.startingStock).map(key => ({
    title: 'Starting ' + label(key), url: link('/colony-base', {field: 'starting-stock-' + key}),
  }));
  const capacities = Object.keys(base.catalog.storage).map(key => ({
    title: 'Base ' + label(key) + ' storage', keywords: 'capacity',
    url: link('/colony-base', {field: 'base-bonuses-' + key}),
  }));
  const places = ['broodPlaces', 'colonyPlaces'].map(key => ({
    title: label(key), url: link('/colony-base', {field: 'base-bonuses-' + key}),
  }));
  for (const [key, phase] of [['earlyLayingTicks', 'before'], ['standardLayingTicks', 'after']]) {
    places.push({title: 'Queen laying interval · ' + phase + ' Standard Worker Development',
      url: link('/colony-base', {field: 'laying-' + key})});
  }
  const chamberBonuses = Object.keys(chambers.catalog).flatMap(chamber =>
    chambers.bonusFields.map(spec => ({
      title: (chambers.catalog[chamber].title ?? label(chamber)) + ' · ' + spec.label,
      keywords: 'capacity bonus housing',
      url: link('/chambers', {chamber, field: ['bonuses', spec.kind, spec.target].join('.')}),
    })));
  const research = upgrades.upgrades.map(({id, current}) => ({
    title: current.title, detail: 'Costs, bonuses and prerequisites',
    url: link('/', {upgrade: id, field: 'cost.sugar'}),
    keywords: Object.keys(current.cost).map(label).join(' '),
  }));
  const sites = explore.sites.flatMap(site => {
    const title = `(${site.q}, ${site.r})`;
    const setting = (id, field, name) => ({
      title: title + ' · ' + name,
      url: link('/explore', {site: site.id, field: id + '-' + field}),
    });
    return [
      setting(site.id, 'searchSeconds', 'Base search time'),
      setting(site.id, 'knowledge', 'Finite Knowledge'),
      ...site.routes.flatMap(route => [
        setting(route.id, 'deposit', route.label + ' finite deposit'),
        setting(route.id, 'collectionSeconds', route.label + ' base trip time'),
      ]),
    ];
  });
  for (const [field, title] of Object.entries({
    revealSeconds: 'Reveal time', searchSeconds: 'Default search time',
    sugarPerScout: 'Sugar per scout', minCrew: 'Minimum scouts per mission',
    maxCrew: 'Maximum scouts per mission',
  })) {
    sites.push({title: 'Scout missions · ' + title, url: link('/explore', {field: 'scouts-' + field})});
  }
  for (const field of Object.keys(explore.catalog.relocation)) {
    sites.push({title: 'Aphid relocation · ' + label(field), url: link('/explore', {field: 'relocation-' + field})});
  }

  const populationFields = {
    adultSugarPerSecond: 'Adult sugar upkeep', eggCare: 'Egg care time',
    larvaCare: 'Larval care time', pupaCare: 'Pupal care time', larvalSugar: 'Sugar per larva',
    larvalProtein: 'Protein per larva', minLifeMinutes: 'Minimum adult lifespan',
    maxLifeMinutes: 'Maximum adult lifespan',
  };
  const castes = Object.entries(population.catalog).flatMap(([caste, values]) =>
    Object.keys(values).filter(key => caste !== 'small' || !['larvalSugar', 'larvalProtein'].includes(key))
      .map(key => ({
        title: label(caste.replaceAll('-', ' ')) + ' · ' + populationFields[key],
        url: link('/population', {site: caste, field: caste + '-' + key}),
      }))
  );
  groups = [
    ['Colony Base', [...stock, ...capacities, ...places]],
    ['Milestones', base.metrics.map(([metric, title]) => ({
      title, detail: 'Tier targets and permanent sugar rewards',
      url: link('/colony-base', {metric, field: metric + '-1-target'}),
    }))],
    ['Chambers', chamberBonuses],
    ['Upgrades', research],
    ['Explore', sites],
    ['Population', castes],
    ['Lineage', [
      {title: 'DNA per founding', url: link('/lineage', {field: 'founding-reward'})},
      ...Object.entries(lineage.titles).map(([site, title]) => ({
        title, detail: 'Understanding cost, minimum foundings and prerequisite', keywords: 'DNA',
        url: link('/lineage', {site, field: site + '-cost'}),
      })),
    ]],
    ['Calculated in game', [{
      title: 'Total protein storage capacity',
      detail: 'Calculated from base storage, eligible chamber bonuses and purchased research.',
      url: '/colony-base#field=base-bonuses-protein',
    }]],
  ];
  search.disabled = false;
  search.addEventListener('input', render);
  render();
}).catch(error => {
  status.textContent = 'Could not load balance settings. ' + error.message;
});
