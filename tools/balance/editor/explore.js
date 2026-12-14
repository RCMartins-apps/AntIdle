'use strict';

function position(site) {
  return `(${site.q}, ${site.r})`;
}

function routeLabel(metadata, id) {
  if (id === 'rival-food-cache') return 'Raid Site';
  if (id.startsWith('custom-')) return id;
  return metadata.sites.flatMap(site => site.routes).find(route => route.id === id)?.label ?? 'Collection';
}

function fields(site) {
  const field = (group, id, key, label, icon) => ({site: site.id, record: position(site), group, id, key, label, icon});
  return [
    {...field('sites', site.id, 'searchSeconds', 'Base search time (s) · blank uses default'), inherit: data => data.scouts.searchSeconds},
    field('sites', site.id, 'knowledge', 'Finite Knowledge', 'knowledge'),
    ...site.routes.flatMap(route => [
      field('routes', route.id, 'deposit', route.label + ' · Finite deposit', route.resource),
      field('routes', route.id, 'collectionSeconds', route.label + ' · Base trip time (s)'),
    ]),
  ];
}

function explorationWarning(catalog, metadata) {
  const total = catalog.layout.filter(site => !site.beyondWoodland).reduce((sum, site) => {
    const amount = catalog.sites[site.id].knowledge;
    return sum + [50, 30, 20].reduce((yielded, share) => yielded + Math.floor(amount * share / 100), 0);
  }, 0);
  return total >= metadata.knowledgeBudget ? '' :
    `First-ring studies yield ${reviewAmount(total, metadata.unit)} Knowledge. Research and outpost costs total ${reviewAmount(metadata.knowledgeBudget, metadata.unit)}. Progression may stall.`;
}

function layoutInput(label, input, icon) {
  const wrapper = document.createElement('label');
  wrapper.className = 'field';
  const caption = document.createElement('span');
  caption.className = 'field-name';
  if (icon) caption.append(workshopResourceIcon(icon));
  caption.append(label);
  wrapper.append(caption, input);
  return wrapper;
}

function referenceButton(label, action) {
  const button = document.createElement('button');
  button.type = 'button';
  button.textContent = label;
  button.onclick = action;
  return button;
}

function usedBy(rows) {
  const details = document.createElement('details');
  details.className = 'explore-references';
  const summary = document.createElement('summary');
  summary.textContent = 'Used by';
  const list = document.createElement('ul');
  for (const row of rows.length ? rows : ['No references']) {
    const item = document.createElement('li');
    item.append(row);
    list.append(item);
  }
  details.append(summary, list);
  return details;
}

function showHex(id) {
  const picker = document.getElementById('explore-site');
  picker.value = id;
  picker.dispatchEvent(new Event('change'));
  const layout = document.getElementById('explore-layout');
  layout.closest('details').open = true;
  const tile = layout.querySelector('[aria-pressed="true"]');
  tile?.focus();
  tile?.scrollIntoView({block: 'nearest'});
}

function showRoute(id) {
  const picker = document.getElementById('collection-route-definition');
  picker.value = id;
  picker.dispatchEvent(new Event('change'));
  picker.closest('details').open = true;
  picker.closest('#explore-layout').closest('details').open = true;
  picker.focus();
}

