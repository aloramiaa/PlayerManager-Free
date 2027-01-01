import { api, setCsrfToken } from './api.js';
import { escapeHtml, toast } from './dom.js';
import { brandMark, icon } from './icons.js';
import { renderAuth } from './views/auth.js';
import { mountModeration } from './views/moderation.js';
import { mountOverview } from './views/overview.js';
import { mountPlayers } from './views/players.js';
import { mountProfile } from './views/profile.js';
import { mountStats } from './views/stats.js';
import { mountStaff } from './views/staff.js';
import { mountReports } from './views/reports.js';
import { mountLive } from './views/live.js';
import { mountSecurity } from './views/security.js';
import { mountSettings } from './views/settings.js';
import { mountWizard } from './views/wizard.js';
import { mountLogs } from './views/logs.js';

const ITEM_PLACEHOLDER = '/assets/item-placeholder.svg';

// Item icons are extracted at runtime. Until the extraction finishes (or if a
// specific icon is unavailable), swap failed /icons/* images for our own
// placeholder sprite. Error events do not bubble, so listen in capture phase.
document.addEventListener('error', (event) => {
  const target = event.target;
  if (!(target instanceof HTMLImageElement) || target.dataset.fallbackApplied === 'true') {
    return;
  }
  const source = target.getAttribute('src') || '';
  if (source.startsWith('/icons/')) {
    target.dataset.fallbackApplied = 'true';
    target.src = ITEM_PLACEHOLDER;
  }
}, true);

const appRoot = document.getElementById('app');

const NAV_ITEMS = [
  { path: '/overview', label: 'Overview', icon: 'overview' },
  { path: '/players', label: 'Players', icon: 'users' },
  { path: '/moderation', label: 'Moderation', icon: 'shield' },
  { path: '/stats', label: 'Stats', icon: 'chart' },
  { path: '/reports', label: 'Reports', icon: 'flag' },
  { path: '/live', label: 'Live', icon: 'radio' },
  { path: '/logs', label: 'Logs', icon: 'logs' },
  { path: '/staff', label: 'Staff', icon: 'key' },
  { path: '/security', label: 'Security', icon: 'shield-check', ownerOnly: true },
  { path: '/settings', label: 'Settings', icon: 'sliders', ownerOnly: true },
];

const NAV_GROUPS = [
  { label: 'Panel', paths: ['/overview', '/players'] },
  { label: 'Moderation', paths: ['/moderation', '/reports'] },
  { label: 'Operations', paths: ['/stats', '/live', '/logs'] },
  { label: 'Team', paths: ['/staff', '/security', '/settings'] },
];

const TAB_ITEMS = ['/overview', '/players', '/moderation', '/stats'];

function navItemByPath(path) {
  return NAV_ITEMS.find((item) => item.path === path);
}

const ROUTES = [
  { pattern: /^\/overview\/?$/, crumb: 'Overview', title: 'Overview', nav: '/overview', mount: mountOverview },
  { pattern: /^\/players\/?$/, crumb: 'Players', title: 'Players', nav: '/players', mount: mountPlayers },
  { pattern: /^\/players\/([^/]+)\/?$/, crumb: 'Player profile', title: 'Player profile', nav: '/players', keys: ['uuid'], mount: mountProfile },
  { pattern: /^\/moderation\/?$/, crumb: 'Moderation', title: 'Moderation', nav: '/moderation', mount: mountModeration },
  { pattern: /^\/stats\/?$/, crumb: 'Stats', title: 'Stats', nav: '/stats', mount: mountStats },
  { pattern: /^\/reports\/?$/, crumb: 'Reports', title: 'Reports', nav: '/reports', mount: mountReports },
  { pattern: /^\/live\/?$/, crumb: 'Live', title: 'Live Chat & Console', nav: '/live', mount: mountLive },
  { pattern: /^\/logs\/?$/, crumb: 'Logs', title: 'Player Logs', nav: '/logs', mount: mountLogs },
  { pattern: /^\/staff\/?$/, crumb: 'Staff', title: 'Staff Management', nav: '/staff', mount: mountStaff },
  { pattern: /^\/security\/?$/, crumb: 'Security', title: 'Security', nav: '/security', mount: mountSecurity },
  { pattern: /^\/settings\/?$/, crumb: 'Settings', title: 'Settings', nav: '/settings', mount: mountSettings },
];

