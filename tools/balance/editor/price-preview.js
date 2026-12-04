'use strict';

function chamberPricePreview(resources, icons, getDraft) {
  const panel = document.getElementById('price-preview');
  const resource = document.getElementById('preview-resource');
  const first = document.getElementById('preview-first');
  const last = document.getElementById('preview-last');
  const status = document.getElementById('price-preview-status');
  const result = document.getElementById('price-preview-result');
  for (const [id, label] of Object.entries(resources)) resource.add(new Option(label, id));
  resource.value = 'tunnelingSpace';
  let timer;
  let generation = 0;
  let requested;

  function show(rows, resourceId) {
    const table = document.createElement('table');
    const caption = table.createCaption();
    if (icons[resourceId]) caption.append(workshopResourceIcon(icons[resourceId]), ' ');
    caption.append(resources[resourceId]);
    const header = table.createTHead().insertRow();
    for (const label of ['Purchase', 'Saved', 'Draft']) {
      const cell = document.createElement('th');
      cell.scope = 'col';
      cell.textContent = label;
      header.append(cell);
    }
    const body = table.createTBody();
    for (const {level, saved, draft} of rows) {
      const row = body.insertRow();
      const label = document.createElement('th');
      label.scope = 'row';
      label.textContent = 'Level ' + level;
      row.append(label);
      row.insertCell().textContent = saved;
      row.insertCell().textContent = draft;
    }
    result.replaceChildren(table);
  }

  function refresh() {
    const draft = panel.open ? getDraft() : null;
    const start = first.valueAsNumber;
    const end = last.valueAsNumber;
    const rangeValid = Number.isInteger(start) && Number.isInteger(end) && start >= 1 &&
      end >= start && end - start < 20 && end <= 2147483647;
    const resourceId = resource.value;
    const body = draft && rangeValid
      ? JSON.stringify({...draft, resource: resourceId, first: start, last: end})
      : null;
    if (body && requested === body) return;
    requested = body;
    clearTimeout(timer);
    const requestId = ++generation;
    if (!panel.open) return;
    result.replaceChildren();
    if (!body) {
      status.textContent = draft ? 'Choose a range of up to 20 purchase levels.' :
        'Correct invalid chamber fields to preview prices.';
      return;
    }
    status.textContent = 'Calculating prices…';
    timer = setTimeout(async () => {
      try {
        const response = await fetch('/api/chambers/price-preview', {
          method: 'POST',
          headers: {'Content-Type': 'application/json'},
          body,
        });
        const rows = await response.json();
        if (!response.ok) throw catalogError(rows);
        if (requestId !== generation) return;
        show(rows, resourceId);
        status.textContent = '';
      } catch (error) {
        if (requestId === generation) {
          requested = undefined;
          status.textContent = error.message;
        }
      }
    }, 180);
  }

  panel.addEventListener('toggle', refresh);
  for (const event of ['input', 'change', 'click', 'workshop-saved']) {
    document.addEventListener(event, () => {
      if (panel.open) queueMicrotask(refresh);
    });
  }
}
