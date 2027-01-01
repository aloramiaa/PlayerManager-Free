import { api } from '../api.js';
import { escapeHtml, setButtonBusy, toast } from '../dom.js';
import { formatDateTime, relativeTime } from '../format.js';
import { icon } from '../icons.js';
import { createSkinModel } from '../inventory-model.js';
import { openDialog } from '../modal.js';
import { can } from './moderation-ui.js';
import { loadItemIndex, prettyItemId } from './player-actions.js';

export const INVENTORY_PERMISSIONS = {
  view: 'playermanager.inventory.view',
  edit: 'playermanager.inventory.edit',
};

const TABS = [
  { id: 'inventory', label: 'Inventory', icon: 'box' },
  { id: 'armor', label: 'Armor', icon: 'shield' },
  { id: 'offhand', label: 'Off-hand', icon: 'spark' },
  { id: 'enderChest', label: 'Ender chest', icon: 'inbox' },
];

const ARMOR_SLOTS = [
  { slot: 3, label: 'Helmet' },
  { slot: 2, label: 'Chestplate' },
  { slot: 1, label: 'Leggings' },
  { slot: 0, label: 'Boots' },
];

function prettyKey(raw) {
  const value = String(raw || '').replace(/^minecraft:/, '').replace(/_/g, ' ').trim();
  return value
    ? value.split(/\s+/).map((part) => part.charAt(0).toUpperCase() + part.slice(1)).join(' ')
    : '';
}

function romanLevel(level) {
  const value = Number(level);
  if (!Number.isInteger(value) || value < 1 || value > 3999) {
    return `Lv ${Number.isFinite(value) ? value : '?'}`;
  }
  const numerals = [
    [1000, 'M'], [900, 'CM'], [500, 'D'], [400, 'CD'],
    [100, 'C'], [90, 'XC'], [50, 'L'], [40, 'XL'],
    [10, 'X'], [9, 'IX'], [5, 'V'], [4, 'IV'], [1, 'I'],
  ];
  let remaining = value;
  let result = '';
  for (const [amount, symbol] of numerals) {
    while (remaining >= amount) {
      result += symbol;
      remaining -= amount;
    }
  }
  return result;
}

function slotDescription(tab, slot) {
  if (tab === 'armor') {
    return ARMOR_SLOTS.find((entry) => entry.slot === slot)?.label || `Armor slot ${slot + 1}`;
  }
  if (tab === 'offhand') {
    return 'Off-hand';
  }
  if (tab === 'enderChest') {
    return `Ender chest slot ${slot + 1}`;
  }
  if (slot <= 8) {
    return `Hotbar slot ${slot + 1}`;
  }
  return `Inventory slot ${slot + 1}`;
}

function iconUrl(file) {
  if (!file) {
    return '/assets/item-placeholder.svg';
  }
  return `/icons/${encodeURIComponent(file)}`;
}

function enchantLine(id, level) {
  return `${prettyKey(id)} ${romanLevel(level)}`;
}

function trimLine(trim) {
  if (!trim || !trim.pattern || !trim.material) {
    return '';
  }
  return `${prettyKey(trim.material)} ${prettyKey(trim.pattern)}`;
}

function itemSummaryHtml(item) {
  if (!item) {
    return '';
  }
  const parts = [];
  if (item.customName) {
    parts.push(`<span class="item-fact item-fact--name">${escapeHtml(item.customName)}</span>`);
  }
  if (item.amount > 1) {
    parts.push(`<span class="item-fact">× ${escapeHtml(item.amount)}</span>`);
  }
  return parts.join('');
}

function itemFactsHtml(item) {
  if (!item) {
    return '';
  }
  const rows = [];
  rows.push(`<div class="slot-fact"><span>Item ID</span><code>${escapeHtml(item.material)}</code></div>`);
  rows.push(`<div class="slot-fact"><span>Amount</span><strong>${escapeHtml(item.amount)} / ${escapeHtml(item.maxStackSize)}</strong></div>`);
  if (item.maxDamage) {
    const remaining = Math.max(0, item.maxDamage - (item.damage || 0));
    rows.push(`<div class="slot-fact"><span>Durability</span><strong>${escapeHtml(remaining)} / ${escapeHtml(item.maxDamage)}</strong></div>`);
  }
  if (item.unbreakable) {
    rows.push('<div class="slot-fact"><span>Unbreakable</span><strong>Yes</strong></div>');
  }
  if (Array.isArray(item.enchantments) && item.enchantments.length > 0) {
    rows.push(`<div class="slot-fact"><span>Enchantments</span><strong>${item.enchantments
      .map((enchant) => escapeHtml(enchantLine(enchant.id, enchant.level))).join(', ')}</strong></div>`);
  }
  if (item.trim?.pattern) {
    rows.push(`<div class="slot-fact"><span>Armor trim</span><strong>${escapeHtml(trimLine(item.trim))}</strong></div>`);
  }
  if (item.potion) {
    rows.push(`<div class="slot-fact"><span>Potion</span><strong>${escapeHtml(prettyKey(item.potion))}</strong></div>`);
  }
  if (Array.isArray(item.lore) && item.lore.length > 0) {
    rows.push(`<div class="slot-fact slot-fact--lore"><span>Lore</span><strong>${item.lore
      .map((line) => escapeHtml(line)).join('<br>')}</strong></div>`);
  }
  return `<div class="slot-facts">${rows.join('')}</div>`;
}

function shulkerSlots(item) {
  if (!item?.shulker || !Array.isArray(item.shulker.slots)) {
    return [];
  }
  return item.shulker.slots;
}

function shulkerPreviewHtml(item) {
  const slots = shulkerSlots(item);
  if (slots.length === 0) {
    return '';
  }
  const cells = slots.map((nested, index) => {
    if (!nested) {
      return `<span class="shulker-slot is-empty" data-shulker-slot="${index}" aria-label="Empty slot ${index + 1}"></span>`;
    }
    const stacks = nested.amount > 1 ? `<span class="slot-amount">${escapeHtml(nested.amount)}</span>` : '';
    const title = `${nested.name} × ${nested.amount} (${nested.material})`;
    return `<span class="shulker-slot" data-shulker-slot="${index}" title="${escapeHtml(title)}" aria-label="${escapeHtml(title)}">
      <img src="${escapeHtml(iconUrl(nested.icon))}" alt="" width="28" height="28" loading="lazy">
      ${stacks}
    </span>`;
  }).join('');
  const count = Number(item.shulker.count) || 0;
  return `<section class="shulker-preview" aria-label="Shulker box contents">
    <div class="shulker-preview__head">
      <h3>${icon('box', 15)} Shulker contents</h3>
      <span class="chip chip--sm">${count} / ${slots.length}</span>
    </div>
    <div class="shulker-grid">${cells}</div>
  </section>`;
}

