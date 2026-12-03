'use strict';

function workshopDraftReview(changes, openField) {
  const panel = document.querySelector('.draft-review');
  const results = panel.querySelector('.draft-review-results');
  let rendered;

  function render() {
    if (!panel.open) return;
    const entries = changes();
    const signature = JSON.stringify(entries);
    if (signature === rendered) return;
    rendered = signature;
    const rows = entries.map(entry => {
      const row = document.createElement('li');
      const heading = document.createElement('div');
      heading.className = 'field-name';
      heading.append(entry.record + ' · ');
      if (entry.icon) heading.append(workshopResourceIcon(entry.icon));
      heading.append(entry.label);
      const values = document.createElement('div');
      values.textContent = entry.before + ' → ' + entry.after;
      const link = document.createElement('button');
      link.type = 'button';
      link.textContent = 'Open field';
      link.setAttribute('aria-label', 'Open ' + entry.record + ' · ' + entry.label);
      link.addEventListener('click', () => openField(entry));
      row.append(heading, values, link);
      return row;
    });
    if (rows.length) {
      const list = document.createElement('ul');
      list.append(...rows);
      results.replaceChildren(list);
    } else {
      results.textContent = 'No draft changes.';
    }
  }

  panel.addEventListener('toggle', render);
  for (const event of ['input', 'change', 'click', 'workshop-saved']) {
    document.addEventListener(event, e => {
      if (panel.open && !panel.contains(e.target)) queueMicrotask(render);
    });
  }
}

function reviewAmount(value, scale) {
  return new Intl.NumberFormat(undefined, {maximumFractionDigits: 4}).format(value / scale);
}
