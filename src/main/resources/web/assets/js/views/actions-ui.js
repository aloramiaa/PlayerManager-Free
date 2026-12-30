import { escapeHtml } from '../dom.js';
import { formatDateTime, relativeTime } from '../format.js';
import { icon } from '../icons.js';
import { can } from './moderation-ui.js';

export const ACTION_PERMISSIONS = {
  message: 'playermanager.actions.message',
  teleport: 'playermanager.actions.teleport',
  gamemode: 'playermanager.actions.gamemode',
  kill: 'playermanager.actions.kill',
  heal: 'playermanager.actions.heal',
  feed: 'playermanager.actions.feed',
  give: 'playermanager.actions.give',
  effects: 'playermanager.actions.effects',
  vitals: 'playermanager.actions.vitals',
  inventory: 'playermanager.actions.inventory',
  inventoryEdit: 'playermanager.inventory.edit',
  wipe: 'playermanager.actions.wipe',
  statsReset: 'playermanager.actions.stats.reset',
  advancementsReset: 'playermanager.actions.advancements.reset',
};

export const PERMISSION_FOR_ACTION = {
  message: 'message',
  teleport: 'teleport',
  gamemode: 'gamemode',
  kill: 'kill',
  heal: 'heal',
  feed: 'feed',
  give: 'give',
  'effects.add': 'effects',
  'effects.clear': 'effects',
  vitals: 'vitals',
  'inventory.clear': 'inventory',
  'inventory.slot.set': 'inventoryEdit',
  'inventory.slot.clear': 'inventoryEdit',
  'inventory.tab.clear': 'inventoryEdit',
  'inventory.enchant': 'inventoryEdit',
  'inventory.trim': 'inventoryEdit',
  'inventory.replace': 'inventoryEdit',
  wipe: 'wipe',
  'stats.reset': 'statsReset',
  'advancements.reset': 'advancementsReset',
};

const ACTION_GROUPS = [
  {
    title: 'Communication',
    items: [
      { id: 'message', label: 'Message', icon: 'message', permission: 'message' },
    ],
  },
  {
    title: 'Position & state',
    items: [
      { id: 'teleport', label: 'Teleport', icon: 'map-pin', permission: 'teleport' },
      { id: 'gamemode', label: 'Game mode', icon: 'gamepad', permission: 'gamemode' },
      { id: 'heal', label: 'Heal', icon: 'heart', permission: 'heal' },
      { id: 'feed', label: 'Feed', icon: 'food', permission: 'feed' },
      { id: 'vitals', label: 'Edit vitals', icon: 'sliders', permission: 'vitals' },
    ],
  },
  {
    title: 'Items & effects',
    items: [
      { id: 'give', label: 'Give item', icon: 'box', permission: 'give' },
      { id: 'effects-add', label: 'Add effect', icon: 'flask', permission: 'effects' },
      { id: 'effects-clear', label: 'Clear effects', icon: 'flask', permission: 'effects' },
      { id: 'clear-inventory', label: 'Clear inventory', icon: 'eraser', permission: 'inventory' },
    ],
  },
  {
    title: 'Danger zone',
    items: [
      { id: 'kill', label: 'Kill', icon: 'skull', permission: 'kill', danger: true, onlineOnly: true },
      { id: 'reset-stats', label: 'Reset stats', icon: 'rotate', permission: 'statsReset', danger: true },
      { id: 'reset-advancements', label: 'Reset advancements', icon: 'undo', permission: 'advancementsReset', danger: true },
      { id: 'wipe', label: 'Wipe data', icon: 'trash', permission: 'wipe', danger: true },
    ],
  },
];

export function visibleActionGroups(account) {
  return ACTION_GROUPS
    .map((group) => ({
      ...group,
      items: group.items.filter((item) => can(account, ACTION_PERMISSIONS[item.permission])),
    }))
    .filter((group) => group.items.length > 0);
}

function prettyEffect(id) {
  const raw = String(id || '').replace(/^minecraft:/, '').replace(/_/g, ' ');
  return raw ? raw.charAt(0).toUpperCase() + raw.slice(1) : 'Effect';
}

function titleCase(value) {
  const raw = String(value || '').toLowerCase();
  return raw ? raw.charAt(0).toUpperCase() + raw.slice(1) : '';
}

function compactNumber(value) {
  const number = Number(value);
  if (!Number.isFinite(number)) {
    return '—';
  }
  return Number.isInteger(number) ? String(number) : number.toFixed(1).replace(/\.0$/, '');
}

