import { escapeHtml } from '../dom.js';
import { formatDateTime, formatNumber, relativeTime } from '../format.js';
import { icon } from '../icons.js';
import { can } from './moderation-ui.js';

export const STATS_PERMISSIONS = {
  view: 'playermanager.stats.view',
  resetStats: 'playermanager.actions.stats.reset',
  resetAdvancements: 'playermanager.actions.advancements.reset',
};

export const METRIC_META = {
  kills: { icon: 'sword', tone: 'red' },
  kd: { icon: 'spark', tone: 'ember' },
  mob_kills: { icon: 'skull', tone: 'slate' },
  deaths: { icon: 'heart', tone: 'amber' },
  blocks_mined: { icon: 'layers', tone: 'blue' },
  distance: { icon: 'compass', tone: 'green' },
  items_used: { icon: 'flask', tone: 'ember' },
  items_picked_up: { icon: 'inbox', tone: 'blue' },
  advancements: { icon: 'star', tone: 'amber' },
};

export function formatDistanceMeters(rawMeters) {
  const meters = Math.max(0, Number(rawMeters) || 0);
  if (meters >= 1000) {
    const km = meters / 1000;
    if (km >= 100) {
      return `${formatNumber(Math.round(km))} km`;
    }
    const digits = km >= 10 ? 1 : 2;
    return `${Number(km.toFixed(digits))} km`;
  }
  if (meters >= 100) {
    return `${formatNumber(Math.round(meters))} m`;
  }
  if (meters <= 0) {
    return '0 m';
  }
  return `${Number(meters.toFixed(1))} m`;
}

export function formatDistanceCm(rawCm) {
  return formatDistanceMeters((Number(rawCm) || 0) / 100);
}

export function formatMetricValue(kind, value) {
  const number = Number(value) || 0;
  if (kind === 'distance') {
    return formatDistanceMeters(number);
  }
  if (kind === 'decimal') {
    return number.toFixed(2);
  }
  return formatNumber(Math.round(number));
}

export function formatKd(value) {
  return (Number(value) || 0).toFixed(2);
}

function formatCoordinate(value) {
  const number = Number(value);
  if (!Number.isFinite(number)) {
    return '—';
  }
  const rounded = Math.round(number * 10) / 10;
  return Number.isInteger(rounded) ? String(rounded) : rounded.toFixed(1);
}

function coordinatesLabel(position) {
  return `${formatCoordinate(position.x)}, ${formatCoordinate(position.y)}, ${formatCoordinate(position.z)}`;
}

function statsTile(tone, iconName, label, value, hint) {
  return `<div class="stats-tile">
    <div class="stats-tile__head">
      <span class="stat-tile__icon stat-tile__icon--${tone}">${icon(iconName, 16)}</span>
      <span class="stats-tile__label">${escapeHtml(label)}</span>
    </div>
    <div class="stats-tile__value">${escapeHtml(value)}</div>
    <div class="stats-tile__hint">${escapeHtml(hint)}</div>
  </div>`;
}

function sourceBadge(stats) {
  if (stats.source === 'live') {
    return '<span class="pill pill--online"><span class="pill__dot"></span>Live from server</span>';
  }
  if (stats.source === 'snapshot' && stats.capturedAt) {
    const title = formatDateTime(stats.capturedAt) || '';
    return `<span class="pill pill--neutral" title="Captured ${escapeHtml(title)}">${icon('clock', 12)} Snapshot · ${escapeHtml(relativeTime(stats.capturedAt) || '')}</span>`;
  }
  return `<span class="pill pill--neutral">${icon('clock', 12)} Not captured</span>`;
}

function resetButtonsHtml(account) {
  const buttons = [];
  if (can(account, STATS_PERMISSIONS.resetStats)) {
    buttons.push(`<button type="button" class="btn btn--secondary btn--sm" data-action="act-reset-stats">
      ${icon('rotate', 14)}<span>Reset stats</span>
    </button>`);
  }
  if (can(account, STATS_PERMISSIONS.resetAdvancements)) {
    buttons.push(`<button type="button" class="btn btn--secondary btn--sm" data-action="act-reset-advancements">
      ${icon('undo', 14)}<span>Reset advancements</span>
    </button>`);
  }
  return buttons.join('');
}

function queuedNotices(stats) {
  const notices = [];
  if (stats.queued?.resetStats) {
    notices.push('A statistics reset is queued for this player\'s next join.');
  }
  if (stats.queued?.resetAdvancements) {
    notices.push('An advancements reset is queued for this player\'s next join.');
  }
  if (notices.length === 0) {
    return '';
  }
  return `<div class="stats-queued">${icon('clock', 15)}<div>${notices
    .map((notice) => `<span>${escapeHtml(notice)}</span>`)
    .join('')}</div></div>`;
}