const state = {
  session: null,
  setupRequired: false,
  wizard: null,
  wizardCleanup: null,
  consoleEnabled: true,
  version: '',
  status: null,
  statusReceivedAt: 0,
  events: null,
  pollTimer: null,
  shellMounted: false,
  routeCleanup: null,
  lastPlayersUrl: '/players',
  liveState: 'connecting',
};

let lastSessionCheck = 0;

function accountInitials(account) {
  const name = (account.displayName || account.username || '?').trim();
  return name.slice(0, 2).toUpperCase();
}

function roleLabel(role) {
  if (!role) {
    return 'Member';
  }
  return role.charAt(0).toUpperCase() + role.slice(1).toLowerCase();
}

function serverLabel() {
  if (!state.status) {
    return 'Paper server';
  }
  return `${state.status.serverName} ${state.status.minecraftVersion}`;
}

function statusSummary() {
  if (!state.status) {
    return { tone: 'good', text: '' };
  }
  const tps = Number(state.status.tps) || 0;
  const tone = tps >= 18 ? 'good' : tps >= 15 ? 'fair' : 'high';
  return { tone, text: `${tps.toFixed(1)} TPS · ${state.status.onlinePlayers}/${state.status.maxPlayers}` };
}

function sidebarNavHtml() {
  const isOwner = (state.session?.account?.permissions || []).includes('*');
  return NAV_GROUPS.map((group) => {
    const items = group.paths.map(navItemByPath).filter((item) => item && (!item.ownerOnly || isOwner));
    return `<span class="nav__heading">${escapeHtml(group.label)}</span>${items.map((item) => `<a class="nav__item" href="${item.path}" data-link data-nav="${item.path}">
      ${icon(item.icon, 18)}<span>${item.label}</span>
    </a>`).join('')}`;
  }).join('');
}

function tabbarHtml() {
  const tabs = TAB_ITEMS.map(navItemByPath).filter(Boolean).map((item) => `<a class="tabbar__item" href="${item.path}" data-link data-nav="${item.path}">
    <span class="tabbar__icon">${icon(item.icon, 20)}</span>
    <span class="tabbar__label">${item.label}</span>
  </a>`).join('');
  return `<nav class="tabbar" aria-label="Primary">
    ${tabs}
    <button type="button" class="tabbar__item" data-action="open-sidebar" aria-controls="sidebar" aria-label="Open full navigation">
      <span class="tabbar__icon">${icon('grid', 20)}</span>
      <span class="tabbar__label">More</span>
    </button>
  </nav>`;
}

function shellHtml() {
  const account = state.session.account;
  const status = statusSummary();
  return `
    <a class="skip-link" href="#view">Skip to content</a>
    <div class="app-shell" id="app-shell">
      <aside class="sidebar" id="sidebar" aria-label="Sidebar">
        <div class="sidebar__top">
          <a class="brand" href="/overview" data-link aria-label="PlayerManager-Free overview">
            ${brandMark(34)}
            <span class="brand__text"><strong>Player Manager</strong><span>by aloramia</span></span>
          </a>
          <button type="button" class="icon-btn sidebar__close" data-action="close-sidebar" aria-label="Close navigation">${icon('x', 19)}</button>
        </div>

        <div class="server-switch">
          <span class="server-switch__dot" aria-hidden="true"></span>
          <div class="server-switch__text">
            <span>Connected server</span>
            <strong id="sidebar-server">${escapeHtml(serverLabel())}</strong>
          </div>
          <span class="chip chip--sm">Paper</span>
        </div>

        <nav class="nav" aria-label="Main navigation">
          ${sidebarNavHtml()}
        </nav>

        <div class="sidebar__footer">
          <div class="account-card">
            <span class="account-avatar" aria-hidden="true">${escapeHtml(accountInitials(account))}</span>
            <div class="account-card__text">
              <strong title="${escapeHtml(account.displayName)}">${escapeHtml(account.displayName)}</strong>
              <span>${escapeHtml(roleLabel(account.role))}</span>
            </div>
            <button type="button" class="icon-btn" data-action="logout" aria-label="Sign out" title="Sign out">${icon('logout', 18)}</button>
          </div>
        </div>
      </aside>

      <div class="sidebar-backdrop" data-action="close-sidebar" hidden></div>

      <div class="app-main">
        <header class="topbar">
          <button type="button" class="icon-btn topbar__menu" data-action="open-sidebar" aria-label="Open navigation" aria-controls="sidebar" aria-expanded="false">${icon('menu', 20)}</button>
          <nav class="crumbs" aria-label="Breadcrumb">
            <a class="crumbs__root" href="/overview" data-link>Panel</a>
            <span class="crumbs__sep" aria-hidden="true">/</span>
            <span class="crumbs__current" id="topbar-crumb">Overview</span>
          </nav>
          <div class="topbar__right">
            <span class="topbar-status" id="topbar-status" data-tone="${status.tone}" ${state.status ? '' : 'hidden'}>
              <span class="topbar-status__dot" aria-hidden="true"></span>
              <span id="topbar-status-text">${escapeHtml(status.text)}</span>
            </span>
            <span class="live-pill" id="live-pill" data-state="connecting"><span class="live-pill__dot" aria-hidden="true"></span><span id="live-pill-text">Connecting</span></span>
            <span class="topbar__version">v${escapeHtml(state.version || '2.0.0')}</span>
          </div>
        </header>
        <main class="view" id="view" tabindex="-1"></main>
      </div>

      ${tabbarHtml()}
    </div>
    ${paletteHtml()}
  `;
}

