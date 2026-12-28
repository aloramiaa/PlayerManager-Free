import { icon } from './icons.js';

const entities = {
  '&': '&amp;',
  '<': '&lt;',
  '>': '&gt;',
  '"': '&quot;',
  "'": '&#39;',
};

export function escapeHtml(value) {
  return String(value ?? '').replace(/[&<>"']/g, (char) => entities[char]);
}

export function toast(message, kind = 'info') {
  const root = document.getElementById('toasts');
  if (!root) {
    return;
  }
  const iconName = kind === 'success' ? 'check' : kind === 'danger' ? 'alert' : 'info';
  const node = document.createElement('div');
  node.className = `toast toast--${kind}`;
  node.setAttribute('role', kind === 'danger' ? 'alert' : 'status');
  node.innerHTML = `<span class="toast__icon">${icon(iconName, 17)}</span><span>${escapeHtml(message)}</span>`;
  root.appendChild(node);
  window.setTimeout(() => {
    node.classList.add('toast--leaving');
    window.setTimeout(() => node.remove(), 220);
  }, 3800);
}

export function bindPasswordToggles(root) {
  root.querySelectorAll('[data-toggle-password]').forEach((button) => {
    button.addEventListener('click', () => {
      const input = document.getElementById(button.dataset.togglePassword);
      if (!input) {
        return;
      }
      const toText = input.type === 'password';
      input.type = toText ? 'text' : 'password';
      button.setAttribute('aria-label', toText ? 'Hide password' : 'Show password');
      button.setAttribute('aria-pressed', String(toText));
      button.innerHTML = icon(toText ? 'eye-off' : 'eye', 17);
    });
  });
}

export function setButtonBusy(button, busy, busyLabel) {
  if (!button) {
    return;
  }
  if (busy) {
    button.dataset.label = button.innerHTML;
    button.disabled = true;
    button.innerHTML = `<span class="spinner" aria-hidden="true"></span><span>${escapeHtml(busyLabel)}</span>`;
  } else {
    button.disabled = false;
    if (button.dataset.label) {
      button.innerHTML = button.dataset.label;
    }
  }
}
