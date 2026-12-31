import { api } from '../api.js';
import { escapeHtml } from '../dom.js';
import { formatDateTime, formatNumber, formatPlaytime, formatUptime, pingQuality, relativeTime, shortUuid } from '../format.js';
import { icon } from '../icons.js';
import { auditActionLabel, can } from './moderation-ui.js';

function statTile(tone, iconName, label, value, hint, extra = '') {
  return `<div class="stat-tile">
    <div class="stat-tile__head">
      <span class="stat-tile__icon stat-tile__icon--${tone}">${icon(iconName, 17)}</span>
      <span class="stat-tile__label">${escapeHtml(label)}</span>
    </div>
    <div class="stat-tile__value" ${extra}>${value}</div>
    <div class="stat-tile__hint">${escapeHtml(hint)}</div>
  </div>`;
}

function serverCardHtml(status, uptimeSeconds) {
  return `<section class="server-card" aria-labelledby="server-title">
    <div class="server-card__glow" aria-hidden="true"></div>
    <div class="server-card__top">
      <div class="server-card__id">
        <span class="server-card__icon">${icon('server', 24)}</span>
        <div class="server-card__text">
          <div class="server-card__title-row">
            <h2 id="server-title">${escapeHtml(status.serverName)} <span>${escapeHtml(status.minecraftVersion)}</span></h2>
            <span class="pill pill--online"><span class="pill__dot"></span>Online</span>
          </div>
          <div class="server-card__chips">
            <span class="chip">${icon('globe', 13)} ${status.onlineMode ? 'Online mode' : 'Offline mode'}</span>
            <span class="chip">${icon('activity', 13)} ${Number(status.tps).toFixed(1)} TPS</span>
            <span class="chip">${icon('users', 13)} ${formatNumber(status.onlinePlayers)} / ${formatNumber(status.maxPlayers)} players</span>
          </div>
        </div>
      </div>
      <div class="server-card__version">
        <span class="eyebrow">Server build</span>
        <code title="${escapeHtml(status.version)}">${escapeHtml(status.version)}</code>
      </div>
    </div>
    <div class="server-card__stats">
      ${statTile('ember', 'users', 'Players online', formatNumber(status.onlinePlayers), `of ${formatNumber(status.maxPlayers)} slots in use`)}
      ${statTile('amber', 'crown', 'Peak players', formatNumber(status.peakPlayers), 'highest count since install')}
      ${statTile('blue', 'server', 'Player slots', formatNumber(status.maxPlayers), 'configured capacity')}
      ${statTile('green', 'clock', 'Uptime', formatUptime(uptimeSeconds), 'since the last server start', 'data-uptime-value')}
    </div>
  </section>`;
}

function serverCardSkeleton() {
  return `<section class="server-card server-card--loading" aria-busy="true" aria-label="Loading server status">
    <div class="server-card__top">
      <div class="server-card__id">
        <span class="skeleton skeleton--icon"></span>
        <div class="server-card__text">
          <span class="skeleton skeleton--line" style="width: 190px; height: 22px"></span>
          <span class="skeleton skeleton--line" style="width: 260px; margin-top: 10px"></span>
        </div>
      </div>
    </div>
    <div class="server-card__stats">
      ${[0, 1, 2, 3].map(() => `<div class="stat-tile"><span class="skeleton skeleton--line" style="width: 45%; height: 12px"></span><span class="skeleton skeleton--line" style="width: 55%; height: 28px; margin-top: 14px"></span><span class="skeleton skeleton--line" style="width: 70%; margin-top: 10px"></span></div>`).join('')}
    </div>
  </section>`;
}

function detailsHtml(status, uptimeSeconds) {
  if (!status) {
    return `<section class="panel details-panel" aria-busy="true" aria-label="Loading server details">
      <header class="panel__header">
        <div><h2 class="panel__title">Server details</h2><p class="panel__subtitle">Live values from the running Paper server.</p></div>
      </header>
      <div class="detail-list">
        ${[0, 1, 2, 3, 4].map(() => `<div class="detail-row"><span class="skeleton skeleton--line" style="width: 34%; height: 12px"></span><span class="skeleton skeleton--line" style="width: 28%; height: 12px"></span></div>`).join('')}
      </div>
    </section>`;
  }

  const rows = [
    ['Software', escapeHtml(status.serverName)],
    ['Minecraft version', escapeHtml(status.minecraftVersion)],
    ['Server build', `<span class="mono">${escapeHtml(status.version)}</span>`],
    ['Panel version', `v${escapeHtml(status.pluginVersion)}`],
    ['Network mode', status.onlineMode ? 'Online mode' : 'Offline mode'],
    ['Average TPS', Number(status.tps).toFixed(2)],
    ['Uptime', `<span data-uptime-value>${formatUptime(uptimeSeconds)}</span>`],
  ];

  return `<section class="panel details-panel" aria-labelledby="details-heading">
    <header class="panel__header">
      <div>
        <h2 class="panel__title" id="details-heading">Server details</h2>
        <p class="panel__subtitle">Live values from the running Paper server.</p>
      </div>
    </header>
    <dl class="detail-list">
      ${rows.map(([label, value]) => `<div class="detail-row"><dt>${escapeHtml(label)}</dt><dd>${value}</dd></div>`).join('')}
    </dl>
    ${status.motd ? `<div class="motd-box"><span class="eyebrow">Message of the day</span><p>${escapeHtml(status.motd)}</p></div>` : ''}
    <footer class="panel__footer">
      <a class="btn btn--primary btn--block" href="/players" data-link>${icon('users', 16)} Open player directory</a>
    </footer>
  </section>`;
}

