import { api } from '../api.js';
import { escapeHtml, toast } from '../dom.js';
import { formatDate, formatDateTime, formatNumber, formatPlaytime, isUuid, pingQuality, relativeTime } from '../format.js';
import { icon } from '../icons.js';

async function copyToClipboard(text) {
  try {
    if (navigator.clipboard && window.isSecureContext) {
      await navigator.clipboard.writeText(text);
      return true;
    }
  } catch {
    // Fall back to the selection-based copy below.
  }
  try {
    const area = document.createElement('textarea');
    area.value = text;
    area.setAttribute('readonly', '');
    area.style.position = 'fixed';
    area.style.opacity = '0';
    document.body.appendChild(area);
    area.select();
    const copied = document.execCommand('copy');
    area.remove();
    return copied;
  } catch {
    return false;
  }
}

function statusPill(player) {
  return player.online
    ? '<span class="pill pill--online"><span class="pill__dot"></span>Online</span>'
    : '<span class="pill pill--neutral"><span class="pill__dot"></span>Offline</span>';
}

function flagPills(player) {
  const pills = [];
  if (player.op) {
    pills.push(`<span class="pill pill--op">${icon('crown', 12)} Operator</span>`);
  }
  if (player.whitelisted) {
    pills.push(`<span class="pill pill--whitelisted">${icon('star', 12)} Whitelisted</span>`);
  }
  if (player.banned) {
    pills.push(`<span class="pill pill--banned">${icon('ban', 12)} Banned</span>`);
  }
  return pills.join('');
}

function statCard(tone, iconName, label, value, sub) {
  return `<article class="panel stat-card">
    <div class="stat-card__head">
      <span class="stat-tile__icon stat-tile__icon--${tone}">${icon(iconName, 18)}</span>
      <span class="stat-card__label">${escapeHtml(label)}</span>
    </div>
    <div class="stat-card__value">${value}</div>
    <div class="stat-card__sub">${sub}</div>
  </article>`;
}

function flagRow(iconName, label, active, tone, description) {
  const value = active
    ? `<span class="pill pill--${tone}">${icon('check', 12)} Yes</span>`
    : '<span class="pill pill--neutral">No</span>';
  return `<div class="flag-row">
    <span class="flag-row__icon flag-row__icon--${active ? tone : 'muted'}">${icon(iconName, 17)}</span>
    <div class="flag-row__text">
      <strong>${escapeHtml(label)}</strong>
      <small>${escapeHtml(description)}</small>
    </div>
    ${value}
  </div>`;
}