function routeEditor(catalog, hex, change, metadata) {
  const section = document.createElement('details');
  section.open = true;
  const summary = document.createElement('summary');
  summary.textContent = 'Reusable collection routes';
  const picker = document.createElement('select');
  picker.id = 'collection-route-definition';
  const previousRoute = document.getElementById(picker.id)?.value;
  picker.append(new Option('Create a route', ''), ...Object.keys(catalog.routes).sort()
    .map(id => new Option(routeLabel(metadata, id), id)));
  if (previousRoute && Object.hasOwn(catalog.routes, previousRoute)) picker.value = previousRoute;
  const fields = document.createElement('div');
  fields.className = 'fields';
  const feedback = document.createElement('p');
  feedback.setAttribute('role', 'status');
  const controls = document.createElement('div');
  controls.className = 'draft-review-actions';
  function action(label, handler) {
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.textContent = label;
    btn.addEventListener('click', handler);
    controls.append(btn);
    return btn;
  }
  const references = document.createElement('div');
  function render() {
    references.replaceChildren();
    feedback.textContent = '';
    fields.replaceChildren();
    controls.replaceChildren();
    const selected = picker.value;
    const route = selected ? catalog.routes[selected] : null;
    const id = document.createElement('input');
    id.placeholder = 'custom-water-pool';
    id.value = selected;
    id.readOnly = Boolean(selected);
    const resource = document.createElement('select');
    for (const name of ['water', 'sugar', 'protein', 'resin']) resource.append(new Option(name, name));
    resource.value = route?.cargo?.resource ?? 'water';
    const gate = document.createElement('select');
    gate.append(new Option('None', ''), ...catalog.discoveries.map(d => new Option(d.title, d.id)));
    gate.value = route?.requiredDiscovery ?? '';
    const addNumber = (label, value, min, max, step = 1, icon) => {
      const input = document.createElement('input');
      Object.assign(input, {type: 'number', value, min, max, step, required: true});
      fields.append(layoutInput(label, input, icon));
      return input;
    };
    if (!selected || selected.startsWith('custom-')) {
      const caption = layoutInput('Cargo resource', resource, metadata.icons[resource.value]);
      resource.addEventListener('change', () => {
        const label = caption.querySelector('.field-name');
        label.replaceChildren(workshopResourceIcon(metadata.icons[resource.value]), 'Cargo resource');
      });
      fields.append(layoutInput('Route ID', id), caption, layoutInput('Discovery prerequisite', gate));
      const unit = metadata.unit;
      const cap = metadata.maxAmount / unit;
      const cargo = addNumber('Cargo per base crew', (route?.cargo?.amount ?? 5 * unit) / unit, 1, cap, 1 / unit);
      const deposit = addNumber('Deposit per hex', (route?.deposit ?? 50 * unit) / unit, 0, cap, 1 / unit);
      const time = addNumber('Trip time (s)', route?.collectionSeconds ?? 60, 1, metadata.maxSeconds);
      const workers = addNumber('Minimum workers', route?.minimumWorkers ?? 5, 5, 50, 5);
      const scouts = addNumber('Minimum scouts', route?.minimumScouts ?? 0, 0, 3);
      const supplies = addNumber('Sugar supplies per worker', route?.sugarPerWorker ?? 10, 0, cap, 1, metadata.icons.sugar);
      action(selected ? 'Update route' : 'Add route', () => {
        if (!/^custom-[a-z0-9]+(-[a-z0-9]+)*$/.test(id.value) || (!selected && Object.hasOwn(catalog.routes, id.value))) {
          feedback.textContent = 'Enter a unique route ID beginning with custom-.';
          return;
        }
        if (![cargo, deposit, time, workers, scouts, supplies].every(input => input.reportValidity())) return;
        change(draft => {
          draft.routes[id.value] = {
            cargo: {resource: resource.value, amount: Math.round(cargo.valueAsNumber * unit)},
            deposit: Math.round(deposit.valueAsNumber * unit),
            collectionSeconds: time.valueAsNumber,
            minimumWorkers: workers.valueAsNumber,
            minimumScouts: scouts.valueAsNumber,
            sugarPerWorker: supplies.valueAsNumber,
            ...(gate.value ? {requiredDiscovery: gate.value} : {}),
          };
          if (!selected) hex.routes.push(id.value);
        });
      });
    }
    if (selected) {
      const used = catalog.layout.filter(site => site.routes.includes(selected));
      const disclosure = usedBy(used.map(site => referenceButton('Attached hex ' + position(site), () => showHex(site.id))));
      references.append(disclosure);
      if (!hex.routes.includes(selected)) action('Attach to this hex', () => change(() => hex.routes.push(selected)));
      else if (selected.startsWith('custom-'))
        action('Detach from this hex', () => change(() => { hex.routes = hex.routes.filter(id => id !== selected); }));
      if (selected.startsWith('custom-'))
        action(used.length ? 'Delete route' : 'Delete unassigned route', () => {
          if (used.length) {
            feedback.textContent = 'Detach the route from the listed hexes before deleting it.';
            disclosure.open = true;
            return;
          }
          change(draft => { delete draft.routes[selected]; });
        });
    }
  }
  picker.addEventListener('change', render);
  render();
  section.append(summary, layoutInput('Route definition', picker), fields, controls, feedback, references);
  return section;
}

const relocationFields = [
  ['starter', 'Starter aphids', 10000], ['batch', 'Aphids per trip', 10000],
  ['workers', 'Workers per trip', 50], ['scouts', 'Scouts per trip', 3],
  ['seconds', 'Trip duration (s)', 86400], ['sugar', 'Sugar per trip', 10000, 0, 'sugar'],
].map(([key, label, max, min = 1, icon]) => ({
  id: 'relocation', record: 'Aphid relocation', key, label, max, min, icon, scale: 1,
}));

function previewHousing(catalog) {
  const values = Array.from(document.querySelectorAll('#housing-sample input'), input => input.valueAsNumber);
  const output = document.getElementById('housing-result');
  if (!values.every(v => Number.isSafeInteger(v) && v >= 0)) {
    output.textContent = '';
    return;
  }
  const [places, residents, reserved] = values;
  const free = Math.max(0, places - residents - reserved);
  const missing = catalog.relocation.batch - free;
  output.textContent = free + ' free · ' + (missing > 0
    ? 'Need ' + missing + (missing === 1 ? ' more place' : ' more places') : 'Batch fits');
}

function trailDefaults() {
  return {minWorkers: 5, maxWorkers: 50, step: 5, workersPerGuide: 10, efficiency: 60, supplies: 100};
}

