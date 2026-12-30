import { api } from '../api.js';
import { escapeHtml, toast } from '../dom.js';
import { icon } from '../icons.js';
import { openDialog } from '../modal.js';
import { prettyEffect } from './actions-ui.js';

const DEFAULT_EFFECTS = [
  'minecraft:speed',
  'minecraft:slowness',
  'minecraft:haste',
  'minecraft:mining_fatigue',
  'minecraft:strength',
  'minecraft:instant_health',
  'minecraft:instant_damage',
  'minecraft:jump_boost',
  'minecraft:regeneration',
  'minecraft:resistance',
  'minecraft:fire_resistance',
  'minecraft:water_breathing',
  'minecraft:invisibility',
  'minecraft:night_vision',
  'minecraft:absorption',
  'minecraft:saturation',
  'minecraft:glowing',
  'minecraft:levitation',
  'minecraft:slow_falling',
  'minecraft:luck',
];

let itemIndexPromise = null;

export function prettyItemId(id) {
  return String(id || '')
    .replace(/^minecraft:/, '')
    .split('_')
    .filter(Boolean)
    .map((part) => part.charAt(0).toUpperCase() + part.slice(1))
    .join(' ');
}

export function loadItemIndex() {
  if (!itemIndexPromise) {
    itemIndexPromise = fetch('/icons/index.json', { credentials: 'same-origin' })
      .then((response) => {
        if (!response.ok) {
          throw new Error('Could not load the item index.');
        }
        return response.json();
      })
      .then((data) => {
        const files = Array.isArray(data?.files) ? data.files : [];
        const items = files
          .filter((file) => /^minecraft__[a-z0-9_]+\.png$/.test(file))
          .map((file) => {
            const base = file.slice('minecraft__'.length, -'.png'.length);
            const id = `minecraft:${base}`;
            return { id, file, label: prettyItemId(id) };
          })
          .filter((item) => item.id !== 'minecraft:air');
        // Some items only have component-specific icon variants in the export
        // (potions, enchanted books, stews). Keep them searchable with a
        // sensible base icon until a component-specific variant applies.
        const fallbackIcons = {
          enchanted_book: 'minecraft__book.png',
          potion: 'minecraft__glass_bottle.png',
          splash_potion: 'minecraft__glass_bottle.png',
          lingering_potion: 'minecraft__glass_bottle.png',
          tipped_arrow: 'minecraft__arrow.png',
          suspicious_stew: 'minecraft__mushroom_stew.png',
        };
        const present = new Set(items.map((item) => item.id));
        for (const [base, file] of Object.entries(fallbackIcons)) {
          const id = `minecraft:${base}`;
          if (!present.has(id) && files.includes(file)) {
            items.push({ id, file, label: prettyItemId(id) });
          }
        }
        return items.sort((a, b) => a.label.localeCompare(b.label) || a.id.localeCompare(b.id));
      })
      .catch((error) => {
        itemIndexPromise = null;
        throw error;
      });
  }
  return itemIndexPromise;
}

function compactNumber(value) {
  const number = Number(value);
  if (!Number.isFinite(number)) {
    return '—';
  }
  return Number.isInteger(number) ? String(number) : number.toFixed(1).replace(/\.0$/, '');
}

function invalid(overlay, message, selector) {
  toast(message, 'danger');
  const target = selector ? overlay.querySelector(selector) : null;
  if (target) {
    target.focus();
    if (target.select) {
      target.select();
    }
  }
  return true;
}

function onlineHint(player) {
  return player.online ? 'Applied immediately while online.' : 'Queued and applied on their next join.';
}

async function submitAction(call, { player, onDone, successMessage }) {
  try {
    const result = await call();
    if (result?.queued) {
      toast(`Queued — applies when ${player.name} next joins.`, 'success');
    } else {
      toast(successMessage, 'success');
    }
    onDone?.();
    return false;
  } catch (error) {
    if (error.status !== 401) {
      toast(error.message, 'danger');
    }
    return true;
  }
}