function onlineListHtml(state) {
  if (state.loading && !state.data) {
    return [0, 1, 2, 3].map(() => `<div class="online-row online-row--skeleton" aria-hidden="true">
      <span class="skeleton" style="width: 36px; height: 36px; border-radius: 9px"></span>
      <span class="online-row__main"><span class="skeleton skeleton--line" style="width: 120px; height: 13px"></span><span class="skeleton skeleton--line" style="width: 170px; margin-top: 7px"></span></span>
    </div>`).join('');
  }
  if (state.error) {
    return `<div class="empty-state">
      <span class="empty-state__icon empty-state__icon--danger">${icon('alert', 22)}</span>
      <h3>Could not load online players</h3>
      <p>${escapeHtml(state.error)}</p>
      <button type="button" class="btn btn--secondary btn--sm" data-action="retry-online">${icon('refresh', 15)} Try again</button>
    </div>`;
  }
  const items = state.data?.items || [];
  if (items.length === 0) {
    return `<div class="empty-state">
      <span class="empty-state__icon">${icon('users', 22)}</span>
      <h3>No players online right now</h3>
      <p>When someone joins the server, they will appear here automatically.</p>
    </div>`;
  }
  return items.map((player) => {
    const quality = pingQuality(player.ping);
    return `<button type="button" class="online-row" data-href="/players/${encodeURIComponent(player.uuid)}">
      <img class="head-img head-img--sm" src="/api/players/${encodeURIComponent(player.uuid)}/head" alt="" width="36" height="36" loading="lazy">
      <span class="online-row__main">
        <span class="online-row__name">${escapeHtml(player.name)}</span>
        <span class="online-row__sub">${escapeHtml(shortUuid(player.uuid))}</span>
      </span>
      <span class="ping-chip tone-${quality.tone}">${icon('signal', 14)} ${formatNumber(player.ping)} ms</span>
      <span class="online-row__playtime">${formatPlaytime(player.playtimeSeconds)}</span>
      <span class="online-row__arrow">${icon('chevron-right', 17)}</span>
    </button>`;
  }).join('');
}

function activityRowHtml(entry) {
  const target = entry.targetName
      ? `<span class="activity-row__target">→ ${escapeHtml(entry.targetName)}</span>`
      : '<span class="activity-row__target activity-row__target--muted">server</span>';
  return `<div class="activity-row">
    <span class="activity-row__dot" aria-hidden="true"></span>
    <div class="activity-row__main">
      <div class="activity-row__title">
        <strong>${escapeHtml(auditActionLabel(entry.action))}</strong>
        <span class="activity-row__actor">by ${escapeHtml(entry.actorName || 'unknown')}</span>
        ${target}
      </div>
      <div class="activity-row__meta">
        <time datetime="${new Date(entry.createdAt).toISOString()}"
              title="${escapeHtml(formatDateTime(entry.createdAt) || '')}">${escapeHtml(relativeTime(entry.createdAt) || '')}</time>
      </div>
    </div>
  </div>`;
}