const trailFields = [
  ['minWorkers', 'Minimum workers'], ['maxWorkers', 'Maximum workers'],
  ['step', 'Crew step'], ['workersPerGuide', 'Workers per guide'],
  ['efficiency', 'Base efficiency (%)', 100], ['supplies', 'Supply scaling (%)', 200, 0],
].map(([key, label, max = 50, min = 1]) => ({id: 'trails', record: 'Collection trails', key, label, max, min}));

function renderTrails(catalog, metadata, numericRow) {
  document.getElementById('trail-fields').replaceChildren(...trailFields.map(numericRow));
  const output = document.getElementById('trail-rates');
  const preview = document.getElementById('trail-preview');
  preview.onclick = async () => {
    if (!preview.form.reportValidity()) return;
    const snapshot = JSON.stringify(catalog);
    const handler = preview.onclick;
    const current = () => preview.onclick === handler && JSON.stringify(catalog) === snapshot;
    output.textContent = 'Calculating…';
    try {
      const response = await fetch('/api/explore/trails', {
        method: 'POST', headers: {'Content-Type': 'application/json'}, body: snapshot,
      });
      const rows = await response.json();
      if (!current()) return;
      if (!response.ok) throw new Error(rows.error);
      const route = document.createElement('select');
      const crew = document.createElement('select');
      const rates = document.createElement('p');
      for (const id of new Set(rows.map(row => row[0]))) {
        const [site, template] = id.includes('~') ? id.split('~') : [null, id];
        const hex = catalog.layout.find(h => site ? h.id === site : h.routes.includes(template) && h.id === id)
          ?? catalog.layout.find(h => h.routes.includes(template));
        route.append(new Option(position(hex) + ' · ' + routeLabel(metadata, template), id));
      }
      for (const count of new Set(rows.map(row => row[2]))) crew.append(new Option(count, count));
      function show() {
        const [, resource, , guides, gain, cost] = rows.find(row => row[0] === route.value && row[2] === crew.value);
        rates.replaceChildren(guides + (guides === '1' ? ' guide' : ' guides') + ' · ',
          workshopResourceIcon(metadata.icons[resource]), ' +' + gain / metadata.unit + '/s · ',
          workshopResourceIcon(metadata.icons.sugar), ' −' + cost / metadata.unit + '/s');
      }
      route.onchange = show;
      crew.onchange = show;
      output.replaceChildren('Before bonuses, with storage and supplies available',
        layoutInput('Trail route', route), layoutInput('Trail workers', crew), rates);
      show();
    } catch (error) {
      if (current()) output.textContent = error.message;
    }
  };
}

function scoutFields(metadata) {
  return [
    {key: 'revealSeconds', label: 'Reveal time (s)'},
    {key: 'searchSeconds', label: 'Default search time (s)'},
    {key: 'sugarPerScout', label: 'Sugar per scout', icon: 'sugar', scale: 1, min: 0, max: metadata.maxAmount / metadata.unit},
    {key: 'minCrew', label: 'Minimum scouts per mission', max: 3},
    {key: 'maxCrew', label: 'Maximum scouts per mission', max: 3},
  ].map(field => ({...field, id: 'scouts', record: 'Scout missions'}));
}

