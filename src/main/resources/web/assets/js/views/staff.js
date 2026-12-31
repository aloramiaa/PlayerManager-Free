import { api } from '../api.js';
import { escapeHtml, toast } from '../dom.js';
import { formatDateTime, relativeTime } from '../format.js';
import { icon } from '../icons.js';
import { openDialog } from '../modal.js';
import { can } from './moderation-ui.js';

const STAFF_MANAGE = 'playermanager.staff.manage';

export function mountStaff(root, ctx) {
  const account = ctx.state.session?.account;
  const canManage = can(account, STAFF_MANAGE);
  const isOwner = (account?.permissions || []).includes('*');
  const creatorPermissions = account?.permissions || [];

  let disposed = false;
  let roles = [];
  let accounts = [];
  let tokens = [];
  let catalog = null;
  let loading = true;
  let tokensLoading = true;
  let error = null;
  let showRevoked = false;

  root.innerHTML = `
    <div class="page-head">
      <div>
        <span class="eyebrow">Administration</span>
        <h1>Staff Management</h1>
        <p>Accounts, roles and API tokens for the panel.</p>
      </div>
    </div>
    <div class="staff-page">
      <section class="panel" aria-labelledby="roles-heading">
        <header class="panel__header">
          <div>
            <h2 class="panel__title" id="roles-heading">Roles</h2>
            <p class="panel__subtitle">Define permission sets for staff accounts.</p>
          </div>
          ${canManage ? `<button type="button" class="btn btn--primary btn--sm" data-action="create-role">${icon('plus', 14)}<span>New role</span></button>` : ''}
        </header>
        <div id="roles-body"></div>
      </section>
      <section class="panel" aria-labelledby="staff-heading">
        <header class="panel__header">
          <div>
            <h2 class="panel__title" id="staff-heading">Staff Accounts</h2>
            <p class="panel__subtitle">Manage who can access the panel.</p>
          </div>
          ${canManage ? `<button type="button" class="btn btn--primary btn--sm" data-action="create-staff">${icon('plus', 14)}<span>New account</span></button>` : ''}
        </header>
        <div id="staff-body"></div>
      </section>
    </div>
    ${canManage ? `
    <section class="panel tokens-panel" aria-labelledby="tokens-heading">
      <header class="panel__header">
        <div>
          <h2 class="panel__title" id="tokens-heading">API Tokens</h2>
          <p class="panel__subtitle">Bearer tokens for scripts and integrations — scoped to a subset of your own permissions.</p>
        </div>
        <div class="tokens-header-tools">
          <label class="check-option">
            <input type="checkbox" data-action="toggle-revoked"> Show revoked
          </label>
          <button type="button" class="btn btn--primary btn--sm" data-action="create-token">${icon('plus', 14)}<span>New token</span></button>
        </div>
      </header>
      <div id="tokens-body"></div>
    </section>` : ''}
  `;

  const rolesBody = root.querySelector('#roles-body');
  const staffBody = root.querySelector('#staff-body');
  const tokensBody = root.querySelector('#tokens-body');

  // ------------------------------------------------------------------ roles

  const renderRoles = () => {
    if (!canManage) {
      rolesBody.innerHTML = `<div class="empty-state"><span class="empty-state__icon">${icon('lock', 24)}</span><h3>Access required</h3><p>You need the ${escapeHtml(STAFF_MANAGE)} permission.</p></div>`;
      return;
    }
    if (loading && !roles.length) {
      rolesBody.innerHTML = '<div class="skeleton-list"><div class="skeleton skeleton--line"></div><div class="skeleton skeleton--line"></div></div>';
      return;
    }
    if (error && !roles.length) {
      rolesBody.innerHTML = `<div class="empty-state"><span class="empty-state__icon">${icon('alert', 24)}</span><h3>Could not load roles</h3><p>${escapeHtml(error)}</p></div>`;
      return;
    }
    if (roles.length === 0) {
      rolesBody.innerHTML = `<div class="empty-state"><span class="empty-state__icon">${icon('shield', 24)}</span><h3>No roles yet</h3><p>Create a role to assign permissions to staff accounts.</p></div>`;
      return;
    }
    rolesBody.innerHTML = roles.map((role) => `
      <div class="staff-row" data-role-id="${role.id}">
        <div class="staff-row__main">
          <strong>${escapeHtml(role.name)}</strong>
          <span class="staff-row__sub">${role.permissions.includes('*') ? 'Full access' : `${role.permissions.length} permission${role.permissions.length === 1 ? '' : 's'}`}</span>
        </div>
        <div class="staff-row__actions">
          <button type="button" class="btn btn--ghost btn--sm" data-action="edit-role" data-id="${role.id}" aria-label="Edit role ${escapeHtml(role.name)}" title="Edit role">${icon('edit', 14)}</button>
          ${role.name !== 'owner' ? `<button type="button" class="btn btn--danger-soft btn--sm" data-action="delete-role" data-id="${role.id}" aria-label="Delete role ${escapeHtml(role.name)}" title="Delete role">${icon('trash', 14)}</button>` : ''}
        </div>
      </div>
    `).join('');
  };

  const renderStaff = () => {
    if (!canManage) {
      staffBody.innerHTML = '';
      return;
    }
    if (loading && !accounts.length) {
      staffBody.innerHTML = '<div class="skeleton-list"><div class="skeleton skeleton--line"></div><div class="skeleton skeleton--line"></div></div>';
      return;
    }
    if (error && !accounts.length) {
      staffBody.innerHTML = `<div class="empty-state"><span class="empty-state__icon">${icon('alert', 24)}</span><h3>Could not load staff</h3><p>${escapeHtml(error)}</p></div>`;
      return;
    }
    if (accounts.length === 0) {
      staffBody.innerHTML = `<div class="empty-state"><span class="empty-state__icon">${icon('users', 24)}</span><h3>No staff accounts</h3><p>Create an account to grant panel access.</p></div>`;
      return;
    }
    staffBody.innerHTML = accounts.map((acct) => `
      <div class="staff-row" data-staff-id="${acct.id}">
        <div class="staff-row__main">
          <strong>${escapeHtml(acct.displayName || acct.username)}</strong>
          <span class="staff-row__sub">@${escapeHtml(acct.username)} · ${escapeHtml(acct.role)}</span>
        </div>
        <div class="staff-row__actions">
          ${acct.disabled ? '<span class="pill pill--neutral">Disabled</span>' : ''}
          <button type="button" class="btn btn--ghost btn--sm" data-action="edit-staff" data-id="${acct.id}" aria-label="Edit account ${escapeHtml(acct.username)}" title="Edit account">${icon('edit', 14)}</button>
          <button type="button" class="btn btn--ghost btn--sm" data-action="reset-password" data-id="${acct.id}" aria-label="Reset password for ${escapeHtml(acct.username)}" title="Reset password">${icon('key', 14)}</button>
          ${acct.role !== 'owner' ? `<button type="button" class="btn btn--danger-soft btn--sm" data-action="delete-staff" data-id="${acct.id}" aria-label="Delete account ${escapeHtml(acct.username)}" title="Delete account">${icon('trash', 14)}</button>` : ''}
        </div>
      </div>
    `).join('');
  };

  // ----------------------------------------------------------------- tokens

  const renderTokens = () => {
    if (!tokensBody) {
      return;
    }
    if (tokensLoading && !tokens.length) {
      tokensBody.innerHTML = '<div class="skeleton-list"><div class="skeleton skeleton--line"></div><div class="skeleton skeleton--line"></div></div>';
      return;
    }
    if (!tokens.length) {
      tokensBody.innerHTML = `<div class="empty-state">
        <span class="empty-state__icon">${icon('key', 22)}</span>
        <h3>No API tokens</h3>
        <p>Create a token to script against the panel API — scopes are limited to your own permissions.</p>
      </div>`;
      return;
    }
    tokensBody.innerHTML = tokens.map((token) => {
      const revoked = token.revokedAt != null;
      const scopeLabel = token.permissions.includes('*')
          ? 'Full access'
          : `${token.permissions.length} scope${token.permissions.length === 1 ? '' : 's'}`;
      const scopeTitle = escapeHtml(token.permissions.join(', '));
      return `
      <div class="staff-row token-row${revoked ? ' token-row--revoked' : ''}">
        <div class="staff-row__main">
          <strong>${escapeHtml(token.name)}</strong>
          <span class="staff-row__sub" title="${scopeTitle}">
            ${escapeHtml(scopeLabel)} · created ${escapeHtml(relativeTime(token.createdAt) || '')} by ${escapeHtml(token.createdBy)}
            ${token.lastUsedAt ? ` · last used ${escapeHtml(relativeTime(token.lastUsedAt) || '')}${token.lastUsedIp ? ` from ${escapeHtml(token.lastUsedIp)}` : ''}` : ' · never used'}
            ${token.expiresAt ? ` · expires ${escapeHtml(relativeTime(token.expiresAt) || '')}` : ''}
          </span>
        </div>
        <div class="staff-row__actions">
          ${revoked ? '<span class="pill pill--neutral pill--sm">Revoked</span>' : '<span class="pill pill--online pill--sm"><span class="pill__dot"></span>Active</span>'}
          ${revoked ? '' : `<button type="button" class="btn btn--danger-soft btn--sm" data-action="revoke-token" data-id="${token.id}" data-name="${escapeHtml(token.name)}" aria-label="Revoke token ${escapeHtml(token.name)}" title="Revoke token">${icon('ban', 14)}<span>Revoke</span></button>`}
        </div>
      </div>`;
    }).join('');
  };

  const loadTokens = async () => {
    if (!canManage || !tokensBody) {
      return;
    }
    tokensLoading = true;
    renderTokens();
    try {
      const data = await api.tokens(showRevoked ? { revoked: '1' } : {});
      if (disposed) return;
      tokens = data.tokens || [];
    } catch {
      if (!disposed) tokens = [];
    } finally {
      if (!disposed) {
        tokensLoading = false;
        renderTokens();
      }
    }
  };

  // ---------------------------------------------------------------- loading

  const load = async () => {
    if (!canManage) {
      loading = false;
      renderRoles();
      renderStaff();
      return;
    }
    loading = true;
    error = null;
    renderRoles();
    renderStaff();
    try {
      const [rolesData, staffData] = await Promise.all([
        api.staffRoles(),
        api.staff(),
      ]);
      if (disposed) return;
      roles = rolesData.roles || [];
      accounts = staffData.accounts || [];
      loading = false;
      renderRoles();
      renderStaff();
    } catch (err) {
      if (disposed) return;
      loading = false;
      error = err.message;
      renderRoles();
      renderStaff();
    }
  };

  const loadCatalog = async () => {
    if (catalog) {
      return catalog;
    }
    try {
      const data = await api.permissionCatalog();
      catalog = data.groups || [];
    } catch {
      catalog = [];
    }
    return catalog;
  };

  // ------------------------------------------------------- permission picker

  const pickerHtml = (selected, idPrefix) => {
    const selectedSet = new Set(selected || []);
    if (!catalog) {
      return '<div class="skeleton-list"><div class="skeleton skeleton--line"></div><div class="skeleton skeleton--line"></div></div>';
    }
    if (!catalog.length) {
      return '<p class="field-hint">Permission catalog unavailable — use the advanced field.</p>';
    }
    return `<div class="perm-picker" data-perm-picker="${idPrefix}">
      ${catalog.map((group) => `
        <div class="perm-group">
          <div class="perm-group__label">${escapeHtml(group.name)}</div>
          ${group.permissions.map((permission) => {
            const allowed = isOwner || creatorPermissions.includes(permission.key);
            const checked = selectedSet.has(permission.key) || (isOwner && selectedSet.has('*'));
            return `
            <label class="perm-option${allowed ? '' : ' perm-option--disabled'}"
                   title="${allowed ? escapeHtml(permission.label) : 'You cannot grant this permission'}">
              <input type="checkbox" data-perm-key="${escapeHtml(permission.key)}" ${checked ? 'checked' : ''} ${allowed ? '' : 'disabled'}>
              <span class="perm-option__text">
                <strong>${escapeHtml(permission.label)}</strong>
                <code>${escapeHtml(permission.key)}</code>
              </span>
            </label>`;
          }).join('')}
        </div>`).join('')}
    </div>`;
  };

  const collectCheckedPermissions = (overlay, idPrefix) => Array.from(
      overlay.querySelectorAll(`[data-perm-picker="${idPrefix}"] [data-perm-key]:checked`)
  ).map((input) => input.dataset.permKey);

  const roleDialogBody = (selected, idPrefix) => `
    <div class="form-group">
      <div class="dialog-mode-toggle" role="tablist" aria-label="Permission input mode">
        <button type="button" class="dialog-mode-toggle__btn is-active" data-mode="picker" role="tab" aria-selected="true">Picker</button>
        <button type="button" class="dialog-mode-toggle__btn" data-mode="advanced" role="tab" aria-selected="false">Advanced</button>
      </div>
      <div data-mode-panel="picker">
        <div class="perm-picker-scroll">${pickerHtml(selected, idPrefix)}</div>
      </div>
      <div data-mode-panel="advanced" hidden>
        <textarea class="input input--area" data-advanced-permissions rows="4"
                  placeholder="playermanager.moderation.kick, playermanager.moderation.ban">${escapeHtml((selected || []).join(', '))}</textarea>
      </div>
    </div>`;

  const wireModeToggle = (overlay) => {
    overlay.querySelectorAll('[data-mode]').forEach((button) => {
      button.addEventListener('click', () => {
        const mode = button.dataset.mode;
        overlay.querySelectorAll('[data-mode]').forEach((other) => {
          const active = other.dataset.mode === mode;
          other.classList.toggle('is-active', active);
          other.setAttribute('aria-selected', String(active));
        });
        overlay.querySelectorAll('[data-mode-panel]').forEach((panel) => {
          panel.hidden = panel.dataset.modePanel !== mode;
        });
      });
    });
  };

  const readPermissions = (overlay, idPrefix) => {
    const pickerVisible = !overlay.querySelector('[data-mode-panel="picker"]')?.hidden;
    if (pickerVisible) {
      return collectCheckedPermissions(overlay, idPrefix);
    }
    return (overlay.querySelector('[data-advanced-permissions]')?.value || '')
        .split(',').map((value) => value.trim()).filter(Boolean);
  };

  // ---------------------------------------------------------------- dialogs

  const createRole = async () => {
    await loadCatalog();
    if (disposed) return;
    openDialog({
      title: 'Create role',
      confirmLabel: 'Create',
      bodyHtml: `
        <div class="form-group">
          <label class="form-label" for="role-name">Role name</label>
          <input type="text" id="role-name" class="input" placeholder="Moderator" maxlength="32">
        </div>
        ${roleDialogBody([], 'create-role')}
      `,
      onMount: wireModeToggle,
      onSubmit: async (overlay) => {
        const name = overlay.querySelector('#role-name')?.value?.trim();
        const permissions = readPermissions(overlay, 'create-role');
        if (!name) {
          toast('Role name is required.', 'danger');
          return true;
        }
        try {
          await api.createStaffRole(name, permissions);
          toast('Role created.', 'success');
          load();
          return false;
        } catch (err) {
          toast(err.message, 'danger');
          return true;
        }
      },
    });
  };

  const editRole = async (role) => {
    await loadCatalog();
    if (disposed) return;
    openDialog({
      title: `Edit role: ${role.name}`,
      confirmLabel: 'Save',
      bodyHtml: `
        <div class="form-group">
          <label class="form-label" for="edit-role-name">Role name</label>
          <input type="text" id="edit-role-name" class="input" value="${escapeHtml(role.name)}" maxlength="32">
        </div>
        ${roleDialogBody(role.permissions, 'edit-role')}
      `,
      onMount: wireModeToggle,
      onSubmit: async (overlay) => {
        const name = overlay.querySelector('#edit-role-name')?.value?.trim();
        const permissions = readPermissions(overlay, 'edit-role');
        if (!name) {
          toast('Role name is required.', 'danger');
          return true;
        }
        try {
          await api.updateStaffRole(role.id, name, permissions);
          toast('Role updated.', 'success');
          load();
          return false;
        } catch (err) {
          toast(err.message, 'danger');
          return true;
        }
      },
    });
  };

  const createStaff = () => {
    openDialog({
      title: 'Create staff account',
      confirmLabel: 'Create',
      bodyHtml: `
        <div class="form-group">
          <label class="form-label" for="staff-username">Username</label>
          <input type="text" id="staff-username" class="input" placeholder="staffmember" maxlength="32">
        </div>
        <div class="form-group">
          <label class="form-label" for="staff-password">Password</label>
          <input type="password" id="staff-password" class="input" placeholder="Min 10 characters">
        </div>
        <div class="form-group">
          <label class="form-label" for="staff-display">Display name</label>
          <input type="text" id="staff-display" class="input" placeholder="Staff Member" maxlength="64">
        </div>
        <div class="form-group">
          <label class="form-label" for="staff-role">Role</label>
          <select id="staff-role" class="input">
            ${roles.map((r) => `<option value="${escapeHtml(r.name)}">${escapeHtml(r.name)}</option>`).join('')}
          </select>
        </div>
      `,
      onSubmit: async (overlay) => {
        const username = overlay.querySelector('#staff-username')?.value?.trim();
        const password = overlay.querySelector('#staff-password')?.value;
        const displayName = overlay.querySelector('#staff-display')?.value?.trim();
        const role = overlay.querySelector('#staff-role')?.value;
        if (!username || !password) {
          toast('Username and password are required.', 'danger');
          return true;
        }
        try {
          await api.createStaff(username, password, displayName, role);
          toast('Staff account created.', 'success');
          load();
          return false;
        } catch (err) {
          toast(err.message, 'danger');
          return true;
        }
      },
    });
  };

  const createToken = async () => {
    await loadCatalog();
    if (disposed) return;
    openDialog({
      title: 'Create API token',
      confirmLabel: 'Create token',
      bodyHtml: `
        <div class="form-group">
          <label class="form-label" for="token-name">Token name</label>
          <input type="text" id="token-name" class="input" placeholder="Backup script" maxlength="64">
        </div>
        <div class="form-group">
          <label class="form-label">Scopes</label>
          <p class="field-hint">A token can never hold more than you do. The raw token is shown once, right after creation.</p>
          <div class="perm-picker-scroll">${pickerHtml([], 'create-token')}</div>
        </div>
        <div class="form-group">
          <label class="form-label" for="token-expiry">Expires in days <span class="field-hint">(0 = never)</span></label>
          <input type="number" id="token-expiry" class="input" min="0" max="365" step="1" value="0">
        </div>
      `,
      onSubmit: async (overlay) => {
        const name = overlay.querySelector('#token-name')?.value?.trim();
        const permissions = collectCheckedPermissions(overlay, 'create-token');
        const expiryRaw = Number(overlay.querySelector('#token-expiry')?.value || 0);
        const expiresDays = Number.isFinite(expiryRaw) && expiryRaw > 0 ? Math.min(365, Math.round(expiryRaw)) : 0;
        if (!name) {
          toast('Token name is required.', 'danger');
          return true;
        }
        if (!permissions.length) {
          toast('Choose at least one scope.', 'danger');
          return true;
        }
        try {
          const result = await api.createToken(name, permissions, expiresDays || null);
          showRawToken(result);
          loadTokens();
          return false;
        } catch (err) {
          toast(err.message, 'danger');
          return true;
        }
      },
    });
  };

  const showRawToken = (result) => {
    const raw = result?.rawToken;
    const view = result?.token;
    openDialog({
      title: 'Token created',
      confirmLabel: 'Done',
      hideCancel: true,
      bodyHtml: `
        <p class="modal-paragraph">Copy this token now — it is shown <strong>once</strong>. Only a hash is stored, so it cannot be recovered later.</p>
        <div class="token-reveal">
          <code class="token-reveal__value" data-token-value>${escapeHtml(raw || '')}</code>
          <button type="button" class="btn btn--secondary btn--sm" data-action="copy-token">${icon('copy', 14)}<span>Copy</span></button>
        </div>
        ${view ? `<p class="field-hint">${escapeHtml(view.name)} · ${view.permissions.includes('*') ? 'full access' : `${view.permissions.length} scope(s)`}${view.expiresAt ? ` · expires ${escapeHtml(formatDateTime(view.expiresAt) || '')}` : ''}</p>` : ''}
      `,
      onMount: (overlay) => {
        overlay.addEventListener('click', async (event) => {
          if (!event.target.closest('[data-action="copy-token"]')) {
            return;
          }
          const value = overlay.querySelector('[data-token-value]')?.textContent || '';
          try {
            await navigator.clipboard.writeText(value);
            toast('Token copied to clipboard.', 'success');
          } catch {
            toast('Clipboard unavailable — copy the token manually.', 'danger');
          }
        });
      },
    });
  };

  const revokeToken = (token) => {
    openDialog({
      title: `Revoke token: ${token.name}`,
      confirmLabel: 'Revoke',
      danger: true,
      bodyHtml: '<p class="modal-paragraph">Scripts and integrations using this token will get <code>401</code> on their next request. This cannot be undone — create a new token if you need access again.</p>',
      onSubmit: async () => {
        try {
          await api.revokeToken(token.id);
          toast('Token revoked.', 'success');
          loadTokens();
          return false;
        } catch (err) {
          toast(err.message, 'danger');
          return true;
        }
      },
    });
  };

  const deleteRole = (role) => {
    openDialog({
      title: `Delete role: ${role.name}`,
      confirmLabel: 'Delete',
      danger: true,
      bodyHtml: '<p class="modal-paragraph">Roles assigned to staff accounts cannot be deleted — move those accounts to another role first.</p>',
      onSubmit: async () => {
        try {
          await api.deleteStaffRole(role.id);
          toast('Role deleted.', 'success');
          load();
          return false;
        } catch (err) {
          toast(err.message, 'danger');
          return true;
        }
      },
    });
  };

  const editStaff = (acct) => {
    openDialog({
      title: `Edit staff: ${acct.username}`,
      confirmLabel: 'Save',
      bodyHtml: `
        <div class="form-group">
          <label class="form-label" for="edit-staff-display">Display name</label>
          <input type="text" id="edit-staff-display" class="input" value="${escapeHtml(acct.displayName || '')}" maxlength="64">
        </div>
        <div class="form-group">
          <label class="form-label" for="edit-staff-role">Role</label>
          <select id="edit-staff-role" class="input">
            ${roles.map((r) => `<option value="${escapeHtml(r.name)}" ${r.name === acct.role ? 'selected' : ''}>${escapeHtml(r.name)}</option>`).join('')}
          </select>
        </div>
        <div class="form-group">
          <label class="form-label">
            <input type="checkbox" id="edit-staff-disabled" ${acct.disabled ? 'checked' : ''}>
            Disable account
          </label>
        </div>
      `,
      onSubmit: async (overlay) => {
        const displayName = overlay.querySelector('#edit-staff-display')?.value?.trim();
        const role = overlay.querySelector('#edit-staff-role')?.value;
        const disabled = overlay.querySelector('#edit-staff-disabled')?.checked || false;
        try {
          await api.updateStaff(acct.id, displayName, role, disabled);
          toast('Staff account updated.', 'success');
          load();
          return false;
        } catch (err) {
          toast(err.message, 'danger');
          return true;
        }
      },
    });
  };

  const resetPassword = (acct) => {
    openDialog({
      title: `Reset password: ${acct.username}`,
      confirmLabel: 'Reset',
      danger: true,
      bodyHtml: `
        <div class="form-group">
          <label class="form-label" for="reset-password">New password</label>
          <input type="password" id="reset-password" class="input" placeholder="Min 10 characters">
        </div>
      `,
      onSubmit: async (overlay) => {
        const password = overlay.querySelector('#reset-password')?.value;
        if (!password || password.length < 10) {
          toast('Password must be at least 10 characters.', 'danger');
          return true;
        }
        try {
          await api.resetStaffPassword(acct.id, password);
          toast('Password reset.', 'success');
          return false;
        } catch (err) {
          toast(err.message, 'danger');
          return true;
        }
      },
    });
  };

  const deleteStaff = (acct) => {
    openDialog({
      title: `Delete staff: ${acct.username}`,
      confirmLabel: 'Delete',
      danger: true,
      bodyHtml: '<p class="modal-paragraph">This will permanently delete the staff account. This cannot be undone.</p>',
      onSubmit: async () => {
        try {
          await api.deleteStaff(acct.id);
          toast('Staff account deleted.', 'success');
          load();
          return false;
        } catch (err) {
          toast(err.message, 'danger');
          return true;
        }
      },
    });
  };

  // ------------------------------------------------------------------ events

  const onClick = (event) => {
    const target = event.target.closest('[data-action]');
    if (!target) return;
    const action = target.dataset.action;
    const id = target.dataset.id ? Number(target.dataset.id) : null;

    if (action === 'create-role') {
      createRole();
    } else if (action === 'create-staff') {
      createStaff();
    } else if (action === 'edit-role') {
      const role = roles.find((r) => r.id === id);
      if (role) editRole(role);
    } else if (action === 'delete-role') {
      const role = roles.find((r) => r.id === id);
      if (role) deleteRole(role);
    } else if (action === 'edit-staff') {
      const acct = accounts.find((a) => a.id === id);
      if (acct) editStaff(acct);
    } else if (action === 'reset-password') {
      const acct = accounts.find((a) => a.id === id);
      if (acct) resetPassword(acct);
    } else if (action === 'delete-staff') {
      const acct = accounts.find((a) => a.id === id);
      if (acct) deleteStaff(acct);
    } else if (action === 'create-token') {
      createToken();
    } else if (action === 'revoke-token') {
      const token = tokens.find((t) => t.id === id);
      if (token) revokeToken(token);
    }
  };

  const onChange = (event) => {
    if (event.target.matches('[data-action="toggle-revoked"]')) {
      showRevoked = event.target.checked;
      loadTokens();
    }
  };

  root.addEventListener('click', onClick);
  root.addEventListener('change', onChange);
  load();
  loadTokens();

  return () => {
    disposed = true;
    root.removeEventListener('click', onClick);
    root.removeEventListener('change', onChange);
  };
}