// ------------------------------------------------------------------ palette

const paletteState = {
  open: false,
  items: [],
  active: 0,
  query: '',
  playerTimer: null,
  lastFocus: null,
};

function paletteHtml() {
  return `<div class="palette-overlay" id="palette" hidden>
    <div class="palette" role="dialog" aria-modal="true" aria-label="Command palette">
      <div class="palette__search">
        <span class="palette__search-icon">${icon('search', 18)}</span>
        <input id="palette-input" type="text" placeholder="Jump to a page or search players…"
               autocomplete="off" spellcheck="false" aria-controls="palette-results" aria-label="Command palette search">
        <kbd class="palette__esc">Esc</kbd>
      </div>
      <div class="palette__results" id="palette-results" role="listbox" aria-label="Palette results"></div>
      <div class="palette__hint">
        <span><kbd>↑</kbd><kbd>↓</kbd> navigate</span>
        <span><kbd>↵</kbd> open</span>
        <span><kbd>Ctrl</kbd>+<kbd>K</kbd> toggle</span>
      </div>
    </div>
  </div>`;
}

function palettePages() {
  const isOwner = (state.session?.account?.permissions || []).includes('*');
  return NAV_ITEMS.filter((item) => !item.ownerOnly || isOwner);
}

function openPalette() {
  if (!state.session || paletteState.open) {
    return;
  }
  const overlay = document.getElementById('palette');
  if (!overlay) {
    return;
  }
  paletteState.open = true;
  paletteState.lastFocus = document.activeElement;
  overlay.hidden = false;
  const input = overlay.querySelector('#palette-input');
  if (input) {
    input.value = '';
  }
  renderPaletteResults('');
  window.requestAnimationFrame(() => input?.focus());
}

function closePalette() {
  const overlay = document.getElementById('palette');
  if (!overlay || !paletteState.open) {
    return;
  }
  paletteState.open = false;
  overlay.hidden = true;
  window.clearTimeout(paletteState.playerTimer);
  if (paletteState.lastFocus && typeof paletteState.lastFocus.focus === 'function') {
    paletteState.lastFocus.focus();
  }
}

function renderPaletteResults(query) {
  paletteState.query = query;
  const q = query.trim().toLowerCase();
  paletteState.items = palettePages()
      .filter((item) => !q || item.label.toLowerCase().includes(q))
      .map((item) => ({ kind: 'page', path: item.path, label: item.label, icon: item.icon }));
  paletteState.active = 0;
  paintPaletteResults();

  window.clearTimeout(paletteState.playerTimer);
  if (q.length >= 2) {
    paletteState.playerTimer = window.setTimeout(() => {
      api.players({ q, pageSize: 5 })
          .then((data) => {
            if (!paletteState.open || paletteState.query !== query) {
              return;
            }
            const pages = palettePages()
                .filter((item) => item.label.toLowerCase().includes(q))
                .map((item) => ({ kind: 'page', path: item.path, label: item.label, icon: item.icon }));
            const players = (data.items || []).map((player) => ({
              kind: 'player',
              path: `/players/${encodeURIComponent(player.uuid)}`,
              label: player.name,
              sub: 'Open profile',
              icon: 'user',
            }));
            paletteState.items = [...pages, ...players];
            paletteState.active = 0;
            paintPaletteResults();
          })
          .catch(() => undefined);
    }, 220);
  }
}

