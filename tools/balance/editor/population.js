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
  return result;
}

workshopRecordEditor({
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