const mapLayout = {
  extraFields(catalog, site, metadata, numericRow, record) {
    renderRings(catalog, metadata, record);
    renderTrails(catalog, metadata, numericRow);
    document.getElementById('relocation-fields').replaceChildren(...relocationFields.map(numericRow));
    document.getElementById('housing-sample').oninput = () => previewHousing(catalog);
    document.getElementById('scout-fields').replaceChildren(...scoutFields(metadata).map(numericRow));
    const result = document.getElementById('scout-result');
    const preview = document.getElementById('preview-scouts');
    preview.onclick = async () => {
      if (!preview.form.reportValidity()) return;
      const snapshot = JSON.stringify(catalog);
      const handler = preview.onclick;
      const current = () => preview.onclick === handler && JSON.stringify(catalog) === snapshot;
      result.textContent = 'Calculating…';
      try {
        const response = await fetch('/api/explore/scout-preview', {
          method: 'POST', headers: {'Content-Type': 'application/json'}, body: snapshot,
        });
        const data = await response.json();
        if (!current()) return;
        if (!response.ok) throw new Error(data.error);
        result.replaceChildren('Base missions at ' + position(site) + ' before bonuses');
        for (const [crew, reveal, search, sugar] of data[site.id]) {
          const line = document.createElement('div');
          line.append(crew + (crew === 1 ? ' scout' : ' scouts') + ' · Reveal ' + reveal / metadata.ticksPerSecond +
            's · Search ' + search / metadata.ticksPerSecond + 's · ', workshopResourceIcon(metadata.icons.sugar), String(sugar / metadata.unit));
          result.append(line);
        }
      } catch (error) {
        if (current()) result.textContent = error.message;
      }
    };
  },
  update(catalog, site) {
    previewHousing(catalog);
    document.getElementById('trail-rates').replaceChildren();
    const min = document.getElementById('scouts-minCrew');
    const max = document.getElementById('scouts-maxCrew');
    min.setCustomValidity(min.valueAsNumber > max.valueAsNumber ? 'Minimum cannot exceed maximum.' : '');
    document.getElementById(site + '-searchSeconds').placeholder = String(catalog.scouts.searchSeconds);
    document.getElementById('scout-result').replaceChildren();
    document.getElementById("ring-result").replaceChildren();
  },
  normalize(catalog, metadata) {
    return {discoveries: structuredClone(metadata.gates), layout: structuredClone(metadata.layout), scouts: structuredClone(metadata.scouts), ...catalog};
  },
  render(catalog, selected, change, select, metadata) {
    renderDiscoveries(catalog, metadata, change);
    const panel = document.getElementById('explore-layout');
    const hex = catalog.layout.find(entry => entry.id === selected);
    const controls = document.createElement('div');
    controls.className = 'fields';
    const id = document.createElement('input');
    id.placeholder = 'custom-hex-id';
    const q = document.createElement('input');
    const r = document.createElement('input');
    for (const [input, coordinate] of [[q, hex.q], [r, hex.r]]) {
      input.type = 'number';
      input.min = '-20';
      input.max = '20';
      input.step = '1';
      input.value = coordinate;
    }
    const priority = document.createElement('input');
    priority.type = 'number';
    priority.step = '1';
    priority.min = '-2147483648';
    priority.max = '2147483647';
    priority.required = true;
    priority.value = hex.discoveryPriority ?? 1;
    const hint = document.createElement('small');
    hint.id = 'priority-hint';
    hint.textContent = 'Higher priorities reveal first. Ties are shuffled per colony.';
    priority.setAttribute('aria-describedby', hint.id);
    const gate = document.createElement('select');
    gate.append(new Option('Local Exploration', 'local'), new Option('Beyond the Woodland', 'outer'));
    gate.value = hex.beyondWoodland ? 'outer' : 'local';
    const message = document.createElement('p');
    message.setAttribute('role', 'status');
    function coordinates() {
      if (!priority.validity.valid) throw new Error('Enter a whole discovery priority within the 32-bit integer range.');
      const pair = [q.valueAsNumber, r.valueAsNumber];
      if (!pair.every(Number.isInteger) || Math.max(...pair.map(Math.abs), Math.abs(pair[0] + pair[1])) > 20 ||
          pair.every(value => value === 0)) throw new Error('Choose a coordinate in rings 1–20.');
      return pair;
    }
    function button(label, action) {
      const control = document.createElement('button');
      control.type = 'button';
      control.textContent = label;
      control.addEventListener('click', () => {
        try { action(); } catch (error) { message.textContent = error.message; }
      });
      return control;
    }
    controls.append(layoutInput('q coordinate', q), layoutInput('r coordinate', r),
      layoutInput('Unlock gate', gate), layoutInput('Discovery priority', priority));
    const actions = document.createElement('div');
    actions.className = 'draft-review-actions';
    const check = (a, b, skip) => {
      if (catalog.layout.some(entry => entry.id !== skip && entry.q === a && entry.r === b))
        throw new Error('A hex already occupies this coordinate.');
    };
    const update = button('Update selected hex', () => {
      const [a, b] = coordinates();
      check(a, b, hex.id);
      change(() => Object.assign(hex, {q: a, r: b, beyondWoodland: gate.value === 'outer', discoveryPriority: priority.valueAsNumber}));
    });
    const addHex = button('Add hex', () => {
      const [a, b] = coordinates();
      check(a, b);
      if (!/^[a-z][a-z0-9-]{0,62}$/.test(id.value) || id.value === 'surroundings' || catalog.sites[id.value])
        throw new Error('Enter a unique stable hex ID.');
      change(draft => {
        draft.layout.push({id: id.value, q: a, r: b, routes: [], beyondWoodland: gate.value === 'outer', discoveryPriority: priority.valueAsNumber});
        draft.sites[id.value] = {knowledge: 10000};
      }, id.value);
    });
    const cancelHex = button('Cancel new hex', () => select(selected));
    const newId = layoutInput('New hex ID', id);
    const heading = document.createElement('h3');
    const selectedLabel = 'Ring ' + Math.max(Math.abs(hex.q), Math.abs(hex.r), Math.abs(hex.q + hex.r)) + ' · ' + position(hex);
    heading.textContent = selectedLabel;
    const inspector = document.createElement('section');
    inspector.className = 'explore-hex-inspector';
    inspector.setAttribute('aria-label', 'Selected hex inspector');
    const existing = document.createElement('div');
    function createAt(entry) {
      heading.textContent = 'Add hex at ' + position(entry);
      q.value = entry.q;
      r.value = entry.r;
      id.value = '';
      gate.value = 'local';
      priority.value = 1;
      newId.hidden = addHex.hidden = cancelHex.hidden = false;
      update.hidden = existing.hidden = true;
      id.focus();
    }
    newId.hidden = addHex.hidden = cancelHex.hidden = true;
    actions.append(update, addHex, cancelHex);
    const list = document.createElement('div');
    list.className = 'draft-review-actions';
    const moveControls = document.createElement('div');
    moveControls.hidden = true;
    const moveStatus = document.createElement('p');
    moveStatus.setAttribute('role', 'status');
    const destination = document.createElement('select');
    destination.setAttribute('aria-label', 'Move destination');
    destination.append(new Option('Choose a destination', ''));
    const targets = catalog.layout.filter(entry => entry.id !== hex.id);
    for (const target of targets) destination.append(new Option(position(target), target.id));
    const tiles = new Map();
    const assigned = catalog.layout.flatMap(entry => entry.routes);
    let moving;
    let trigger;
    function refreshMove() {
      moveControls.hidden = !moving;
      list.hidden = Boolean(moving);
      const target = targets.find(entry => entry.id === destination.value);
      moveStatus.textContent = moving
        ? routeLabel(metadata, moving) + ' · ' + position(hex) + ' → ' + (target ? position(target) : 'Choose a destination')
        : '';
      confirmMove.disabled = !target;
      for (const [entry, tile] of tiles) {
        const eligible = Boolean(entry.id && entry !== hex);
        const chosen = moving ? target === entry : entry.id === selected;
        tile.setAttribute('aria-pressed', String(chosen));
        tile.setAttribute('aria-disabled', String(Boolean(moving && !eligible)));
        tile.setAttribute('stroke-width', moving && eligible ? '2' : '1');
        tile.setAttribute('fill', chosen ? 'var(--accent)' : 'var(--panel)');
      }
    }
    function cancelMove() {
      moving = undefined;
      destination.value = '';
      refreshMove();
      trigger?.focus();
    }
    const confirmMove = button('Move route', () => {
      const target = targets.find(entry => entry.id === destination.value);
      if (!moving || !target) return;
      const route = moving;
      change(() => {
        hex.routes = hex.routes.filter(id => id !== route);
        target.routes.push(route);
      }, target.id);
    });
    destination.onchange = refreshMove;
    const cancel = button('Cancel move', cancelMove);
    moveControls.append(moveStatus, layoutInput('Move destination', destination), confirmMove, cancel);
    panel.onkeydown = event => {
      if (moving && event.key === 'Escape') {
        event.preventDefault();
        cancelMove();
      }
    };
    for (const route of hex.routes) {
      const label = routeLabel(metadata, route);
      const reason = route === 'rival-food-cache' ? 'Raid site stays in place' :
        route.startsWith('custom-') || assigned.filter(id => id === route).length > 1
          ? 'Edit shared or custom attachments in Collection routes' : '';
      if (reason) {
        const hint = document.createElement('small');
        hint.textContent = label + ' · ' + reason;
        list.append(hint);
        continue;
      }
      const move = button('Move ' + label, () => {
        moving = route;
        trigger = move;
        refreshMove();
        destination.focus();
      });
      list.append(move);
    }
    const routes = document.createElement('p');
    routes.textContent = 'Assigned routes: ' + (hex.routes.map(id => routeLabel(metadata, id)).join(', ') || 'None');
    const ns = 'http://www.w3.org/2000/svg';
    const map = document.createElementNS(ns, 'svg');
    const locations = new Map(catalog.layout.map(entry => [`${entry.q},${entry.r}`, entry]));
    locations.set('0,0', {q: 0, r: 0});
    const empty = new Map();
    for (const entry of locations.values()) {
      for (const [dq, dr] of [[1,0], [1,-1], [0,-1], [-1,0], [-1,1], [0,1]]) {
        const a = entry.q + dq;
        const b = entry.r + dr;
        const key = `${a},${b}`;
        if (!locations.has(key) && Math.max(Math.abs(a), Math.abs(b), Math.abs(a + b)) <= 20)
          empty.set(key, {q: a, r: b, empty: true});
      }
    }
    const points = [...locations.values(), ...empty.values()]
      .map(entry => ({entry, x: 30 * entry.q, y: 35 * (entry.r + entry.q / 2)}));
    const xs = [0, ...points.map(point => point.x)];
    const ys = [0, ...points.map(point => point.y)];
    const left = Math.min(...xs) - 25;
    const top = Math.min(...ys) - 25;
    map.setAttribute('viewBox', [left, top, Math.max(...xs) - left + 25, Math.max(...ys) - top + 25].join(' '));
    map.setAttribute('width', '100%');
    map.setAttribute('height', '220');
    map.setAttribute('aria-label', 'Authored hex map');
    for (const {entry, x, y} of points) {
      const tile = document.createElementNS(ns, 'polygon');
      tile.setAttribute('points', [[-20, 0], [-10,-17], [10,-17], [20,0], [10,17], [-10,17]]
        .map(([dx, dy]) => `${x + dx},${y + dy}`).join(' '));
      tile.setAttribute('stroke', 'currentColor');
      tile.setAttribute('fill', entry?.id === selected ? 'var(--accent)' : 'var(--panel)');
      const label = entry.empty ? `Empty hex (${entry.q}, ${entry.r})` :
        entry.id ? `Hex (${entry.q}, ${entry.r})` : 'Nest';
      if (entry.empty) tile.setAttribute('stroke-dasharray', '3 3');
      const title = document.createElementNS(ns, 'title');
      title.textContent = label;
      tile.append(title);
      if (entry.id || entry.empty) {
        tile.setAttribute('role', 'button');
        tile.setAttribute('tabindex', '0');
        tile.setAttribute('aria-label', label);
        tile.setAttribute('aria-pressed', String(entry.id === selected));
        const activate = () => {
          if (moving) {
            if (entry.id && entry !== hex) {
              destination.value = entry.id;
              refreshMove();
            } else {
              moveStatus.textContent = 'Choose a different authored hex.';
            }
            return;
          }
          if (entry.id) select(entry.id);
          else {
            createAt(entry);
          }
        };
        tile.addEventListener('click', activate);
        tile.addEventListener('keydown', event => {
          if (event.key === 'Enter' || event.key === ' ') {
            event.preventDefault();
            activate();
            if (entry.id) panel.querySelector('[aria-pressed="true"]')?.focus();
          }
        });
      }
      tiles.set(entry, tile);
      map.append(tile);
    }
    const workspace = document.createElement('div');
    workspace.className = 'explore-map-workspace';
    const canvas = document.createElement('div');
    canvas.append(moveControls, map);
    const discoveries = document.createElement('details');
    const discoveryHeading = document.createElement('summary');
    const sourceDiscoveries = catalog.discoveries.filter(gate => gate.destination === hex.id);
    discoveryHeading.textContent = 'Discoveries (' + sourceDiscoveries.length + ')';
    discoveries.append(discoveryHeading);
    for (const gate of sourceDiscoveries) {
      const item = document.createElement('div');
      item.textContent = gate.title;
      discoveries.append(item);
    }
    const fields = document.getElementById('explore-fields');
    existing.append(fields, routes, list, discoveries, routeEditor(catalog, hex, change, metadata));
    inspector.append(heading, controls, newId, hint, actions, message, existing);
    workspace.append(canvas, inspector);
    panel.replaceChildren(workspace);
  },
  changes(saved, catalog, metadata) {
    const describe = hex => hex ? [
      position(hex),
      hex.beyondWoodland ? 'Beyond the Woodland' : 'Local Exploration',
      'Discovery priority ' + (hex.discoveryPriority ?? 1),
      hex.routes.map(id => routeLabel(metadata, id)).join(', ') || 'No collection routes',
    ].join(' · ') : 'Not present';
    const layout = catalog.layout.flatMap(hex => {
      const before = describe(saved.layout.find(item => item.id === hex.id));
      const after = describe(hex);
      return before === after ? [] : [{site: hex.id, id: hex.id, record: position(hex),
        label: 'Map layout', key: 'q', before, after}];
    });
    const routes = [...new Set([...Object.keys(saved.routes), ...Object.keys(catalog.routes)])]
      .filter(id => id.startsWith('custom-')).flatMap(id => {
        const describe = route => route ? [
          `${route.cargo.resource} · ${route.cargo.amount / metadata.unit} cargo / ${route.deposit / metadata.unit} deposit`,
          `${route.minimumWorkers} workers · ${route.minimumScouts} scouts · ${route.collectionSeconds}s`,
          `${route.sugarPerWorker} sugar per worker · ${route.requiredDiscovery ?? 'No prerequisite'}`,
        ].join(' · ') : 'Not present';
        const before = describe(saved.routes[id]);
        const after = describe(catalog.routes[id]);
        if (before === after) return [];
        const site = catalog.layout.find(hex => hex.routes.includes(id)) ?? catalog.layout[0];
        return [{site: site.id, id, record: id, label: 'Route definition', key: 'route', before, after}];
      });
    const scouts = [...relocationFields, ...trailFields, ...scoutFields(metadata)].flatMap(field => {
      const before = saved[field.id][field.key], after = catalog[field.id][field.key];
      return before === after ? [] : [{...field, before: String(before), after: String(after),
        icon: metadata.icons[field.icon], site: document.getElementById('explore-site').value}];
    });
    const before = describeRings(saved.generation), after = describeRings(catalog.generation);
    if (before !== after) layout.push({site: catalog.layout[0].id, id: catalog.layout[0].id, record: "Map layout", label: "Generation rules", key: "q", before, after});
    for (const id of new Set([...saved.discoveries, ...catalog.discoveries].map(d => d.id))) {
      const summary = data => {
        const d = data.discoveries.find(item => item.id === id);
        return d ? [d.title, position(data.layout.find(h => h.id === d.destination)), d.trips + ' searches', d.effect].filter(Boolean).join(' · ') : 'Absent';
      };
      const before = summary(saved), after = summary(catalog);
      if (before !== after) layout.push({site: catalog.layout[0].id, id, record: id, label: 'Discovery', key: 'id', before, after});
    }
    return [...scouts, ...layout, ...routes];
  },
};