function profileHtml(player) {
  const uuid = player.uuid;
  const encodedUuid = encodeURIComponent(uuid);
  const flags = flagPills(player);

  let pingCard;
  if (player.online && player.ping != null) {
    const quality = pingQuality(player.ping);
    const tone = quality.tone === 'good' ? 'green' : quality.tone === 'fair' ? 'amber' : 'red';
    pingCard = statCard(tone, 'signal', 'Current ping', `${formatNumber(player.ping)} ms`, `${quality.label} connection`);
  } else {
    pingCard = statCard('slate', 'signal', 'Current ping', '—', 'Player is offline');
  }

  const firstSeenCard = player.firstSeen
    ? statCard('blue', 'calendar', 'First seen', escapeHtml(formatDate(player.firstSeen)),
        `<time datetime="${new Date(player.firstSeen).toISOString()}">${escapeHtml(relativeTime(player.firstSeen))}</time>`)
    : statCard('blue', 'calendar', 'First seen', 'Unknown', 'No join record yet');

  const lastSeenCard = player.online
    ? statCard('green', 'clock', 'Last seen', 'Online now',
        player.lastSeen ? `Last joined ${escapeHtml(relativeTime(player.lastSeen))}` : 'Currently connected to the server')
    : player.lastSeen
      ? statCard('slate', 'clock', 'Last seen', escapeHtml(relativeTime(player.lastSeen)),
          `<time datetime="${new Date(player.lastSeen).toISOString()}">${escapeHtml(formatDateTime(player.lastSeen))}</time>`)
      : statCard('slate', 'clock', 'Last seen', 'Never', 'No recorded sessions');

  const rows = [
    ['Username', escapeHtml(player.name)],
    ['UUID', `<code class="detail-code">${escapeHtml(uuid)}</code>`],
    ['Status', player.online ? 'Online' : 'Offline'],
    ['Operator', player.op ? 'Yes' : 'No'],
    ['Whitelisted', player.whitelisted ? 'Yes' : 'No'],
    ['Banned', player.banned ? 'Yes' : 'No'],
    ['First seen', player.firstSeen ? escapeHtml(formatDateTime(player.firstSeen)) : 'Unknown'],
    ['Last seen', player.online ? 'Online now' : player.lastSeen ? escapeHtml(formatDateTime(player.lastSeen)) : 'Never'],
  ];

  return `
    <section class="panel profile-head" aria-labelledby="profile-name">
      <div class="profile-banner" aria-hidden="true"></div>
      <div class="profile-body">
        <div class="profile-avatar-wrap">
          <img class="profile-head-img" src="/api/players/${encodedUuid}/head" alt="" width="104" height="104">
        </div>
        <div class="profile-info">
          <div class="profile-name-row">
            <h1 id="profile-name">${escapeHtml(player.name)}</h1>
            ${statusPill(player)}
          </div>
          ${flags ? `<div class="pill-group profile-flags">${flags}</div>` : ''}
          <div class="uuid-row">
            <span class="uuid-row__label">UUID</span>
            <code>${escapeHtml(uuid)}</code>
            <button type="button" class="copy-btn" data-action="copy-uuid" data-copy="${escapeHtml(uuid)}" aria-label="Copy player UUID" title="Copy UUID">${icon('copy', 15)}</button>
          </div>
        </div>
      </div>
    </section>

    <div class="stat-grid">
      ${pingCard}
      ${statCard('violet', 'clock', 'Playtime', escapeHtml(formatPlaytime(player.playtimeSeconds)),
        player.playtimeSeconds > 0 ? 'Tracked while the player is online' : 'No playtime recorded yet')}
      ${firstSeenCard}
      ${lastSeenCard}
    </div>

    <div class="profile-grid">
      <section class="panel" aria-labelledby="account-details-heading">
        <header class="panel__header">
          <div>
            <h2 class="panel__title" id="account-details-heading">Account details</h2>
            <p class="panel__subtitle">Information synced from the server and this plugin.</p>
          </div>
        </header>
        <dl class="detail-list">
          ${rows.map(([label, value]) => `<div class="detail-row"><dt>${escapeHtml(label)}</dt><dd>${value}</dd></div>`).join('')}
        </dl>
      </section>

      <section class="panel" aria-labelledby="access-heading">
        <header class="panel__header">
          <div>
            <h2 class="panel__title" id="access-heading">Access &amp; flags</h2>
            <p class="panel__subtitle">Current standing on this server.</p>
          </div>
        </header>
        <div class="flag-list">
          ${flagRow('crown', 'Operator', player.op, 'op', 'Can use operator commands')}
          ${flagRow('star', 'Whitelisted', player.whitelisted, 'whitelisted', 'Allowed on a whitelisted server')}
          ${flagRow('ban', 'Banned', player.banned, 'banned', 'Blocked from joining')}
        </div>
        <footer class="panel__footer panel__footnote">
          ${icon('info', 15)}<span>This page refreshes automatically while it is open.</span>
        </footer>
      </section>
    </div>
  `;
}

function headSkeleton() {
  return `
    <section class="panel profile-head profile-head--skeleton" aria-hidden="true">
      <div class="profile-banner"></div>
      <div class="profile-body">
        <span class="skeleton profile-head-skeleton"></span>
        <div class="profile-info">
          <span class="skeleton skeleton--line" style="width: 190px; height: 26px"></span>
          <span class="skeleton skeleton--line" style="width: 310px; margin-top: 14px"></span>
        </div>
      </div>
    </section>
    <div class="stat-grid">
      ${[0, 1, 2, 3].map(() => `<div class="panel stat-card">
        <span class="skeleton skeleton--line" style="width: 45%; height: 12px"></span>
        <span class="skeleton skeleton--line" style="width: 60%; height: 24px; margin-top: 18px"></span>
        <span class="skeleton skeleton--line" style="width: 70%; margin-top: 10px"></span>
      </div>`).join('')}
    </div>
    <div class="profile-grid">
      <div class="panel"><div class="detail-list">${[0, 1, 2, 3].map(() => `<div class="detail-row"><span class="skeleton skeleton--line" style="width: 30%; height: 12px"></span><span class="skeleton skeleton--line" style="width: 38%; height: 12px"></span></div>`).join('')}</div></div>
      <div class="panel"><div class="detail-list">${[0, 1, 2].map(() => `<div class="detail-row"><span class="skeleton skeleton--line" style="width: 40%; height: 12px"></span><span class="skeleton skeleton--line" style="width: 18%; height: 12px"></span></div>`).join('')}</div></div>
    </div>
  `;
}

function emptyState({ iconName, title, message, actionHtml }) {
  return `<div class="panel empty-panel">
    <span class="empty-state__icon">${icon(iconName, 24)}</span>
    <h1>${escapeHtml(title)}</h1>
    <p>${escapeHtml(message)}</p>
    ${actionHtml}
  </div>`;
}