function paintPaletteResults() {
  const results = document.getElementById('palette-results');
  if (!results) {
    return;
  }
  if (!paletteState.items.length) {
    results.innerHTML = '<div class="palette__empty">No matches</div>';
    return;
  }
  results.innerHTML = paletteState.items.map((item, index) => `
    <button type="button" class="palette__item${index === paletteState.active ? ' is-active' : ''}"
            role="option" aria-selected="${index === paletteState.active}" data-palette-index="${index}">
      <span class="palette__item-icon">${icon(item.icon, 17)}</span>
      <span class="palette__item-label">${escapeHtml(item.label)}</span>
      ${item.sub ? `<span class="palette__item-sub">${escapeHtml(item.sub)}</span>` : ''}
      ${item.kind === 'player' ? '<span class="palette__item-kind">Player</span>' : ''}
    </button>`).join('');
}

function movePaletteActive(delta) {
  if (!paletteState.items.length) {
    return;
  }
  paletteState.active = (paletteState.active + delta + paletteState.items.length) % paletteState.items.length;
  paintPaletteResults();
  const active = document.querySelector('[data-palette-index="' + paletteState.active + '"]');
  active?.scrollIntoView({ block: 'nearest' });
}

function activatePaletteItem(index) {
  const item = paletteState.items[index];
  if (!item) {
    return;
  }
  closePalette();
  navigate(item.path);
}

function wirePalette(shell) {
  const overlay = shell.querySelector('#palette') || document.getElementById('palette');
  overlay?.addEventListener('click', (event) => {
    if (event.target === overlay) {
      closePalette();
      return;
    }
    const item = event.target.closest('[data-palette-index]');
    if (item) {
      activatePaletteItem(Number(item.dataset.paletteIndex));
    }
  });
  const input = overlay?.querySelector('#palette-input');
  input?.addEventListener('input', () => renderPaletteResults(input.value));
  input?.addEventListener('keydown', (event) => {
    if (event.key === 'ArrowDown') {
      event.preventDefault();
      movePaletteActive(1);
    } else if (event.key === 'ArrowUp') {
      event.preventDefault();
      movePaletteActive(-1);
    } else if (event.key === 'Enter') {
      event.preventDefault();
      activatePaletteItem(paletteState.active);
    }
  });
}

function closeSidebar() {
  const shell = document.getElementById('app-shell');
  if (!shell || !shell.classList.contains('sidebar-open')) {
    return;
  }
  shell.classList.remove('sidebar-open');
  const backdrop = shell.querySelector('.sidebar-backdrop');
  if (backdrop) {
    backdrop.hidden = true;
  }
  const button = shell.querySelector('.topbar__menu');
  if (button) {
    button.setAttribute('aria-expanded', 'false');
  }
}

function openSidebar() {
  const shell = document.getElementById('app-shell');
  if (!shell) {
    return;
  }
  shell.classList.add('sidebar-open');
  const backdrop = shell.querySelector('.sidebar-backdrop');
  if (backdrop) {
    backdrop.hidden = false;
  }
  const button = shell.querySelector('.topbar__menu');
  if (button) {
    button.setAttribute('aria-expanded', 'true');
  }
}

function setDocumentTitle(title) {
  document.title = title ? `${title} · PlayerManager-Free` : 'PlayerManager-Free';
}

function setCrumb(text) {
  const crumb = document.getElementById('topbar-crumb');
  if (crumb) {
    crumb.textContent = text;
  }
}

function setActiveNav(path) {
  document.querySelectorAll('[data-nav]').forEach((item) => {
    const active = Boolean(path) && (path === item.dataset.nav || (item.dataset.nav === '/players' && path.startsWith('/players')));
    item.classList.toggle('is-active', active);
    if (active) {
      item.setAttribute('aria-current', 'page');
    } else {
      item.removeAttribute('aria-current');
    }
  });
}