workshopRecordEditor({
  endpoint: '/api/explore',
  formId: 'explore-editor',
  pickerId: 'explore-site',
  fieldsId: 'explore-fields',
  name: 'Explore',
  records: (data, catalog) => {
    catalog.relocation ??= structuredClone(data.catalog.relocation);
    catalog.trails ??= trailDefaults();
    const routes = new Map(data.sites.flatMap(site => site.routes).map(route => [route.id, route]));
    return catalog.layout.map(hex => {
      return {...hex, label: position(hex), routes: hex.routes.flatMap(id => catalog.routes[id]?.cargo ? [{id, label: routes.get(id)?.label ?? id, resource: catalog.routes[id].cargo.resource}] : routes.has(id) ? [routes.get(id)] : [])};
    });
  },
  structure: mapLayout,
  fields,
  warningText: explorationWarning,
});

const ringResources = ['sugar', 'protein', 'water', 'resin'];

function describeRings(settings) {
  if (!settings) return 'Authored only';
  return ['Seed ' + settings.seed, ...settings.rings.map(r =>
    'Ring ' + r.ring + ' × ' + r.count + ' · Knowledge ' + r.minKnowledge + '–' + r.maxKnowledge +
    ' · Deposit ' + r.minDeposit + '–' + r.maxDeposit + ' · ' +
    ringResources.map(k => k + ' ' + r.weights[k] + (r.guaranteed.includes(k) ? ' required' : '')).join(', ')
  )].join(' / ');
}

