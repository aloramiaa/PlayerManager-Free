import { api } from '../api.js';
import { escapeHtml, setButtonBusy, toast } from '../dom.js';
import { formatDate, formatDateTime, formatNumber, formatPlaytime, isUuid, pingQuality, relativeTime } from '../format.js';
import { icon } from '../icons.js';
import { openDialog, openModerationDialog } from '../modal.js';
import { actionsPanelHtml } from './actions-ui.js';
import { createInventoryController, INVENTORY_PERMISSIONS } from './inventory.js';
import { openActionDialog, openCancelPendingDialog } from './player-actions.js';
import { statsErrorPanel, statsPanelHtml, statsSkeletonPanel } from './stats-ui.js';
import {
  can,
  canRevokePunishment,
  MODERATION_PERMISSIONS,
  noteEmpty,
  noteRow,
  punishmentEmpty,
  punishmentRow,
} from './moderation-ui.js';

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

function profileHtml(player, lastIp) {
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
    ['Last IP', lastIp ? `<code class="detail-code">${escapeHtml(lastIp)}</code>` : 'Not recorded yet'],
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
          <div class="profile-logs-row">
            <button type="button" class="btn btn--secondary btn--sm" data-action="view-logs" title="Open filtered CoreProtect logs for this player">${icon('logs', 15)}<span>View CoreProtect logs</span></button>
          </div>
        </div>
      </div>
    </section>

    <div class="stat-grid">
      ${pingCard}
      ${statCard('ember', 'clock', 'Playtime', escapeHtml(formatPlaytime(player.playtimeSeconds)),
        player.playtimeSeconds > 0 ? 'Tracked while the player is online' : 'No playtime recorded yet')}
      ${firstSeenCard}
      ${lastSeenCard}
    </div>

    <div id="inventory-slot"></div>

    <div id="stats-slot"></div>

    <div id="equipment-slot"></div>

    <div id="integration-slot"></div>

    <div id="player-actions-slot"></div>

    <div id="actions-slot"></div>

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
        <div id="access-actions-slot"></div>
        <footer class="panel__footer panel__footnote">
          ${icon('info', 15)}<span>This page refreshes automatically while it is open.</span>
        </footer>
      </section>
    </div>

    <div class="moderation-grid">
      <section class="panel" aria-labelledby="punishments-heading">
        <header class="panel__header">
          <div>
            <h2 class="panel__title" id="punishments-heading">Punishments</h2>
            <p class="panel__subtitle">Every ban, mute and warning on record for this player.</p>
          </div>
          <div id="punishments-count"></div>
        </header>
        <div class="punishment-list" id="punishments-body"></div>
      </section>

      <section class="panel" aria-labelledby="notes-heading">
        <header class="panel__header">
          <div>
            <h2 class="panel__title" id="notes-heading">Staff notes</h2>
            <p class="panel__subtitle">Private notes, only visible to panel staff.</p>
          </div>
        </header>
        <div id="notes-form-slot"></div>
        <div class="note-list" id="notes-body"></div>
      </section>
    </div>

    <section class="panel skin-history-panel" id="skin-history-panel" aria-labelledby="skin-history-heading" hidden>
      <header class="panel__header">
        <div>
          <h2 class="panel__title" id="skin-history-heading">Skin history</h2>
          <p class="panel__subtitle">Every skin this player has worn, as recorded by the panel.</p>
        </div>
        <div id="skin-history-count"></div>
      </header>
      <div class="skin-history-list" id="skin-history-body"></div>
    </section>

    <section class="panel backups-panel" id="backups-panel" aria-labelledby="backups-heading" hidden>
      <header class="panel__header">
        <div>
          <h2 class="panel__title" id="backups-heading">Backups</h2>
          <p class="panel__subtitle">Safety snapshots taken before wipes and resets — restore any of them.</p>
        </div>
        <div id="backups-count"></div>
      </header>
      <div class="backup-list" id="backups-body"></div>
    </section>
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

const JOIN_BAN_TYPES = new Set(['BAN', 'TEMP_BAN', 'IP_BAN']);

export function mountProfile(root, ctx) {
  const rawUuid = ctx.params.uuid || '';
  const uuid = rawUuid.toLowerCase();
  const uuidValid = isUuid(uuid);
  const backUrl = ctx.playersUrl();
  const account = ctx.state.session?.account;

  let disposed = false;
  let requestId = 0;
  let refreshTimer = null;
  let player = null;
  let punishments = [];
  let notes = [];
  let lastIp = null;
  let actionsContext = null;
  let loading = true;
  let error = null;
  let notFound = false;
  let moderationKey = '';
  let inventoryController = null;
  let statsData = null;
  let statsState = 'loading';
  let statsError = null;
  let backups = [];
  const canRestore = can(account, 'playermanager.actions.restore');
  const canEconomyView = can(account, 'playermanager.economy.view');
  const canEconomyAction = can(account, 'playermanager.actions.economy');
  const canLuckperms = can(account, 'playermanager.luckperms.view');
  let economyData = null;
  let economyState = 'idle'; // idle | loading | ready | hidden | error
  let luckpermsData = null;
  let luckpermsState = 'idle'; // idle | loading | ready | hidden | error
  let skinHistoryEntries = null;
  const canEquipment = can(account, INVENTORY_PERMISSIONS.view);
  let equipmentData = null;
  let equipmentState = 'idle'; // idle | loading | ready | hidden | error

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

  // ------------------------------------------------------------ moderation UI

  const hasActiveBan = () => player?.banned
    || punishments.some((punishment) => JOIN_BAN_TYPES.has(punishment.type) && punishment.state === 'ACTIVE');

  const actionBarHtml = () => {
    if (!player) {
      return '';
    }
    const buttons = [];
    const push = (permission, action, iconName, label, { show = true, danger = false } = {}) => {
      if (!can(account, permission) || !show) {
        return;
      }
      buttons.push(`<button type="button" class="btn btn--sm ${danger ? 'btn--danger-soft' : 'btn--secondary'}" data-action="${action}">
        ${icon(iconName, 15)}<span>${label}</span>
      </button>`);
    };
    push(MODERATION_PERMISSIONS.kick, 'mod-kick', 'logout', 'Kick', { show: player.online });
    push(MODERATION_PERMISSIONS.warn, 'mod-warn', 'alert', 'Warn');
    push(MODERATION_PERMISSIONS.mute, 'mod-mute', 'message-off', 'Mute');
    push(MODERATION_PERMISSIONS.ban, 'mod-ban', 'ban', 'Ban', { danger: true });
    push(MODERATION_PERMISSIONS.ipBan, 'mod-ipban', 'globe', 'IP ban', { danger: true });
    push(MODERATION_PERMISSIONS.pardon, 'mod-pardon', 'undo', 'Pardon', { show: hasActiveBan() });
    if (buttons.length === 0) {
      return '';
    }
    return `<section class="panel mod-actions" aria-label="Moderation actions">
      <div class="mod-actions__label">${icon('shield', 15)}<span>Moderate ${escapeHtml(player.name)}</span></div>
      <div class="mod-actions__buttons">${buttons.join('')}</div>
    </section>`;
  };

  const accessActionsHtml = () => {
    if (!player) {
      return '';
    }
    const buttons = [];
    if (can(account, MODERATION_PERMISSIONS.op)) {
      buttons.push(`<button type="button" class="btn btn--secondary btn--sm" data-action="mod-op">
        ${icon('crown', 14)}<span>${player.op ? 'Remove operator' : 'Make operator'}</span>
      </button>`);
    }
    if (can(account, MODERATION_PERMISSIONS.whitelist)) {
      buttons.push(`<button type="button" class="btn btn--secondary btn--sm" data-action="mod-whitelist">
        ${icon('star', 14)}<span>${player.whitelisted ? 'Remove from whitelist' : 'Add to whitelist'}</span>
      </button>`);
    }
    if (buttons.length === 0) {
      return '';
    }
    return `<div class="access-actions">${buttons.join('')}</div>`;
  };

  const punishmentsHtml = () => {
    if (punishments.length === 0) {
      return punishmentEmpty('No punishments recorded for this player.');
    }
    return punishments
      .map((punishment) => punishmentRow(punishment, { revoke: canRevokePunishment(account) }))
      .join('');
  };

  const notesFormHtml = () => {
    if (!can(account, MODERATION_PERMISSIONS.notes)) {
      return '';
    }
    return `<form class="note-form" data-note-form>
      <textarea class="input input--area" name="body" rows="2" placeholder="Write a note for other staff…" aria-label="New staff note"></textarea>
      <button type="submit" class="btn btn--primary btn--sm" data-action="add-note">${icon('note', 14)}<span>Add note</span></button>
    </form>`;
  };

  const notesHtml = () => {
    if (notes.length === 0) {
      return noteEmpty();
    }
    return notes.map((note) => noteRow(note, { canDelete: can(account, MODERATION_PERMISSIONS.notes) })).join('');
  };

  const renderStats = () => {
    const slot = root.querySelector('#stats-slot');
    if (!slot) {
      return;
    }
    if (statsState === 'ready' && statsData) {
      slot.innerHTML = statsPanelHtml({ stats: statsData, account });
      loadPlaytimeChart();
    } else if (statsState === 'forbidden') {
      slot.innerHTML = statsErrorPanel('Your account needs the playermanager.stats.view permission to view player statistics.');
    } else if (statsState === 'error') {
      slot.innerHTML = statsErrorPanel(statsError || 'Could not load statistics for this player right now.');
    } else {
      slot.innerHTML = statsSkeletonPanel();
    }
  };

  const loadPlaytimeChart = async () => {
    const slot = root.querySelector('[data-playtime-chart]');
    if (!slot || disposed) {
      return;
    }
    try {
      const data = await api.playtimeHistory(uuid, 30);
      if (disposed || !root.querySelector('[data-playtime-chart]')) {
        return;
      }
      renderPlaytimeChart(slot, data);
    } catch {
      slot.innerHTML = '<span class="field-hint">Playtime history is unavailable for this player.</span>';
    }
  };

  const renderPlaytimeChart = (slot, data) => {
    const days = data?.days || [];
    if (!days.length) {
      slot.innerHTML = '<span class="field-hint">No playtime recorded yet.</span>';
      return;
    }
    const max = Math.max(1, ...days.map((day) => day.seconds));
    const total = days.reduce((sum, day) => sum + day.seconds, 0);
    slot.innerHTML = days.map((day) => {
      const pct = Math.max(2, Math.round((day.seconds / max) * 100));
      return `<div class="playtime-bar${day.seconds === 0 ? ' playtime-bar--empty' : ''}" style="height: ${pct}%"
                   title="${escapeHtml(day.day)}: ${escapeHtml(formatPlaytime(day.seconds))}"></div>`;
    }).join('');
    const totalChip = root.querySelector('[data-playtime-total]');
    if (totalChip) {
      totalChip.hidden = false;
      totalChip.textContent = `${formatPlaytime(total)} total`;
    }
  };

  // ------------------------------------------- integrations (economy, groups, skin history)

  const formatMoney = (value) => {
    if (value == null || !Number.isFinite(value)) {
      return '—';
    }
    return value.toLocaleString(undefined, { minimumFractionDigits: 0, maximumFractionDigits: 2 });
  };

  const loadEconomy = async () => {
    if (!canEconomyView || !uuidValid) {
      economyState = 'hidden';
      return;
    }
    // Quiet refreshes keep the last known state on screen — no skeleton
    // flicker every 30s poll, and a transient failure never blanks the card.
    const refreshing = economyState === 'ready';
    if (!refreshing) {
      economyState = 'loading';
      renderIntegrations();
    }
    try {
      const data = await api.economy(uuid);
      if (disposed) {
        return;
      }
      economyData = data;
      economyState = data?.available ? 'ready' : 'hidden';
    } catch (err) {
      if (disposed) {
        return;
      }
      if (!refreshing) {
        economyState = err.status === 403 ? 'hidden' : 'error';
      }
    }
    renderIntegrations();
  };

  const loadLuckPerms = async () => {
    if (!canLuckperms || !uuidValid) {
      luckpermsState = 'hidden';
      return;
    }
    const refreshing = luckpermsState === 'ready';
    if (!refreshing) {
      luckpermsState = 'loading';
      renderIntegrations();
    }
    try {
      const data = await api.luckperms(uuid);
      if (disposed) {
        return;
      }
      luckpermsData = data;
      luckpermsState = data?.available ? 'ready' : 'hidden';
    } catch (err) {
      if (disposed) {
        return;
      }
      if (!refreshing) {
        luckpermsState = err.status === 403 ? 'hidden' : 'error';
      }
    }
    renderIntegrations();
  };

  const loadSkinHistory = async () => {
    if (!uuidValid) {
      return;
    }
    try {
      const data = await api.skinHistory(uuid);
      if (disposed) {
        return;
      }
      skinHistoryEntries = data?.enabled ? (data.entries || []) : [];
    } catch {
      if (disposed) {
        return;
      }
      skinHistoryEntries = [];
    }
    renderSkinHistory();
  };

  const economyCardHtml = () => {
    const ready = economyState === 'ready' && economyData;
    const subtitle = ready && economyData.backend
      ? `Balance via ${escapeHtml(economyData.backend)} — every change is audit-logged.`
      : 'Balance via the server economy — every change is audit-logged.';
    let balance;
    if (ready) {
      balance = `<div class="economy-balance">
        <span class="economy-balance__amount">${escapeHtml(formatMoney(economyData.balance))}</span>
        ${economyData.currency ? `<span class="economy-balance__currency">${escapeHtml(economyData.currency)}</span>` : ''}
      </div>`;
    } else if (economyState === 'loading') {
      balance = '<div class="skeleton skeleton--line"></div>';
    } else {
      balance = '<p class="field-hint">The balance is unavailable right now.</p>';
    }
    const actions = ready && canEconomyAction ? `
      <div class="economy-chips" role="group" aria-label="Quick amounts">
        ${[100, 1000, 10000].map((amount) => `<button type="button" class="chip chip--sm" data-action="eco-chip" data-amount="${amount}">+${formatNumber(amount)}</button>`).join('')}
      </div>
      <div class="economy-form">
        <input class="input economy-form__amount" type="number" name="amount" min="0.01" step="any"
               placeholder="Amount" aria-label="Amount" inputmode="decimal">
        <button type="button" class="btn btn--primary btn--sm" data-action="eco-give">${icon('plus', 14)}<span>Give</span></button>
        <button type="button" class="btn btn--secondary btn--sm" data-action="eco-take">${icon('minus', 14)}<span>Take</span></button>
      </div>` : (ready ? '<p class="field-hint">Balance view only — your account cannot give or take money.</p>' : '');
    return `<section class="panel" aria-labelledby="economy-heading">
      <header class="panel__header">
        <div>
          <h2 class="panel__title" id="economy-heading">Economy</h2>
          <p class="panel__subtitle">${subtitle}</p>
        </div>
      </header>
      ${balance}
      ${actions}
    </section>`;
  };

  const luckpermsCardHtml = () => {
    let body;
    if (luckpermsState === 'loading') {
      body = '<div class="skeleton skeleton--line"></div>';
    } else if (luckpermsState === 'ready' && luckpermsData) {
      if (!luckpermsData.known) {
        body = '<p class="field-hint">LuckPerms has no record of this player yet.</p>';
      } else {
        const groups = luckpermsData.groups || [];
        body = groups.length ? `<div class="group-chips">${groups.map((group) => `
          <span class="chip chip--sm${group.primary ? ' chip--primary' : ' chip--muted'}"${group.primary ? ' title="Primary group"' : ''}>
            ${group.primary ? icon('crown', 12) : ''}${escapeHtml(group.name)}
          </span>`).join('')}</div>` : '<p class="field-hint">This player is not in any LuckPerms group.</p>';
      }
    } else {
      body = '<p class="field-hint">Groups are unavailable right now.</p>';
    }
    return `<section class="panel" aria-labelledby="luckperms-heading">
      <header class="panel__header">
        <div>
          <h2 class="panel__title" id="luckperms-heading">Ranks &amp; groups</h2>
          <p class="panel__subtitle">LuckPerms groups this player resolves to — read-only.</p>
        </div>
      </header>
      ${body}
    </section>`;
  };

  const renderIntegrations = () => {
    const slot = root.querySelector('#integration-slot');
    if (!slot) {
      return;
    }
    const cards = [];
    if (canEconomyView && economyState !== 'idle' && economyState !== 'hidden') {
      cards.push(economyCardHtml());
    }
    if (canLuckperms && luckpermsState !== 'idle' && luckpermsState !== 'hidden') {
      cards.push(luckpermsCardHtml());
    }
    slot.innerHTML = cards.length ? `<div class="integration-grid">${cards.join('')}</div>` : '';
  };

  const SKIN_SOURCES = {
    skinsrestorer: 'Server skin (SkinsRestorer)',
    mojang: 'Mojang skin',
  };

  const renderSkinHistory = () => {
    const panel = root.querySelector('#skin-history-panel');
    const list = root.querySelector('#skin-history-body');
    const count = root.querySelector('#skin-history-count');
    if (!panel || !list) {
      return;
    }
    const entries = skinHistoryEntries || [];
    if (entries.length === 0) {
      panel.hidden = true;
      return;
    }
    panel.hidden = false;
    if (count) {
      count.innerHTML = `<span class="chip chip--sm">${entries.length} recorded</span>`;
    }
    list.innerHTML = entries.map((entry) => `
      <div class="skin-history-row">
        <span class="pill pill--${entry.current ? 'online' : 'neutral'} pill--sm">${entry.current ? 'current' : 'earlier'}</span>
        <div class="skin-history-row__main">
          <strong>${escapeHtml(SKIN_SOURCES[entry.source] || entry.source || 'Unknown source')}</strong>
          <span class="skin-history-row__sub" title="${escapeHtml(formatDateTime(entry.firstSeenAt) || '')}">
            worn since ${escapeHtml(relativeTime(entry.firstSeenAt) || formatDateTime(entry.firstSeenAt) || 'unknown')}
            ${entry.model ? ` · ${escapeHtml(entry.model)} model` : ''}
          </span>
        </div>
      </div>`).join('');
  };

  // ---------------------------------------------------------------- equipment

  const EQUIPMENT_SLOTS = [
    ['helmet', 'Helmet'],
    ['chestplate', 'Chestplate'],
    ['leggings', 'Leggings'],
    ['boots', 'Boots'],
    ['mainHand', 'Main hand'],
    ['offHand', 'Off hand'],
  ];

  const loadEquipment = async () => {
    if (!canEquipment || !uuidValid) {
      equipmentState = 'hidden';
      return;
    }
    const refreshing = equipmentState === 'ready';
    if (!refreshing) {
      equipmentState = 'loading';
      renderEquipment();
    }
    try {
      const data = await api.equipment(uuid);
      if (disposed) {
        return;
      }
      equipmentData = data;
      equipmentState = 'ready';
    } catch (err) {
      if (disposed) {
        return;
      }
      if (!refreshing) {
        equipmentState = err.status === 403 ? 'hidden' : 'error';
      }
    }
    renderEquipment();
  };

  const durabilityBar = (item) => {
    if (!item || !item.maxDamage || item.maxDamage <= 0 || item.unbreakable) {
      return '';
    }
    const remaining = Math.max(0, item.maxDamage - (item.damage || 0));
    const pct = Math.round((remaining / item.maxDamage) * 100);
    const tone = pct > 50 ? 'good' : pct > 25 ? 'fair' : 'bad';
    return `<span class="equipment-slot__durability equipment-slot__durability--${tone}"
                 title="${remaining} / ${item.maxDamage} durability"><span style="width:${pct}%"></span></span>`;
  };

  const equipmentSlotHtml = (key, label) => {
    const item = equipmentData?.slots?.[key];
    if (!item) {
      return `<div class="equipment-slot equipment-slot--empty" title="${escapeHtml(label)}: empty">
        <span class="equipment-slot__icon equipment-slot__icon--empty" aria-hidden="true"></span>
        <span class="equipment-slot__label">${escapeHtml(label)}</span>
      </div>`;
    }
    const name = item.customName || item.name || item.label || item.material;
    return `<div class="equipment-slot" title="${escapeHtml(name)}${item.amount > 1 ? ' ×' + item.amount : ''}">
      <img class="equipment-slot__icon" src="/icons/${encodeURIComponent(item.icon || '')}" alt=""
           width="32" height="32" loading="lazy">
      ${item.amount > 1 ? `<span class="equipment-slot__count">×${item.amount}</span>` : ''}
      ${durabilityBar(item)}
      <span class="equipment-slot__label">${escapeHtml(label)}</span>
      <span class="equipment-slot__name" title="${escapeHtml(name)}">${escapeHtml(name)}</span>
    </div>`;
  };

  const renderEquipment = () => {
    const slot = root.querySelector('#equipment-slot');
    if (!slot) {
      return;
    }
    if (!canEquipment || equipmentState === 'hidden' || equipmentState === 'idle') {
      slot.innerHTML = '';
      return;
    }
    if (equipmentState === 'loading') {
      slot.innerHTML = `<div class="skeleton skeleton--line"></div>`;
      return;
    }
    if (equipmentState === 'error') {
      slot.innerHTML = `<p class="field-hint">Equipment could not be loaded right now.</p>`;
      return;
    }
    const source = equipmentData.source === 'live'
      ? 'Live from the server.'
      : equipmentData.source === 'snapshot' && equipmentData.capturedAt
        ? `Last snapshot ${relativeTime(equipmentData.capturedAt) || formatDateTime(equipmentData.capturedAt)}.`
        : 'No snapshot yet — equipment appears after the player has joined once.';
    slot.innerHTML = `
      <section class="panel equipment-panel" aria-labelledby="equipment-heading">
        <header class="panel__header">
          <div>
            <h2 class="panel__title" id="equipment-heading">Equipment</h2>
            <p class="panel__subtitle">${escapeHtml(source)} Drives the 3D model's armor too.</p>
          </div>
        </header>
        <div class="equipment-grid">
          ${EQUIPMENT_SLOTS.map(([key, label]) => equipmentSlotHtml(key, label)).join('')}
        </div>
      </section>`;
  };

  const openEconomyDialog = (op, rawAmount) => {
    if (!player) {
      return;
    }
    const amount = Number(rawAmount);
    if (!Number.isFinite(amount) || amount <= 0) {
      toast('Enter an amount greater than zero.', 'danger');
      return;
    }
    const currency = economyData?.currency ? ` ${economyData.currency}` : '';
    const before = economyData?.balance;
    const preview = Number.isFinite(before)
      ? `<p class="modal-paragraph">Balance: <strong>${escapeHtml(formatMoney(before))}</strong> → <strong>${escapeHtml(formatMoney(op === 'give' ? before + amount : before - amount))}</strong>${escapeHtml(currency)}</p>`
      : '';
    openDialog({
      title: op === 'give' ? `Give money to ${player.name}` : `Take money from ${player.name}`,
      subtitle: `${formatMoney(amount)}${escapeHtml(currency)}`,
      confirmLabel: op === 'give' ? 'Give' : 'Take',
      danger: op === 'take',
      bodyHtml: `${preview}<p class="field-hint">This goes through the server economy and is written to the audit log with both balances.</p>`,
      onSubmit: async () => {
        try {
          const result = await api.economyAction(uuid, op, amount);
          const unit = result.currency ? ` ${result.currency}` : '';
          toast(`${op === 'give' ? 'Gave' : 'Took'} ${formatMoney(result.amount)}${escapeHtml(unit)} — new balance ${formatMoney(result.balance)}${escapeHtml(unit)}.`, 'success');
          loadEconomy();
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

  // ---------------------------------------------------------------- backups

  const BACKUP_KINDS = {
    'wipe': { label: 'Wipe', icon: 'eraser' },
    'stats.reset': { label: 'Stats reset', icon: 'rotate' },
    'advancements.reset': { label: 'Advancements reset', icon: 'star' },
    'restore': { label: 'Restore', icon: 'undo' },
  };

  const loadBackups = async () => {
    if (!canRestore || !uuidValid) {
      return;
    }
    try {
      const data = await api.backups(uuid);
      if (disposed) {
        return;
      }
      backups = data.backups || [];
      renderBackups();
    } catch {
      // The backups panel simply stays empty on failure.
    }
  };

  const renderBackups = () => {
    const panel = root.querySelector('#backups-panel');
    const body = root.querySelector('#backups-body');
    const count = root.querySelector('#backups-count');
    if (!panel || !body || !canRestore) {
      return;
    }
    panel.hidden = false;
    const restorable = backups.filter((backup) => backup.status === 'ready' && backup.hasFile);
    if (count) {
      count.innerHTML = restorable.length
          ? `<span class="chip chip--sm">${restorable.length} restorable</span>`
          : '';
    }
    if (!backups.length) {
      body.innerHTML = `<div class="empty-state">
        <span class="empty-state__icon">${icon('history', 22)}</span>
        <h3>No backups yet</h3>
        <p>Wipes and resets save a snapshot here automatically before changing anything.</p>
      </div>`;
      return;
    }
    body.innerHTML = backups.map((backup) => {
      const meta = BACKUP_KINDS[backup.kind] || { label: backup.kind, icon: 'history' };
      const canRestoreRow = backup.status === 'ready' && backup.hasFile;
      return `<div class="backup-row">
        <span class="backup-row__icon">${icon(meta.icon, 16)}</span>
        <div class="backup-row__main">
          <strong>${escapeHtml(meta.label)}</strong>
          <span class="backup-row__sub" title="${escapeHtml(formatDateTime(backup.createdAt) || '')}">
            ${escapeHtml(relativeTime(backup.createdAt) || '')} · by ${escapeHtml(backup.actorName)} · snapshot #${backup.id}
          </span>
        </div>
        <div class="backup-row__actions">
          ${backup.status !== 'ready' ? `<span class="pill pill--neutral pill--sm">${escapeHtml(backup.status)}</span>` : ''}
          ${backup.status === 'ready' && !backup.hasFile ? '<span class="pill pill--neutral pill--sm" title="The snapshot file is no longer on disk">missing file</span>' : ''}
          ${canRestoreRow ? `<button type="button" class="btn btn--secondary btn--sm" data-action="restore-backup" data-id="${backup.id}">${icon('undo', 14)}<span>Restore</span></button>` : ''}
        </div>
      </div>`;
    }).join('');
  };

  const confirmRestore = (backup) => {
    if (!player) {
      return;
    }
    const meta = BACKUP_KINDS[backup.kind] || { label: backup.kind };
    openDialog({
      title: 'Restore backup',
      subtitle: `Roll ${player.name} back to the state captured ${relativeTime(backup.createdAt) || 'recently'}.`,
      confirmLabel: 'Restore',
      danger: true,
      bodyHtml: `<p class="modal-paragraph">This applies the <strong>${escapeHtml(meta.label)}</strong> snapshot: inventory, ender chest, position, vitals, effects, advancements and the kills/deaths statistics. The current state is saved as a new backup first, so the restore itself is undoable.</p>
        <p class="field-hint">Aggregate counters (blocks mined, distance travelled, items used/picked up, mob kills) are distributed across thousands of per-material statistics and cannot be written back through the server API — they stay as they are.</p>`,
      onSubmit: async () => {
        try {
          const result = await api.restoreBackup(uuid, backup.id);
          if (result?.queued) {
            toast(`Restore queued — applies when ${player.name} next joins.`, 'success');
          } else {
            toast('Player restored from backup.', 'success');
          }
          loadBackups();
          load({ quiet: true });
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

  const renderPlayerActions = () => {
    const slot = root.querySelector('#player-actions-slot');
    if (!slot) {
      return;
    }
    slot.innerHTML = player
      ? actionsPanelHtml({ player, account, actionsContext })
      : '';
  };

  const renderModeration = () => {
    const actionsSlot = root.querySelector('#actions-slot');
    const accessSlot = root.querySelector('#access-actions-slot');
    const punishmentsBody = root.querySelector('#punishments-body');
    const punishmentsCount = root.querySelector('#punishments-count');
    const notesFormSlot = root.querySelector('#notes-form-slot');
    const notesBody = root.querySelector('#notes-body');
    if (!actionsSlot || !punishmentsBody) {
      return;
    }
    actionsSlot.innerHTML = actionBarHtml();
    if (accessSlot) {
      accessSlot.innerHTML = accessActionsHtml();
    }
    punishmentsBody.innerHTML = punishmentsHtml();
    if (punishmentsCount) {
      const active = punishments.filter((punishment) => punishment.state === 'ACTIVE').length;
      punishmentsCount.innerHTML = active > 0
        ? `<span class="chip chip--sm chip--danger">${active} active</span>`
        : '';
    }
    if (notesFormSlot) {
      notesFormSlot.innerHTML = notesFormHtml();
    }
    if (notesBody) {
      notesBody.innerHTML = notesHtml();
    }
  };

  const disposeInventory = () => {
    if (inventoryController) {
      inventoryController.dispose();
      inventoryController = null;
    }
  };

  const renderBody = () => {
    if (disposed) {
      return;
    }
    if (loading) {
      disposeInventory();
      body.innerHTML = headSkeleton();
      return;
    }
    if (notFound) {
      disposeInventory();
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
      disposeInventory();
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
      const canViewInventory = can(account, INVENTORY_PERMISSIONS.view);
      const existingInventory = canViewInventory
        ? body.querySelector('#inventory-slot[data-inventory-mounted="true"]')
        : null;
      if (existingInventory) {
        // Update the surrounding profile in place so the inventory controller,
        // skin canvas and hover state are never detached from the document.
        const template = document.createElement('template');
        template.innerHTML = profileHtml(player, lastIp);
        const desired = Array.from(template.content.children);
        const inventoryIndex = desired.findIndex((node) => node.id === 'inventory-slot');
        for (const child of Array.from(body.children)) {
          if (child !== existingInventory) {
            child.remove();
          }
        }
        for (let i = 0; i < inventoryIndex; i++) {
          body.insertBefore(desired[i], existingInventory);
        }
        for (let i = inventoryIndex + 1; i < desired.length; i++) {
          body.appendChild(desired[i]);
        }
      } else {
        disposeInventory();
        body.innerHTML = profileHtml(player, lastIp);
        const inventorySlot = body.querySelector('#inventory-slot');
        if (canViewInventory && inventorySlot) {
          inventorySlot.dataset.inventoryMounted = 'true';
          inventoryController = createInventoryController(inventorySlot, {
            account,
            onChanged: () => afterAction(),
          });
        }
      }
      inventoryController?.update(player);
      renderStats();
      renderPlayerActions();
      renderModeration();
      renderBackups();
      renderEquipment();
      renderIntegrations();
      renderSkinHistory();
    }
  };

  const moderationSnapshot = () => JSON.stringify({
    standing: player ? [player.online, player.op, player.whitelisted, player.banned] : null,
    punishments,
    notes,
    lastIp,
    pending: (actionsContext?.pending || []).map((item) => [item.id, item.action, item.summary]),
  });

  const captureNoteDraft = () => root.querySelector('[data-note-form] [name="body"]')?.value || '';

  const restoreNoteDraft = (draft) => {
    const textarea = root.querySelector('[data-note-form] [name="body"]');
    if (textarea && draft) {
      textarea.value = draft;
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
    const draft = quiet ? captureNoteDraft() : '';
    if (quiet && player) {
      setRefreshing(true);
    } else {
      loading = true;
      error = null;
      renderBody();
    }
    try {
      const statsRequest = api.playerStats(uuid)
        .then((data) => ({ data, error: null }))
        .catch((error) => ({ data: null, error }));
      const [data, punishmentData, noteData, ipData, actionData, statsResult] = await Promise.all([
        api.player(uuid),
        api.punishments(uuid).catch(() => []),
        api.notes(uuid).catch(() => []),
        api.playerIp(uuid).catch(() => ({ ip: null })),
        api.playerActions(uuid).catch(() => null),
        statsRequest,
      ]);
      if (request !== requestId || disposed) {
        return;
      }
      player = data;
      punishments = punishmentData;
      notes = noteData;
      lastIp = ipData?.ip || null;
      actionsContext = actionData;
      if (statsResult.data) {
        statsData = statsResult.data;
        statsState = 'ready';
        statsError = null;
      } else if (statsResult.error?.status === 403) {
        statsData = null;
        statsState = 'forbidden';
        statsError = null;
      } else if (!statsData) {
        statsState = 'error';
        statsError = 'Could not load statistics for this player right now.';
      }
      loading = false;
      error = null;
      notFound = false;
      setRefreshing(false);
      ctx.setTitle(player.name);
      renderBody();
      restoreNoteDraft(draft);
      moderationKey = moderationSnapshot();
      loadEconomy();
      loadLuckPerms();
      loadSkinHistory();
      loadEquipment();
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

  // ------------------------------------------------------------ moderation actions

  const afterAction = () => {
    load({ quiet: true });
    inventoryController?.refresh({ quiet: true });
    loadBackups();
  };

  const runAction = ({ title, subtitle, confirmLabel, danger = false, withDuration = false, successMessage, call }) => {
    openModerationDialog({
      title,
      subtitle: subtitle || `Action against ${player?.name || 'this player'}.`,
      confirmLabel,
      danger,
      withDuration,
      onSubmit: async ({ reason, durationMinutes }) => {
        try {
          await call(reason, durationMinutes);
          toast(successMessage, 'success');
          afterAction();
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

  const confirmAction = ({ title, message, confirmLabel, danger = false, call, successMessage }) => {
    openDialog({
      title,
      subtitle: player?.name || '',
      confirmLabel,
      danger,
      bodyHtml: `<p class="modal-paragraph">${escapeHtml(message)}</p>`,
      onSubmit: async () => {
        try {
          await call();
          toast(successMessage, 'success');
          afterAction();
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

  const handleModerationAction = (name) => {
    if (!player) {
      return;
    }
    if (name === 'mod-kick') {
      runAction({
        title: `Kick ${player.name}`,
        confirmLabel: 'Kick player',
        danger: true,
        successMessage: `${player.name} was kicked.`,
        call: (reason) => api.kick(uuid, reason),
      });
    } else if (name === 'mod-warn') {
      runAction({
        title: `Warn ${player.name}`,
        confirmLabel: 'Send warning',
        successMessage: 'Warning recorded.',
        call: (reason) => api.warn(uuid, reason),
      });
    } else if (name === 'mod-mute') {
      runAction({
        title: `Mute ${player.name}`,
        confirmLabel: 'Mute player',
        withDuration: true,
        successMessage: 'Mute applied.',
        call: (reason, durationMinutes) => api.mute(uuid, reason, durationMinutes),
      });
    } else if (name === 'mod-ban') {
      runAction({
        title: `Ban ${player.name}`,
        confirmLabel: 'Ban player',
        danger: true,
        withDuration: true,
        successMessage: 'Ban applied.',
        call: (reason, durationMinutes) => api.ban(uuid, reason, durationMinutes),
      });
    } else if (name === 'mod-ipban') {
      runAction({
        title: `IP ban ${player.name}`,
        confirmLabel: 'IP ban player',
        danger: true,
        successMessage: 'IP ban applied. Accounts seen from this address will be blocked.',
        call: (reason) => api.ipBan(uuid, reason),
      });
    } else if (name === 'mod-pardon') {
      confirmAction({
        title: `Pardon ${player.name}`,
        message: 'This lifts every active ban for this player. The record stays in the history.',
        confirmLabel: 'Pardon',
        successMessage: 'Bans lifted.',
        call: () => api.pardon(uuid),
      });
    } else if (name === 'mod-op') {
      confirmAction({
        title: player.op ? 'Remove operator' : 'Grant operator',
        message: player.op
          ? `${player.name} will lose operator rights on this server.`
          : `${player.name} will be able to use operator commands on this server.`,
        confirmLabel: player.op ? 'Remove operator' : 'Make operator',
        danger: Boolean(player.op),
        successMessage: player.op ? 'Operator removed.' : 'Operator granted.',
        call: () => api.setOperator(uuid, !player.op),
      });
    } else if (name === 'mod-whitelist') {
      confirmAction({
        title: player.whitelisted ? 'Remove from whitelist' : 'Add to whitelist',
        message: player.whitelisted
          ? `${player.name} will not be able to join while the whitelist is enabled.`
          : `${player.name} will be able to join while the whitelist is enabled.`,
        confirmLabel: player.whitelisted ? 'Remove' : 'Add',
        danger: Boolean(player.whitelisted),
        successMessage: player.whitelisted ? 'Removed from whitelist.' : 'Added to whitelist.',
        call: () => api.setWhitelisted(uuid, !player.whitelisted),
      });
    }
  };

  const revokePunishment = (id) => {
    const punishment = punishments.find((entry) => entry.id === id);
    openDialog({
      title: 'Revoke punishment',
      subtitle: punishment ? `${punishment.typeLabel} for ${punishment.targetName}` : '',
      confirmLabel: 'Revoke',
      bodyHtml: '<p class="modal-paragraph">The punishment stays in the history marked as revoked, and the player can act again right away.</p>',
      onSubmit: async () => {
        try {
          await api.revokePunishment(id);
          toast('Punishment revoked.', 'success');
          afterAction();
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

  const addNote = async (form) => {
    const textarea = form.querySelector('[name="body"]');
    const button = form.querySelector('[data-action="add-note"]');
    const text = textarea.value.trim();
    if (!text) {
      toast('Write something first.', 'danger');
      textarea.focus();
      return;
    }
    setButtonBusy(button, true, 'Adding…');
    try {
      await api.addNote(uuid, text);
      textarea.value = '';
      toast('Note added.', 'success');
      notes = await api.notes(uuid).catch(() => notes);
      moderationKey = moderationSnapshot();
      renderModeration();
    } catch (err) {
      if (err.status !== 401) {
        toast(err.message, 'danger');
      }
    } finally {
      if (button.isConnected) {
        setButtonBusy(button, false);
      }
    }
  };

  const deleteNote = (id) => {
    openDialog({
      title: 'Delete note',
      confirmLabel: 'Delete',
      danger: true,
      bodyHtml: '<p class="modal-paragraph">This note will be removed for everyone. This cannot be undone.</p>',
      onSubmit: async () => {
        try {
          await api.deleteNote(id);
          toast('Note deleted.', 'success');
          afterAction();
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

  const onClick = (event) => {
    const action = event.target.closest('[data-action]');
    if (!action) {
      return;
    }
    const name = action.dataset.action;
    if (name === 'refresh') {
      load({ quiet: true });
      inventoryController?.refresh({ quiet: true });
    } else if (name === 'retry') {
      load();
    } else if (name === 'copy-uuid') {
      copyUuid(action);
    } else if (name === 'revoke-punishment') {
      revokePunishment(Number(action.dataset.id));
    } else if (name === 'view-logs') {
      ctx.navigate(`/logs?player=${encodeURIComponent(player.name)}`);
    } else if (name === 'delete-note') {
      deleteNote(Number(action.dataset.id));
    } else if (name === 'cancel-pending') {
      const id = Number(action.dataset.id);
      const item = (actionsContext?.pending || []).find((entry) => entry.id === id);
      if (item) {
        openCancelPendingDialog(item, { player, onDone: afterAction });
      }
    } else if (name === 'restore-backup') {
      const id = Number(action.dataset.id);
      const backup = backups.find((entry) => entry.id === id);
      if (backup) {
        confirmRestore(backup);
      }
    } else if (name === 'eco-chip') {
      const input = root.querySelector('.economy-form__amount');
      if (input) {
        input.value = action.dataset.amount;
        input.focus();
      }
    } else if (name === 'eco-give' || name === 'eco-take') {
      const input = root.querySelector('.economy-form__amount');
      openEconomyDialog(name === 'eco-give' ? 'give' : 'take', input?.value);
    } else if (name.startsWith('act-')) {
      openActionDialog(name.slice(4), {
        player,
        actionsContext,
        onDone: afterAction,
      });
    } else if (name.startsWith('mod-')) {
      handleModerationAction(name);
    }
  };

  const onSubmit = (event) => {
    const form = event.target.closest('[data-note-form]');
    if (!form) {
      return;
    }
    event.preventDefault();
    addNote(form);
  };

  const onPlayersEvent = (event) => {
    const changedUuid = event.detail?.uuid;
    if (changedUuid && changedUuid.toLowerCase() !== uuid) {
      return;
    }
    window.clearTimeout(refreshTimer);
    refreshTimer = window.setTimeout(() => {
      load({ quiet: true });
      inventoryController?.refresh({ quiet: true });
    }, 350);
  };

  root.addEventListener('click', onClick);
  root.addEventListener('submit', onSubmit);
  window.addEventListener('pm:players', onPlayersEvent);
  const pollTimer = window.setInterval(() => {
    if (document.visibilityState === 'visible' && !loading && !notFound) {
      load({ quiet: true });
      inventoryController?.refresh({ quiet: true });
    }
  }, 30000);

  ctx.setTitle('Player profile');
  renderBody();
  load();
  loadBackups();

  return () => {
    disposed = true;
    window.clearTimeout(refreshTimer);
    window.clearInterval(pollTimer);
    disposeInventory();
    root.removeEventListener('click', onClick);
    root.removeEventListener('submit', onSubmit);
    window.removeEventListener('pm:players', onPlayersEvent);
  };
}