function setLiveState(next) {
  state.liveState = next;
  const pill = document.getElementById('live-pill');
  const text = document.getElementById('live-pill-text');
  if (!pill || !text) {
    return;
  }
  const labels = {
    live: 'Live',
    connecting: 'Connecting',
    reconnecting: 'Reconnecting',
    polling: 'Polling',
  };
  pill.dataset.state = next;
  text.textContent = labels[next] || 'Connecting';
}

function updateShellStatus() {
  const label = document.getElementById('sidebar-server');
  if (label) {
    label.textContent = serverLabel();
  }
  const chip = document.getElementById('topbar-status');
  const chipText = document.getElementById('topbar-status-text');
  if (chip && chipText) {
    const summary = statusSummary();
    chip.dataset.tone = summary.tone;
    chipText.textContent = summary.text;
    chip.hidden = !state.status;
  }
}

function applyStatus(status) {
  state.status = status;
  state.statusReceivedAt = Date.now();
  updateShellStatus();
  window.dispatchEvent(new CustomEvent('pm:status', { detail: status }));
}

async function refreshStatus() {
  if (!state.session) {
    return;
  }
  try {
    const status = await api.status();
    if (state.session) {
      applyStatus(status);
    }
  } catch (error) {
    if (error.status !== 401) {
      // Keep the last known status; the next poll or event will try again.
    }
  }
}

async function checkSessionSoon() {
  const now = Date.now();
  if (!state.session || now - lastSessionCheck < 8000) {
    return;
  }
  lastSessionCheck = now;
  try {
    const data = await api.session();
    if (state.session && !data.authenticated) {
      endSession('Your session expired. Sign in again.');
    }
  } catch {
    // Server may be restarting; EventSource will keep retrying.
  }
}

function disconnectEvents() {
  if (state.events) {
    state.events.close();
    state.events = null;
  }
  if (state.pollTimer) {
    window.clearInterval(state.pollTimer);
    state.pollTimer = null;
  }
}

function connectEvents() {
  disconnectEvents();
  if (!state.session) {
    return;
  }

  state.pollTimer = window.setInterval(() => {
    if (state.session) {
      refreshStatus();
    }
  }, 60000);

  if (!('EventSource' in window)) {
    setLiveState('polling');
    return;
  }

  const source = new EventSource('/api/events');
  state.events = source;
  setLiveState('connecting');

  source.onopen = () => setLiveState('live');
  source.onerror = () => {
    setLiveState('reconnecting');
    checkSessionSoon();
  };

  source.addEventListener('connected', () => setLiveState('live'));

  source.addEventListener('server.status', (event) => {
    try {
      applyStatus(JSON.parse(event.data));
    } catch {
      // Ignore malformed frames and wait for the next one.
    }
  });

  source.addEventListener('players.changed', (event) => {
    let detail = {};
    try {
      detail = JSON.parse(event.data);
    } catch {
      detail = {};
    }
    window.dispatchEvent(new CustomEvent('pm:players', { detail }));
  });

  source.addEventListener('audit.entry', (event) => {
    try {
      const detail = JSON.parse(event.data);
      window.dispatchEvent(new CustomEvent('pm:audit', { detail }));
    } catch {
      // Ignore malformed frames.
    }
  });
}

function mountShell() {
  appRoot.innerHTML = shellHtml();
  state.shellMounted = true;
  updateShellStatus();
  setLiveState(state.liveState || 'connecting');

  const shell = document.getElementById('app-shell');
  shell.addEventListener('click', (event) => {
    const action = event.target.closest('[data-action]');
    if (!action) {
      return;
    }
    const name = action.dataset.action;
    if (name === 'open-sidebar') {
      openSidebar();
    } else if (name === 'close-sidebar') {
      closeSidebar();
    } else if (name === 'logout') {
      handleLogout();
    }
  });
  wirePalette(shell);
}

function renderNotFoundView() {
  const view = document.getElementById('view');
  view.innerHTML = `<div class="panel empty-panel">
    <span class="empty-state__icon">${icon('info', 24)}</span>
    <h1>Page not found</h1>
    <p>The page you were looking for does not exist in this panel.</p>
    <a class="btn btn--primary" href="/overview" data-link>Back to overview</a>
  </div>`;
  setCrumb('Not found');
  setDocumentTitle('Page not found');
  setActiveNav(null);
}

