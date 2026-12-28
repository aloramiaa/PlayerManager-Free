import { api } from '../api.js';
import { escapeHtml } from '../dom.js';
import { formatDateTime, formatNumber, formatPlaytime, pingQuality, relativeTime, shortUuid } from '../format.js';
import { icon } from '../icons.js';

const FILTERS = [
  { id: 'all', label: 'All' },
  { id: 'online', label: 'Online' },
  { id: 'offline', label: 'Offline' },
  { id: 'banned', label: 'Banned' },
  { id: 'whitelisted', label: 'Whitelisted' },
  { id: 'operators', label: 'Operators' },
];

const PAGE_SIZE = 20;

function flagsHtml(player) {
  const pills = [];
  if (player.online) {
    pills.push('<span class="pill pill--online"><span class="pill__dot"></span>Online</span>');
  } else {
    pills.push('<span class="pill pill--neutral"><span class="pill__dot"></span>Offline</span>');
  }
  if (player.op) {
    pills.push(`<span class="pill pill--op">${icon('crown', 12)} OP</span>`);
  }
  if (player.whitelisted) {
    pills.push(`<span class="pill pill--whitelisted">${icon('star', 12)} Whitelisted</span>`);
  }
  if (player.banned) {
    pills.push(`<span class="pill pill--banned">${icon('ban', 12)} Banned</span>`);
  }
  return pills.join('');
}

function lastSeenHtml(player) {
  if (player.online) {
    return '<span class="last-seen last-seen--online">Online now</span>';
  }
  if (!player.lastSeen) {
    return '<span class="cell-muted">Never</span>';
  }
  return `<time datetime="${new Date(player.lastSeen).toISOString()}" title="${escapeHtml(formatDateTime(player.lastSeen))}">${escapeHtml(relativeTime(player.lastSeen))}</time>`;
}

function pingHtml(player) {
  if (!player.online || player.ping == null) {
    return '<span class="cell-muted">—</span>';
  }
  const quality = pingQuality(player.ping);
  return `<span class="ping tone-${quality.tone}">${icon('signal', 15)} ${formatNumber(player.ping)} ms</span>`;
}

function rowHtml(player) {
  const uuid = encodeURIComponent(player.uuid);
  return `<tr data-href="/players/${uuid}">
    <td class="cell-player">
      <div class="player-cell">
        <img class="head-img" src="/api/players/${uuid}/head" alt="" width="38" height="38" loading="lazy">
        <div class="player-cell__text">
          <a class="player-link" href="/players/${uuid}" data-link>${escapeHtml(player.name)}</a>
          <span class="player-uuid" title="${escapeHtml(player.uuid)}">${escapeHtml(shortUuid(player.uuid))}</span>
        </div>
      </div>
    </td>
    <td class="cell-status" data-label="Status"><div class="pill-group">${flagsHtml(player)}</div></td>
    <td class="cell-ping" data-label="Ping">${pingHtml(player)}</td>
    <td class="cell-playtime" data-label="Playtime">${formatPlaytime(player.playtimeSeconds)}</td>
    <td class="cell-lastseen" data-label="Last seen">${lastSeenHtml(player)}</td>
    <td class="cell-action" aria-hidden="true">${icon('chevron-right', 17)}</td>
  </tr>`;
}

function skeletonHtml() {
  return `<div class="table-skeleton" aria-hidden="true">
    ${[0, 1, 2, 3, 4, 5].map(() => `<div class="table-skeleton__row">
      <span class="skeleton skeleton--head"></span>
      <span class="skeleton skeleton--line" style="width: 118px; height: 24px; border-radius: 999px"></span>
      <span class="skeleton skeleton--line" style="width: 62px"></span>
      <span class="skeleton skeleton--line" style="width: 52px"></span>
      <span class="skeleton skeleton--line" style="width: 82px"></span>
    </div>`).join('')}
  </div>`;
}