function locationCard(iconName, label, position, extra = '') {
  if (!position || !position.world) {
    return `<div class="stats-location stats-location--empty">
      <span class="stats-location__icon">${icon(iconName, 17)}</span>
      <div class="stats-location__body">
        <span class="stats-location__label">${escapeHtml(label)}</span>
        <strong class="stats-location__world">Unknown</strong>
      </div>
    </div>`;
  }
  return `<div class="stats-location">
    <span class="stats-location__icon">${icon(iconName, 17)}</span>
    <div class="stats-location__body">
      <span class="stats-location__label">${escapeHtml(label)}</span>
      <strong class="stats-location__world">${escapeHtml(position.world)}</strong>
      <code class="stats-location__coords">${escapeHtml(coordinatesLabel(position))}</code>
      ${extra ? `<span class="stats-location__extra">${extra}</span>` : ''}
    </div>
  </div>`;
}

function frameMeta(frame) {
  switch (String(frame || '').toUpperCase()) {
    case 'GOAL':
      return { label: 'Goal', tone: 'goal' };
    case 'CHALLENGE':
      return { label: 'Challenge', tone: 'challenge' };
    default:
      return { label: 'Task', tone: 'task' };
  }
}

function advancementRow(entry) {
  const frame = frameMeta(entry.frame);
  const iconHtml = entry.icon
    ? `<img src="/icons/${encodeURIComponent(entry.icon)}" alt="" width="30" height="30" loading="lazy">`
    : icon('star', 20);
  let earned = '';
  if (entry.firstSeen) {
    earned = `<time datetime="${new Date(entry.firstSeen).toISOString()}" title="${escapeHtml(formatDateTime(entry.firstSeen) || '')}">${escapeHtml(relativeTime(entry.firstSeen) || '')}</time>`;
  }
  return `<div class="advancement-row">
    <span class="advancement-row__icon">${iconHtml}</span>
    <div class="advancement-row__body">
      <div class="advancement-row__title-row">
        <strong>${escapeHtml(entry.title || 'Advancement')}</strong>
        <span class="advancement-row__frame advancement-row__frame--${frame.tone}">${frame.label}</span>
      </div>
      ${entry.description ? `<p class="advancement-row__description">${escapeHtml(entry.description)}</p>` : ''}
      ${earned ? `<span class="advancement-row__earned">${icon('check', 12)} Earned ${earned}</span>` : ''}
    </div>
  </div>`;
}