export function mountProfile(root, ctx) {
  const rawUuid = ctx.params.uuid || '';
  const uuid = rawUuid.toLowerCase();
  const uuidValid = isUuid(uuid);
  const backUrl = ctx.playersUrl();

  let disposed = false;
  let requestId = 0;
  let refreshTimer = null;
  let player = null;
  let loading = true;
  let error = null;
  let notFound = false;

  root.innerHTML = `
    <div class="profile-topbar">
      <a class="back-link" href="${escapeHtml(backUrl)}" data-link>${icon('chevron-left', 16)} Back to players</a>
      <button type="button" class="btn btn--ghost btn--sm" data-action="refresh">${icon('refresh', 15)}<span>Refresh</span></button>
    </div>
    <div id="profile-body"></div>
  `;

  const body = root.querySelector('#profile-body');
  const refreshButton = root.querySelector('[data-action="refresh"]');

  const setRefreshing = (refreshing) => {
    refreshButton.classList.toggle('is-spinning', refreshing);
    refreshButton.disabled = refreshing;
  };

  const renderBody = () => {
    if (disposed) {
      return;
    }
    if (loading) {
      body.innerHTML = headSkeleton();
      return;
    }
    if (notFound) {
      ctx.setTitle('Player not found');
      body.innerHTML = emptyState({
        iconName: 'user',
        title: 'Player not found',
        message: "We couldn't find a player with that ID on this server. They may not have joined yet.",
        actionHtml: `<a class="btn btn--primary" href="${escapeHtml(backUrl)}" data-link>${icon('users', 16)} Back to players</a>`,
      });
      return;
    }
    if (error && !player) {
      body.innerHTML = emptyState({
        iconName: 'alert',
        title: 'Could not load this player',
        message: error,
        actionHtml: `<button type="button" class="btn btn--primary" data-action="retry">${icon('refresh', 16)} Try again</button>
          <a class="btn btn--secondary" href="${escapeHtml(backUrl)}" data-link>Back to players</a>`,
      });
      return;
    }
    if (player) {
      body.innerHTML = profileHtml(player);
    }
  };

  const load = async ({ quiet = false } = {}) => {
    if (!uuidValid) {
      loading = false;
      notFound = true;
      renderBody();
      return;
    }
    const request = ++requestId;
    if (quiet && player) {
      setRefreshing(true);
    } else {
      loading = true;
      error = null;
      renderBody();
    }
    try {
      const data = await api.player(uuid);
      if (request !== requestId || disposed) {
        return;
      }
      player = data;
      loading = false;
      error = null;
      notFound = false;
      setRefreshing(false);
      ctx.setTitle(player.name);
      renderBody();
    } catch (err) {
      if (request !== requestId || disposed) {
        return;
      }
      loading = false;
      setRefreshing(false);
      if (err.status === 401) {
        return;
      }
      if (err.status === 404) {
        player = null;
        notFound = true;
        renderBody();
        return;
      }
      error = err.message;
      if (!quiet || !player) {
        renderBody();
      } else {
        toast(err.message, 'danger');
      }
    }
  };

  const copyUuid = async (button) => {
    const value = button.dataset.copy || '';
    const copied = await copyToClipboard(value);
    if (copied) {
      button.innerHTML = icon('check', 15);
      window.setTimeout(() => {
        if (button.isConnected) {
          button.innerHTML = icon('copy', 15);
        }
      }, 1500);
      toast('UUID copied to clipboard.', 'success');
    } else {
      toast('Could not copy the UUID. Select and copy it manually.', 'danger');
    }
  };

  const onClick = (event) => {
    const action = event.target.closest('[data-action]');
    if (!action) {
      return;
    }
    if (action.dataset.action === 'refresh') {
      load({ quiet: Boolean(player) });
    } else if (action.dataset.action === 'retry') {
      load();
    } else if (action.dataset.action === 'copy-uuid') {
      copyUuid(action);
    }
  };

  const onPlayersEvent = (event) => {
    const changedUuid = event.detail?.uuid;
    if (changedUuid && changedUuid.toLowerCase() !== uuid) {
      return;
    }
    window.clearTimeout(refreshTimer);
    refreshTimer = window.setTimeout(() => load({ quiet: true }), 350);
  };

  root.addEventListener('click', onClick);
  window.addEventListener('pm:players', onPlayersEvent);
  const pollTimer = window.setInterval(() => {
    if (document.visibilityState === 'visible' && !loading && !notFound) {
      load({ quiet: true });
    }
  }, 30000);

  ctx.setTitle('Player profile');
  renderBody();
  load();

  return () => {
    disposed = true;
    window.clearTimeout(refreshTimer);
    window.clearInterval(pollTimer);
    root.removeEventListener('click', onClick);
    window.removeEventListener('pm:players', onPlayersEvent);
  };
}