function confirmAction({
  title,
  subtitle,
  message,
  confirmLabel,
  danger = false,
  player,
  onDone,
  successMessage,
  call,
}) {
  return openDialog({
    title,
    subtitle,
    confirmLabel,
    danger,
    bodyHtml: `<p class="modal-paragraph">${escapeHtml(message)}</p>`,
    onSubmit: () => submitAction(call, { player, onDone, successMessage }),
  });
}

function openMessageDialog(player, onDone) {
  openDialog({
    title: `Message ${player.name}`,
    subtitle: onlineHint(player),
    confirmLabel: 'Send message',
    focusSelector: '[name="message"]',
    bodyHtml: `<div class="modal-form">
      <div class="field">
        <label for="act-message">Message <span class="field-required">*</span></label>
        <textarea class="input input--area" id="act-message" name="message" rows="3" maxlength="500"
          placeholder="Write the message this player will see in chat."></textarea>
        <span class="field-hint">Maximum 500 characters.</span>
      </div>
    </div>`,
    onSubmit: (overlay) => {
      const text = overlay.querySelector('[name="message"]').value.trim();
      if (!text) {
        return invalid(overlay, 'Write a message first.', '[name="message"]');
      }
      return submitAction(() => api.actionMessage(player.uuid, text), {
        player,
        onDone,
        successMessage: `Message sent to ${player.name}.`,
      });
    },
  });
}

function openTeleportDialog(player, actionsContext, onDone) {
  const worlds = Array.isArray(actionsContext?.worlds) ? actionsContext.worlds : [];
  const live = actionsContext?.live;
  const x = live?.x != null ? compactNumber(live.x) : '0';
  const y = live?.y != null ? compactNumber(live.y) : '64';
  const z = live?.z != null ? compactNumber(live.z) : '0';
  const worldOptions = worlds
    .map((world) => `<option value="${escapeHtml(world)}">${escapeHtml(world)}</option>`)
    .join('');
  openDialog({
    title: `Teleport ${player.name}`,
    subtitle: onlineHint(player),
    confirmLabel: 'Teleport',
    focusSelector: '[name="mode"]',
    bodyHtml: `<div class="modal-form">
      <div class="field">
        <label for="act-teleport-mode">Destination</label>
        <select class="input" id="act-teleport-mode" name="mode">
          <option value="spawn">World spawn</option>
          <option value="coordinates">Coordinates</option>
        </select>
      </div>
      <div class="field">
        <label for="act-teleport-world">World</label>
        <select class="input" id="act-teleport-world" name="world">
          <option value="">Player's current world</option>
          ${worldOptions}
        </select>
        <span class="field-hint">Leave on the current world to use whichever world the player is in.</span>
      </div>
      <div class="field-grid" data-coords hidden>
        <div class="field">
          <label for="act-teleport-x">X</label>
          <input class="input" id="act-teleport-x" name="x" type="number" step="any" value="${x}">
        </div>
        <div class="field">
          <label for="act-teleport-y">Y</label>
          <input class="input" id="act-teleport-y" name="y" type="number" step="any" value="${y}">
        </div>
        <div class="field">
          <label for="act-teleport-z">Z</label>
          <input class="input" id="act-teleport-z" name="z" type="number" step="any" value="${z}">
        </div>
      </div>
    </div>`,
    onMount: (overlay) => {
      const mode = overlay.querySelector('[name="mode"]');
      const coords = overlay.querySelector('[data-coords]');
      const sync = () => {
        coords.hidden = mode.value !== 'coordinates';
      };
      mode.addEventListener('change', sync);
      sync();
    },
    onSubmit: (overlay) => {
      const mode = overlay.querySelector('[name="mode"]').value;
      const world = overlay.querySelector('[name="world"]').value;
      const body = { mode };
      if (world) {
        body.world = world;
      }
      if (mode === 'coordinates') {
        const values = {};
        for (const key of ['x', 'y', 'z']) {
          const raw = overlay.querySelector(`[name="${key}"]`).value.trim();
          const number = Number(raw);
          if (raw === '' || !Number.isFinite(number)) {
            return invalid(overlay, 'Enter valid X, Y and Z coordinates.', `[name="${key}"]`);
          }
          values[key] = number;
        }
        Object.assign(body, values);
      }
      return submitAction(() => api.actionTeleport(player.uuid, body), {
        player,
        onDone,
        successMessage: `Teleported ${player.name}.`,
      });
    },
  });
}

