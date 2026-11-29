'use strict';

function workshopResourceIcon(icon) {
  const namespace = 'http://www.w3.org/2000/svg';
  const svg = document.createElementNS(namespace, 'svg');
  svg.setAttribute('viewBox', '0 0 24 24');
  svg.setAttribute('aria-hidden', 'true');
  svg.classList.add('resource-icon', 'resource-' + icon.id);
  const path = document.createElementNS(namespace, 'path');
  path.setAttribute('d', icon.path);
  svg.append(path);
  return svg;
}

