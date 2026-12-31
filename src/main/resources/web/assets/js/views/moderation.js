import { api } from '../api.js';
import { escapeHtml, setButtonBusy, toast } from '../dom.js';
import { formatDateTime, relativeTime } from '../format.js';
import { icon } from '../icons.js';
import { openDialog } from '../modal.js';
import {
  auditActionLabel,
  auditDetailLines,
  can,
  canRevokePunishment,
  MODERATION_PERMISSIONS,
  punishmentEmpty,
  punishmentRow,
} from './moderation-ui.js';

const PAGE_SIZE = 20;

function whitelistSwitch(enabled, allowed) {
  const disabled = allowed ? '' : 'disabled';
  const title = allowed ? '' : 'title="You cannot change the whitelist."';
  const text = enabled
    ? '<strong>Whitelist enabled</strong><span>Only whitelisted players can join.</span>'
    : '<strong>Whitelist disabled</strong><span>Anyone can join this server.</span>';
  return `<label class="switch" ${title}>
    <input type="checkbox" role="switch" data-action="toggle-whitelist" ${enabled ? 'checked' : ''} ${disabled}>
    <span class="switch__track" aria-hidden="true"><span class="switch__thumb"></span></span>
    <span class="switch__text">${text}</span>
  </label>`;
}

function auditRow(entry) {
  const target = entry.targetUuid
    ? `<a href="/players/${encodeURIComponent(entry.targetUuid)}" data-link>${escapeHtml(entry.targetName || entry.targetUuid)}</a>`
    : '<span class="audit__no-target">server</span>';
  const details = auditDetailLines(entry.detail);
  return `<div class="audit-row">
    <span class="audit-row__dot" aria-hidden="true"></span>
    <div class="audit-row__main">
      <div class="audit-row__title">
        <strong>${escapeHtml(auditActionLabel(entry.action))}</strong>
        <span class="audit-row__actor">by ${escapeHtml(entry.actorName)}</span>
      </div>
      <div class="audit-row__meta">
        <time datetime="${new Date(entry.createdAt).toISOString()}" title="${escapeHtml(formatDateTime(entry.createdAt))}">${escapeHtml(relativeTime(entry.createdAt))}</time>
        <span class="audit-row__target">→ ${target}</span>
        ${details.length ? `<span class="audit-row__detail">${escapeHtml(details.join(' · '))}</span>` : ''}
      </div>
    </div>
  </div>`;
}

function auditPagination(page) {
  if (page.totalPages <= 1) {
    return '';
  }
  return `<footer class="panel__footer audit-pager">
    <button type="button" class="btn btn--ghost btn--sm" data-action="audit-prev" ${page.page <= 1 ? 'disabled' : ''}>
      ${icon('chevron-left', 14)}<span>Previous</span>
    </button>
    <span class="audit-pager__label">Page ${page.page} of ${page.totalPages} · ${page.total} entries</span>
    <button type="button" class="btn btn--ghost btn--sm" data-action="audit-next" ${page.page >= page.totalPages ? 'disabled' : ''}>
      <span>Next</span>${icon('chevron-right', 14)}
    </button>
  </footer>`;
}