function tooltipHtml(item, editable) {
  const lines = [];
  lines.push(`<strong class="item-tooltip__name">${escapeHtml(item.name)}</strong>`);
  if (item.customName) {
    lines.push(`<span class="item-tooltip__sub">${escapeHtml(item.label)}</span>`);
  }
  lines.push(`<code class="item-tooltip__id">${escapeHtml(item.material)}</code>`);
  if (item.amount > 1) {
    lines.push(`<span class="item-tooltip__line">Amount: ${escapeHtml(item.amount)} / ${escapeHtml(item.maxStackSize)}</span>`);
  }
  if (item.maxDamage) {
    const remaining = Math.max(0, item.maxDamage - (item.damage || 0));
    lines.push(`<span class="item-tooltip__line">Durability: ${escapeHtml(remaining)} / ${escapeHtml(item.maxDamage)}</span>`);
  }
  if (item.unbreakable) {
    lines.push('<span class="item-tooltip__line">Unbreakable</span>');
  }
  if (Array.isArray(item.enchantments) && item.enchantments.length > 0) {
    const list = item.enchantments
      .map((enchant) => `<span class="item-tooltip__enchant">${escapeHtml(enchantLine(enchant.id, enchant.level))}</span>`)
      .join('');
    lines.push(`<div class="item-tooltip__enchants">${list}</div>`);
  }
  if (item.trim?.pattern) {
    lines.push(`<span class="item-tooltip__line">Trim: ${escapeHtml(trimLine(item.trim))}</span>`);
  }
  if (item.shulker) {
    const count = Number(item.shulker.count) || 0;
    const names = shulkerSlots(item).filter(Boolean).slice(0, 6)
      .map((nested) => `${escapeHtml(nested.name)}${nested.amount > 1 ? ` ×${escapeHtml(nested.amount)}` : ''}`);
    lines.push(`<div class="item-tooltip__shulker">${icon('box', 13)}<span>Shulker box · ${count} item${count === 1 ? '' : 's'}</span></div>`);
    if (names.length > 0) {
      lines.push(`<span class="item-tooltip__line">${names.join(', ')}</span>`);
    }
  }
  lines.push(`<span class="item-tooltip__hint">${editable ? 'Click to edit this slot' : 'Click for details'}</span>`);
  return lines.join('');
}

function slotHtml(tab, slot, item, editable) {
  const label = item
    ? `${item.name}${item.amount > 1 ? ` × ${item.amount}` : ''} in ${slotDescription(tab, slot).toLowerCase()}`
    : `Empty ${slotDescription(tab, slot).toLowerCase()}`;
  const classes = ['inventory-slot'];
  if (!item) {
    classes.push('inventory-slot--empty');
  }
  if (item?.shulker) {
    classes.push('inventory-slot--shulker');
  }
  if (item?.trim?.pattern) {
    classes.push('inventory-slot--trimmed');
  }
  let inner = '';
  if (item) {
    const amount = item.amount > 1 ? `<span class="slot-amount">${escapeHtml(item.amount)}</span>` : '';
    const glint = item.enchantments?.length ? '<span class="slot-glint" aria-hidden="true"></span>' : '';
    const trim = item.trim?.pattern ? '<span class="slot-trim" aria-hidden="true"></span>' : '';
    inner = `<img src="${escapeHtml(iconUrl(item.icon))}" alt="" width="40" height="40" loading="lazy"
        draggable="false">${amount}${glint}${trim}`;
  }
  return `<button type="button" class="${classes.join(' ')}" data-inv-slot="${slot}" data-tab="${tab}"
    aria-label="${escapeHtml(label)}"${editable ? '' : ' data-readonly="true"'}>
    ${inner}
  </button>`;
}

function gridHtml(tab, items, editable) {
  if (tab === 'inventory') {
    const main = [];
    for (let slot = 9; slot < 36; slot++) {
      main.push(slotHtml(tab, slot, items[slot], editable));
    }
    const hotbar = [];
    for (let slot = 0; slot < 9; slot++) {
      hotbar.push(slotHtml(tab, slot, items[slot], editable));
    }
    return `<div class="slot-group">
        <div class="slot-group__label">Storage</div>
        <div class="inventory-grid inventory-grid--main">${main.join('')}</div>
      </div>
      <div class="slot-divider" aria-hidden="true"></div>
      <div class="slot-group">
        <div class="slot-group__label">Hotbar</div>
        <div class="inventory-grid inventory-grid--hotbar">${hotbar.join('')}</div>
      </div>`;
  }
  if (tab === 'armor') {
    return `<div class="inventory-armor-grid">${ARMOR_SLOTS.map(({ slot, label }) => `<div class="armor-slot">
        <div class="slot-group__label">${escapeHtml(label)}</div>
        ${slotHtml(tab, slot, items[slot], editable)}
      </div>`).join('')}</div>`;
  }
  if (tab === 'offhand') {
    return `<div class="slot-group slot-group--single">
      <div class="slot-group__label">Off-hand</div>
      <div class="inventory-grid inventory-grid--single">${slotHtml(tab, 0, items[0], editable)}</div>
    </div>`;
  }
  const cells = [];
  for (let slot = 0; slot < 27; slot++) {
    cells.push(slotHtml(tab, slot, items[slot], editable));
  }
  return `<div class="slot-group">
    <div class="slot-group__label">Ender chest</div>
    <div class="inventory-grid inventory-grid--ender">${cells.join('')}</div>
  </div>`;
}

function tabCount(items) {
  return (items || []).filter(Boolean).length;
}

