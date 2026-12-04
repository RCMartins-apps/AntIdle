'use strict';

function comparisonControls(getDraft, scenarios, showProblem) {
  const run = document.getElementById('compare');
  const cancel = document.getElementById('cancel-comparison');
  const result = document.getElementById('comparison-result');
  const status = document.getElementById('comparison-status');
  if (!run) return;

  const scenario = document.createElement('select');
  scenario.id = 'comparison-scenario';
  for (const [id, settings] of Object.entries(scenarios)) {
    scenario.add(new Option(settings.label, id));
  }
  const label = document.createElement('label');
  label.htmlFor = scenario.id;
  label.textContent = 'Scenario';
  const picker = document.createElement('div');
  picker.className = 'comparison-scenario';
  picker.append(label, scenario);
  run.before(picker);

  let displayed;
  function snapshot(reportValidity) {
    const draft = getDraft(reportValidity);
    return draft && JSON.stringify({...draft, scenario: scenario.value});
  }
  function updateStaleness() {
    if (!displayed) return;
    const stale = snapshot(false) !== displayed.request;
    const message = stale ? displayed.status + ' · Out of date. Run the comparison again.' : displayed.status;
    if (status.textContent !== message) status.textContent = message;
  }
  window.addEventListener('storage', updateStaleness);
  for (const event of ['input', 'change', 'click', 'workshop-saved']) {
    document.addEventListener(event, () => {
      if (displayed) queueMicrotask(updateStaleness);
    });
  }

  function duration(seconds) {
    if (seconds === undefined) return 'Unreached';
    const total = Math.round(seconds);
    return total >= 60 ? `${Math.floor(total / 60)}m ${total % 60}s` : `${total}s`;
  }

  function show(data) {
    const values = [
      ['Standard workers unlocked', 'standard-workers-unlocked'],
      ['Local Exploration', 'exploration'],
      ['First hex revealed', 'first-hexagon'],
      ['Dry Clearing Outpost', 'outpost'],
      ['First founding', 'founded'],
    ].map(([label, id]) => [label, duration(data.saved.milestones[id]), duration(data.draft.milestones[id])]);
    values.push(['Time without sugar', duration(data.saved.sugarEmpty), duration(data.draft.sugarEmpty)]);
    values.push(['Starvation deaths', data.saved.starvationDeaths, data.draft.starvationDeaths]);
    const table = document.createElement('table');
    const head = table.createTHead().insertRow();
    for (const label of ['Outcome', 'Saved', 'Draft']) {
      const header = document.createElement('th');
      header.scope = 'col';
      header.textContent = label;
      head.append(header);
    }
    const body = table.createTBody();
    for (const [label, saved, draft] of values) {
      const row = body.insertRow();
      const title = document.createElement('th');
      title.scope = 'row';
      title.textContent = label;
      row.append(title);
      row.insertCell().textContent = saved;
      row.insertCell().textContent = draft;
    }
    const identifiers = document.createElement('p');
    identifiers.className = 'balance-version';
    identifiers.textContent = `Balance IDs · Saved ${data.saved.balanceId} · Draft ${data.draft.balanceId}`;
    result.replaceChildren(table, identifiers);
  }

  run.disabled = false;
  run.addEventListener('click', async () => {
    const request = snapshot(true);
    if (!request) return;
    displayed = undefined;
    run.disabled = true;
    cancel.hidden = false;
    cancel.disabled = false;
    result.replaceChildren();
    status.textContent = 'Comparing saved and draft…';
    try {
      const response = await fetch('/api/compare', {
        method: 'POST',
        headers: {'Content-Type': 'application/json'},
        body: request,
      });
      const data = await response.json();
      if (!response.ok) throw catalogError(data);
      if (data.cancelled) status.textContent = 'Comparison cancelled.';
      else {
        show(data);
        displayed = {
          request,
          status: `${data.scenario.label} · seed ${data.scenario.seed} · up to ${data.scenario.hours} simulated hours`,
        };
        updateStaleness();
      }
    } catch (error) {
      status.textContent = error.message;
      if (error.locations?.length) showProblem(error);
    } finally {
      run.disabled = false;
      cancel.hidden = true;
    }
  });
  cancel.addEventListener('click', async () => {
    cancel.disabled = true;
    try {
      const response = await fetch('/api/compare/cancel', {method: 'POST'});
      if (!response.ok) throw new Error('Could not cancel the comparison.');
    } catch (error) {
      status.textContent = error.message;
      cancel.disabled = false;
    }
  });
}