export function mountPlayers(root, ctx) {
  const query = ctx.query();
  const requestedFilter = query.get('filter');
  const state = {
    filter: FILTERS.some((filter) => filter.id === requestedFilter) ? requestedFilter : 'all',
    q: (query.get('q') || '').trim().slice(0, 64),
    page: Math.max(1, Number.parseInt(query.get('page') || '1', 10) || 1),
    data: null,
    loading: true,
    refreshing: false,
    error: null,
  };

  let disposed = false;
  let requestId = 0;
  let searchTimer = null;
  let eventTimer = null;

  root.innerHTML = `
    <div class="page-head">
      <div>
        <span class="eyebrow">Directory</span>
        <h1>Players</h1>
        <p>Search, filter and open any player profile.</p>
      </div>
    </div>
    <section class="panel toolbar-panel" aria-label="Player filters and search">
      <div class="filter-tabs" id="filter-tabs" role="tablist" aria-label="Filter players">
        ${FILTERS.map((filter) => `<button type="button" class="filter-tab" role="tab" data-filter="${filter.id}" aria-selected="false" tabindex="-1">
          <span class="filter-tab__label">${filter.label}</span>
          <span class="filter-tab__count">—</span>
        </button>`).join('')}
      </div>
      <div class="search-field" role="search">
        <span class="search-field__icon">${icon('search', 17)}</span>
        <input id="player-search" type="search" placeholder="Search by name or UUID…" autocomplete="off" spellcheck="false" maxlength="64" aria-label="Search players by name or UUID" value="${escapeHtml(state.q)}">
        <button type="button" id="search-clear" class="search-field__clear" aria-label="Clear search" ${state.q ? '' : 'hidden'}>${icon('x', 15)}</button>
      </div>
    </section>
    <section class="panel table-panel" aria-label="Player results">
      <div id="players-results"></div>
    </section>
  `;

  const tabs = root.querySelector('#filter-tabs');
  const results = root.querySelector('#players-results');
  const searchInput = root.querySelector('#player-search');
  const searchClear = root.querySelector('#search-clear');

  const syncUrl = () => {
    const params = {};
    if (state.filter !== 'all') {
      params.filter = state.filter;
    }
    if (state.q) {
      params.q = state.q;
    }
    if (state.page > 1) {
      params.page = String(state.page);
    }
    ctx.setQuery(params);
    ctx.rememberPlayersUrl(`${window.location.pathname}${window.location.search}`);
  };

  const updateTabs = () => {
    const counts = state.data?.counts;
    tabs.querySelectorAll('[data-filter]').forEach((button) => {
      const id = button.dataset.filter;
      const active = id === state.filter;
      button.classList.toggle('is-active', active);
      button.setAttribute('aria-selected', String(active));
      button.tabIndex = active ? 0 : -1;
      const count = button.querySelector('.filter-tab__count');
      count.textContent = counts ? formatNumber(counts[id] ?? 0) : '—';
    });
  };

  const renderResults = () => {
    if (disposed) {
      return;
    }
    if (state.loading) {
      results.innerHTML = skeletonHtml();
      return;
    }
    if (state.error && !state.data) {
      results.innerHTML = `<div class="empty-state">
        <span class="empty-state__icon empty-state__icon--danger">${icon('alert', 22)}</span>
        <h3>Could not load players</h3>
        <p>${escapeHtml(state.error)}</p>
        <button type="button" class="btn btn--secondary btn--sm" data-action="retry">${icon('refresh', 15)} Try again</button>
      </div>`;
      return;
    }
    const data = state.data;
    if (!data) {
      return;
    }
    if (data.items.length === 0) {
      const filtered = state.q || state.filter !== 'all';
      results.innerHTML = `<div class="empty-state">
        <span class="empty-state__icon">${icon('search', 22)}</span>
        <h3>No players found</h3>
        <p>${filtered ? 'Try a different search or filter.' : 'Players will appear here once they join the server.'}</p>
        ${filtered ? `<button type="button" class="btn btn--secondary btn--sm" data-action="clear-filters">${icon('x', 15)} Clear filters</button>` : ''}
      </div>`;
      return;
    }

    const from = (data.page - 1) * data.pageSize + 1;
    const to = Math.min(data.page * data.pageSize, data.total);
    results.innerHTML = `
      <div class="table-wrap${state.refreshing ? ' is-refreshing' : ''}">
        <table class="data-table">
          <thead>
            <tr>
              <th scope="col">Player</th>
              <th scope="col">Status</th>
              <th scope="col">Ping</th>
              <th scope="col">Playtime</th>
              <th scope="col">Last seen</th>
              <th scope="col"><span class="sr-only">Open profile</span></th>
            </tr>
          </thead>
          <tbody>${data.items.map(rowHtml).join('')}</tbody>
        </table>
      </div>
      <footer class="pagination">
        <span class="pagination__info" aria-live="polite">Showing ${formatNumber(from)}–${formatNumber(to)} of ${formatNumber(data.total)} ${data.total === 1 ? 'player' : 'players'}</span>
        <div class="pagination__controls">
          <button type="button" class="btn btn--secondary btn--sm" data-page="${data.page - 1}" ${data.page <= 1 ? 'disabled' : ''}>${icon('chevron-left', 16)} Previous</button>
          <span class="pagination__page">Page ${formatNumber(data.page)} of ${formatNumber(data.totalPages)}</span>
          <button type="button" class="btn btn--secondary btn--sm" data-page="${data.page + 1}" ${data.page >= data.totalPages ? 'disabled' : ''}>Next ${icon('chevron-right', 16)}</button>
        </div>
      </footer>
    `;
  };

  const load = async ({ quiet = false } = {}) => {
    const request = ++requestId;
    state.error = null;
    if (quiet && state.data) {
      state.refreshing = true;
    } else {
      state.loading = true;
      state.refreshing = false;
    }
    updateTabs();
    renderResults();

    try {
      const data = await api.players({ filter: state.filter, q: state.q, page: state.page, pageSize: PAGE_SIZE });
      if (request !== requestId || disposed) {
        return;
      }
      state.data = data;
      state.loading = false;
      state.refreshing = false;
      state.error = null;
      if (data.page !== state.page) {
        state.page = data.page;
        syncUrl();
      }
      updateTabs();
      renderResults();
    } catch (error) {
      if (request !== requestId || disposed) {
        return;
      }
      state.loading = false;
      state.refreshing = false;
      if (error.status === 401) {
        return;
      }
      state.error = error.message;
      if (!quiet || !state.data) {
        renderResults();
      }
    }
  };

  const applyFilter = (filter) => {
    if (filter === state.filter) {
      return;
    }
    state.filter = filter;
    state.page = 1;
    syncUrl();
    updateTabs();
    load();
  };

  const resetFilters = () => {
    state.filter = 'all';
    state.q = '';
    state.page = 1;
    searchInput.value = '';
    searchClear.hidden = true;
    syncUrl();
    updateTabs();
    load();
  };

  const onTabsClick = (event) => {
    const button = event.target.closest('[data-filter]');
    if (button) {
      applyFilter(button.dataset.filter);
    }
  };

  const onTabsKeyDown = (event) => {
    if (!['ArrowRight', 'ArrowLeft', 'Home', 'End'].includes(event.key)) {
      return;
    }
    const buttons = [...tabs.querySelectorAll('[data-filter]')];
    let index = buttons.indexOf(document.activeElement);
    if (index === -1) {
      return;
    }
    event.preventDefault();
    if (event.key === 'ArrowRight') {
      index = (index + 1) % buttons.length;
    } else if (event.key === 'ArrowLeft') {
      index = (index - 1 + buttons.length) % buttons.length;
    } else if (event.key === 'Home') {
      index = 0;
    } else {
      index = buttons.length - 1;
    }
    buttons[index].focus();
    applyFilter(buttons[index].dataset.filter);
  };

  const queueSearch = () => {
    window.clearTimeout(searchTimer);
    searchTimer = window.setTimeout(() => {
      const next = searchInput.value.trim();
      if (next === state.q) {
        return;
      }
      state.q = next;
      state.page = 1;
      syncUrl();
      load();
    }, 280);
  };

  const onSearchInput = () => {
    searchClear.hidden = searchInput.value.length === 0;
    queueSearch();
  };

  const onSearchClear = () => {
    window.clearTimeout(searchTimer);
    searchInput.value = '';
    searchClear.hidden = true;
    if (!state.q) {
      return;
    }
    state.q = '';
    state.page = 1;
    syncUrl();
    load();
    searchInput.focus();
  };

  const onResultsClick = (event) => {
    const pageButton = event.target.closest('[data-page]');
    if (pageButton) {
      if (pageButton.disabled) {
        return;
      }
      const nextPage = Number(pageButton.dataset.page);
      if (!Number.isFinite(nextPage) || nextPage < 1) {
        return;
      }
      state.page = nextPage;
      syncUrl();
      load();
      root.querySelector('.table-panel')?.scrollIntoView({ block: 'start', behavior: 'smooth' });
      return;
    }
    const action = event.target.closest('[data-action]');
    if (action) {
      if (action.dataset.action === 'retry') {
        load();
      } else if (action.dataset.action === 'clear-filters') {
        resetFilters();
      }
      return;
    }
    if (event.target.closest('a, button')) {
      return;
    }
    const row = event.target.closest('tr[data-href]');
    if (row) {
      ctx.navigate(row.dataset.href);
    }
  };

  const onPlayersEvent = () => {
    window.clearTimeout(eventTimer);
    eventTimer = window.setTimeout(() => load({ quiet: true }), 400);
  };

  tabs.addEventListener('click', onTabsClick);
  tabs.addEventListener('keydown', onTabsKeyDown);
  searchInput.addEventListener('input', onSearchInput);
  searchClear.addEventListener('click', onSearchClear);
  results.addEventListener('click', onResultsClick);
  window.addEventListener('pm:players', onPlayersEvent);

  updateTabs();
  syncUrl();
  load();

  return () => {
    disposed = true;
    window.clearTimeout(searchTimer);
    window.clearTimeout(eventTimer);
    tabs.removeEventListener('click', onTabsClick);
    tabs.removeEventListener('keydown', onTabsKeyDown);
    searchInput.removeEventListener('input', onSearchInput);
    searchClear.removeEventListener('click', onSearchClear);
    results.removeEventListener('click', onResultsClick);
    window.removeEventListener('pm:players', onPlayersEvent);
  };
}