export function mountOverview(root, ctx) {
  let disposed = false;
  let onlineRequest = 0;
  const online = { loading: true, data: null, error: null };
  let refreshTimer = null;

  const account = ctx.state.session?.account;
  const canActivity = can(account, 'playermanager.moderation.view');
  let activityEntries = [];
  let activityLoaded = false;

  const uptimeSeconds = () => {
    const status = ctx.state.status;
    if (!status) {
      return 0;
    }
    const elapsed = ctx.state.statusReceivedAt ? Math.floor((Date.now() - ctx.state.statusReceivedAt) / 1000) : 0;
    return status.uptimeSeconds + Math.max(0, elapsed);
  };

  const updateUptime = () => {
    const text = formatUptime(uptimeSeconds());
    root.querySelectorAll('[data-uptime-value]').forEach((node) => {
      node.textContent = text;
    });
  };

  const renderActivity = () => {
    const list = root.querySelector('#activity-list');
    if (!list) {
      return;
    }
    if (!activityEntries.length) {
      list.innerHTML = `<div class="empty-state">
        <span class="empty-state__icon">${icon('activity', 22)}</span>
        <h3>No activity yet</h3>
        <p>Moderation and player actions will appear here as they happen.</p>
      </div>`;
      return;
    }
    list.innerHTML = activityEntries.slice(0, 12).map(activityRowHtml).join('');
  };

  const loadActivity = async () => {
    if (!canActivity || activityLoaded || disposed) {
      return;
    }
    activityLoaded = true;
    try {
      const data = await api.audit({ pageSize: 12 });
      if (disposed) {
        return;
      }
      activityEntries = data.items || [];
      renderActivity();
    } catch {
      // The feed is optional; a failed load just leaves it empty.
    }
  };

  const render = () => {
    if (disposed) {
      return;
    }
    const status = ctx.state.status;
    root.innerHTML = `
      <div class="page-head">
        <div>
          <span class="eyebrow">Dashboard</span>
          <h1>Overview</h1>
          <p>A quick look at your server and who is online right now.</p>
        </div>
      </div>
      ${status ? serverCardHtml(status, uptimeSeconds()) : serverCardSkeleton()}
      <div class="overview-grid">
        <section class="panel" aria-labelledby="online-heading">
          <header class="panel__header">
            <div>
              <h2 class="panel__title" id="online-heading">Players online</h2>
              <p class="panel__subtitle">${status ? `${formatNumber(status.onlinePlayers)} of ${formatNumber(status.maxPlayers)} slots in use` : 'Loading roster…'}</p>
            </div>
          </header>
          <div class="online-list">${onlineListHtml(online)}</div>
          <footer class="panel__footer panel__footer--split">
            <a class="link-arrow" href="/players?filter=online" data-link>Browse online players ${icon('arrow-right', 16)}</a>
            <a class="btn btn--secondary btn--sm" href="/players" data-link>All players</a>
          </footer>
        </section>
        ${detailsHtml(status, uptimeSeconds())}
      </div>
      ${canActivity ? `
      <section class="panel activity-panel" aria-labelledby="activity-heading">
        <header class="panel__header">
          <div>
            <h2 class="panel__title" id="activity-heading">Recent activity</h2>
            <p class="panel__subtitle">The latest moderation and player actions, live.</p>
          </div>
          <a class="btn btn--secondary btn--sm" href="/moderation" data-link>Full audit log ${icon('arrow-right', 14)}</a>
        </header>
        <div class="activity-list" id="activity-list"></div>
      </section>` : ''}
    `;
    renderActivity();
  };

  const loadOnline = async (quiet = false) => {
    const request = ++onlineRequest;
    if (!quiet) {
      online.loading = true;
      online.error = null;
      render();
    }
    try {
      const data = await api.players({ filter: 'online', pageSize: 5, page: 1 });
      if (request !== onlineRequest || disposed) {
        return;
      }
      online.data = data;
      online.error = null;
      online.loading = false;
      render();
    } catch (error) {
      if (request !== onlineRequest || disposed) {
        return;
      }
      online.loading = false;
      if (error.status === 401) {
        return;
      }
      online.error = error.message;
      render();
    }
  };

  const onStatus = () => render();
  const onPlayers = () => {
    window.clearTimeout(refreshTimer);
    refreshTimer = window.setTimeout(() => loadOnline(true), 350);
  };
  const onAudit = (event) => {
    if (!canActivity || !event.detail || disposed) {
      return;
    }
    activityEntries = [event.detail, ...activityEntries].slice(0, 30);
    renderActivity();
  };
  const onClick = (event) => {
    const retry = event.target.closest('[data-action="retry-online"]');
    if (retry) {
      loadOnline(false);
      return;
    }
    const row = event.target.closest('[data-href]');
    if (row) {
      ctx.navigate(row.dataset.href);
    }
  };

  window.addEventListener('pm:status', onStatus);
  window.addEventListener('pm:players', onPlayers);
  window.addEventListener('pm:audit', onAudit);
  root.addEventListener('click', onClick);

  const uptimeTimer = window.setInterval(updateUptime, 1000);
  render();
  if (!ctx.state.status) {
    ctx.refreshStatus();
  }
  loadOnline(false);
  loadActivity();

  return () => {
    disposed = true;
    window.clearTimeout(refreshTimer);
    window.clearInterval(uptimeTimer);
    window.removeEventListener('pm:status', onStatus);
    window.removeEventListener('pm:players', onPlayers);
    window.removeEventListener('pm:audit', onAudit);
    root.removeEventListener('click', onClick);
  };
}