function liveStripHtml(player, actionsContext) {
  if (!player.online) {
    return `<div class="actions-banner">
      ${icon('clock', 16)}
      <span><strong>${escapeHtml(player.name)} is offline.</strong> Actions are queued and apply the next time they join. Kill needs the player online.</span>
    </div>`;
  }
  const live = actionsContext?.live;
  if (!live) {
    return '';
  }
  const effects = Array.isArray(live.effects) ? live.effects.length : 0;
  const items = [
    `<span class="vital vital--health">${icon('heart', 13)}<span>Health</span><strong>${compactNumber(live.health)} / ${compactNumber(live.maxHealth)}</strong></span>`,
    `<span class="vital vital--food">${icon('food', 13)}<span>Hunger</span><strong>${compactNumber(live.food)} / 20</strong></span>`,
    `<span class="vital vital--xp">${icon('spark', 13)}<span>XP</span><strong>Lv ${compactNumber(live.xpLevel)}</strong></span>`,
    `<span class="vital vital--mode">${icon('gamepad', 13)}<span>Mode</span><strong>${escapeHtml(titleCase(live.gameMode))}</strong></span>`,
  ];
  if (effects > 0) {
    items.push(`<span class="vital vital--effects">${icon('flask', 13)}<span>Effects</span><strong>${effects}</strong></span>`);
  }
  if (live.world) {
    items.push(`<span class="vital vital--position">${icon('map-pin', 13)}<span>${escapeHtml(live.world)}</span><strong>${compactNumber(live.x)}, ${compactNumber(live.y)}, ${compactNumber(live.z)}</strong></span>`);
  }
  return `<div class="vitals-strip" aria-label="Live player status">${items.join('')}</div>`;
}

function pendingHtml(player, account, pending) {
  if (!pending.length) {
    return '';
  }
  const rows = pending.map((item) => {
    const permissionKey = PERMISSION_FOR_ACTION[item.action];
    const canCancel = permissionKey && can(account, ACTION_PERMISSIONS[permissionKey]);
    const time = new Date(item.createdAt).toISOString();
    return `<div class="pending-item">
      <span class="pending-item__icon">${icon('clock', 15)}</span>
      <div class="pending-item__main">
        <strong>${escapeHtml(item.summary)}</strong>
        <span>${escapeHtml(item.actorName)} · <time datetime="${time}" title="${escapeHtml(formatDateTime(item.createdAt))}">${escapeHtml(relativeTime(item.createdAt))}</time></span>
      </div>
      ${canCancel
        ? `<button type="button" class="icon-btn icon-btn--sm" data-action="cancel-pending" data-id="${item.id}" aria-label="Cancel queued action: ${escapeHtml(item.summary)}" title="Cancel queued action">${icon('x', 14)}</button>`
        : ''}
    </div>`;
  }).join('');
  return `<div class="pending-block" aria-labelledby="pending-actions-heading">
    <div class="pending-block__head">
      <h3 id="pending-actions-heading">Queued for next join</h3>
      <span class="chip chip--sm">${pending.length}</span>
    </div>
    <div class="pending-list">${rows}</div>
  </div>`;
}

export function actionsPanelHtml({ player, account, actionsContext }) {
  const groups = visibleActionGroups(account);
  if (groups.length === 0) {
    return '';
  }
  const groupsHtml = groups.map((group) => `<div class="action-group">
    <h3 class="action-group__title">${escapeHtml(group.title)}</h3>
    <div class="action-grid">
      ${group.items.map((item) => {
        const disabled = item.onlineOnly && !player.online;
        const reason = disabled ? ' title="Player must be online"' : '';
        return `<button type="button" class="action-tile${item.danger ? ' action-tile--danger' : ''}" data-action="act-${item.id}"${disabled ? ' disabled' : ''}${reason}>
          <span class="action-tile__icon">${icon(item.icon, 17)}</span>
          <span class="action-tile__label">${escapeHtml(item.label)}</span>
        </button>`;
      }).join('')}
    </div>
  </div>`).join('');
  const pending = Array.isArray(actionsContext?.pending) ? actionsContext.pending : [];

  return `<section class="panel player-actions" aria-labelledby="player-actions-heading">
    <header class="panel__header">
      <div>
        <h2 class="panel__title" id="player-actions-heading">Player actions</h2>
        <p class="panel__subtitle">Changes apply immediately to online players. Edits for offline players wait for their next join.</p>
      </div>
    </header>
    ${liveStripHtml(player, actionsContext)}
    <div class="action-groups">${groupsHtml}</div>
    ${pendingHtml(player, account, pending)}
  </section>`;
}

export { prettyEffect };