function renderRings(catalog, metadata, record) {
  const panel = document.getElementById('rings');
  const output = document.getElementById('ring-result');
  panel.replaceChildren();
  const settings = catalog.generation;
  function action(label, run) {
    const button = document.createElement('button');
    button.type = 'button';
    button.textContent = label;
    button.onclick = run;
    return button;
  }
  function numberField(obj, key, label, min, max, icon) {
    const input = document.createElement('input');
    Object.assign(input, {type: 'number', required: true, min, max, value: obj[key]});
    input.oninput = () => {
      if (input.validity.valid) obj[key] = input.valueAsNumber;
      record();
    };
    return layoutInput(label, input, icon);
  }
  function refreshRules() {
    renderRings(catalog, metadata, record);
    record();
  }
  const add = action('Add ring', () => {
    const rules = catalog.generation ??= {seed: 42, rings: []};
    let ring = 2;
    while (rules.rings.some(r => r.ring === ring)) ring++;
    rules.rings.push({ring, count: 6, minKnowledge: 100, maxKnowledge: 500,
      minDeposit: 500, maxDeposit: 2000, weights: {sugar: 1, protein: 1, water: 1, resin: 1}, guaranteed: []});
    refreshRules();
  });
  if (!settings) {
    panel.append('Authored sites only. ', add);
    return;
  }
  panel.append('New colonies only. Each site has one collection route. ', numberField(settings, 'seed', 'Seed', -2147483648, 2147483647));
  for (const rule of settings.rings) {
    const fields = document.createElement('div');
    fields.className = 'fields';
    fields.append(numberField(rule, 'ring', 'Outer ring', 2, 20), numberField(rule, 'count', 'Site count', 1, 120));
    for (const key of ['Knowledge', 'Deposit']) {
      for (const bound of ['min', 'max']) fields.append(numberField(rule, bound + key,
        key + ' ' + bound, 1, metadata.maxAmount / metadata.unit, key === 'Knowledge' ? metadata.icons.knowledge : null));
    }
    for (const key of ringResources) {
      const required = document.createElement('input');
      required.type = 'checkbox';
      required.checked = rule.guaranteed.includes(key);
      required.onchange = () => {
        rule.guaranteed = required.checked ? [...rule.guaranteed, key] : rule.guaranteed.filter(k => k !== key);
        record();
      };
      fields.append(numberField(rule.weights, key, key + ' weight', 0, 1000, metadata.icons[key]),
        layoutInput('Guarantee ' + key, required, metadata.icons[key]));
    }
    panel.append(fields, action('Remove ring', () => {
      settings.rings = settings.rings.filter(r => r !== rule);
      if (!settings.rings.length) delete catalog.generation;
      refreshRules();
    }));
  }
  add.disabled = settings.rings.length >= 19;
  const preview = action('Preview seed', async () => {
    if (!preview.form.reportValidity()) return;
    const snapshot = JSON.stringify(catalog);
    output.textContent = 'Generating…';
    try {
      const response = await fetch('/api/explore/rings', {method: 'POST', headers: {'Content-Type': 'application/json'}, body: snapshot});
      const data = await response.json();
      if (!preview.isConnected || snapshot !== JSON.stringify(catalog)) return;
      if (!response.ok) throw new Error(data.error);
      output.replaceChildren('Generated · seed ' + settings.seed);
      for (const tile of data) {
        const row = document.createElement('div');
        row.append(position(tile) + ' · ', workshopResourceIcon(metadata.icons[tile.resource]),
          String(tile.deposit), ' · ', workshopResourceIcon(metadata.icons.knowledge), String(tile.knowledge));
        output.append(row);
      }
    } catch (error) {
      if (preview.isConnected && snapshot === JSON.stringify(catalog)) output.textContent = error.message;
    }
  });
  panel.append(add, preview);
}