function statusHtml(context, player) {
  const queued = Number(context?.queuedCount) || 0;
  const queueNote = queued > 0
    ? ` ${queued} queued edit${queued === 1 ? '' : 's'} shown.`
    : '';
  if (context?.source === 'live') {
    return `<div class="inventory-status inventory-status--live">
      ${icon('activity', 15)}
      <span><strong>Live inventory.</strong> Changes apply immediately while ${escapeHtml(player.name)} is online.</span>
    </div>`;
  }
  if (context?.source === 'snapshot') {
    const captured = context.capturedAt;
    const relative = captured ? relativeTime(captured) : 'an earlier session';
    const exact = captured ? formatDateTime(captured) : '';
    return `<div class="inventory-status inventory-status--snapshot">
      ${icon('clock', 15)}
      <span><strong>Offline snapshot</strong> captured ${escapeHtml(relative)}${exact ? ` <span class="inventory-status__time">(${escapeHtml(exact)})</span>` : ''}.
        Edits are queued and applied when ${escapeHtml(player.name)} next joins.${queueNote}</span>
    </div>`;
  }
  return `<div class="inventory-status inventory-status--empty">
    ${icon('info', 15)}
    <span><strong>No snapshot captured yet.</strong> ${escapeHtml(player.name)} has not been seen online since inventory snapshots were enabled.
      Edits can still be queued and will apply when they next join.${queueNote}</span>
  </div>`;
}

function openHint(player) {
  return player.online ? 'Applied immediately while online.' : 'Queued and applied on their next join.';
}

function collectEnchantRows(container) {
  const rows = Array.from(container.querySelectorAll('[data-enchant-row]'));
  const map = {};
  for (const row of rows) {
    const select = row.querySelector('[data-enchant-id]');
    const levelInput = row.querySelector('[data-enchant-level]');
    const id = select?.value || '';
    const level = Number(levelInput?.value);
    if (!id) {
      return { ok: false, message: 'Choose an enchantment for every row.', focus: select };
    }
    if (!Number.isInteger(level) || level < 1 || level > 255) {
      return { ok: false, message: 'Enchantment levels must be whole numbers between 1 and 255.', focus: levelInput };
    }
    if (Object.prototype.hasOwnProperty.call(map, id)) {
      return { ok: false, message: 'Each enchantment can only appear once.', focus: select };
    }
    map[id] = level;
  }
  return { ok: true, map };
}

function enchantOptionHtml(catalog, selectedId) {
  const entries = Array.isArray(catalog?.enchantments) ? catalog.enchantments : [];
  return entries.map((entry) => {
    const id = entry.id;
    const label = `${prettyKey(id)}${entry.maxLevel ? ` · max ${romanLevel(entry.maxLevel)}` : ''}`;
    return `<option value="${escapeHtml(id)}"${id === selectedId ? ' selected' : ''}>${escapeHtml(label)}</option>`;
  }).join('');
}

function enchantRowHtml(catalog, entry = null) {
  const entries = Array.isArray(catalog?.enchantments) ? catalog.enchantments : [];
  const fallbackId = entries[0]?.id || '';
  const selectedId = entry?.id || fallbackId;
  const level = entry?.level || 1;
  return `<div class="enchant-row" data-enchant-row>
    <select class="input" data-enchant-id aria-label="Enchantment">
      ${enchantOptionHtml(catalog, selectedId)}
    </select>
    <input class="input enchant-row__level" data-enchant-level type="number" min="1" max="255" step="1"
      value="${escapeHtml(level)}" aria-label="Enchantment level">
    <button type="button" class="icon-btn icon-btn--sm" data-enchant-remove aria-label="Remove enchantment" title="Remove enchantment">${icon('x', 14)}</button>
  </div>`;
}

function renderEnchantRows(container, catalog, enchantments) {
  const rows = Array.isArray(enchantments) ? enchantments : [];
  container.innerHTML = rows.length > 0
    ? rows.map((entry) => enchantRowHtml(catalog, entry)).join('')
    : `<p class="enchant-empty" data-enchant-empty>No enchantments on this item.</p>`;
}

function enrichRowsAfterRender(container, catalog) {
  const empty = container.querySelector('[data-enchant-empty]');
  if (empty) {
    empty.remove();
  }
  const wrapper = document.createElement('div');
  wrapper.innerHTML = enchantRowHtml(catalog);
  const row = wrapper.firstElementChild;
  container.appendChild(row);
  row.querySelector('[data-enchant-id]')?.focus();
  return row;
}

function setupPicker({ root, search, results, selected, hidden, onChange }) {
  let items = [];
  let activeId = '';
  let byId = new Map();

  const renderResults = (query) => {
    if (items.length === 0) {
      results.innerHTML = '<div class="item-empty">Loading item catalog…</div>';
      return;
    }
    const terms = String(query || '').toLowerCase().split(/\s+/).filter(Boolean);
    const matches = [];
    for (const item of items) {
      const haystack = `${item.label} ${item.id}`.toLowerCase();
      if (terms.every((term) => haystack.includes(term))) {
        matches.push(item);
        if (matches.length >= 48) {
          break;
        }
      }
    }
    if (matches.length === 0) {
      results.innerHTML = `<div class="item-empty">No items match “${escapeHtml(query)}”.</div>`;
      return;
    }
    results.innerHTML = matches.map((item) => `<button type="button" class="item-option${item.id === activeId ? ' is-selected' : ''}"
      data-item-id="${escapeHtml(item.id)}" role="option" aria-selected="${item.id === activeId}" title="${escapeHtml(item.id)}">
      <img src="${escapeHtml(iconUrl(item.file))}" alt="" width="26" height="26" loading="lazy">
      <span>${escapeHtml(item.label)}</span>
    </button>`).join('');
  };

  const selectItem = (item) => {
    activeId = item.id;
    hidden.value = item.id;
    selected.innerHTML = `<img src="${escapeHtml(iconUrl(item.file))}" alt="" width="32" height="32">
      <span><strong>${escapeHtml(item.label)}</strong><code>${escapeHtml(item.id)}</code></span>`;
    renderResults(search.value);
    onChange?.(item);
  };

  search.addEventListener('input', () => renderResults(search.value));
  results.addEventListener('click', (event) => {
    const button = event.target.closest('[data-item-id]');
    if (!button) {
      return;
    }
    const item = byId.get(button.dataset.itemId);
    if (item) {
      selectItem(item);
    }
  });
  renderResults('');

  loadItemIndex()
    .then((list) => {
      if (!root.isConnected) {
        return;
      }
      items = list;
      byId = new Map(items.map((item) => [item.id, item]));
      renderResults(search.value);
    })
    .catch((error) => {
      if (!root.isConnected) {
        return;
      }
      results.innerHTML = `<div class="item-empty">${escapeHtml(error.message || 'Could not load the item catalog.')}</div>`;
    });

  return {
    selectItem,
    selected: () => byId.get(activeId) || null,
  };
}