export function mountModeration(root, ctx) {
  const account = ctx.state.session?.account;
  const canWhitelist = can(account, MODERATION_PERMISSIONS.whitelist);
  const canRevoke = canRevokePunishment(account);

  let disposed = false;
  let active = [];
  let auditPage = null;
  let auditPageNumber = 1;
  let loading = true;
  let error = null;

  root.innerHTML = `
    <div class="page-head">
      <div>
        <span class="eyebrow">Staff</span>
        <h1>Moderation</h1>
        <p>Active punishments, the audit trail and the server whitelist.</p>
      </div>
    </div>

    <section class="panel moderation-head" aria-label="Whitelist">
      <div class="moderation-head__text">
        <h2 class="panel__title">Server whitelist</h2>
        <p class="panel__subtitle">When enabled, only whitelisted players can join this server.</p>
      </div>
      <div id="whitelist-slot">${whitelistSwitch(false, canWhitelist)}</div>
    </section>

    <div class="moderation-grid">
      <section class="panel" aria-labelledby="active-punishments-heading">
        <header class="panel__header">
          <div>
            <h2 class="panel__title" id="active-punishments-heading">Active punishments</h2>
            <p class="panel__subtitle">Bans, mutes and warnings currently in effect.</p>
          </div>
          <button type="button" class="btn btn--ghost btn--sm" data-action="refresh">${icon('refresh', 14)}<span>Refresh</span></button>
        </header>
        <div class="punishment-list" id="active-list"></div>
      </section>

      <section class="panel" aria-labelledby="audit-heading">
        <header class="panel__header">
          <div>
            <h2 class="panel__title" id="audit-heading">Audit log</h2>
            <p class="panel__subtitle">Every moderation action taken through this panel.</p>
          </div>
          <div class="audit-export">
            <button type="button" class="btn btn--secondary btn--sm" data-action="export-audit" data-format="csv"
                    title="Download the audit log as CSV">${icon('download', 14)}<span>CSV</span></button>
            <button type="button" class="btn btn--secondary btn--sm" data-action="export-audit" data-format="json"
                    title="Download the audit log as JSON">${icon('download', 14)}<span>JSON</span></button>
          </div>
        </header>
        <div class="audit-list" id="audit-list"></div>
        <div id="audit-pager"></div>
      </section>
    </div>
  `;

  const activeList = root.querySelector('#active-list');
  const auditList = root.querySelector('#audit-list');
  const auditPager = root.querySelector('#audit-pager');
  const whitelistSlot = root.querySelector('#whitelist-slot');
  const refreshButton = root.querySelector('[data-action="refresh"]');

  const renderActive = () => {
    if (error && active.length === 0) {
      activeList.innerHTML = `<div class="empty-mini empty-mini--error">
        <span class="empty-mini__icon">${icon('alert', 17)}</span>
        <span>${escapeHtml(error)}</span>
      </div>`;
      return;
    }
    if (active.length === 0) {
      activeList.innerHTML = punishmentEmpty('No active punishments. The server is behaving itself.');
      return;
    }
    activeList.innerHTML = active
      .map((punishment) => punishmentRow(punishment, { showTarget: true, revoke: canRevoke }))
      .join('');
  };

  const renderAudit = () => {
    if (!auditPage) {
      return;
    }
    auditList.innerHTML = auditPage.items.length
      ? auditPage.items.map(auditRow).join('')
      : `<div class="empty-mini">
          <span class="empty-mini__icon">${icon('inbox', 17)}</span>
          <span>No moderation actions recorded yet.</span>
        </div>`;
    auditPager.innerHTML = auditPagination(auditPage);
  };

  const renderWhitelist = () => {
    const enabled = Boolean(ctx.state.status?.whitelist);
    whitelistSlot.innerHTML = whitelistSwitch(enabled, canWhitelist);
  };

  const loadActive = async () => {
    try {
      active = await api.activePunishments();
      error = null;
    } catch (err) {
      if (err.status !== 401) {
        error = err.message;
      }
    }
    if (!disposed) {
      renderActive();
    }
  };

  const loadAudit = async (page = auditPageNumber) => {
    auditPageNumber = page;
    try {
      auditPage = await api.audit({ page, pageSize: PAGE_SIZE });
    } catch (err) {
      if (err.status === 401) {
        return;
      }
      toast(err.message, 'danger');
      return;
    }
    if (!disposed) {
      renderAudit();
    }
  };

  const load = async ({ quiet = false } = {}) => {
    if (!quiet) {
      loading = true;
      activeList.innerHTML = '<div class="skeleton skeleton--line" style="width: 70%; height: 14px"></div>';
      auditList.innerHTML = '<div class="skeleton skeleton--line" style="width: 80%; height: 14px"></div>';
    } else {
      setButtonBusy(refreshButton, true, '');
    }
    renderWhitelist();
    await Promise.all([loadActive(), loadAudit()]);
    if (!disposed) {
      loading = false;
      setButtonBusy(refreshButton, false);
    }
  };

  const confirmRevoke = (button) => {
    const id = Number(button.dataset.id);
    const name = button.dataset.name || 'this punishment';
    openDialog({
      title: 'Revoke punishment',
      subtitle: `This lifts the punishment for ${name} immediately.`,
      confirmLabel: 'Revoke',
      bodyHtml: `<p class="modal-paragraph">The punishment stays in the history marked as revoked, and the player can act again right away.</p>`,
      onSubmit: async () => {
        try {
          await api.revokePunishment(id);
          toast('Punishment revoked.', 'success');
          await load({ quiet: true });
          return false;
        } catch (err) {
          if (err.status !== 401) {
            toast(err.message, 'danger');
          }
          return true;
        }
      },
    });
  };

  const onClick = async (event) => {
    const action = event.target.closest('[data-action]');
    if (!action) {
      return;
    }
    const name = action.dataset.action;
    if (name === 'export-audit') {
      window.location.href = api.auditExportUrl({ format: action.dataset.format || 'csv' });
    } else if (name === 'refresh') {
      load({ quiet: true });
    } else if (name === 'revoke-punishment') {
      confirmRevoke(action);
    } else if (name === 'audit-prev') {
      loadAudit(Math.max(1, auditPageNumber - 1));
    } else if (name === 'audit-next') {
      loadAudit(auditPageNumber + 1);
    } else if (name === 'toggle-whitelist') {
      const enabled = action.checked;
      action.disabled = true;
      try {
        await api.setWhitelistEnabled(enabled);
        toast(enabled ? 'Whitelist enabled.' : 'Whitelist disabled.', 'success');
        ctx.optimisticStatus({ whitelist: enabled });
      } catch (err) {
        action.checked = !enabled;
        if (err.status !== 401) {
          toast(err.message, 'danger');
        }
      } finally {
        action.disabled = !canWhitelist;
      }
    }
  };

  const onStatus = () => {
    if (!disposed) {
      renderWhitelist();
    }
  };

  root.addEventListener('click', onClick);
  window.addEventListener('pm:status', onStatus);
  const pollTimer = window.setInterval(() => {
    if (document.visibilityState === 'visible' && !loading) {
      load({ quiet: true });
    }
  }, 30000);

  ctx.setTitle('Moderation');
  load();

  return () => {
    disposed = true;
    window.clearInterval(pollTimer);
    root.removeEventListener('click', onClick);
    window.removeEventListener('pm:status', onStatus);
  };
}