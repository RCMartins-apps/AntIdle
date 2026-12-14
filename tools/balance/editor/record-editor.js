'use strict';

function workshopRecordEditor({endpoint, formId, pickerId, fieldsId, name, records, fields, warningText, structure}) {
  const form = document.getElementById(formId);
  const sitePicker = document.getElementById(pickerId);
  const fieldsPanel = document.getElementById(fieldsId);
  const status = document.getElementById('status');
  const save = document.getElementById('save');
  const revert = document.getElementById('revert');
  const warning = form.querySelector('[data-catalog-warning]');
  let catalog, saved, revision, metadata, drafts, entries;
  let stale = false, saving = false, dirty = false, recoveryFailed = false;
  const draftHistory = workshopDraftHistory(form, (snapshot, site) => {
    catalog = snapshot;
    if (site) sitePicker.value = site;
    render();
    refresh();
  });

  function scale(field) {
    return field.scale ?? (field.icon ? metadata.unit : 1);
  }

  function read(data, field) {
    return recordValues(data, field)?.[field.key];
  }

  function recordValues(data, field) {
    return field.group ? data[field.group]?.[field.id] : data[field.id];
  }

  function inputId(field) {
    return `${field.id}-${field.key}`;
  }

  function focusField(id) {
    const input = document.getElementById(id);
    const disclosure = input?.closest('details');
    if (disclosure) disclosure.open = true;
    input?.focus();
  }

  function render() {
    if (structure) {
      const current = sitePicker.value;
      entries = records(metadata, catalog);
      sitePicker.replaceChildren(...entries.map(entry => new Option(entry.label, entry.id)));
      if (entries.some(entry => entry.id === current)) sitePicker.value = current;
      structure.render(catalog, sitePicker.value, (mutate, selected) => {
        mutate(catalog);
        draftHistory.record(catalog, selected ?? sitePicker.value);
        render();
        if (selected) {
          sitePicker.value = selected;
          render();
        }
        refresh();
      }, selected => {
        sitePicker.value = selected;
        render();
        refresh(false);
      }, metadata);
    }
    const site = entries.find(entry => entry.id === sitePicker.value);
    function numericRow(field) {
      const row = document.createElement('label');
      row.className = 'chamber-bonus-row';
      const caption = document.createElement('span');
      caption.className = 'field-name';
      const icon = metadata.icons[field.icon];
      if (icon) caption.append(workshopResourceIcon(icon));
      caption.append(field.label);
      const input = document.createElement('input');
      const factor = scale(field);
      input.id = inputId(field);
      input.type = 'number';
      input.min = String(field.min ?? (field.key === 'deposit' ? 0 : 1));
      input.max = String(field.max ?? (field.icon ? metadata.maxAmount / factor : metadata.maxSeconds));
      input.step = String(field.step ?? (1 / factor));
      input.required = true;
      const current = read(catalog, field);
      if (field.inherit) {
        input.required = false;
        input.placeholder = String(field.inherit(catalog));
      }
      input.value = current == null ? '' : String(current / factor);
      input.addEventListener('input', event => {
        if (input.validity.valid) {
          if (field.inherit && !input.value) delete recordValues(catalog, field)[field.key];
          else recordValues(catalog, field)[field.key] = Math.round(input.valueAsNumber * factor);
          draftHistory.record(catalog, site.id, event);
        }
        refresh(input.validity.valid);
      });
      row.append(caption, input);
      return row;
    }
    fieldsPanel.replaceChildren(...(structure?.visibleFields ?? fields)(site, metadata).map(numericRow));
    structure?.extraFields?.(catalog, site, metadata, numericRow, () => {
      draftHistory.record(catalog, sitePicker.value);
      refresh();
    });
  }

  function showError(error) {
    status.textContent = error.message;
    status.classList.add('error');
  }

  async function request(options) {
    const response = await fetch(endpoint, options);
    const result = await response.json();
    if (!response.ok) throw new Error(result.error);
    return result;
  }

  function refresh(persist = true) {
    dirty = JSON.stringify(catalog) !== JSON.stringify(saved);
    if (persist) recoveryFailed = !drafts.store(dirty ? {revision, catalog, base: saved} : null);
    structure?.update?.(catalog, sitePicker.value);
    const invalid = !form.checkValidity();
    warning.textContent = warningText(catalog, metadata);
    warning.hidden = !warning.textContent;
    document.getElementById('review-stale').disabled = !stale;
    form.inert = stale || saving;
    save.disabled = stale || saving || !dirty || invalid;
    revert.disabled = saving || (!stale && !dirty && !invalid);
    draftHistory.update(stale || saving);
    status.classList.toggle('error', stale || invalid);
    status.textContent = stale ? `Saved ${name} settings changed. Review the older draft or revert edits.` :
      invalid ? 'Enter a value within the field’s allowed range.' : dirty ? `Unsaved ${name} edits.` : 'No unsaved changes.';
  }

  function reviewChanges() {
    const numeric = entries.flatMap(entry => fields(entry, metadata)).flatMap(field => {
      const oldValue = read(saved, field);
      const display = value => value == null ? (field.inherit ? 'Default' : name === 'Lineage' ? 'New Understanding' : 'New hex') : reviewAmount(value, scale(field));
      const before = display(oldValue);
      const after = display(read(catalog, field));
      return before === after ? [] : [{...field, before, after, icon: metadata.icons[field.icon]}];
    });
    return [...(structure?.changes(saved, catalog, metadata) ?? []), ...numeric];
  }

  async function saveCatalog() {
    if (saving || stale || !dirty || !form.reportValidity()) return;
    saving = true;
    refresh(false);
    try {
      const result = await request({
        method: 'PUT',
        headers: {'Content-Type': 'application/json'},
        body: JSON.stringify({catalog, revision}),
      });
      revision = result.revision;
      saved = structuredClone(catalog);
      drafts.store(null);
      draftHistory.reset(catalog);
      document.dispatchEvent(new Event('workshop-saved'));
      saving = false;
      refresh(false);
      status.textContent = `Saved ${name} settings. Rebuild the game to apply changes.`;
    } catch (error) {
      saving = false;
      refresh(false);
      showError(error);
    }
  }

  request().then(data => {
    metadata = data;
    ({catalog, revision} = data);
    saved = structuredClone(catalog);
    drafts = workshopDrafts(data.workspace, endpoint);
    const recovered = drafts.recover();
    stale = Boolean(recovered && recovered.revision !== revision);
    if (recovered && !stale) catalog = structure?.normalize(recovered.catalog, data) ?? recovered.catalog;
    draftHistory.reset(catalog);
    entries = records(data, catalog);
    sitePicker.replaceChildren(...entries.map(entry => new Option(entry.label, entry.id)));
    const link = new URLSearchParams(location.hash.slice(1));
    if (entries.some(site => site.id === link.get('site'))) sitePicker.value = link.get('site');
    render();
    refresh(false);
    form.hidden = false;
    if (!stale) focusField(link.get('field'));

    sitePicker.addEventListener('change', () => {
      render();
      refresh(false);
    });
    workshopStaleDraft({
      entry: () => stale ? drafts.recover() : null,
      latest: () => saved,
      format(value, path) {
        const field = entries.flatMap(entry => fields(entry, metadata)).find(f => (f.group ? [f.group, f.id, f.key] : [f.id, f.key]).join('.') === path.join('.'));
        return typeof value === 'number' && field ? reviewAmount(value, scale(field)) : JSON.stringify(value);
      },
      apply(merged) {
        catalog = structure?.normalize(merged, metadata) ?? merged;
        stale = false;
        draftHistory.reset(catalog);
        render();
        refresh();
      },
    });
    const review = workshopDraftReview(reviewChanges, field => {
      sitePicker.value = field.site;
      render();
      focusField(inputId(field));
    }, saveCatalog);
    form.addEventListener('submit', event => {
      event.preventDefault();
      if (!saving && !stale && dirty) review();
    });
    revert.addEventListener('click', () => {
      if (!drafts.discard()) return;
      stale = false;
      catalog = structuredClone(saved);
      draftHistory.record(catalog, sitePicker.value);
      render();
      refresh();
    });
    comparisonControls(report => {
      if (stale || !(report ? form.reportValidity() : form.checkValidity())) return null;
      return drafts.pair({catalog, revision});
    }, data.scenarios, showError);
    window.addEventListener('beforeunload', event => {
      if (!recoveryFailed || !dirty) return;
      event.preventDefault();
      event.returnValue = '';
    });
  }).catch(showError);
}
