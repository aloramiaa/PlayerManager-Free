import { escapeHtml, setButtonBusy, toast } from './dom.js';
import { icon } from './icons.js';

let openDialogs = 0;

const FOCUSABLE = 'button, [href], input, select, textarea, [tabindex]:not([tabindex="-1"])';

/**
 * Opens a centered dialog over the panel. onSubmit may return true to keep
 * the dialog open (for example when the request failed and the form should
 * stay filled in); anything else closes it.
 */
export function openDialog({
  title,
  subtitle = '',
  bodyHtml = '',
  confirmLabel = 'Confirm',
  cancelLabel = 'Cancel',
  danger = false,
  onSubmit = null,
  focusSelector = null,
  onMount = null,
  hideCancel = false,
  showConfirm = true,
}) {
  const overlay = document.createElement('div');
  overlay.className = 'modal-overlay';
  overlay.innerHTML = `
    <div class="modal" role="dialog" aria-modal="true" aria-labelledby="pm-modal-title">
      <header class="modal__header">
        <div class="modal__heading">
          <h2 class="modal__title" id="pm-modal-title">${escapeHtml(title)}</h2>
          ${subtitle ? `<p class="modal__subtitle">${escapeHtml(subtitle)}</p>` : ''}
        </div>
        <button type="button" class="icon-btn" data-modal-close aria-label="Close dialog">${icon('x', 18)}</button>
      </header>
      <div class="modal__body">${bodyHtml}</div>
      <footer class="modal__footer">
        ${hideCancel ? '' : `<button type="button" class="btn btn--secondary" data-modal-close>${escapeHtml(cancelLabel)}</button>`}
        ${showConfirm ? `<button type="button" class="btn ${danger ? 'btn--danger' : 'btn--primary'}" data-modal-confirm>${escapeHtml(confirmLabel)}</button>` : ''}
      </footer>
    </div>`;
  document.body.appendChild(overlay);
  openDialogs += 1;
  document.body.classList.add('modal-open');

  const confirmButton = overlay.querySelector('[data-modal-confirm]');

  const close = () => {
    if (!overlay.isConnected) {
      return;
    }
    overlay.remove();
    openDialogs -= 1;
    if (openDialogs === 0) {
      document.body.classList.remove('modal-open');
    }
    document.removeEventListener('keydown', onKeydown, true);
  };

  const submit = async () => {
    if (!onSubmit) {
      close();
      return;
    }
    if (!confirmButton) {
      return;
    }
    setButtonBusy(confirmButton, true, 'Working…');
    try {
      const keepOpen = await onSubmit(overlay);
      if (!keepOpen) {
        close();
      }
    } finally {
      if (confirmButton.isConnected) {
        setButtonBusy(confirmButton, false);
      }
    }
  };

  function trapFocus(event) {
    const focusable = Array.from(overlay.querySelectorAll(FOCUSABLE)).filter((node) => !node.disabled);
    if (focusable.length === 0) {
      return;
    }
    const first = focusable[0];
    const last = focusable[focusable.length - 1];
    if (event.shiftKey && document.activeElement === first) {
      event.preventDefault();
      last.focus();
    } else if (!event.shiftKey && document.activeElement === last) {
      event.preventDefault();
      first.focus();
    }
  }

  function onKeydown(event) {
    if (event.key === 'Escape') {
      event.preventDefault();
      event.stopPropagation();
      close();
    } else if (event.key === 'Tab') {
      trapFocus(event);
    } else if (event.key === 'Enter' && event.target.tagName !== 'TEXTAREA'
      && event.target.tagName !== 'BUTTON' && confirmButton && document.activeElement !== confirmButton) {
      event.preventDefault();
      submit();
    }
  }

  overlay.addEventListener('click', (event) => {
    const closer = event.target.closest('[data-modal-close]');
    if (closer) {
      close();
      return;
    }
    if (event.target === overlay) {
      close();
    } else if (event.target.closest('[data-modal-confirm]')) {
      submit();
    }
  });

  document.addEventListener('keydown', onKeydown, true);

  if (onMount) {
    onMount(overlay, close);
  }

  window.requestAnimationFrame(() => {
    const target = focusSelector ? overlay.querySelector(focusSelector) : overlay.querySelector('.modal__body input, .modal__body textarea');
    (target || confirmButton || overlay.querySelector('[data-modal-close]'))?.focus();
  });

  return { close };
}

const DURATIONS = [
  ['', 'Permanent'],
  ['60', '1 hour'],
  ['360', '6 hours'],
  ['1440', '1 day'],
  ['10080', '7 days'],
  ['43200', '30 days'],
];

/**
 * The reason + optional duration form used by every moderation action.
 * onSubmit receives { reason, durationMinutes } and decides whether to close.
 */
const REASON_TEMPLATES = [
  'Griefing',
  'Hacking / X-ray',
  'Spamming',
  'Toxicity / harassment',
  'Scamming',
  'Unofficial client',
  'Off-topic',
  'Impersonation',
];

export function openModerationDialog({
  title,
  subtitle = '',
  confirmLabel = 'Confirm',
  danger = false,
  withDuration = false,
  reasonLabel = 'Reason',
  onSubmit,
}) {
  const durationHtml = withDuration
    ? `<div class="field">
        <label for="pm-modal-duration">Duration</label>
        <select class="input" id="pm-modal-duration" name="duration">
          ${DURATIONS.map(([value, label]) => `<option value="${value}">${label}</option>`).join('')}
        </select>
      </div>`
    : '';

  const chipsHtml = `
        <div class="reason-chips" role="group" aria-label="Common reasons">
          ${REASON_TEMPLATES.map((template) => `<button type="button" class="reason-chip"
            data-reason-template="${escapeHtml(template)}">${escapeHtml(template)}</button>`).join('')}
        </div>`;

  return openDialog({
    title,
    subtitle,
    confirmLabel,
    danger,
    focusSelector: '[name="reason"]',
    onMount: (overlay) => {
      overlay.querySelectorAll('[data-reason-template]').forEach((button) => {
        button.addEventListener('click', () => {
          const textarea = overlay.querySelector('[name="reason"]');
          if (!textarea) {
            return;
          }
          textarea.value = button.dataset.reasonTemplate;
          textarea.focus();
        });
      });
    },
    bodyHtml: `
      <div class="modal-form">
        <div class="field">
          <label for="pm-modal-reason">${escapeHtml(reasonLabel)} <span class="field-required">*</span></label>
          <textarea class="input input--area" id="pm-modal-reason" name="reason" rows="3"
            placeholder="Explain what happened so other staff have context."></textarea>
          ${chipsHtml}
        </div>
        ${durationHtml}
      </div>`,
    onSubmit: async (overlay) => {
      const reason = overlay.querySelector('[name="reason"]').value.trim();
      if (!reason) {
        toast('A reason is required.', 'danger');
        overlay.querySelector('[name="reason"]').focus();
        return true;
      }
      const durationSelect = overlay.querySelector('[name="duration"]');
      const durationMinutes = durationSelect ? Number(durationSelect.value) || null : null;
      return onSubmit({ reason, durationMinutes });
    },
  });
}