function setInlineBusy(button, busy, label) {
  if (!button) {
    return;
  }
  if (busy) {
    button.dataset.inventoryLabel = button.innerHTML;
    setButtonBusy(button, true, label || 'Working…');
  } else {
    button.dataset.inventoryLabel = '';
    setButtonBusy(button, false);
  }
}

export function createInventoryController(container, { account, onChanged }) {
  let disposed = false;
  let player = null;
  let context = null;
  let equipmentContext = null;
  let loadedForUuid = '';
  let loading = false;
  let error = null;
  let requestSeq = 0;
  let tab = 'inventory';
  let updating = false;
  let model = null;
  let modelKey = '';
  let mainKey = '';
  let statusKey = '';
  let tooltip = null;
  let rotating = true;
  let resizeObserver = null;

  const canEdit = () => can(account, INVENTORY_PERMISSIONS.edit);

  const shellHtml = () => `<section class="panel inventory-panel" aria-labelledby="inventory-heading">
    <header class="panel__header inventory-header">
      <div>
        <h2 class="panel__title" id="inventory-heading">Inventory</h2>
        <p class="panel__subtitle">Browse every slot, preview shulker boxes and edit item data through the Paper API.</p>
      </div>
      <div class="inventory-header__actions">
        <button type="button" class="btn btn--ghost btn--sm" data-inv-action="refresh" title="Refresh inventory">
          ${icon('refresh', 15)}<span>Refresh</span>
        </button>
        ${canEdit() ? `<button type="button" class="btn btn--secondary btn--sm" data-inv-action="replace">
          ${icon('search', 15)}<span>Search &amp; replace</span>
        </button>
        <button type="button" class="btn btn--danger-soft btn--sm" data-inv-action="clear-tab" data-tab-action>
          ${icon('eraser', 15)}<span>Clear tab</span>
        </button>` : ''}
      </div>
    </header>
    <div data-inv-status></div>
    <div class="inventory-layout">
      <div class="inventory-main">
        <div class="inventory-tabs" role="tablist" aria-label="Inventory tabs" data-inv-tabs></div>
        <div class="inventory-grid-wrap" data-inv-grid></div>
      </div>
      <aside class="inventory-model" aria-label="Player 3D model">
        <div class="model-stage" data-model-stage>
          <canvas class="model-canvas" data-model-canvas aria-label="${escapeHtml(player?.name || 'Player')} 3D skin preview"></canvas>
          <div class="model-loading" data-model-loading><span class="spinner" aria-hidden="true"></span><span>Loading skin…</span></div>
          <div class="model-fallback" data-model-fallback hidden>${icon('user', 30)}<span>3D preview unavailable</span></div>
        </div>
        <div class="model-meta">
          <span class="chip chip--sm" data-model-variant>Classic model</span>
          <span class="model-meta__name">${escapeHtml(player?.name || '')}</span>
        </div>
        <div class="model-controls">
          <button type="button" class="btn btn--secondary btn--sm" data-inv-action="toggle-rotate" aria-pressed="true">
            ${icon('pause', 14)}<span data-rotate-label>Pause rotation</span>
          </button>
          <button type="button" class="btn btn--ghost btn--sm" data-inv-action="reset-view">
            ${icon('rotate', 14)}<span>Reset view</span>
          </button>
        </div>
        <p class="model-hint">Drag to orbit · scroll to zoom</p>
      </aside>
    </div>
  </section>`;

  const coreHtml = () => {
    if (loading && !context) {
      return `<div class="inventory-loading"><span class="spinner" aria-hidden="true"></span><span>Loading inventory…</span></div>`;
    }
    if (error && !context) {
      return `<div class="inventory-error">
        <span class="empty-state__icon empty-state__icon--danger">${icon('alert', 22)}</span>
        <h3>Could not load inventory</h3>
        <p>${escapeHtml(error)}</p>
        <button type="button" class="btn btn--primary btn--sm" data-inv-action="refresh">${icon('refresh', 15)} Try again</button>
      </div>`;
    }
    if (!context) {
      return '';
    }
    const tabs = TABS.map((entry) => {
      const items = context.tabs?.[entry.id] || [];
      const active = entry.id === tab;
      const count = tabCount(items);
      const total = Array.isArray(items) ? items.length : 0;
      return `<button type="button" class="inventory-tab${active ? ' is-active' : ''}" role="tab"
        aria-selected="${active}" data-inv-tab="${entry.id}">
        ${icon(entry.icon, 15)}
        <span>${escapeHtml(entry.label)}</span>
        <span class="inventory-tab__count" title="${count} of ${total} slots filled">${count}</span>
      </button>`;
    }).join('');
    const items = context.tabs?.[tab] || [];
    const currentTab = TABS.find((entry) => entry.id === tab) || TABS[0];
    return `<div class="inventory-tabs" role="tablist" aria-label="Inventory tabs">${tabs}</div>
      <div class="inventory-tab-meta">
        <span>${escapeHtml(currentTab.label)}</span>
        <span>${icon('info', 13)} ${canEdit() ? 'Click a slot to edit it.' : 'Click a slot to inspect it.'}</span>
      </div>
      <div class="inventory-grid-wrap" data-inv-grid-inner>${gridHtml(tab, items, canEdit())}</div>`;
  };

  const render = () => {
    if (disposed || !player) {
      return;
    }
    if (!container.querySelector('.inventory-panel')) {
      container.innerHTML = shellHtml();
      bindEvents();
      setupModel();
    }
    const status = container.querySelector('[data-inv-status]');
    if (status) {
      const nextStatus = context ? statusHtml(context, player) : '';
      if (statusKey !== nextStatus) {
        statusKey = nextStatus;
        status.innerHTML = nextStatus;
      }
    }
    const main = container.querySelector('.inventory-main');
    if (main) {
      const nextKey = JSON.stringify({
        loading,
        error,
        tab,
        canEdit: canEdit(),
        playerName: player.name,
        online: context?.online,
        source: context?.source,
        queuedCount: context?.queuedCount,
        capturedAt: context?.source === 'live' ? null : context?.capturedAt,
        tabs: context?.tabs,
        hasContext: Boolean(context),
      });
      if (nextKey !== mainKey) {
        mainKey = nextKey;
        main.innerHTML = coreHtml();
      }
    }
    const modelName = container.querySelector('.model-meta__name');
    if (modelName) {
      modelName.textContent = player.name;
    }
    const modelCanvas = container.querySelector('[data-model-canvas]');
    if (modelCanvas) {
      modelCanvas.setAttribute('aria-label', `${player.name} 3D skin preview`);
    }
    const clearButton = container.querySelector('[data-tab-action="clear-tab"], [data-inv-action="clear-tab"]');
    if (clearButton) {
      const label = TABS.find((entry) => entry.id === tab)?.label || tab;
      clearButton.title = `Clear all items in the ${label} tab`;
    }
    const variantChip = container.querySelector('[data-model-variant]');
    if (variantChip && context?.model) {
      variantChip.textContent = context.model.variant === 'slim' ? 'Slim model' : 'Classic model';
    }
    const refreshButton = container.querySelector('[data-inv-action="refresh"]');
    if (refreshButton) {
      refreshButton.classList.toggle('is-spinning', updating);
      refreshButton.disabled = updating;
    }
    if (context?.model) {
      const key = `${context.model.url}|${context.model.variant}`;
      if (key !== modelKey) {
        modelKey = key;
        if (model) {
          model.load({ url: `${context.model.url}?v=${encodeURIComponent(context.model.variant)}`, variant: context.model.variant });
        }
      }
    }
  };

  const hideTooltip = () => {
    if (tooltip) {
      tooltip.hidden = true;
    }
  };

  const showTooltipFor = (slotButton) => {
    const slotTab = slotButton.dataset.tab;
    const slot = Number(slotButton.dataset.invSlot);
    const item = context?.tabs?.[slotTab]?.[slot];
    if (!item || !tooltip) {
      hideTooltip();
      return;
    }
    tooltip.innerHTML = tooltipHtml(item, canEdit());
    tooltip.hidden = false;
    const rect = slotButton.getBoundingClientRect();
    const tipRect = tooltip.getBoundingClientRect();
    const gap = 10;
    let left = rect.left + rect.width / 2 - tipRect.width / 2;
    left = Math.max(10, Math.min(left, window.innerWidth - tipRect.width - 10));
    let top = rect.top - tipRect.height - gap;
    if (top < 10) {
      top = rect.bottom + gap;
    }
    if (top + tipRect.height > window.innerHeight - 10) {
      top = Math.max(10, window.innerHeight - tipRect.height - 10);
    }
    tooltip.style.left = `${Math.round(left)}px`;
    tooltip.style.top = `${Math.round(top)}px`;
  };

  const setupModel = () => {
    const stage = container.querySelector('[data-model-stage]');
    const canvas = container.querySelector('[data-model-canvas]');
    const loadingEl = container.querySelector('[data-model-loading]');
    const fallback = container.querySelector('[data-model-fallback]');
    if (!stage || !canvas || !loadingEl || !fallback) {
      return;
    }
    model?.dispose();
    model = createSkinModel({
      stage,
      canvas,
      loading: loadingEl,
      fallback,
      onReady: () => {},
      onError: () => {},
    });
    if (typeof ResizeObserver === 'function') {
      resizeObserver = new ResizeObserver(() => model?.resize());
      resizeObserver.observe(stage);
    }
  };

  const notifyChanged = () => {
    onChanged?.();
  };

  const submitInventory = async (call, { successMessage, close }) => {
    try {
      const result = await call();
      if (result?.queued) {
        toast(`Queued — applies when ${player.name} next joins.`, 'success');
      } else {
        toast(successMessage, 'success');
      }
      close?.();
      notifyChanged();
      return false;
    } catch (err) {
      if (err.status !== 401) {
        toast(err.message, 'danger');
      }
      return true;
    }
  };

  const runInline = async (button, call, options) => {
    if (button?.disabled) {
      return;
    }
    const busyLabel = options?.busyLabel || 'Saving…';
    setInlineBusy(button, true, busyLabel);
    try {
      await submitInventory(call, options);
    } finally {
      if (button?.isConnected) {
        setInlineBusy(button, false);
      }
    }
  };

  const openReadOnlyItemDialog = (slotTab, slot, item) => {
    openDialog({
      title: item.name,
      subtitle: `${player.name} · ${slotDescription(slotTab, slot)}`,
      cancelLabel: 'Close',
      hideCancel: false,
      showConfirm: false,
      focusSelector: '[data-modal-close]',
      bodyHtml: `<div class="slot-editor slot-editor--readonly">
        <div class="slot-current-card">
          <div class="slot-current-icon"><img src="${escapeHtml(iconUrl(item.icon))}" alt="" width="46" height="46"></div>
          <div class="slot-current-info">
            <strong>${escapeHtml(item.name)}</strong>
            ${item.customName ? `<small>${escapeHtml(item.label)}</small>` : ''}
            <code>${escapeHtml(item.material)}</code>
          </div>
        </div>
        ${itemFactsHtml(item)}
        ${shulkerPreviewHtml(item)}
      </div>`,
      onMount: (overlay) => {
        overlay.querySelector('.modal')?.classList.add('modal--inventory');
      },
    });
  };

  const openSlotDialog = (slotTab, slot, existing) => {
    if (!canEdit()) {
      if (existing) {
        openReadOnlyItemDialog(slotTab, slot, existing);
      }
      return;
    }
    const item = existing || null;
    const editable = true;
    const hasItem = Boolean(item);
    const catalog = context?.catalog || { enchantments: [], trimPatterns: [], trimMaterials: [] };
    const title = item ? `Edit ${item.name}` : `Add item to ${slotDescription(slotTab, slot)}`;
    openDialog({
      title,
      subtitle: `${player.name} · ${slotDescription(slotTab, slot)} · ${openHint(player)}`,
      confirmLabel: item ? 'Replace item' : 'Place item',
      cancelLabel: 'Close',
      bodyHtml: `<div class="slot-editor" data-slot-editor data-tab="${escapeHtml(slotTab)}" data-slot="${slot}">
        <div class="slot-current-card">
          <div class="slot-current-icon">${item
            ? `<img src="${escapeHtml(iconUrl(item.icon))}" alt="" width="46" height="46">`
            : `<span class="slot-current-empty">${icon('box', 24)}</span>`}</div>
          <div class="slot-current-info">
            <strong>${item ? escapeHtml(item.name) : 'Empty slot'}</strong>
            ${item?.customName ? `<small>${escapeHtml(item.label)}</small>` : ''}
            ${item ? `<code>${escapeHtml(item.material)}</code>` : '<small>Choose an item below to fill this slot.</small>'}
          </div>
        </div>
        ${item ? itemFactsHtml(item) : ''}
        ${item?.shulker ? shulkerPreviewHtml(item) : ''}
        ${hasItem ? `<div class="slot-quick-actions">
          <button type="button" class="btn btn--danger-soft btn--sm" data-slot-clear>
            ${icon('trash', 14)}<span>Clear slot</span>
          </button>
        </div>` : ''}
        ${hasItem ? `<section class="slot-section" data-enchant-section>
          <div class="slot-section__head">
            <h3>Enchantments</h3>
            <span class="chip chip--sm">${item.storedEnchantments ? 'Stored on enchanted book' : 'Item component'}</span>
          </div>
          <p class="slot-section__hint">Edit the enchantments on this item without replacing its other data.</p>
          <div class="enchant-rows" data-enchant-rows></div>
          <div class="slot-section__actions">
            <button type="button" class="btn btn--secondary btn--sm" data-enchant-add>
              ${icon('spark', 14)}<span>Add enchantment</span>
            </button>
            <button type="button" class="btn btn--primary btn--sm" data-enchant-save>
              ${icon('check', 14)}<span>Save enchantments</span>
            </button>
          </div>
        </section>` : ''}
        ${item?.trimmable ? `<section class="slot-section" data-trim-section>
          <div class="slot-section__head">
            <h3>Armor trim</h3>
            <span class="chip chip--sm">Trim component</span>
          </div>
          <p class="slot-section__hint">Choose a pattern and material, or set pattern to “No trim” to remove it.</p>
          <div class="field-grid field-grid--trim">
            <div class="field">
              <label for="inv-trim-pattern">Pattern</label>
              <select class="input" id="inv-trim-pattern" data-trim-pattern>
                <option value="">No trim</option>
                ${(catalog.trimPatterns || []).map((entry) => `<option value="${escapeHtml(entry.id)}"
                  ${entry.id === item.trim?.pattern ? 'selected' : ''}>${escapeHtml(entry.label || prettyKey(entry.id))}</option>`).join('')}
              </select>
            </div>
            <div class="field">
              <label for="inv-trim-material">Material</label>
              <select class="input" id="inv-trim-material" data-trim-material>
                <option value="">None</option>
                ${(catalog.trimMaterials || []).map((entry) => `<option value="${escapeHtml(entry.id)}"
                  ${entry.id === item.trim?.material ? 'selected' : ''}>${escapeHtml(entry.label || prettyKey(entry.id))}</option>`).join('')}
              </select>
            </div>
          </div>
          <div class="slot-section__actions">
            <button type="button" class="btn btn--primary btn--sm" data-trim-save>
              ${icon('check', 14)}<span>Save trim</span>
            </button>
          </div>
        </section>` : ''}
        <section class="slot-section slot-section--picker">
          <div class="slot-section__head">
            <h3>${hasItem ? 'Replace item' : 'Choose an item'}</h3>
            <span class="chip chip--sm">Item catalog</span>
          </div>
          <p class="slot-section__hint">${hasItem
            ? 'Replacing creates a fresh item stack. Use the sections above to keep the current item and edit its enchantments or trim.'
            : 'Search the server\'s item catalog, pick an item and set the stack amount.'}</p>
          <input type="hidden" data-inv-picker-item value="">
          <div class="field">
            <label for="inv-slot-picker-search">Item</label>
            <input class="input" id="inv-slot-picker-search" data-inv-picker-search type="search" autocomplete="off"
              spellcheck="false" placeholder="Search items…">
          </div>
          <div class="item-selected" data-inv-picker-selected>
            <span class="item-selected__empty">${icon('search', 16)}<span>No item selected yet.</span></span>
          </div>
          <div class="item-results" data-inv-picker-results role="listbox" aria-label="Items"></div>
          <div class="field field--amount">
            <label for="inv-slot-picker-amount">Amount</label>
            <input class="input" id="inv-slot-picker-amount" data-inv-picker-amount type="number" min="1" max="99"
              step="1" value="1">
            <span class="field-hint">The server checks the item's real maximum stack size.</span>
          </div>
        </section>
      </div>`,
      onMount: (overlay, close) => {
        overlay.querySelector('.modal')?.classList.add('modal--inventory');
        const editor = overlay.querySelector('[data-slot-editor]');
        const confirmButton = overlay.querySelector('[data-modal-confirm]');
        if (confirmButton) {
          confirmButton.disabled = true;
        }
        const pickerRoot = overlay.querySelector('[data-inv-picker-item]')?.closest('.slot-section');
        setupPicker({
          root: pickerRoot,
          search: overlay.querySelector('[data-inv-picker-search]'),
          results: overlay.querySelector('[data-inv-picker-results]'),
          selected: overlay.querySelector('[data-inv-picker-selected]'),
          hidden: overlay.querySelector('[data-inv-picker-item]'),
          onChange: (selectedItem) => {
            if (confirmButton) {
              confirmButton.disabled = false;
              confirmButton.textContent = hasItem ? `Replace with ${selectedItem.label}` : `Place ${selectedItem.label}`;
            }
          },
        });

        const rowsContainer = overlay.querySelector('[data-enchant-rows]');
        if (rowsContainer) {
          renderEnchantRows(rowsContainer, catalog, item?.enchantments || []);
        }

        const pattern = overlay.querySelector('[data-trim-pattern]');
        const material = overlay.querySelector('[data-trim-material]');
        if (pattern && material) {
          const syncTrim = () => {
            const hasPattern = Boolean(pattern.value);
            material.disabled = !hasPattern;
            if (!hasPattern) {
              material.value = '';
            } else if (!material.value) {
              const first = catalog.trimMaterials?.[0]?.id || '';
              material.value = first;
            }
          };
          pattern.addEventListener('change', syncTrim);
          syncTrim();
        }

        editor?.addEventListener('click', (event) => {
          const addButton = event.target.closest('[data-enchant-add]');
          if (addButton) {
            if (!rowsContainer) {
              return;
            }
            if (!catalog.enchantments?.length) {
              toast('No enchantments are available on this server.', 'danger');
              return;
            }
            enrichRowsAfterRender(rowsContainer, catalog);
            return;
          }
          const removeButton = event.target.closest('[data-enchant-remove]');
          if (removeButton) {
            const row = removeButton.closest('[data-enchant-row]');
            if (row) {
              row.remove();
              if (rowsContainer && !rowsContainer.querySelector('[data-enchant-row]')) {
                rowsContainer.innerHTML = '<p class="enchant-empty" data-enchant-empty>No enchantments on this item.</p>';
              }
            }
            return;
          }
          const enchantSave = event.target.closest('[data-enchant-save]');
          if (enchantSave && rowsContainer) {
            const collected = collectEnchantRows(rowsContainer);
            if (!collected.ok) {
              toast(collected.message, 'danger');
              collected.focus?.focus();
              return;
            }
            runInline(enchantSave, () => api.inventoryEnchant(player.uuid, slotTab, slot, collected.map), {
              successMessage: 'Enchantments updated.',
              busyLabel: 'Saving…',
              close,
            });
            return;
          }
          const trimSave = event.target.closest('[data-trim-save]');
          if (trimSave && pattern && material) {
            if (Boolean(pattern.value) !== Boolean(material.value)) {
              toast('Choose both a trim pattern and material, or remove the trim.', 'danger');
              return;
            }
            runInline(trimSave, () => api.inventoryTrim(player.uuid, slotTab, slot, pattern.value, material.value), {
              successMessage: pattern.value ? 'Armor trim updated.' : 'Armor trim removed.',
              busyLabel: 'Saving…',
              close,
            });
            return;
          }
          const clearButton = event.target.closest('[data-slot-clear]');
          if (clearButton) {
            runInline(clearButton, () => api.inventoryClearSlot(player.uuid, slotTab, slot), {
              successMessage: 'Slot cleared.',
              busyLabel: 'Clearing…',
              close,
            });
          }
        });
      },
      onSubmit: (overlay) => {
        const hidden = overlay.querySelector('[data-inv-picker-item]');
        const materialId = hidden?.value || '';
        if (!materialId) {
          toast('Choose an item first.', 'danger');
          overlay.querySelector('[data-inv-picker-search]')?.focus();
          return true;
        }
        const amountInput = overlay.querySelector('[data-inv-picker-amount]');
        const amount = Number(amountInput?.value);
        if (!Number.isInteger(amount) || amount < 1 || amount > 99) {
          toast('Amount must be a whole number between 1 and 99.', 'danger');
          amountInput?.focus();
          return true;
        }
        return submitInventory(() => api.inventorySetSlot(player.uuid, slotTab, slot, {
          material: materialId,
          amount,
        }), {
          successMessage: item ? 'Slot replaced.' : 'Item placed in slot.',
        });
      },
    });
  };

  const openReplaceDialog = () => {
    if (!canEdit()) {
      return;
    }
    openDialog({
      title: 'Search & replace items',
      subtitle: `${player.name} · ${openHint(player)}`,
      confirmLabel: 'Replace matching items',
      bodyHtml: `<div class="replace-dialog" data-replace-dialog>
        <p class="modal-paragraph">Find items by material in the selected tabs and swap them for another item. Enchantments, trims, names and lore are carried over where the new item supports them.</p>
        <div class="replace-pickers">
          <section class="replace-picker">
            <h3>Find item</h3>
            <input type="hidden" data-replace-from-item value="">
            <input class="input" data-replace-from-search type="search" autocomplete="off" spellcheck="false" placeholder="Search the item to replace…" aria-label="Find item">
            <div class="item-selected" data-replace-from-selected>
              <span class="item-selected__empty">${icon('search', 15)}<span>No item selected.</span></span>
            </div>
            <div class="item-results" data-replace-from-results role="listbox" aria-label="Find item results"></div>
          </section>
          <section class="replace-picker">
            <h3>Replace with</h3>
            <input type="hidden" data-replace-to-item value="">
            <input class="input" data-replace-to-search type="search" autocomplete="off" spellcheck="false" placeholder="Search the replacement item…" aria-label="Replacement item">
            <div class="item-selected" data-replace-to-selected>
              <span class="item-selected__empty">${icon('search', 15)}<span>No item selected.</span></span>
            </div>
            <div class="item-results" data-replace-to-results role="listbox" aria-label="Replacement item results"></div>
          </section>
        </div>
        <fieldset class="replace-tabs">
          <legend>Search in tabs</legend>
          ${TABS.map((entry) => `<label class="check-option">
            <input type="checkbox" data-replace-tab value="${entry.id}" ${entry.id === 'enderChest' ? '' : 'checked'}>
            <span>${escapeHtml(entry.label)}</span>
          </label>`).join('')}
        </fieldset>
      </div>`,
      onMount: (overlay) => {
        overlay.querySelector('.modal')?.classList.add('modal--inventory');
        const confirmButton = overlay.querySelector('[data-modal-confirm]');
        if (confirmButton) {
          confirmButton.disabled = true;
        }
        const updateConfirm = () => {
          const from = overlay.querySelector('[data-replace-from-item]').value;
          const to = overlay.querySelector('[data-replace-to-item]').value;
          if (confirmButton) {
            confirmButton.disabled = !from || !to || from === to;
            confirmButton.textContent = from && to && from !== to ? 'Replace matching items' : 'Choose both items';
          }
        };
        setupPicker({
          root: overlay.querySelector('.replace-picker:nth-of-type(1)'),
          search: overlay.querySelector('[data-replace-from-search]'),
          results: overlay.querySelector('[data-replace-from-results]'),
          selected: overlay.querySelector('[data-replace-from-selected]'),
          hidden: overlay.querySelector('[data-replace-from-item]'),
          onChange: updateConfirm,
        });
        setupPicker({
          root: overlay.querySelector('.replace-picker:nth-of-type(2)'),
          search: overlay.querySelector('[data-replace-to-search]'),
          results: overlay.querySelector('[data-replace-to-results]'),
          selected: overlay.querySelector('[data-replace-to-selected]'),
          hidden: overlay.querySelector('[data-replace-to-item]'),
          onChange: updateConfirm,
        });
      },
      onSubmit: (overlay) => {
        const from = overlay.querySelector('[data-replace-from-item]').value;
        const to = overlay.querySelector('[data-replace-to-item]').value;
        if (!from || !to) {
          toast('Choose both an item to find and its replacement.', 'danger');
          return true;
        }
        if (from === to) {
          toast('Choose a different replacement item.', 'danger');
          return true;
        }
        const tabs = Array.from(overlay.querySelectorAll('[data-replace-tab]:checked')).map((input) => input.value);
        if (tabs.length === 0) {
          toast('Choose at least one tab to search.', 'danger');
          return true;
        }
        return submitInventory(() => api.inventoryReplace(player.uuid, { from, to, tabs }), {
          successMessage: 'Matching items replaced.',
        });
      },
    });
  };

  const openClearTabDialog = () => {
    if (!canEdit() || !context) {
      return;
    }
    const current = TABS.find((entry) => entry.id === tab) || TABS[0];
    openDialog({
      title: `Clear ${current.label.toLowerCase()}`,
      subtitle: `${player.name} · ${openHint(player)}`,
      confirmLabel: `Clear ${current.label.toLowerCase()}`,
      danger: true,
      bodyHtml: `<p class="modal-paragraph">This removes every item from the <strong>${escapeHtml(current.label.toLowerCase())}</strong> tab of ${escapeHtml(player.name)}. Other tabs are left untouched.</p>`,
      onSubmit: () => submitInventory(() => api.inventoryClearTab(player.uuid, tab), {
        successMessage: `${current.label} cleared.`,
      }),
    });
  };

  const handleClick = (event) => {
    const tabButton = event.target.closest('[data-inv-tab]');
    if (tabButton) {
      tab = tabButton.dataset.invTab;
      hideTooltip();
      render();
      return;
    }
    const actionButton = event.target.closest('[data-inv-action]');
    if (actionButton) {
      const action = actionButton.dataset.invAction;
      if (action === 'refresh') {
        refresh({ quiet: true });
      } else if (action === 'replace') {
        openReplaceDialog();
      } else if (action === 'clear-tab') {
        openClearTabDialog();
      } else if (action === 'toggle-rotate') {
        rotating = !rotating;
        model?.setRotating(rotating);
        actionButton.setAttribute('aria-pressed', String(rotating));
        const label = actionButton.querySelector('[data-rotate-label]');
        if (label) {
          label.textContent = rotating ? 'Pause rotation' : 'Resume rotation';
        }
        actionButton.innerHTML = `${icon(rotating ? 'pause' : 'play', 14)}<span>${rotating ? 'Pause rotation' : 'Resume rotation'}</span>`;
      } else if (action === 'reset-view') {
        model?.resetView();
      }
      return;
    }
    const slotButton = event.target.closest('[data-inv-slot]');
    if (slotButton) {
      hideTooltip();
      const slotTab = slotButton.dataset.tab;
      const slot = Number(slotButton.dataset.invSlot);
      const item = context?.tabs?.[slotTab]?.[slot];
      openSlotDialog(slotTab, slot, item);
    }
  };

  const handlePointerOver = (event) => {
    const slotButton = event.target.closest('[data-inv-slot]');
    if (!slotButton) {
      return;
    }
    if (event.relatedTarget && slotButton.contains(event.relatedTarget)) {
      return;
    }
    showTooltipFor(slotButton);
  };

  const handlePointerOut = (event) => {
    const slotButton = event.target.closest('[data-inv-slot]');
    if (!slotButton) {
      return;
    }
    if (event.relatedTarget && slotButton.contains(event.relatedTarget)) {
      return;
    }
    hideTooltip();
  };

  const handleFocusIn = (event) => {
    const slotButton = event.target.closest('[data-inv-slot]');
    if (slotButton) {
      showTooltipFor(slotButton);
    }
  };

  const handleFocusOut = (event) => {
    if (event.target.closest?.('[data-inv-slot]')) {
      hideTooltip();
    }
  };

  const onViewportChange = () => hideTooltip();

  const bindEvents = () => {
    container.addEventListener('click', handleClick);
    container.addEventListener('pointerover', handlePointerOver);
    container.addEventListener('pointerout', handlePointerOut);
    container.addEventListener('focusin', handleFocusIn);
    container.addEventListener('focusout', handleFocusOut);
    window.addEventListener('scroll', onViewportChange, true);
    window.addEventListener('resize', onViewportChange);
    if (!tooltip) {
      tooltip = document.createElement('div');
      tooltip.className = 'item-tooltip';
      tooltip.hidden = true;
      tooltip.setAttribute('role', 'tooltip');
      document.body.appendChild(tooltip);
    }
  };

  const unbindEvents = () => {
    container.removeEventListener('click', handleClick);
    container.removeEventListener('pointerover', handlePointerOver);
    container.removeEventListener('pointerout', handlePointerOut);
    container.removeEventListener('focusin', handleFocusIn);
    container.removeEventListener('focusout', handleFocusOut);
    window.removeEventListener('scroll', onViewportChange, true);
    window.removeEventListener('resize', onViewportChange);
  };

  const refresh = async ({ quiet = false } = {}) => {
    if (disposed || !player) {
      return;
    }
    const sequence = ++requestSeq;
    if (!quiet) {
      loading = true;
    }
    updating = true;
    if (!context) {
      render();
    } else {
      const button = container.querySelector('[data-inv-action="refresh"]');
      if (button) {
        button.classList.add('is-spinning');
        button.disabled = true;
      }
    }
    try {
      const [data, equipment] = await Promise.all([
        api.inventory(player.uuid),
        api.equipment(player.uuid).catch(() => null),
      ]);
      if (disposed || sequence !== requestSeq) {
        return;
      }
      context = data;
      equipmentContext = equipment;
      error = null;
      loading = false;
      updating = false;
      if (!context.tabs?.[tab]) {
        tab = 'inventory';
      }
      render();
      model?.setEquipment(equipment);
    } catch (err) {
      if (disposed || sequence !== requestSeq) {
        return;
      }
      loading = false;
      updating = false;
      error = err.status === 401 ? null : err.message;
      if (err.status !== 401) {
        if (context) {
          toast(err.message, 'danger');
          render();
        } else {
          render();
        }
      }
    }
  };

  const update = (nextPlayer) => {
    if (disposed || !nextPlayer) {
      return;
    }
    const previousOnline = player?.online;
    player = nextPlayer;
    if (loadedForUuid !== nextPlayer.uuid) {
      loadedForUuid = nextPlayer.uuid;
      context = null;
      equipmentContext = null;
      modelKey = '';
      model?.setEquipment(null);
      tab = 'inventory';
      render();
      refresh({ quiet: false });
      return;
    }
    render();
    if (previousOnline !== nextPlayer.online) {
      refresh({ quiet: true });
    }
  };

  const dispose = () => {
    if (disposed) {
      return;
    }
    disposed = true;
    requestSeq += 1;
    unbindEvents();
    resizeObserver?.disconnect();
    resizeObserver = null;
    model?.dispose();
    model = null;
    if (tooltip) {
      tooltip.remove();
      tooltip = null;
    }
    container.innerHTML = '';
  };

  return { update, refresh, dispose, canEdit };
}
