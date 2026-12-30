import { escapeHtml } from '../dom.js';
import { formatDateTime, relativeTime } from '../format.js';
import { icon } from '../icons.js';

export const MODERATION_PERMISSIONS = {
  kick: 'playermanager.moderation.kick',
  warn: 'playermanager.moderation.warn',
  mute: 'playermanager.moderation.mute',
  ban: 'playermanager.moderation.ban',
  ipBan: 'playermanager.moderation.ipban',
  pardon: 'playermanager.moderation.pardon',
  op: 'playermanager.moderation.op',
  whitelist: 'playermanager.moderation.whitelist',
  notes: 'playermanager.moderation.notes',
};

export function can(account, permission) {
  const permissions = account?.permissions || [];
  return permissions.includes('*') || permissions.includes(permission);
}

/**
 * Revoking depends on the punishment type, so the caller needs any of the
 * three permissions to offer the button at all.
 */
export function canRevokePunishment(account) {
  return can(account, MODERATION_PERMISSIONS.pardon)
    || can(account, MODERATION_PERMISSIONS.mute)
    || can(account, MODERATION_PERMISSIONS.warn);
}

const TYPE_META = {
  BAN: { label: 'Ban', tone: 'banned', iconName: 'ban' },
  TEMP_BAN: { label: 'Temporary ban', tone: 'banned', iconName: 'clock' },
  IP_BAN: { label: 'IP ban', tone: 'banned', iconName: 'globe' },
  MUTE: { label: 'Mute', tone: 'amber', iconName: 'message-off' },
  WARN: { label: 'Warning', tone: 'slate', iconName: 'alert' },
};

export function punishmentMeta(type) {
  return TYPE_META[type] || { label: type, tone: 'slate', iconName: 'info' };
}

const STATE_META = {
  ACTIVE: { label: 'Active', tone: 'banned' },
  EXPIRED: { label: 'Expired', tone: 'neutral' },
  REVOKED: { label: 'Revoked', tone: 'neutral' },
};

export function punishmentStateMeta(state) {
  return STATE_META[state] || { label: state, tone: 'neutral' };
}

function expiryLine(punishment) {
  if (punishment.state === 'ACTIVE' && punishment.expiresAt) {
    return `Expires ${escapeHtml(formatDateTime(punishment.expiresAt))} (${escapeHtml(relativeTime(punishment.expiresAt))})`;
  }
  if (punishment.state === 'EXPIRED' && punishment.expiresAt) {
    return `Expired ${escapeHtml(relativeTime(punishment.expiresAt))}`;
  }
  if (punishment.state === 'REVOKED') {
    return `Revoked ${punishment.revokedAt ? escapeHtml(relativeTime(punishment.revokedAt)) : ''}`;
  }
  return 'No expiry';
}

/**
 * One punishment row. When showTarget is true the player name links to the
 * profile, which is how the moderation overview page uses it.
 */
export function punishmentRow(punishment, { showTarget = false, revoke = false } = {}) {
  const meta = punishmentMeta(punishment.type);
  const state = punishmentStateMeta(punishment.state);
  const name = showTarget
    ? `<a class="punishment__target" href="/players/${encodeURIComponent(punishment.targetUuid)}" data-link>${escapeHtml(punishment.targetName)}</a>`
    : `<strong class="punishment__target">${escapeHtml(punishment.targetName)}</strong>`;
  const canRevoke = revoke && punishment.state === 'ACTIVE';
  return `<div class="punishment" data-punishment-id="${punishment.id}">
    <span class="punishment__icon punishment__icon--${meta.tone}">${icon(meta.iconName, 16)}</span>
    <div class="punishment__main">
      <div class="punishment__title-row">
        ${name}
        <span class="pill pill--${meta.tone === 'banned' ? 'banned' : meta.tone === 'amber' ? 'warning' : 'neutral'}">${escapeHtml(meta.label)}</span>
        <span class="chip chip--sm chip--${state.tone === 'neutral' ? 'muted' : 'danger'}">${escapeHtml(state.label)}</span>
      </div>
      <p class="punishment__reason">${escapeHtml(punishment.reason || 'No reason recorded.')}</p>
      <div class="punishment__meta">
        <span>${icon('shield', 13)} ${escapeHtml(punishment.staffName)}</span>
        <span>${icon('clock', 13)} ${escapeHtml(formatDateTime(punishment.createdAt))}</span>
        <span>${icon('calendar', 13)} ${expiryLine(punishment)}</span>
      </div>
    </div>
    ${canRevoke
      ? `<button type="button" class="btn btn--secondary btn--sm" data-action="revoke-punishment" data-id="${punishment.id}" data-name="${escapeHtml(punishment.targetName)}">
          ${icon('undo', 14)}<span>Revoke</span>
        </button>`
      : ''}
  </div>`;
}

