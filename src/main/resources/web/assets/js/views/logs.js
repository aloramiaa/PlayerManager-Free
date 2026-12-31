import { api } from '../api.js';
import { escapeHtml, toast } from '../dom.js';
import { formatDateTime, relativeTime, formatNumber } from '../format.js';
import { icon } from '../icons.js';
import { can } from './moderation-ui.js';

const LOGS_VIEW = 'playermanager.logs.view';
const DEFAULT_HOURS = 24;
const HOURS_OPTIONS = [
  { value: 1, label: 'Last hour' },
  { value: 6, label: 'Last 6 hours' },
  { value: 24, label: 'Last 24 hours' },
  { value: 72, label: 'Last 3 days' },
  { value: 168, label: 'Last 7 days' },
];

export function mountLogs(root, ctx) {
  const account = ctx.state.session?.account;
  const canView = can(account, LOGS_VIEW);
  const query = ctx.query();

  const state = {
    type: (query.get('type') || 'blocks').trim().toLowerCase(),
    player: (query.get('player') || '').trim(),
    hours: Number.parseInt(query.get('hours') || String(DEFAULT_HOURS), 10) || DEFAULT_HOURS,
    page: Math.max(1, Number.parseInt(query.get('page') || '1', 10) || 1),
    status: null,
    data: null,
    loading: true,
    error: null,
  };
  if (state.hours < 1 || state.hours > 168) {
    state.hours = DEFAULT_HOURS;
  }

  let disposed = false;
  let requestId = 0;
  let searchTimer = null;

  root.innerHTML = `
    <div class="page-head">
      <div>
        <span class="eyebrow">Operations</span>
        <h1>Logs</h1>
        <p id="logs-subtitle">CoreProtect activity across your server — who broke what, said what, and ran what.</p>
      </div>
      <div class="page-head__actions">
        <button type="button" class="btn btn--secondary btn--sm" data-action="refresh" id="logs-refresh" aria-label="Refresh logs">${icon('refresh', 15)}<span>Refresh</span></button>
        <a class="btn btn--secondary btn--sm" data-export href="#" id="logs-export" aria-label="Download CSV export">${icon('download', 15)}<span>Export CSV</span></a>
      </div>
    </div>

    <section class="panel toolbar-panel" aria-label="Log filters">
      <div class="filter-tabs" id="logs-types" role="tablist" aria-label="Log type"></div>
      <div class="logs-toolbar__trailing">
        <div class="search-field" role="search">
          <span class="search-field__icon">${icon('search', 16)}</span>
          <input id="logs-player" type="search" placeholder="Filter by exact player name…" autocomplete="off" spellcheck="false" maxlength="32" aria-label="Filter by exact player name" value="${escapeHtml(state.player)}">
          <button type="button" id="logs-player-clear" class="search-field__clear" aria-label="Clear player filter" ${state.player ? '' : 'hidden'}>${icon('x', 14)}</button>
        </div>
        <select id="logs-hours" class="input input--sm" aria-label="Time window">
          ${HOURS_OPTIONS.map((option) => `<option value="${option.value}" ${option.value === state.hours ? 'selected' : ''}>${option.label}</option>`).join('')}
        </select>
      </div>
    </section>

    <section class="panel table-panel" aria-label="Log entries">
      <div id="logs-results"></div>
    </section>
  `;

  const typeTabs = root.querySelector('#logs-types');
  const results = root.querySelector('#logs-results');
  const playerInput = root.querySelector('#logs-player');
  const playerClear = root.querySelector('#logs-player-clear');
  const hoursSelect = root.querySelector('#logs-hours');
  const exportLink = root.querySelector('#logs-export');
  const refreshButton = root.querySelector('#logs-refresh');

  const syncUrl = () => ctx.setQuery({
    type: state.type !== 'blocks' ? state.type : '',
    player: state.player,
    hours: state.hours !== DEFAULT_HOURS ? state.hours : '',
    page: state.page > 1 ? state.page : '',
  });

  const updateExportHref = () => {
    if (exportLink) {
      exportLink.href = api.logsExportUrl({ type: state.type, player: state.player, hours: state.hours });
    }
  };

  const visibleTypes = () => (state.status?.types || []).filter((type) => type.visible);

  const renderTypeTabs = () => {
    if (!typeTabs) {
      return;
    }
    const visible = visibleTypes();
    if (!visible.length) {
      typeTabs.innerHTML = '';
      return;
    }
    typeTabs.innerHTML = visible.map((type) => `
      <button type="button" class="filter-tab${state.type === type.id ? ' is-active' : ''}" role="tab" aria-selected="${state.type === type.id ? 'true' : 'false'}" data-type="${escapeHtml(type.id)}">
        <span class="filter-tab__label">${escapeHtml(type.label)}</span>${type.sensitive ? `<span class="chip chip--sm chip--muted" style="margin-left:2px">${icon('key', 10)}</span>` : ''}
      </button>
    `).join('');
  };

  const unavailableState = (title, body, actionHtml = '') => `
    <div class="empty-state">
      <span class="empty-state__icon">${icon('server', 26)}</span>
      <h3>${escapeHtml(title)}</h3>
      <p>${body}</p>
      ${actionHtml}
    </div>
  `;

  const renderResults = () => {
    if (!results) {
      return;
    }

    if (!canView && account && !account.permissions?.includes('*')) {
      results.innerHTML = `
        <div class="empty-state">
          <span class="empty-state__icon">${icon('lock', 26)}</span>
          <h3>Access required</h3>
          <p>You need the <code>${LOGS_VIEW}</code> permission to view player logs.</p>
        </div>`;
      return;
    }

    if (state.loading && !state.data) {
      results.innerHTML = '<div class="skeleton-list"><div class="skeleton skeleton--line"></div><div class="skeleton skeleton--line"></div><div class="skeleton skeleton--line"></div><div class="skeleton skeleton--line"></div></div>';
      return;
    }

    if (state.available === false) {
      results.innerHTML = unavailableState(
        'CoreProtect is not active',
        'Player Logs reads the database of <a href="https://modrinth.com/plugin/coreprotect" rel="noopener noreferrer" target="_blank">CoreProtect</a> — install it (v24+), restart the server, and this page fills in with block, container, item, kill, command, chat and session logs.',
        '<a class="btn btn--secondary btn--sm" href="https://github.com/aloramiaa/PlayerManager-Free/blob/main/docs/LOGS.md" target="_blank" rel="noopener noreferrer">' + icon('info', 14) + '<span>Read the setup guide</span></a>'
      );
      return;
    }

    if (state.error && !state.data) {
      results.innerHTML = `
        <div class="empty-state">
          <span class="empty-state__icon">${icon('alert', 26)}</span>
          <h3>Could not load logs</h3>
          <p>${escapeHtml(state.error)}</p>
          <button type="button" class="btn btn--secondary btn--sm" data-action="retry">${icon('refresh', 14)}<span>Try again</span></button>
        </div>`;
      return;
    }

    const data = state.data;
    if (!data) {
      return;
    }
    if (!data.items.length) {
      results.innerHTML = `
        <div class="empty-state">
          <span class="empty-state__icon">${icon('search', 26)}</span>
          <h3>No entries</h3>
          <p>Nothing logged for <strong>${escapeHtml(state.type)}</strong> in the last ${escapeHtml(String(state.hours))} hour${state.hours === 1 ? '' : 's'}${state.player ? ` for <strong>${escapeHtml(state.player)}</strong>` : ''}.</p>
        </div>`;
      return;
    }

    const rows = data.items.map((entry) => {
      const coords = entry.world ? `<code class="coord">${escapeHtml(entry.world)} ${entry.x}, ${entry.y}, ${entry.z}</code>` : '<span class="cell-muted">—</span>';
      const detail = entry.detail ? escapeHtml(entry.detail) : '<span class="cell-muted">—</span>';
      return `
        <tr>
          <td data-label="When" title="${escapeHtml(formatDateTime(entry.time) || '')}"><span class="cell-muted">${escapeHtml(relativeTime(entry.time) || '')}</span></td>
          <td data-label="Player"><span class="player-cell"><span class="player-cell__text"><span class="player-link">${escapeHtml(entry.player || '?')}</span></span></span></td>
          <td data-label="Action"><span class="pill pill--neutral">${escapeHtml(entry.action)}</span></td>
          <td data-label="Position">${coords}</td>
          <td data-label="Detail" class="cell-detail">${detail}</td>
          <td data-label="Rollback">${entry.rolledBack ? '<span class="pill pill--warning">Rolled back</span>' : '<span class="cell-muted">—</span>'}</td>
        </tr>`;
    }).join('');

    results.innerHTML = `
      <div class="table-wrap${state.loading ? ' is-refreshing' : ''}">
        <table class="data-table logs-table">
          <thead>
            <tr><th scope="col">When</th><th scope="col">Player</th><th scope="col">Action</th><th scope="col">Position</th><th scope="col">Detail</th><th scope="col">Rollback</th></tr>
          </thead>
          <tbody>${rows}</tbody>
        </table>
      </div>
      <footer class="pagination">
        <span class="pagination__info" aria-live="polite">${formatNumber(data.items.length)} ${data.items.length === 1 ? 'entry' : 'entries'} · last ${escapeHtml(String(state.hours))}h${state.player ? ` · <strong>${escapeHtml(state.player)}</strong>` : ''}</span>
        <div class="pagination__controls">
          <button type="button" class="btn btn--secondary btn--sm" data-page="${data.page - 1}" ${data.page <= 1 ? 'disabled' : ''}>${icon('chevron-left', 15)} Previous</button>
          <span class="pagination__page">Page ${formatNumber(data.page)}</span>
          <button type="button" class="btn btn--secondary btn--sm" data-page="${data.page + 1}" ${data.hasMore ? '' : 'disabled'}>Next ${icon('chevron-right', 15)}</button>
        </div>
      </footer>
    `;
  };

  const load = async ({ quiet = false } = {}) => {
    const request = ++requestId;
    state.error = null;
    if (!quiet) {
      state.loading = true;
    }
    renderResults();
    try {
      if (!state.status) {
        const status = await api.logsStatus();
        if (disposed || request !== requestId) return;
        state.status = status;
        const visible = visibleTypes();
        if (visible.length && !visible.some((type) => type.id === state.type)) {
          state.type = visible[0].id;
        }
        renderTypeTabs();
        if (status && status.available === false) {
          state.available = false;
          state.data = null;
          state.loading = false;
          updateExportHref();
          renderResults();
          return;
        }
      }
      const data = await api.logs({ type: state.type, player: state.player, hours: state.hours, page: state.page });
      if (disposed || request !== requestId) return;
      state.data = data;
      state.available = data?.available !== false;
      state.loading = false;
      syncUrl();
      updateExportHref();
      renderResults();
    } catch (error) {
      if (disposed || request !== requestId) return;
      state.error = error?.message || 'Could not load logs.';
      state.loading = false;
      renderResults();
    }
  };

  // Events
  typeTabs?.addEventListener('click', (event) => {
    const button = event.target.closest('[data-type]');
    if (!button) return;
    const type = button.getAttribute('data-type');
    if (type && type !== state.type) {
      state.type = type;
      state.page = 1;
      renderTypeTabs();
      load();
    }
  });

  playerInput?.addEventListener('input', () => {
    window.clearTimeout(searchTimer);
    searchTimer = window.setTimeout(() => {
      state.player = playerInput.value.trim();
      state.page = 1;
      if (playerClear) {
        playerClear.hidden = !state.player;
      }
      load();
    }, 350);
  });

  playerClear?.addEventListener('click', () => {
    playerInput.value = '';
    playerClear.hidden = true;
    state.player = '';
    state.page = 1;
    load();
  });

  hoursSelect?.addEventListener('change', () => {
    state.hours = Number.parseInt(hoursSelect.value, 10) || DEFAULT_HOURS;
    state.page = 1;
    load();
  });

  refreshButton?.addEventListener('click', () => load({ quiet: true }));

  results?.addEventListener('click', (event) => {
    const retry = event.target.closest('[data-action="retry"]');
    if (retry) {
      load();
      return;
    }
    const pageButton = event.target.closest('[data-page]');
    if (pageButton && !pageButton.disabled) {
      const next = Number.parseInt(pageButton.getAttribute('data-page'), 10);
      if (Number.isFinite(next) && next >= 1) {
        state.page = next;
        load();
      }
    }
  });

  renderTypeTabs();
  updateExportHref();
  load();

  return () => {
    disposed = true;
    window.clearTimeout(searchTimer);
  };
}
