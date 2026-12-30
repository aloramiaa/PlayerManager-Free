import { api } from '../api.js';
import { escapeHtml, setButtonBusy, toast } from '../dom.js';
import { formatNumber } from '../format.js';
import { icon } from '../icons.js';
import {
  formatMetricValue,
  METRIC_META,
  STATS_PERMISSIONS,
} from './stats-ui.js';
import { can } from './moderation-ui.js';

const DEFAULT_METRICS = [
  { id: 'kills', label: 'Player kills', kind: 'number' },
  { id: 'kd', label: 'K/D ratio', kind: 'decimal' },
  { id: 'mob_kills', label: 'Mobs killed', kind: 'number' },
  { id: 'deaths', label: 'Deaths', kind: 'number' },
  { id: 'blocks_mined', label: 'Blocks mined', kind: 'number' },
  { id: 'distance', label: 'Distance travelled', kind: 'distance' },
  { id: 'items_used', label: 'Items used', kind: 'number' },
  { id: 'items_picked_up', label: 'Items picked up', kind: 'number' },
  { id: 'advancements', label: 'Advancements completed', kind: 'number' },
];

function metaFor(metricId) {
  return METRIC_META[metricId] || { icon: 'chart', tone: 'violet' };
}

function metricsHtml(metrics, activeMetric) {
  return metrics.map((metric) => {
    const meta = metaFor(metric.id);
    const active = metric.id === activeMetric;
    return `<button type="button" class="metric-option${active ? ' is-active' : ''}" data-action="select-metric"
      data-metric="${escapeHtml(metric.id)}" aria-pressed="${active}">
      <span class="metric-option__icon stat-tile__icon stat-tile__icon--${meta.tone}">${icon(meta.icon, 16)}</span>
      <span class="metric-option__label">${escapeHtml(metric.label)}</span>
      <span class="metric-option__arrow">${icon('chevron-right', 15)}</span>
    </button>`;
  }).join('');
}

function leaderboardRowsHtml(data) {
  const entries = Array.isArray(data?.entries) ? data.entries : [];
  if (entries.length === 0) {
    return `<div class="empty-state leaderboard-empty">
      <span class="empty-state__icon">${icon('trophy', 24)}</span>
      <h3>No players on this leaderboard yet</h3>
      <p>No one has recorded a positive value for ${escapeHtml(String(data?.label || 'this metric').toLowerCase())} yet. Snapshots refresh when players join, leave and during periodic heartbeats.</p>
    </div>`;
  }
  return entries.map((entry) => {
    const rankClass = entry.rank <= 3 ? ` leaderboard-row--top leaderboard-row--rank-${entry.rank}` : '';
    return `<a class="leaderboard-row${rankClass}" href="/players/${encodeURIComponent(entry.uuid)}" data-link>
      <span class="leaderboard-rank">${entry.rank}</span>
      <img class="head-img head-img--sm" src="/api/players/${encodeURIComponent(entry.uuid)}/head" alt="" width="36" height="36" loading="lazy">
      <span class="leaderboard-row__main">
        <span class="leaderboard-row__name">${escapeHtml(entry.name || 'Unknown')}
          ${entry.online ? '<span class="leaderboard-online" title="Online now" aria-label="Online now"></span>' : ''}
        </span>
        <span class="leaderboard-row__sub">${formatNumber(entry.kills)} kills · ${formatNumber(entry.deaths)} deaths</span>
      </span>
      <span class="leaderboard-row__value">${escapeHtml(formatMetricValue(data.kind, entry.value))}</span>
      <span class="leaderboard-row__arrow">${icon('chevron-right', 16)}</span>
    </a>`;
  }).join('');
}

function skeletonHtml() {
  return [0, 1, 2, 3, 4].map(() => `<div class="leaderboard-row leaderboard-row--skeleton" aria-hidden="true">
    <span class="skeleton" style="width: 26px; height: 26px; border-radius: 8px"></span>
    <span class="skeleton" style="width: 36px; height: 36px; border-radius: 9px"></span>
    <span class="leaderboard-row__main">
      <span class="skeleton skeleton--line" style="width: 130px; height: 13px"></span>
      <span class="skeleton skeleton--line" style="width: 180px; margin-top: 7px"></span>
    </span>
    <span class="skeleton skeleton--line" style="width: 64px; height: 18px"></span>
  </div>`).join('');
}