export function punishmentEmpty(message) {
  return `<div class="empty-mini">
    <span class="empty-mini__icon">${icon('check', 17)}</span>
    <span>${escapeHtml(message)}</span>
  </div>`;
}

export function noteRow(note, { canDelete = false } = {}) {
  return `<div class="note" data-note-id="${note.id}">
    <div class="note__head">
      <span class="note__author">${icon('note', 13)} ${escapeHtml(note.authorName)}</span>
      <time datetime="${new Date(note.createdAt).toISOString()}" title="${escapeHtml(formatDateTime(note.createdAt))}">${escapeHtml(relativeTime(note.createdAt))}</time>
      ${canDelete
        ? `<button type="button" class="icon-btn icon-btn--sm" data-action="delete-note" data-id="${note.id}" aria-label="Delete note" title="Delete note">${icon('trash', 14)}</button>`
        : ''}
    </div>
    <p class="note__body">${escapeHtml(note.body)}</p>
  </div>`;
}

export function noteEmpty() {
  return `<div class="empty-mini">
    <span class="empty-mini__icon">${icon('note', 17)}</span>
    <span>No staff notes yet. Notes are only visible to panel staff.</span>
  </div>`;
}

const ACTION_LABELS = {
  'moderation.kick': 'Kicked a player',
  'moderation.warn': 'Warned a player',
  'moderation.mute': 'Muted a player',
  'moderation.unmute': 'Unmuted a player',
  'moderation.ban': 'Banned a player',
  'moderation.tempban': 'Temporarily banned a player',
  'moderation.ipban': 'IP banned a player',
  'moderation.pardon': 'Pardoned a player',
  'moderation.revoke': 'Revoked a punishment',
  'moderation.op': 'Granted operator',
  'moderation.deop': 'Removed operator',
  'moderation.whitelist.add': 'Whitelisted a player',
  'moderation.whitelist.remove': 'Removed from whitelist',
  'moderation.whitelist.enabled': 'Enabled the whitelist',
  'moderation.whitelist.disabled': 'Disabled the whitelist',
  'moderation.note.add': 'Added a staff note',
  'moderation.note.remove': 'Deleted a staff note',
  'action.message': 'Messaged a player',
  'action.teleport': 'Teleported a player',
  'action.gamemode': 'Changed a player\'s game mode',
  'action.kill': 'Killed a player',
  'action.heal': 'Healed a player',
  'action.feed': 'Fed a player',
  'action.give': 'Gave items to a player',
  'action.effects.add': 'Added a potion effect',
  'action.effects.clear': 'Cleared potion effects',
  'action.vitals': 'Edited player vitals',
  'action.inventory.clear': 'Cleared a player\'s inventory',
  'action.inventory.slot.set': 'Set an inventory slot item',
  'action.inventory.slot.clear': 'Cleared an inventory slot',
  'action.inventory.tab.clear': 'Cleared an inventory tab',
  'action.inventory.enchant': 'Edited item enchantments',
  'action.inventory.trim': 'Edited an armor trim',
  'action.inventory.replace': 'Replaced inventory items',
  'action.wipe': 'Wiped player data',
  'action.stats.reset': 'Reset player statistics',
  'action.advancements.reset': 'Reset player advancements',
  'action.pending.cancel': 'Cancelled a queued action',
};

export function auditActionLabel(action) {
  return ACTION_LABELS[action] || action;
}

function formatAuditValue(value) {
  if (Array.isArray(value)) {
    return value.map((item) => formatAuditValue(item)).join(', ');
  }
  if (value && typeof value === 'object') {
    const entries = Object.entries(value);
    if (entries.length === 0) return '';
    return entries.map(([key, nested]) => `${key}: ${formatAuditValue(nested)}`).join(', ');
  }
  return String(value);
}

export function auditDetailLines(detail) {
  if (!detail || typeof detail !== 'object') {
    return [];
  }
  return Object.entries(detail)
    .filter(([, value]) => {
      if (value === null || value === undefined || value === '') return false;
      if (Array.isArray(value) && value.length === 0) return false;
      if (value && typeof value === 'object' && !Array.isArray(value) && Object.keys(value).length === 0) return false;
      return true;
    })
    .map(([key, value]) => `${key}: ${formatAuditValue(value)}`);
}