function openGamemodeDialog(player, actionsContext, onDone) {
  const current = String(actionsContext?.live?.gameMode || 'SURVIVAL').toLowerCase();
  const options = ['survival', 'creative', 'adventure', 'spectator']
    .map((mode) => `<option value="${mode}"${mode === current ? ' selected' : ''}>${mode.charAt(0).toUpperCase() + mode.slice(1)}</option>`)
    .join('');
  openDialog({
    title: `Change game mode`,
    subtitle: `${player.name} · ${onlineHint(player)}`,
    confirmLabel: 'Set game mode',
    bodyHtml: `<div class="modal-form">
      <div class="field">
        <label for="act-gamemode">Game mode</label>
        <select class="input" id="act-gamemode" name="gamemode">${options}</select>
      </div>
    </div>`,
    onSubmit: (overlay) => {
      const mode = overlay.querySelector('[name="gamemode"]').value;
      return submitAction(() => api.actionGamemode(player.uuid, mode), {
        player,
        onDone,
        successMessage: `Game mode changed for ${player.name}.`,
      });
    },
  });
}

function openGiveDialog(player, onDone) {
  loadItemIndex()
    .then((items) => {
      openDialog({
        title: `Give item to ${player.name}`,
        subtitle: onlineHint(player),
        confirmLabel: 'Give item',
        focusSelector: '[data-item-search]',
        bodyHtml: `<div class="modal-form">
          <input type="hidden" name="item" value="">
          <div class="field">
            <label for="act-give-search">Item</label>
            <input class="input" id="act-give-search" data-item-search type="search" autocomplete="off"
              spellcheck="false" placeholder="Search ${items.length.toLocaleString()} items…">
          </div>
          <div class="item-selected" data-item-selected>
            <span class="item-selected__empty">${icon('search', 16)}<span>No item selected yet. Pick one below.</span></span>
          </div>
          <div class="item-results" data-item-results role="listbox" aria-label="Items"></div>
          <div class="field">
            <label for="act-give-amount">Amount</label>
            <input class="input" id="act-give-amount" name="amount" type="number" min="1" max="2304" step="1" value="1">
            <span class="field-hint">Between 1 and 2304. Items that do not fit are dropped at the player's feet.</span>
          </div>
        </div>`,
        onMount: (overlay) => {
          overlay.querySelector('.modal').classList.add('modal--wide');
          const search = overlay.querySelector('[data-item-search]');
          const results = overlay.querySelector('[data-item-results]');
          const selected = overlay.querySelector('[data-item-selected]');
          const hidden = overlay.querySelector('[name="item"]');
          let activeId = '';

          const selectItem = (item) => {
            activeId = item.id;
            hidden.value = item.id;
            selected.innerHTML = `<img src="/icons/${escapeHtml(item.file)}" alt="" width="32" height="32">
              <span><strong>${escapeHtml(item.label)}</strong><code>${escapeHtml(item.id)}</code></span>`;
            results.querySelectorAll('.item-option').forEach((button) => {
              const isActive = button.dataset.itemId === item.id;
              button.classList.toggle('is-selected', isActive);
              button.setAttribute('aria-selected', String(isActive));
            });
          };

          const renderResults = (query) => {
            const terms = query.toLowerCase().split(/\s+/).filter(Boolean);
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
              <img src="/icons/${escapeHtml(item.file)}" alt="" width="26" height="26" loading="lazy">
              <span>${escapeHtml(item.label)}</span>
            </button>`).join('');
          };

          const byId = new Map(items.map((item) => [item.id, item]));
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
          search.addEventListener('input', () => renderResults(search.value));
          renderResults('');
        },
        onSubmit: (overlay) => {
          const item = overlay.querySelector('[name="item"]').value;
          if (!item) {
            return invalid(overlay, 'Choose an item first.', '[data-item-search]');
          }
          const amountRaw = overlay.querySelector('[name="amount"]').value.trim();
          const amount = Number(amountRaw);
          if (!Number.isInteger(amount) || amount < 1 || amount > 2304) {
            return invalid(overlay, 'Amount must be a whole number between 1 and 2304.', '[name="amount"]');
          }
          return submitAction(() => api.actionGive(player.uuid, item, amount), {
            player,
            onDone,
            successMessage: `Item given to ${player.name}.`,
          });
        },
      });
    })
    .catch((error) => {
      toast(error.message || 'Could not load the item list.', 'danger');
    });
}

function openEffectDialog(player, actionsContext, onDone) {
  const effects = Array.isArray(actionsContext?.effects) && actionsContext.effects.length > 0
    ? actionsContext.effects
    : DEFAULT_EFFECTS;
  const options = effects
    .map((id) => `<option value="${escapeHtml(id)}">${escapeHtml(prettyEffect(id))}</option>`)
    .join('');
  openDialog({
    title: `Add potion effect`,
    subtitle: `${player.name} · ${onlineHint(player)}`,
    confirmLabel: 'Add effect',
    bodyHtml: `<div class="modal-form">
      <div class="field">
        <label for="act-effect">Effect</label>
        <select class="input" id="act-effect" name="effect">${options}</select>
      </div>
      <div class="field-grid">
        <div class="field">
          <label for="act-effect-duration">Duration (seconds)</label>
          <input class="input" id="act-effect-duration" name="duration" type="number" min="1" max="604800" step="1" value="60">
        </div>
        <div class="field">
          <label for="act-effect-level">Level</label>
          <input class="input" id="act-effect-level" name="level" type="number" min="1" max="256" step="1" value="1">
          <span class="field-hint">Level 1 is standard strength.</span>
        </div>
      </div>
    </div>`,
    onSubmit: (overlay) => {
      const effect = overlay.querySelector('[name="effect"]').value;
      const duration = Number(overlay.querySelector('[name="duration"]').value.trim());
      if (!Number.isInteger(duration) || duration < 1 || duration > 604800) {
        return invalid(overlay, 'Duration must be between 1 and 604800 seconds.', '[name="duration"]');
      }
      const level = Number(overlay.querySelector('[name="level"]').value.trim());
      if (!Number.isInteger(level) || level < 1 || level > 256) {
        return invalid(overlay, 'Level must be between 1 and 256.', '[name="level"]');
      }
      return submitAction(() => api.actionAddEffect(player.uuid, {
        effect,
        durationSeconds: duration,
        amplifier: level - 1,
      }), {
        player,
        onDone,
        successMessage: `Potion effect added to ${player.name}.`,
      });
    },
  });
}

function openVitalsDialog(player, actionsContext, onDone) {
  const live = actionsContext?.live;
  const healthValue = live ? compactNumber(live.health) : '';
  const foodValue = live ? String(live.food) : '';
  const xpValue = live ? String(live.xpLevel) : '';
  const currentHealth = live ? compactNumber(live.health) : 'unknown';
  const currentFood = live ? String(live.food) : 'unknown';
  const currentXp = live ? String(live.xpLevel) : 'unknown';
  openDialog({
    title: `Edit vitals`,
    subtitle: `${player.name} · ${onlineHint(player)}`,
    confirmLabel: 'Update vitals',
    bodyHtml: `<div class="modal-form">
      <div class="field-grid field-grid--three">
        <div class="field">
          <label for="act-vitals-health">Health</label>
          <input class="input" id="act-vitals-health" name="health" type="number" min="1" max="20" step="0.5"
            value="${healthValue}" placeholder="Unchanged">
          <span class="field-hint">1–20 · current: ${escapeHtml(currentHealth)}</span>
        </div>
        <div class="field">
          <label for="act-vitals-food">Hunger</label>
          <input class="input" id="act-vitals-food" name="food" type="number" min="0" max="20" step="1"
            value="${foodValue}" placeholder="Unchanged">
          <span class="field-hint">0–20 · current: ${escapeHtml(currentFood)}</span>
        </div>
        <div class="field">
          <label for="act-vitals-xp">XP level</label>
          <input class="input" id="act-vitals-xp" name="xpLevel" type="number" min="0" max="100000" step="1"
            value="${xpValue}" placeholder="Unchanged">
          <span class="field-hint">Current: ${escapeHtml(currentXp)}</span>
        </div>
      </div>
      <p class="modal-paragraph">Leave a field empty to keep its current value.</p>
    </div>`,
    onSubmit: (overlay) => {
      const body = {};
      const healthRaw = overlay.querySelector('[name="health"]').value.trim();
      if (healthRaw !== '') {
        const health = Number(healthRaw);
        if (!Number.isFinite(health) || health < 1 || health > 20) {
          return invalid(overlay, 'Health must be between 1 and 20.', '[name="health"]');
        }
        body.health = health;
      }
      const foodRaw = overlay.querySelector('[name="food"]').value.trim();
      if (foodRaw !== '') {
        const food = Number(foodRaw);
        if (!Number.isInteger(food) || food < 0 || food > 20) {
          return invalid(overlay, 'Hunger must be a whole number between 0 and 20.', '[name="food"]');
        }
        body.food = food;
      }
      const xpRaw = overlay.querySelector('[name="xpLevel"]').value.trim();
      if (xpRaw !== '') {
        const xpLevel = Number(xpRaw);
        if (!Number.isInteger(xpLevel) || xpLevel < 0 || xpLevel > 100000) {
          return invalid(overlay, 'XP level must be a whole number between 0 and 100000.', '[name="xpLevel"]');
        }
        body.xpLevel = xpLevel;
      }
      if (Object.keys(body).length === 0) {
        return invalid(overlay, 'Enter at least one value to change.', '[name="health"]');
      }
      return submitAction(() => api.actionVitals(player.uuid, body), {
        player,
        onDone,
        successMessage: `Vitals updated for ${player.name}.`,
      });
    },
  });
}

function openWipeDialog(player, onDone) {
  openDialog({
    title: `Wipe player data`,
    subtitle: player.online ? 'Applied immediately while online.' : 'Queued and applied on their next join.',
    confirmLabel: 'Wipe player data',
    danger: true,
    focusSelector: '[name="confirmName"]',
    bodyHtml: `<div class="modal-form">
      <p class="modal-paragraph">This resets <strong>${escapeHtml(player.name)}</strong> to a fresh player state.</p>
      <ul class="wipe-list">
        <li>Clears the inventory, armor, off-hand, ender chest, potion effects and XP</li>
        <li>Resets health, hunger, statistics and advancements</li>
        <li>Teleports the player to the world spawn</li>
        <li>Keeps the account, punishments, staff notes, whitelist and operator status</li>
        <li>Creates a backup under <code>backups/</code> before anything changes</li>
      </ul>
      <div class="field">
        <label for="act-wipe-confirm">Type <code>${escapeHtml(player.name)}</code> to confirm</label>
        <input class="input" id="act-wipe-confirm" name="confirmName" autocomplete="off" spellcheck="false">
      </div>
    </div>`,
    onSubmit: (overlay) => {
      const typed = overlay.querySelector('[name="confirmName"]').value.trim();
      if (typed.toLowerCase() !== player.name.toLowerCase()) {
        return invalid(overlay, `Type ${player.name} exactly to confirm the wipe.`, '[name="confirmName"]');
      }
      return submitAction(() => api.actionWipe(player.uuid, typed), {
        player,
        onDone,
        successMessage: `Player data wiped for ${player.name}.`,
      });
    },
  });
}

export function openActionDialog(actionId, { player, actionsContext, onDone }) {
  switch (actionId) {
    case 'message':
      openMessageDialog(player, onDone);
      break;
    case 'teleport':
      openTeleportDialog(player, actionsContext, onDone);
      break;
    case 'gamemode':
      openGamemodeDialog(player, actionsContext, onDone);
      break;
    case 'kill':
      confirmAction({
        title: `Kill ${player.name}`,
        subtitle: 'Immediate action',
        message: 'This kills the player right away. Their dropped items stay where they died.',
        confirmLabel: 'Kill player',
        danger: true,
        player,
        onDone,
        successMessage: `${player.name} was killed.`,
        call: () => api.actionKill(player.uuid),
      });
      break;
    case 'heal':
      confirmAction({
        title: `Heal ${player.name}`,
        subtitle: onlineHint(player),
        message: 'Restores full health and extinguishes fire. Hunger is not changed.',
        confirmLabel: 'Heal player',
        player,
        onDone,
        successMessage: `${player.name} was healed.`,
        call: () => api.actionHeal(player.uuid),
      });
      break;
    case 'feed':
      confirmAction({
        title: `Feed ${player.name}`,
        subtitle: onlineHint(player),
        message: 'Restores hunger and saturation to full.',
        confirmLabel: 'Feed player',
        player,
        onDone,
        successMessage: `${player.name} was fed.`,
        call: () => api.actionFeed(player.uuid),
      });
      break;
    case 'give':
      openGiveDialog(player, onDone);
      break;
    case 'effects-add':
      openEffectDialog(player, actionsContext, onDone);
      break;
    case 'effects-clear':
      confirmAction({
        title: 'Clear potion effects',
        subtitle: `${player.name} · ${onlineHint(player)}`,
        message: 'Every active potion effect on this player is removed.',
        confirmLabel: 'Clear effects',
        player,
        onDone,
        successMessage: `Potion effects cleared for ${player.name}.`,
        call: () => api.actionClearEffects(player.uuid),
      });
      break;
    case 'vitals':
      openVitalsDialog(player, actionsContext, onDone);
      break;
    case 'clear-inventory':
      confirmAction({
        title: 'Clear inventory',
        subtitle: `${player.name} · ${onlineHint(player)}`,
        message: 'Deletes every item in the inventory, armor slots and off-hand. This cannot be undone from the panel.',
        confirmLabel: 'Clear inventory',
        danger: true,
        player,
        onDone,
        successMessage: `Inventory cleared for ${player.name}.`,
        call: () => api.actionClearInventory(player.uuid),
      });
      break;
    case 'reset-stats':
      confirmAction({
        title: `Reset statistics`,
        subtitle: `${player.name} · ${onlineHint(player)}`,
        message: 'Resets kills, deaths, distance, mined blocks, used and picked up items and every other Paper statistic back to zero. Advancements and the inventory are not touched. A backup is created first.',
        confirmLabel: 'Reset statistics',
        danger: true,
        player,
        onDone,
        successMessage: `Statistics reset for ${player.name}.`,
        call: () => api.actionResetStats(player.uuid),
      });
      break;
    case 'reset-advancements':
      confirmAction({
        title: `Reset advancements`,
        subtitle: `${player.name} · ${onlineHint(player)}`,
        message: 'Revokes every completed advancement for this player. Statistics and the inventory are not touched. A backup is created first.',
        confirmLabel: 'Reset advancements',
        danger: true,
        player,
        onDone,
        successMessage: `Advancements reset for ${player.name}.`,
        call: () => api.actionResetAdvancements(player.uuid),
      });
      break;
    case 'wipe':
      openWipeDialog(player, onDone);
      break;
    default:
      break;
  }
}

export function openCancelPendingDialog(item, { player, onDone }) {
  openDialog({
    title: 'Cancel queued action',
    subtitle: player.name,
    confirmLabel: 'Remove from queue',
    bodyHtml: `<p class="modal-paragraph">This removes the queued action from ${escapeHtml(player.name)}'s next join:</p>
      <p class="pending-confirm-summary">${icon('clock', 15)}<span>${escapeHtml(item.summary)}</span></p>`,
    onSubmit: () => submitAction(() => api.cancelPendingAction(item.id), {
      player,
      onDone,
      successMessage: 'Queued action removed.',
    }),
  });
}
