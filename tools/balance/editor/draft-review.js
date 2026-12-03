"use strict";

function workshopDraftReview(changes, openField, save) {
  const panel = document.querySelector('.draft-review');
  const results = panel.querySelector('.draft-review-results');
  const confirm = panel.querySelector('.draft-review-confirm');

  panel.querySelector('.draft-review-cancel').addEventListener('click', () => panel.close());
  confirm.addEventListener('click', () => {
    panel.close();
    save();
  });

  return () => {
    const entries = changes();
    const list = document.createElement('ul');
    for (const entry of entries) {
      const row = list.appendChild(document.createElement('li'));
      const heading = document.createElement('div');
      heading.className = 'field-name';
      heading.append(entry.record + ' · ');
      if (entry.icon) heading.append(workshopResourceIcon(entry.icon));
      heading.append(entry.label);
      const values = document.createElement('div');
      values.className = 'draft-review-values';
      values.textContent = entry.before + ' → ' + entry.after;
      const link = document.createElement('button');
      link.type = 'button';
      link.textContent = 'Open field';
      link.setAttribute('aria-label', 'Open ' + entry.record + ' · ' + entry.label);
      link.addEventListener('click', () => {
        panel.close();
        openField(entry);
      });
      row.append(heading, values, link);
    }
    confirm.disabled = entries.length === 0;
    results.replaceChildren(entries.length ? list : 'No draft changes.');
    results.scrollTop = 0;
    panel.showModal();
  };
}

function reviewAmount(value, scale) {
  return new Intl.NumberFormat(undefined, {maximumFractionDigits: 4}).format(value / scale);
}