function renderDiscoveries(catalog, metadata, change) {
  const panel = document.getElementById('discovery-editor');
  const previous = panel.querySelector('select')?.value;
  const picker = document.createElement('select');
  const gates = catalog.discoveries;
  picker.append(...gates.map(g => new Option(g.title, g.id)), new Option('New discovery', ''));
  if (previous !== undefined && gates.some(g => g.id === previous)) picker.value = previous;
  const forms = document.createElement('div');
  panel.replaceChildren(layoutInput('Discovery record', picker), forms);
  picker.onchange = () => {
    const current = gates.find(g => g.id === picker.value);
    const fixed = current && !current.id.startsWith('custom-');
    const id = document.createElement('input');
    id.value = current?.id ?? 'custom-';
    id.readOnly = Boolean(current);
    const title = document.createElement('input');
    title.value = current?.title ?? '';
    title.maxLength = 80;
    const source = document.createElement('select');
    source.append(...catalog.layout.map(h => new Option(position(h), h.id)));
    source.value = current?.destination ?? document.getElementById('explore-site').value;
    const searches = document.createElement('select');
    searches.append(...[1, 2, 3].map(n => new Option(String(n), String(n))));
    searches.value = String(current?.trips ?? 1);
    const effect = document.createElement('select');
    effect.append(new Option('Prerequisite only', ''), ...gates.filter(g => !g.id.startsWith('custom-')).map(g => new Option(g.title, g.id)));
    effect.value = fixed ? current.id : current?.effect ?? '';
    effect.disabled = Boolean(fixed);
    const sourceHex = catalog.layout.find(hex => hex.id === current?.destination);
    const research = (metadata.researchUsers[id.value] ?? []).map(entry => {
      const link = document.createElement('a');
      link.href = '/#' + new URLSearchParams({upgrade: entry.id, field: entry.field});
      link.target = '_blank';
      link.rel = 'noopener';
      link.textContent = 'Saved research · ' + entry.title;
      return link;
    });
    const fallback = {'seed-gathering': 'seed-cache', 'scavenge-water': 'dew-plants', 'collect-resin': 'resin-seep'};
    const routes = Object.entries(catalog.routes)
      .filter(([key, route]) => (route.requiredDiscovery ?? fallback[key]) === id.value)
      .map(([key]) => referenceButton('Collection route · ' + routeLabel(metadata, key), () => showRoute(key)));
    const grants = gates.filter(g => g.effect === id.value).map(g =>
      referenceButton('Discovery effect · ' + g.title, () => {
        picker.value = g.id;
        picker.onchange();
        picker.focus();
      }));
    const users = [...research, ...routes, ...grants];
    const disclosure = usedBy([
      ...(sourceHex ? [referenceButton('Source hex ' + position(sourceHex), () => showHex(sourceHex.id))] : []),
      ...users
    ]);
    const message = document.createElement('p');
    message.setAttribute('role', 'status');
    const apply = document.createElement('button');
    apply.type = 'button';
    apply.textContent = current ? 'Update discovery' : 'Add discovery';
    apply.onclick = () => {
      if (!current && (!/^custom-[a-z0-9-]{1,56}$/.test(id.value) || gates.some(g => g.id === id.value))) {
        message.textContent = 'Use a unique custom- ID with lowercase letters, digits and hyphens.';
        return;
      }
      if (!title.value.trim()) { message.textContent = 'Enter a display label.'; return; }
      const edited = {id: id.value, title: title.value.trim(), destination: source.value, trips: Number(searches.value),
        ...(!fixed && effect.value ? {effect: effect.value} : {})};
      picker.append(new Option(edited.title, edited.id));
      picker.value = edited.id;
      change(() => current ? gates.splice(gates.indexOf(current), 1, edited) : gates.push(edited));
    };
    forms.replaceChildren(layoutInput('Discovery ID', id), layoutInput('Display label', title),
      layoutInput('Source site', source), layoutInput('Completed searches', searches),
      layoutInput('Unlock effect', effect), message, apply);
    if (current) forms.append(disclosure);
    if (current && !fixed) {
      const remove = document.createElement('button');
      remove.type = 'button';
      remove.textContent = 'Remove discovery';
      remove.onclick = () => {
        if (users.length) {
          disclosure.open = true;
          message.textContent = 'Remove the listed prerequisites or effects before deleting this discovery.';
          return;
        }
        change(() => gates.splice(gates.indexOf(current), 1));
      };
      forms.append(remove);
    }
  };
  picker.onchange();
}
