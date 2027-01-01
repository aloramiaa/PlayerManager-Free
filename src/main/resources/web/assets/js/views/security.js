import { api } from '../api.js';
import { escapeHtml, toast } from '../dom.js';
import { formatDateTime, relativeTime } from '../format.js';
import { icon } from '../icons.js';
import { openDialog } from '../modal.js';

/**
 * Owner-only security surface: live panel sessions (revocable) and the tail
 * of failed sign-ins from the audit log.
 */
export function mountSecurity(root, ctx) {
  const account = ctx.state.session?.account;
  const isOwner = (account?.permissions || []).includes('*');

  root.innerHTML = `
    <div class="page-head">
      <div>
        <span class="eyebrow">Owner only</span>
        <h1>Security</h1>
        <p>Active panel sessions and recent failed sign-in attempts.</p>
      </div>
      <div class="page-head__actions">
        <button type="button" class="btn btn--secondary btn--sm" data-action="refresh">
          ${icon('refresh', 14)}<span>Refresh</span>
        </button>
      </div>
    </div>
    <div id="security-body"></div>
  `;

  const body = root.querySelector('#security-body');

  if (!isOwner) {
    body.innerHTML = `<section class="panel empty-panel">
      <span class="empty-state__icon">${icon('lock', 24)}</span>
      <h1>Owner only</h1>
      <p>Session and sign-in details are visible to the owner account only.</p>
      <a class="btn btn--primary" href="/overview" data-link>Back to overview</a>
    </section>`;
    return () => undefined;
  }

  let disposed = false;

  const render = (data, integrations = []) => {
    const sessions = data.sessions || [];
    const failures = data.failures || [];

    const sessionRows = sessions.length ? sessions.map((session) => `
      <div class="security-row${session.isCurrent ? ' security-row--current' : ''}">
        <div class="security-row__main">
          <div class="security-row__head">
            <strong>${escapeHtml(session.displayName || session.username)}</strong>
            <span class="cell-muted">@${escapeHtml(session.username)}</span>
            ${session.isCurrent ? '<span class="pill pill--online pill--sm"><span class="pill__dot"></span>This session</span>' : ''}
          </div>
          <div class="security-row__meta">
            <span title="${escapeHtml(formatDateTime(session.createdAt) || '')}">${icon('clock', 12)} signed in ${escapeHtml(relativeTime(session.createdAt) || '')}</span>
            <span title="${escapeHtml(formatDateTime(session.lastSeenAt) || '')}">${icon('activity', 12)} last seen ${escapeHtml(relativeTime(session.lastSeenAt) || '')}</span>
            <span>${icon('globe', 12)} ${escapeHtml(session.ip || 'unknown')}</span>
            <span>${icon('history', 12)} expires ${escapeHtml(relativeTime(session.expiresAt) || '')}</span>
          </div>
        </div>
        ${session.isCurrent ? '' : `<div class="security-row__actions">
          <button type="button" class="btn btn--danger-soft btn--sm" data-action="revoke-session"
                  data-id="${session.id}" data-name="${escapeHtml(session.displayName || session.username)}">
            ${icon('logout', 13)}<span>Revoke</span>
          </button>
        </div>`}
      </div>`).join('') : `
      <div class="empty-state">
        <span class="empty-state__icon">${icon('check', 22)}</span>
        <h3>No active sessions</h3>
        <p>Every signed-in session appears here while it is alive.</p>
      </div>`;

    const failureRows = failures.length ? failures.map((failure) => `
      <div class="security-row">
        <div class="security-row__main">
          <div class="security-row__head">
            <strong>${escapeHtml(failure.username || 'unknown')}</strong>
            <span class="pill pill--danger pill--sm">failed</span>
          </div>
          <div class="security-row__meta">
            <span title="${escapeHtml(formatDateTime(failure.createdAt) || '')}">${escapeHtml(relativeTime(failure.createdAt) || '')}</span>
            <span>${icon('globe', 12)} ${escapeHtml(failure.ip || 'unknown')}</span>
          </div>
        </div>
      </div>`).join('') : `
      <div class="empty-state">
        <span class="empty-state__icon">${icon('shield-check', 22)}</span>
        <h3>No recent failures</h3>
        <p>Failed sign-in attempts will show up here.</p>
      </div>`;

    const integrationRows = integrations.length ? integrations.map((entry) => `
      <div class="security-row">
        <div class="security-row__main">
          <div class="security-row__head">
            <strong>${escapeHtml(entry.name)}</strong>
            ${entry.available
              ? '<span class="pill pill--online pill--sm"><span class="pill__dot"></span>active</span>'
              : '<span class="pill pill--neutral pill--sm">inactive</span>'}
            ${entry.version ? `<span class="cell-muted">v${escapeHtml(entry.version)}</span>` : ''}
          </div>
          <div class="security-row__meta">
            <span>${icon('info', 12)} ${escapeHtml(entry.feature)}</span>
            ${!entry.available && entry.reason ? `<span>${escapeHtml(entry.reason)}</span>` : ''}
          </div>
        </div>
      </div>`).join('') : `
      <div class="empty-state">
        <span class="empty-state__icon">${icon('info', 22)}</span>
        <h3>No integration data</h3>
        <p>Optional plugin hooks could not be read right now.</p>
      </div>`;

    body.innerHTML = `
      <div class="security-grid">
        <section class="panel" aria-labelledby="sessions-heading">
          <header class="panel__header">
            <div>
              <h2 class="panel__title" id="sessions-heading">Active sessions</h2>
              <p class="panel__subtitle">${sessions.length} live panel login${sessions.length === 1 ? '' : 's'}</p>
            </div>
          </header>
          <div class="security-list">${sessionRows}</div>
        </section>
        <section class="panel" aria-labelledby="failures-heading">
          <header class="panel__header">
            <div>
              <h2 class="panel__title" id="failures-heading">Failed sign-ins</h2>
              <p class="panel__subtitle">Last ${failures.length} attempts (rate-limited)</p>
            </div>
          </header>
          <div class="security-list">${failureRows}</div>
        </section>
      </div>
      <section class="panel" aria-labelledby="integrations-heading">
        <header class="panel__header">
          <div>
            <h2 class="panel__title" id="integrations-heading">Integrations</h2>
            <p class="panel__subtitle">Optional plugin hooks — what the panel can use right now.</p>
          </div>
        </header>
        <div class="security-list">${integrationRows}</div>
      </section>`;
  };

  const load = async () => {
    body.innerHTML = `<div class="skeleton-list">
      <div class="skeleton skeleton--line"></div>
      <div class="skeleton skeleton--line"></div>
      <div class="skeleton skeleton--line"></div>
    </div>`;
    try {
      const [data, integrationData] = await Promise.all([
        api.securityOverview(),
        api.integrations().catch(() => null),
      ]);
      if (disposed) {
        return;
      }
      render(data, integrationData?.integrations || []);
    } catch (error) {
      if (disposed) {
        return;
      }
      body.innerHTML = `<section class="panel empty-state">
        <span class="empty-state__icon empty-state__icon--danger">${icon('alert', 22)}</span>
        <h3>Could not load security data</h3>
        <p>${escapeHtml(error.message)}</p>
        <button type="button" class="btn btn--secondary btn--sm" data-action="refresh">${icon('refresh', 15)} Try again</button>
      </section>`;
    }
  };

  const confirmRevoke = (button) => {
    const id = Number(button.dataset.id);
    const name = button.dataset.name || 'this session';
    openDialog({
      title: 'Revoke session',
      subtitle: `Sign out ${name} immediately.`,
      confirmLabel: 'Revoke',
      danger: true,
      bodyHtml: '<p class="modal-paragraph">Their next panel request will fail and they will be sent back to the sign-in page. Open tabs will reconnect as signed out.</p>',
      onSubmit: async () => {
        try {
          await api.revokeSession(id);
          toast('Session revoked.', 'success');
          await load();
          return false;
        } catch (error) {
          if (error.status !== 401) {
            toast(error.message, 'danger');
          }
          return true;
        }
      },
    });
  };

  root.addEventListener('click', (event) => {
    const target = event.target.closest('[data-action]');
    if (!target) {
      return;
    }
    if (target.dataset.action === 'refresh') {
      load();
    } else if (target.dataset.action === 'revoke-session') {
      confirmRevoke(target);
    }
  });

  load();

  return () => {
    disposed = true;
  };
}