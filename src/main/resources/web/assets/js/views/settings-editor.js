import { api } from '../api.js';
import { escapeHtml, toast } from '../dom.js';
import { icon } from '../icons.js';
import { openDialog } from '../modal.js';

/**
 * Reusable settings editor: loads the validated settings schema from the
 * panel, renders grouped controls, tracks dirty state and saves in one
 * batch. Used by the Settings page and the first-run wizard.
 *
 * Writes go to config.yml through the API (comments preserved); most
 * settings apply on the next restart, which the UI says up front.
 */
export function createSettingsEditor(opts = {}) {
  const { container, onDirtyChange, onSaved } = opts;

  const CHOICE_LABELS = {
    auto: 'Auto (when present)',
    true: 'Require (warn when missing)',
    false: 'Disabled',
  };

  let groups = [];
  let eulaUrl = 'https://aka.ms/MinecraftEULA';
  let dirty = new Map();
  let disposed = false;
  let loadError = null;

  const controlId = (key) => `setting-${key.replace(/\./g, '-')}`;

  const itemByKey = (key) => {
    for (const group of groups) {
      const found = group.items.find((item) => item.key === key);
      if (found) {
        return found;
      }
    }
    return null;
  };

  const currentValue = (item) => (dirty.has(item.key) ? dirty.get(item.key) : item.value);

  const controlHtml = (item) => {
    const id = controlId(item.key);
    const current = currentValue(item);
    if (item.type === 'bool' || item.type === 'eula') {
      const on = Boolean(current);
      return `<label class="setting-check" for="${id}">
        <input type="checkbox" id="${id}" data-setting-key="${escapeHtml(item.key)}" ${on ? 'checked' : ''}>
        <span class="setting-check__state">${on ? 'On' : 'Off'}</span>
      </label>`;
    }
    if (item.type === 'choice') {
      return `<select class="input input--sm setting-control" id="${id}" data-setting-key="${escapeHtml(item.key)}">
        ${(item.choices || []).map((choice) => `<option value="${escapeHtml(choice)}"${choice === current ? ' selected' : ''}>${escapeHtml(CHOICE_LABELS[choice] || choice)}</option>`).join('')}
      </select>`;
    }
    if (item.type === 'number') {
      const min = item.min != null ? ` min="${item.min}"` : '';
      const max = item.max != null ? ` max="${item.max}"` : '';
      const step = item.key === 'web.port' ? ' step="1"' : ' step="any"';
      return `<input class="input input--sm setting-control" type="number" id="${id}" data-setting-key="${escapeHtml(item.key)}"
              value="${escapeHtml(String(current ?? ''))}"${step}${min}${max}>`;
    }
    if (item.type === 'list') {
      const value = Array.isArray(current) ? current.join(', ') : String(current ?? '');
      return `<input class="input input--sm setting-control" type="text" id="${id}" data-setting-key="${escapeHtml(item.key)}"
              value="${escapeHtml(value)}" placeholder="owner, admin">`;
    }
    // text / bind
    const placeholder = item.type === 'bind' ? '127.0.0.1'
      : item.key.includes('url') ? 'https://…' : '';
    return `<input class="input input--sm setting-control" type="text" id="${id}" data-setting-key="${escapeHtml(item.key)}"
            value="${escapeHtml(String(current ?? ''))}" maxlength="500" placeholder="${escapeHtml(placeholder)}">`;
  };

  const rowHtml = (item) => `
    <div class="settings-row">
      <div class="settings-row__info">
        <label for="${controlId(item.key)}">${escapeHtml(item.label)}</label>
        <p class="settings-row__help">${escapeHtml(item.help)}</p>
      </div>
      <div class="settings-row__control">${controlHtml(item)}</div>
    </div>`;

  const saveBarHtml = () => `
    <div class="settings-savebar"${dirty.size ? '' : ' hidden'}>
      <span class="settings-savebar__count">${dirty.size} unsaved change${dirty.size === 1 ? '' : 's'}</span>
      <button type="button" class="btn btn--ghost btn--sm" data-settings-action="discard">Discard</button>
      <button type="button" class="btn btn--primary btn--sm" data-settings-action="save">${icon('check', 14)}<span>Save changes</span></button>
    </div>`;

  const render = () => {
    if (disposed || !container) {
      return;
    }
    if (loadError) {
      container.innerHTML = `<div class="empty-state">
        <span class="empty-state__icon empty-state__icon--danger">${icon('alert', 22)}</span>
        <h3>Could not load settings</h3>
        <p>${escapeHtml(loadError)}</p>
        <button type="button" class="btn btn--secondary btn--sm" data-settings-action="load">${icon('refresh', 15)} Try again</button>
      </div>`;
      return;
    }
    container.innerHTML = `
      <p class="field-hint settings-banner">
        ${icon('info', 14)} Changes are written to <code>config.yml</code> (comments preserved) and applied on the
        next server restart. The EULA toggle keeps its own explicit acceptance.
      </p>
      <div data-settings-savebar>${saveBarHtml()}</div>
      ${groups.map((group) => `
        <section class="panel settings-group" aria-labelledby="settings-${escapeHtml(group.id)}-heading">
          <header class="panel__header">
            <div>
              <h2 class="panel__title" id="settings-${escapeHtml(group.id)}-heading">${escapeHtml(group.label)}</h2>
              ${group.subtitle ? `<p class="panel__subtitle">${escapeHtml(group.subtitle)}</p>` : ''}
            </div>
          </header>
          <div class="settings-rows">${group.items.map(rowHtml).join('')}</div>
        </section>`).join('')}`;
  };

  const updateSaveBar = () => {
    const slot = container?.querySelector('[data-settings-savebar]');
    if (slot) {
      slot.innerHTML = saveBarHtml();
    }
    if (onDirtyChange) {
      onDirtyChange(dirty.size);
    }
  };

  const load = async () => {
    loadError = null;
    if (container && !groups.length) {
      container.innerHTML = `<div class="skeleton-list">
        <div class="skeleton skeleton--line"></div>
        <div class="skeleton skeleton--line"></div>
        <div class="skeleton skeleton--line"></div>
      </div>`;
    }
    try {
      const data = await api.settings();
      if (disposed) {
        return;
      }
      groups = data.groups || [];
      if (data.eulaUrl) {
        eulaUrl = data.eulaUrl;
      }
      dirty.clear();
      render();
    } catch (error) {
      if (disposed) {
        return;
      }
      loadError = error.message;
      render();
    }
  };

  const onChange = (event) => {
    const control = event.target.closest('[data-setting-key]');
    if (!control) {
      return;
    }
    const key = control.dataset.settingKey;
    const item = itemByKey(key);
    if (!item) {
      return;
    }
    let value;
    if (item.type === 'bool' || item.type === 'eula') {
      value = control.checked;
      const stateLabel = control.parentElement.querySelector('.setting-check__state');
      if (stateLabel) {
        stateLabel.textContent = value ? 'On' : 'Off';
      }
    } else {
      value = control.value;
    }
    const original = item.value;
    let same;
    if (item.type === 'bool' || item.type === 'eula') {
      same = value === Boolean(original);
    } else if (item.type === 'list') {
      same = value === (Array.isArray(original) ? original.join(', ') : String(original ?? ''));
    } else {
      same = String(value) === String(original ?? '');
    }
    if (same) {
      dirty.delete(key);
    } else {
      dirty.set(key, value);
    }
    updateSaveBar();
  };

  const collectValues = () => {
    const values = {};
    for (const [key, raw] of dirty) {
      const item = itemByKey(key);
      if (item?.type === 'number') {
        const number = Number(raw);
        if (!Number.isFinite(number)) {
          toast(`${item.label}: enter a valid number.`, 'danger');
          return null;
        }
        values[key] = number;
      } else if (item?.type === 'list') {
        values[key] = raw; // comma-separated; the API splits and validates
      } else {
        values[key] = raw;
      }
    }
    return values;
  };

  const submitSave = async (values, acceptEula) => {
    const saveButton = container.querySelector('[data-settings-action="save"]');
    if (saveButton) {
      saveButton.disabled = true;
    }
    try {
      const result = await api.saveSettings(values, acceptEula);
      dirty.clear();
      toast(result?.note || 'Settings saved.', 'success');
      if (onSaved) {
        onSaved(result);
      }
      await load();
      return true;
    } catch (error) {
      toast(error.message, 'danger');
      if (saveButton && saveButton.isConnected) {
        saveButton.disabled = false;
      }
      return false;
    }
  };

  const save = () => {
    const values = collectValues();
    if (!values) {
      return;
    }
    if (Object.keys(values).length === 0) {
      toast('Nothing to save.', 'success');
      return;
    }
    // Enabling the Mojang asset download is an EULA acceptance, not a plain
    // toggle: confirm explicitly before submitting.
    const eulaKey = 'assets.accept-download';
    const eulaItem = itemByKey(eulaKey);
    const turningEulaOn = values[eulaKey] === true
      && !(eulaItem && eulaItem.value);
    if (turningEulaOn) {
      openDialog({
        title: 'Accept the Minecraft EULA?',
        subtitle: 'Enabling the Mojang asset download',
        confirmLabel: 'Accept & save',
        bodyHtml: `<p class="modal-paragraph">This confirms that you accept the
          <a href="${escapeHtml(eulaUrl)}" target="_blank" rel="noopener noreferrer">Minecraft EULA</a>.
          PlayerManager-Free will then download the official Minecraft client jar for this server
          version from Mojang and extract item icons locally — nothing Mojang-related is bundled
          or redistributed.</p>
          <p class="field-hint">This is recorded in the audit log as an EULA acceptance.</p>`,
        onSubmit: async () => {
          // Keep the dialog open when the save fails so the acceptance
          // isn't silently lost.
          const saved = await submitSave(values, true);
          return !saved;
        },
      });
      return;
    }
    submitSave(values, false);
  };

  const discard = () => {
    dirty.clear();
    render();
    toast('Unsaved changes discarded.', 'success');
  };

  const onClick = (event) => {
    const target = event.target.closest('[data-settings-action]');
    if (!target) {
      return;
    }
    const action = target.dataset.settingsAction;
    if (action === 'save') {
      save();
    } else if (action === 'discard') {
      discard();
    } else if (action === 'load') {
      load();
    }
  };

  const attach = () => {
    if (!container) {
      return;
    }
    container.addEventListener('change', onChange);
    container.addEventListener('click', onClick);
  };

  const destroy = () => {
    disposed = true;
    if (container) {
      container.removeEventListener('change', onChange);
      container.removeEventListener('click', onClick);
    }
  };

  attach();

  return { load, save, discard, destroy, isDirty: () => dirty.size > 0 };
}