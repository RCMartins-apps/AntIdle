"use strict";

function catalogError(data) {
  return Object.assign(new Error(data.error), {locations: data.locations ?? []});
}

function showValidation(container, message, locations, describe, focus) {
  container.replaceChildren(message);
  if (!locations.length) return;
  const list = document.createElement('span');
  list.className = 'validation-locations';
  for (const location of locations) {
    const label = describe(location);
    if (!label) continue;
    const link = document.createElement('button');
    link.type = 'button';
    link.textContent = label;
    link.addEventListener('click', () => focus(location));
    list.append(link);
  }
  container.append(list);
}
