import { api } from '../api.js';
import { escapeHtml, setButtonBusy, toast } from '../dom.js';
import { formatDateTime, relativeTime } from '../format.js';
import { icon } from '../icons.js';
import { openDialog } from '../modal.js';
import { can } from './moderation-ui.js';

const STAFF_MANAGE = 'playermanager.staff.manage';

export function mountStaff(root, ctx) {
  const account = ctx.state.session?.account;
  const canManage = can(account, STAFF_MANAGE);

  let disposed = false;
  let roles = [];
  let accounts = [];
  let loading = true;
  let error = null;

  root.innerHTML = `
    <div class="page-head">
      <div>
        <span class="eyebrow">Administration</span>
        <h1>Staff Management</h1>
        <p>Create and manage staff accounts and roles.</p>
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
  `;

  const rolesBody = root.querySelector('#roles-body');
  const staffBody = root.querySelector('#staff-body');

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
          <span class="staff-row__sub">${role.permissions.length} permission${role.permissions.length === 1 ? '' : 's'}</span>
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

  const createRole = () => {
    openDialog({
      title: 'Create role',
      confirmLabel: 'Create',
      bodyHtml: `
        <div class="form-group">
          <label class="form-label" for="role-name">Role name</label>
          <input type="text" id="role-name" class="input" placeholder="Moderator" maxlength="32">
        </div>
        <div class="form-group">
          <label class="form-label" for="role-permissions">Permissions (comma-separated)</label>
          <textarea id="role-permissions" class="input input--area" rows="4" placeholder="playermanager.moderation.kick, playermanager.moderation.ban"></textarea>
        </div>
      `,
      onSubmit: async () => {
        const name = root.querySelector('#role-name')?.value?.trim();
        const permissions = root.querySelector('#role-permissions')?.value?.split(',').map(s => s.trim()).filter(Boolean) || [];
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
      onSubmit: async () => {
        const username = root.querySelector('#staff-username')?.value?.trim();
        const password = root.querySelector('#staff-password')?.value;
        const displayName = root.querySelector('#staff-display')?.value?.trim();
        const role = root.querySelector('#staff-role')?.value;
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
    }
  };

  const editRole = (role) => {
    openDialog({
      title: `Edit role: ${role.name}`,
      confirmLabel: 'Save',
      bodyHtml: `
        <div class="form-group">
          <label class="form-label" for="edit-role-name">Role name</label>
          <input type="text" id="edit-role-name" class="input" value="${escapeHtml(role.name)}" maxlength="32">
        </div>
        <div class="form-group">
          <label class="form-label" for="edit-role-permissions">Permissions (comma-separated)</label>
          <textarea id="edit-role-permissions" class="input input--area" rows="4">${escapeHtml(role.permissions.join(', '))}</textarea>
        </div>
      `,
      onSubmit: async () => {
        const name = root.querySelector('#edit-role-name')?.value?.trim();
        const permissions = root.querySelector('#edit-role-permissions')?.value?.split(',').map(s => s.trim()).filter(Boolean) || [];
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

  const deleteRole = (role) => {
    openDialog({
      title: `Delete role: ${role.name}`,
      confirmLabel: 'Delete',
      danger: true,
      bodyHtml: `<p class="modal-paragraph">This will permanently delete the role. Staff accounts using this role will lose their permissions.</p>`,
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
      onSubmit: async () => {
        const displayName = root.querySelector('#edit-staff-display')?.value?.trim();
        const role = root.querySelector('#edit-staff-role')?.value;
        const disabled = root.querySelector('#edit-staff-disabled')?.checked || false;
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
      onSubmit: async () => {
        const password = root.querySelector('#reset-password')?.value;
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
      bodyHtml: `<p class="modal-paragraph">This will permanently delete the staff account. This cannot be undone.</p>`,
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

  root.addEventListener('click', onClick);
  load();

  return () => {
    disposed = true;
    root.removeEventListener('click', onClick);
  };
}