function makeContext(params) {
  return {
    state,
    params,
    query: () => new URLSearchParams(window.location.search),
    setQuery(values) {
      const search = new URLSearchParams();
      Object.entries(values).forEach(([key, value]) => {
        if (value !== undefined && value !== null && value !== '') {
          search.set(key, String(value));
        }
      });
      const query = search.toString();
      window.history.replaceState(null, '', window.location.pathname + (query ? `?${query}` : ''));
    },
    navigate: (path) => navigate(path),
    refreshStatus: () => refreshStatus(),
    // Apply a known-correct status change immediately so the UI never waits
    // on the next poll or event; real updates overwrite it when they land.
    optimisticStatus: (patch) => {
      if (!state.status) {
        return;
      }
      state.status = { ...state.status, ...patch };
      state.statusReceivedAt = Date.now();
      updateShellStatus();
      window.dispatchEvent(new CustomEvent('pm:status', { detail: state.status }));
    },
    rememberPlayersUrl: (url) => {
      state.lastPlayersUrl = url || '/players';
    },
    playersUrl: () => state.lastPlayersUrl || '/players',
    setTitle: (title) => setDocumentTitle(title),
  };
}

function route() {
  if (!state.session) {
    return;
  }
  if (!state.shellMounted) {
    mountShell();
  }
  if (state.routeCleanup) {
    try {
      state.routeCleanup();
    } catch {
      // Ignore cleanup errors from a previous view.
    }
    state.routeCleanup = null;
  }
  closeSidebar();

  let path = window.location.pathname;
  if (path === '/' || path === '/login' || path === '/setup') {
    path = '/overview';
    window.history.replaceState(null, '', '/overview' + window.location.search);
  }

  let matched = null;
  let definition = null;
  for (const candidate of ROUTES) {
    const match = candidate.pattern.exec(path);
    if (match) {
      matched = match;
      definition = candidate;
      break;
    }
  }

  if (!definition) {
    renderNotFoundView();
    return;
  }

  const params = {};
  (definition.keys || []).forEach((key, index) => {
    params[key] = decodeURIComponent(matched[index + 1]);
  });

  setActiveNav(definition.nav);
  setCrumb(definition.crumb);
  setDocumentTitle(definition.title);

  const view = document.getElementById('view');
  view.innerHTML = '';
  view.classList.remove('view--enter');
  void view.offsetWidth;
  view.classList.add('view--enter');
  state.routeCleanup = definition.mount(view, makeContext(params)) || null;
  view.focus({ preventScroll: true });
  window.scrollTo(0, 0);
}

function navigate(path) {
  if (!state.session) {
    return;
  }
  const current = window.location.pathname + window.location.search;
  if (path !== current) {
    window.history.pushState(null, '', path);
  }
  route();
}

function showAuth(mode, notice = '') {
  disconnectEvents();
  if (state.routeCleanup) {
    try {
      state.routeCleanup();
    } catch {
      // Ignore cleanup errors.
    }
    state.routeCleanup = null;
  }
  if (state.wizardCleanup) {
    try {
      state.wizardCleanup();
    } catch {
      // Ignore cleanup errors.
    }
    state.wizardCleanup = null;
  }
  state.shellMounted = false;
  renderAuth(appRoot, mode, {
    version: state.version,
    notice,
    onAuthenticated: handleAuthenticated,
  });
}

function showWizard() {
  disconnectEvents();
  if (state.routeCleanup) {
    try {
      state.routeCleanup();
    } catch {
      // Ignore cleanup errors.
    }
    state.routeCleanup = null;
  }
  if (state.wizardCleanup) {
    try {
      state.wizardCleanup();
    } catch {
      // Ignore cleanup errors.
    }
    state.wizardCleanup = null;
  }
  state.shellMounted = false;
  state.wizardCleanup = mountWizard(appRoot, { state }) || null;
}

function handleAuthenticated(data, wasSetup) {
  state.session = { account: data.account, csrfToken: data.csrfToken };
  state.setupRequired = false;
  state.wizard = data.wizard || state.wizard;
  if (state.wizard && state.wizard.needed) {
    // Signed in while first-run setup is still incomplete: show the wizard
    // instead of a shell whose API calls would all answer 409.
    showWizard();
    return;
  }
  state.consoleEnabled = data.consoleEnabled !== false;
  if (data.version) {
    state.version = data.version;
  }
  setCsrfToken(data.csrfToken);

  const current = window.location.pathname + window.location.search;
  const target = /^\/(overview|players|moderation|stats|reports|live|logs|staff)(\/|$)/.test(window.location.pathname) ? current : '/overview';
  window.history.replaceState(null, '', target);

  mountShell();
  route();
  connectEvents();
  refreshStatus();
  toast(wasSetup ? 'Owner account created. Welcome to your panel.' : `Welcome back, ${state.session.account.displayName}.`, 'success');
}