export function mountStats(root, ctx) {
  const account = ctx.state.session?.account;
  const canView = can(account, STATS_PERMISSIONS.view);
  const requestedMetric = ctx.query().get('metric') || 'kills';
  const initialMetric = DEFAULT_METRICS.some((entry) => entry.id === requestedMetric) ? requestedMetric : 'kills';

  let disposed = false;
  let requestId = 0;
  let refreshTimer = null;
  let metrics = DEFAULT_METRICS;
  let metric = initialMetric;
  let data = null;
  let loading = true;
  let error = null;

  root.innerHTML = `
    <div class="page-head">
      <div>
        <span class="eyebrow">Players</span>
        <h1>Leaderboards</h1>
        <p>Top players ranked by cached Paper statistics, refreshed on join, quit and heartbeat.</p>
      </div>
    </div>
    <div class="stats-page">
      <section class="panel metrics-panel" aria-labelledby="metrics-heading">
        <header class="panel__header">
          <div>
            <h2 class="panel__title" id="metrics-heading">Metrics</h2>
            <p class="panel__subtitle">Pick a statistic to rank players by.</p>
          </div>
        </header>
        <div class="metric-list" id="metric-list"></div>
        <footer class="panel__footer panel__footnote">
          ${icon('info', 15)}<span>Snapshots are refreshed on join, quit and every heartbeat. Open a profile for live values while online.</span>
        </footer>
      </section>
      <section class="panel leaderboard-panel" aria-labelledby="leaderboard-heading">
        <header class="panel__header">
          <div>
            <h2 class="panel__title" id="leaderboard-heading">Leaderboard</h2>
            <p class="panel__subtitle" id="leaderboard-subtitle">Loading statistics…</p>
          </div>
          <button type="button" class="btn btn--ghost btn--sm" data-action="refresh">${icon('refresh', 15)}<span>Refresh</span></button>
        </header>
        <div id="leaderboard-body"></div>
      </section>
    </div>
  `;

  const metricList = root.querySelector('#metric-list');
  const leaderboardBody = root.querySelector('#leaderboard-body');
  const leaderboardSubtitle = root.querySelector('#leaderboard-subtitle');
  const refreshButton = root.querySelector('[data-action="refresh"]');

  const renderMetrics = () => {
    metricList.innerHTML = metricsHtml(metrics, metric);
  };

  const renderBoard = () => {
    if (!canView) {
      leaderboardSubtitle.textContent = 'Statistics access required.';
      leaderboardBody.innerHTML = `<div class="empty-state leaderboard-empty">
        <span class="empty-state__icon">${icon('lock', 24)}</span>
        <h3>Statistics access required</h3>
        <p>Your account needs the <code>${escapeHtml(STATS_PERMISSIONS.view)}</code> permission to view leaderboards.</p>
      </div>`;
      return;
    }
    if (loading && !data) {
      leaderboardBody.innerHTML = skeletonHtml();
      return;
    }
    if (error && !data) {
      leaderboardSubtitle.textContent = 'Could not load leaderboard';
      leaderboardBody.innerHTML = `<div class="empty-state leaderboard-empty">
        <span class="empty-state__icon empty-state__icon--danger">${icon('alert', 24)}</span>
        <h3>Could not load leaderboards</h3>
        <p>${escapeHtml(error)}</p>
        <button type="button" class="btn btn--secondary btn--sm" data-action="retry">${icon('refresh', 15)} Try again</button>
      </div>`;
      return;
    }
    if (!data) {
      leaderboardBody.innerHTML = skeletonHtml();
      return;
    }
    leaderboardSubtitle.textContent = `Top ${formatNumber(data.limit)} players by ${String(data.label || metric).toLowerCase()}.`;
    leaderboardBody.innerHTML = leaderboardRowsHtml(data);
  };

  const render = () => {
    if (disposed) {
      return;
    }
    renderMetrics();
    renderBoard();
  };

  const load = async ({ quiet = false } = {}) => {
    if (!canView) {
      loading = false;
      render();
      return;
    }
    const request = ++requestId;
    if (!quiet) {
      loading = true;
      error = null;
      render();
    } else {
      setButtonBusy(refreshButton, true, '');
    }
    try {
      const result = await api.leaderboards({ metric, limit: 25 });
      if (request !== requestId || disposed) {
        return;
      }
      data = result;
      if (Array.isArray(result.metrics) && result.metrics.length > 0) {
        metrics = result.metrics;
      }
      error = null;
      loading = false;
      render();
    } catch (err) {
      if (request !== requestId || disposed) {
        return;
      }
      loading = false;
      if (err.status === 401) {
        return;
      }
      error = err.message;
      if (!quiet || !data) {
        render();
      } else {
        toast(err.message, 'danger');
      }
    } finally {
      if (!disposed) {
        setButtonBusy(refreshButton, false);
      }
    }
  };

  const onClick = (event) => {
    const target = event.target.closest('[data-action]');
    if (!target) {
      return;
    }
    const action = target.dataset.action;
    if (action === 'select-metric') {
      const next = target.dataset.metric;
      if (!next || next === metric) {
        return;
      }
      metric = next;
      ctx.setQuery({ metric });
      data = null;
      load();
    } else if (action === 'refresh') {
      load({ quiet: true });
    } else if (action === 'retry') {
      load();
    }
  };

  const onPlayers = () => {
    window.clearTimeout(refreshTimer);
    refreshTimer = window.setTimeout(() => load({ quiet: true }), 700);
  };

  root.addEventListener('click', onClick);
  window.addEventListener('pm:players', onPlayers);
  const pollTimer = window.setInterval(() => {
    if (document.visibilityState === 'visible' && canView && !disposed) {
      load({ quiet: true });
    }
  }, 30000);

  render();
  load();

  return () => {
    disposed = true;
    window.clearTimeout(refreshTimer);
    window.clearInterval(pollTimer);
    root.removeEventListener('click', onClick);
    window.removeEventListener('pm:players', onPlayers);
  };
}
