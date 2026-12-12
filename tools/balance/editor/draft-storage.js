'use strict';

function workshopDrafts(workspace, route) {
  const routes = {'/api/catalog': 'Upgrades', '/api/chambers': 'Chambers', '/api/colony-base': 'Colony Base', '/api/explore': 'Explore', '/api/population': 'Population', '/api/lineage': 'Lineage'};
  const key = name => 'antidle-workshop-draft-v1:' + workspace + ':' + name;
  const summary = document.getElementById('draft-summary');

  function read(name) {
    try {
      return JSON.parse(localStorage.getItem(key(name)));
    } catch {
      return null;
    }
  }

  function show() {
    const pending = Object.keys(routes).filter(name => read(name));
    summary.hidden = !pending.length;
    summary.textContent = pending.length
      ? 'Draft edits · ' + pending.map(name => routes[name]).join(' and ')
      : '';
  }

  function store(entry) {
    try {
      if (entry) localStorage.setItem(key(route), JSON.stringify(entry));
      else localStorage.removeItem(key(route));
      show();
      return true;
    } catch {
      summary.hidden = false;
      summary.textContent = 'Draft recovery is unavailable in this browser.';
      return false;
    }
  }

  window.addEventListener('storage', event => {
    if (event.key === null || Object.keys(routes).some(name => key(name) === event.key)) show();
  });
  show();

  return {
    recover: () => read(route),
    store,
    discard() {
      if (!window.confirm('Discard unsaved ' + routes[route].toLowerCase() + ' edits?')) return false;
      store(null);
      return true;
    },
    pair(active) {
      return {drafts: Object.fromEntries(Object.keys(routes)
        .map(name => [name, name === route ? active : read(name)])
        .filter(([, entry]) => entry))};
    },
  };
}
