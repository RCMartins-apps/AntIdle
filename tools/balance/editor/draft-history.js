'use strict';

function workshopDraftHistory(form, restore) {
  const undo = document.getElementById('undo');
  const redo = document.getElementById('redo');
  const past = [];
  const future = [];
  let current;
  let activeInput;
  let busy = false;

  function update(saving) {
    busy = saving;
    undo.disabled = busy || past.length === 0;
    redo.disabled = busy || future.length === 0;
  }

  function endEdit() {
    activeInput = undefined;
  }

  function move(from, to, side) {
    if (busy || !from.length) return;
    endEdit();
    const change = from.pop();
    to.push(change);
    current = change[side];
    restore(structuredClone(current), change.record);
  }

  undo.addEventListener('click', () => move(past, future, 'before'));
  redo.addEventListener('click', () => move(future, past, 'after'));
  form.addEventListener('focusout', endEdit);

  return {
    update,
    reset(draft) {
      current = structuredClone(draft);
      past.length = 0;
      future.length = 0;
      endEdit();
    },
    record(draft, record, event) {
      if (JSON.stringify(draft) === JSON.stringify(current)) return;
      const after = structuredClone(draft);
      const input = event?.type === 'input' ? event.target : undefined;
      if (input && input === activeInput) {
        past.at(-1).after = after;
      } else {
        past.push({before: current, after, record});
        if (past.length > 50) past.shift();
      }
      activeInput = input;
      future.length = 0;
      current = after;
    },
  };
}
