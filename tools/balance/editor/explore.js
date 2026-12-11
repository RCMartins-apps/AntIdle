'use strict';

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

function explorationWarning(catalog, metadata) {
  const total = metadata.sites.filter(site => site.ring === 1).reduce((sum, site) => {
    const amount = catalog.sites[site.id].knowledge;
    return sum + [50, 30, 20].reduce((yielded, share) => yielded + Math.floor(amount * share / 100), 0);
  }, 0);
  return total >= metadata.knowledgeBudget ? '' :
    `First-ring studies yield ${reviewAmount(total, metadata.unit)} Knowledge. Research and outpost costs total ${reviewAmount(metadata.knowledgeBudget, metadata.unit)}. Progression may stall.`;
}

workshopRecordEditor({
  endpoint: '/api/explore',
  formId: 'explore-editor',
  pickerId: 'explore-site',
  fieldsId: 'explore-fields',
  name: 'Explore',
  records: data => data.sites.map(site => ({...site, label: position(site)})),
  fields,
  warningText: explorationWarning,
});
