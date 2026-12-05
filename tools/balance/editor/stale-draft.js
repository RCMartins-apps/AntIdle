'use strict';

function staleDraftChanges(entry, latest) {
  const has = (obj, key) => Object.hasOwn(obj ?? {}, key);
  const at = (obj, key) => has(obj, key) ? obj[key] : undefined;
  const equal = (a, b) => JSON.stringify(a) === JSON.stringify(b);
  const object = value => value !== null && typeof value === 'object' && !Array.isArray(value);
  const keys = (...objects) => new Set(objects.flatMap(value => object(value) ? Object.keys(value) : []));
  const changes = [];

  function visit(base, draft, current, path) {
    if (equal(base, draft) || equal(draft, current)) return;
    if (object(base) && object(draft) && object(current)) {
      for (const key of keys(base, draft, current)) {
        visit(at(base, key), at(draft, key), at(current, key), [...path, key]);
      }
    } else {
      changes.push({path, draft, current, conflict: !entry.base || !equal(base, current)});
    }
  }

  for (const key of keys(entry.base, entry.catalog, latest)) {
    const draft = at(entry.catalog, key);
    const current = at(latest, key);
    const base = entry.base ? at(entry.base, key) : current;
    if (!has(latest, key)) {
      if (has(entry.catalog, key) && !equal(base, draft)) {
        changes.push({path: [key], draft, current, unavailable: true});
      }
    } else if (has(entry.catalog, key)) {
      visit(base, draft, current, [key]);
    }
  }
  return changes;
}

function applyStaleDraftChanges(latest, changes) {
  const merged = structuredClone(latest);
  for (const {path, draft, unavailable} of changes) {
    if (unavailable) continue;
    const target = path.slice(0, -1).reduce((parent, key) => parent[key], merged);
    const key = path.at(-1);
    if (draft === undefined) delete target[key];
    else Object.defineProperty(target, key, {
      value: structuredClone(draft), writable: true, enumerable: true, configurable: true,
    });
  }
  return merged;
}

function workshopStaleDraft({entry, latest, apply, format = JSON.stringify}) {
  const trigger = document.getElementById('review-stale');
  const dialog = document.getElementById('stale-review');
  const list = dialog.querySelector('.draft-review-results');
  const applyButton = dialog.querySelector('.stale-review-apply');
  const value = (input, path) => input === undefined ? 'None' : format(input, path);
  let snapshot, rows;

  trigger.addEventListener('click', () => {
    const draft = entry();
    if (!draft) return;
    snapshot = latest();
    rows = staleDraftChanges(draft, snapshot).map(change => {
      const row = document.createElement('label');
      const choose = document.createElement('input');
      choose.type = 'checkbox';
      choose.disabled = Boolean(change.unavailable);
      choose.checked = !change.conflict && !change.unavailable;

      const title = document.createElement('strong');
      title.textContent = change.path.join(' · ');
      const detail = document.createElement('div');
      detail.className = 'draft-review-values';
      detail.textContent = change.unavailable ? 'This entry was removed from the catalog.' :
        `${change.conflict ? 'Changed on disk or original value unavailable\n' : ''}Saved now: ${value(change.current, change.path)}\nYour draft: ${value(change.draft, change.path)}`;
      const content = document.createElement('span');
      content.append(title, detail);
      row.append(choose, content);
      return {row, choose, change};
    });
    list.replaceChildren(...(rows.length ? rows.map(item => item.row) : ['Every draft edit already matches the saved catalog.']));
    dialog.showModal();
  });
  dialog.querySelector('.stale-review-cancel').addEventListener('click', () => dialog.close());
  applyButton.addEventListener('click', () => {
    const changes = rows.filter(item => item.choose.checked).map(item => item.change);
    dialog.close();
    apply(applyStaleDraftChanges(snapshot, changes));
  });
}