export function statsPanelHtml({ stats, account }) {
  const header = (subtitle) => `<header class="panel__header stats-panel__header">
    <div>
      <h2 class="panel__title" id="stats-heading">Statistics</h2>
      <p class="panel__subtitle">${escapeHtml(subtitle)}</p>
    </div>
    <div class="stats-panel__actions">
      ${sourceBadge(stats)}
      <div class="stats-panel__buttons">${resetButtonsHtml(account)}</div>
    </div>
  </header>`;

  if (!stats || stats.source === 'empty') {
    return `<section class="panel stats-panel" aria-labelledby="stats-heading">
      ${header('No snapshot has been captured for this player yet.')}
      <div class="stats-empty">
        <span class="empty-state__icon">${icon('chart', 22)}</span>
        <div>
          <strong>No statistics captured yet</strong>
          <p>Statistics are captured automatically when this player joins, leaves or during periodic heartbeats.</p>
        </div>
      </div>
    </section>`;
  }

  const values = stats.stats || {};
  const completed = Number(values.advancementsCompleted) || 0;
  const total = Number(values.advancementsTotal) || 0;
  const advancementPercent = total > 0 ? Math.round((completed / total) * 100) : 0;
  const subtitle = stats.source === 'live'
    ? 'Live values read from the Paper API while this player is online.'
    : 'Cached snapshot refreshed on join, quit and periodic heartbeats.';
  const advancements = Array.isArray(stats.advancements) ? stats.advancements : [];
  const facing = stats.position && stats.position.world
    ? `Facing yaw ${formatCoordinate(stats.position.yaw)}° · pitch ${formatCoordinate(stats.position.pitch)}°`
    : '';

  const tiles = [
    statsTile('red', 'sword', 'Player kills', formatNumber(values.kills), 'Players defeated'),
    statsTile('amber', 'heart', 'Deaths', formatNumber(values.deaths), 'Times this player died'),
    statsTile('violet', 'spark', 'K/D ratio', formatKd(values.kd), `${formatNumber(values.kills)} kills / ${formatNumber(values.deaths)} deaths`),
    statsTile('slate', 'skull', 'Mobs killed', formatNumber(values.mobKills), 'Hostile and passive mobs'),
    statsTile('blue', 'layers', 'Blocks mined', formatNumber(values.blocksMined), 'Blocks broken'),
    statsTile('green', 'compass', 'Distance travelled', formatDistanceCm(values.distanceCm), 'Across all movement types'),
    statsTile('violet', 'flask', 'Items used', formatNumber(values.itemsUsed), 'Items used from the inventory'),
    statsTile('blue', 'inbox', 'Items picked up', formatNumber(values.itemsPickedUp), 'Items collected'),
    statsTile('amber', 'star', 'Advancements', `${formatNumber(completed)} / ${formatNumber(total)}`,
      total > 0 ? `${advancementPercent}% complete` : 'Advancements completed'),
  ].join('');

  return `<section class="panel stats-panel" aria-labelledby="stats-heading">
    ${header(subtitle)}
    ${queuedNotices(stats)}
    <div class="stats-body">
      <div class="stats-grid">${tiles}</div>
      <div class="stats-locations">
        ${locationCard('map-pin', 'Position', stats.position, escapeHtml(facing))}
        ${locationCard('globe', 'World spawn', stats.spawn)}
      </div>
      <div class="stats-playtime">
        <div class="stats-section-head">
          <div>
            <h3>Playtime — last 30 days</h3>
            <p>Daily playtime as recorded by panel sessions.</p>
          </div>
          <span class="chip chip--sm" data-playtime-total hidden></span>
        </div>
        <div class="playtime-chart" data-playtime-chart>
          <span class="skeleton skeleton--line" style="width: 100%; height: 64px"></span>
        </div>
      </div>
      <div class="stats-advancements">
        <div class="stats-section-head">
          <div>
            <h3>Advancements</h3>
            <p>${total > 0
              ? `${formatNumber(completed)} of ${formatNumber(total)} completed (${advancementPercent}%)`
              : 'Advancements completed by this player'}</p>
          </div>
          ${total > 0 ? `<span class="chip chip--sm">${advancementPercent}%</span>` : ''}
        </div>
        ${advancements.length > 0
          ? `<div class="advancement-list">${advancements.map(advancementRow).join('')}</div>`
          : `<div class="empty-mini stats-advancements__empty">
              <span class="empty-mini__icon">${icon('star', 17)}</span>
              <span>No advancements completed yet.</span>
            </div>`}
      </div>
    </div>
  </section>`;
}

export function statsErrorPanel(message = 'Could not load statistics for this player right now.') {
  return `<section class="panel stats-panel" aria-labelledby="stats-heading">
    <header class="panel__header">
      <div>
        <h2 class="panel__title" id="stats-heading">Statistics</h2>
        <p class="panel__subtitle">Cached snapshots and live Paper statistics.</p>
      </div>
    </header>
    <div class="empty-mini empty-mini--error stats-error">
      <span class="empty-mini__icon">${icon('alert', 17)}</span>
      <span>${escapeHtml(message)}</span>
    </div>
  </section>`;
}

export function statsSkeletonPanel() {
  return `<section class="panel stats-panel stats-panel--skeleton" aria-hidden="true">
    <header class="panel__header">
      <div>
        <span class="skeleton skeleton--line" style="width: 140px; height: 16px"></span>
        <span class="skeleton skeleton--line" style="width: 280px; margin-top: 8px"></span>
      </div>
    </header>
    <div class="stats-body">
      <div class="stats-grid">
        ${[0, 1, 2, 3, 4, 5].map(() => `<div class="stats-tile">
          <span class="skeleton skeleton--line" style="width: 55%; height: 12px"></span>
          <span class="skeleton skeleton--line" style="width: 45%; height: 22px; margin-top: 14px"></span>
          <span class="skeleton skeleton--line" style="width: 70%; margin-top: 8px"></span>
        </div>`).join('')}
      </div>
      <div class="stats-locations">
        ${[0, 1].map(() => `<div class="stats-location">
          <span class="skeleton skeleton--icon" style="width: 34px; height: 34px; border-radius: 10px"></span>
          <div class="stats-location__body">
            <span class="skeleton skeleton--line" style="width: 60px; height: 10px"></span>
            <span class="skeleton skeleton--line" style="width: 120px; margin-top: 6px"></span>
          </div>
        </div>`).join('')}
      </div>
    </div>
  </section>`;
}