function endSession(notice = '') {
  if (!state.session) {
    return;
  }
  disconnectEvents();
  state.session = null;
  state.status = null;
  state.statusReceivedAt = 0;
  setCsrfToken(null);
  window.history.replaceState(null, '', '/login');
  showAuth('login', notice);
  window.requestAnimationFrame(() => appRoot.querySelector('#username')?.focus());
}

async function handleLogout() {
  const button = document.querySelector('[data-action="logout"]');
  if (button) {
    button.disabled = true;
  }
  try {
    await api.logout();
  } catch (error) {
    if (error.status === 401) {
      return;
    }
    if (button) {
      button.disabled = false;
    }
    toast(error.message, 'danger');
    return;
  }
  endSession();
  toast('You have been signed out.', 'info');
  window.requestAnimationFrame(() => appRoot.querySelector('#username')?.focus());
}

function renderBootError(error) {
  appRoot.innerHTML = `<div class="boot-screen">
    <div class="panel boot-error">
      <span class="empty-state__icon empty-state__icon--danger">${icon('alert', 24)}</span>
      <h1>Could not open the panel</h1>
      <p>${escapeHtml(error.message || 'The panel server did not respond.')}</p>
      <button type="button" class="btn btn--primary" id="boot-retry">Try again</button>
    </div>
  </div>`;
  appRoot.querySelector('#boot-retry')?.addEventListener('click', () => window.location.reload());
}

async function boot() {
  if ('serviceWorker' in navigator) {
    // Best effort: the panel works fully without the offline shell cache.
    navigator.serviceWorker.register('/sw.js').catch(() => undefined);
  }
  try {
    const data = await api.session();
    state.setupRequired = Boolean(data.setupRequired);
    state.wizard = data.wizard || null;
    state.consoleEnabled = data.consoleEnabled !== false;
    if (data.version) {
      state.version = data.version;
    }
    if (state.wizard && state.wizard.needed && !state.wizard.ownerExists) {
      // Fresh install: the code-gated wizard owns the screen.
      showWizard();
    } else if (data.authenticated && data.account) {
      state.session = { account: data.account, csrfToken: data.csrfToken };
      setCsrfToken(data.csrfToken);
      if (state.wizard && state.wizard.needed) {
        // Signed-in owner with setup incomplete (EULA re-acceptance):
        // the wizard unlocks with the session.
        showWizard();
      } else {
        mountShell();
        route();
        connectEvents();
        refreshStatus();
      }
    } else {
      showAuth(state.setupRequired ? 'setup' : 'login');
    }
  } catch (error) {
    renderBootError(error);
  }
}

document.addEventListener('click', (event) => {
  const link = event.target.closest('a[data-link]');
  if (!link) {
    return;
  }
  if (event.defaultPrevented || event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) {
    return;
  }
  const url = new URL(link.href, window.location.origin);
  if (url.origin !== window.location.origin) {
    return;
  }
  event.preventDefault();
  navigate(url.pathname + url.search + url.hash);
});

document.addEventListener('keydown', (event) => {
  if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k') {
    event.preventDefault();
    if (paletteState.open) {
      closePalette();
    } else {
      openPalette();
    }
    return;
  }
  if (event.key === 'Escape') {
    if (paletteState.open) {
      closePalette();
      return;
    }
    closeSidebar();
  }
});

window.addEventListener('popstate', () => {
  if (state.wizard && state.wizard.needed && (!state.session || state.wizard.needed)) {
    // Fresh install (no session) or a signed-in owner mid-setup: the wizard.
    showWizard();
  } else if (state.session) {
    route();
  } else {
    showAuth(state.setupRequired ? 'setup' : 'login');
  }
});

window.addEventListener('pm:unauthorized', () => {
  endSession('Your session expired. Sign in again.');
});

document.addEventListener('visibilitychange', () => {
  if (document.visibilityState === 'visible' && state.session) {
    refreshStatus();
  }
});

boot();
