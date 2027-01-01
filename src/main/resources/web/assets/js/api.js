export class ApiError extends Error {
  constructor(message, { status = 0, code = 'request_failed' } = {}) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
  }
}

let csrfToken = null;

export function setCsrfToken(token) {
  csrfToken = token || null;
}

async function request(path, { method = 'GET', body, auth = true, silentOn401 = false } = {}) {
  const headers = { Accept: 'application/json' };
  if (body !== undefined) {
    headers['Content-Type'] = 'application/json';
  }
  if (auth && method !== 'GET' && csrfToken) {
    headers['X-CSRF-Token'] = csrfToken;
  }

  let response;
  try {
    response = await fetch(path, {
      method,
      headers,
      credentials: 'same-origin',
      cache: 'no-store',
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch {
    throw new ApiError('Could not reach the panel server. Check that the server is still running.', {
      status: 0,
      code: 'network_error',
    });
  }

  if (response.status === 204) {
    return null;
  }

  const text = await response.text();
  let data = null;
  if (text) {
    try {
      data = JSON.parse(text);
    } catch {
      data = null;
    }
  }

  if (!response.ok) {
    const info = data && data.error ? data.error : {};
    if (response.status === 401 && auth && !silentOn401) {
      window.dispatchEvent(new CustomEvent('pm:unauthorized'));
    }
    throw new ApiError(info.message || `Request failed (${response.status}).`, {
      status: response.status,
      code: info.code || 'request_failed',
    });
  }

  return data;
}

export const api = {
  session: () => request('/api/session', { auth: false }),
  setup: (body) => request('/api/setup', { method: 'POST', body, auth: false }),
  login: (body) => request('/api/login', { method: 'POST', body, auth: false }),
  logout: () => request('/api/logout', { method: 'POST' }),
  status: () => request('/api/server/status'),
  items: () => request('/api/items'),
  players: ({ filter = 'all', q = '', page = 1, pageSize = 20 } = {}) => {
    const params = new URLSearchParams();
    if (filter && filter !== 'all') {
      params.set('filter', filter);
    }
    if (q) {
      params.set('q', q);
    }
    if (page > 1) {
      params.set('page', String(page));
    }
    params.set('pageSize', String(pageSize));
    return request(`/api/players?${params.toString()}`);
  },
  player: (uuid) => request(`/api/players/${encodeURIComponent(uuid)}`),
  playerStats: (uuid) => request(`/api/players/${encodeURIComponent(uuid)}/stats`),
  leaderboards: ({ metric = 'kills', limit = 25 } = {}) => {
    const params = new URLSearchParams();
    if (metric) {
      params.set('metric', metric);
    }
    if (limit) {
      params.set('limit', String(limit));
    }
    return request(`/api/stats/leaderboards?${params.toString()}`);
  },
  staffRoles: () => request('/api/staff/roles'),
  createStaffRole: (name, permissions) => request('/api/staff/roles', { method: 'POST', body: { name, permissions } }),
  updateStaffRole: (id, name, permissions) => request(`/api/staff/roles/${id}`, { method: 'PUT', body: { name, permissions } }),
  deleteStaffRole: (id) => request(`/api/staff/roles/${id}`, { method: 'DELETE' }),
  staff: () => request('/api/staff'),
  createStaff: (username, password, displayName, role) => request('/api/staff', { method: 'POST', body: { username, password, displayName, role } }),
  updateStaff: (id, displayName, role, disabled) => request(`/api/staff/${id}`, { method: 'PUT', body: { displayName, role, disabled } }),
  deleteStaff: (id) => request(`/api/staff/${id}`, { method: 'DELETE' }),
  resetStaffPassword: (id, password) => request(`/api/staff/${id}/password`, { method: 'POST', body: { password } }),
  reports: ({ status = 'OPEN', page = 1, pageSize = 25 } = {}) => {
    const params = new URLSearchParams();
    params.set('status', status);
    params.set('page', String(page));
    params.set('pageSize', String(pageSize));
    return request(`/api/reports?${params.toString()}`);
  },
  resolveReport: (id) => request(`/api/reports/${id}/resolve`, { method: 'POST' }),
  chatMessages: ({ after = 0, limit = 50, q = '' } = {}) => {
    const params = new URLSearchParams();
    params.set('after', String(after));
    params.set('limit', String(limit));
    if (q) {
      params.set('q', q);
    }
    return request(`/api/live/chat?${params.toString()}`);
  },
  sendConsoleCommand: (command) => request('/api/live/console', { method: 'POST', body: { command } }),

  kick: (uuid, reason) => request(`/api/players/${encodeURIComponent(uuid)}/kick`, { method: 'POST', body: { reason } }),
  warn: (uuid, reason) => request(`/api/players/${encodeURIComponent(uuid)}/warn`, { method: 'POST', body: { reason } }),
  mute: (uuid, reason, durationMinutes) => request(`/api/players/${encodeURIComponent(uuid)}/mute`, { method: 'POST', body: { reason, durationMinutes } }),
  unmute: (uuid) => request(`/api/players/${encodeURIComponent(uuid)}/mute`, { method: 'DELETE' }),
  ban: (uuid, reason, durationMinutes) => request(`/api/players/${encodeURIComponent(uuid)}/ban`, { method: 'POST', body: { reason, durationMinutes } }),
  ipBan: (uuid, reason) => request(`/api/players/${encodeURIComponent(uuid)}/ipban`, { method: 'POST', body: { reason } }),
  pardon: (uuid) => request(`/api/players/${encodeURIComponent(uuid)}/pardon`, { method: 'POST' }),
  setOperator: (uuid, operator) => request(`/api/players/${encodeURIComponent(uuid)}/operator`, { method: 'POST', body: { operator } }),
  setWhitelisted: (uuid, whitelisted) => request(`/api/players/${encodeURIComponent(uuid)}/whitelist`, { method: 'POST', body: { whitelisted } }),
  setWhitelistEnabled: (enabled) => request('/api/server/whitelist', { method: 'PUT', body: { enabled } }),

  punishments: (uuid) => request(`/api/players/${encodeURIComponent(uuid)}/punishments`),
  notes: (uuid) => request(`/api/players/${encodeURIComponent(uuid)}/notes`),
  addNote: (uuid, body) => request(`/api/players/${encodeURIComponent(uuid)}/notes`, { method: 'POST', body: { body } }),
  deleteNote: (id) => request(`/api/notes/${encodeURIComponent(id)}`, { method: 'DELETE' }),
  playerIp: (uuid) => request(`/api/players/${encodeURIComponent(uuid)}/ip`),

  playerActions: (uuid) => request(`/api/players/${encodeURIComponent(uuid)}/actions`),
  inventory: (uuid) => request(`/api/players/${encodeURIComponent(uuid)}/inventory`),
  equipment: (uuid) => request(`/api/players/${encodeURIComponent(uuid)}/equipment`),
  inventorySetSlot: (uuid, tab, slot, body) => request(`/api/players/${encodeURIComponent(uuid)}/inventory/${encodeURIComponent(tab)}/${encodeURIComponent(slot)}`, { method: 'PUT', body }),
  inventoryClearSlot: (uuid, tab, slot) => request(`/api/players/${encodeURIComponent(uuid)}/inventory/${encodeURIComponent(tab)}/${encodeURIComponent(slot)}`, { method: 'DELETE' }),
  inventoryClearTab: (uuid, tab) => request(`/api/players/${encodeURIComponent(uuid)}/inventory/${encodeURIComponent(tab)}/clear`, { method: 'POST', body: {} }),
  inventoryEnchant: (uuid, tab, slot, enchantments) => request(`/api/players/${encodeURIComponent(uuid)}/inventory/${encodeURIComponent(tab)}/${encodeURIComponent(slot)}/enchantments`, { method: 'POST', body: { enchantments } }),
  inventoryTrim: (uuid, tab, slot, pattern, material) => request(`/api/players/${encodeURIComponent(uuid)}/inventory/${encodeURIComponent(tab)}/${encodeURIComponent(slot)}/trim`, { method: 'POST', body: { pattern, material } }),
  inventoryReplace: (uuid, body) => request(`/api/players/${encodeURIComponent(uuid)}/inventory/replace`, { method: 'POST', body }),
  actionMessage: (uuid, message) => request(`/api/players/${encodeURIComponent(uuid)}/actions/message`, { method: 'POST', body: { message } }),
  actionTeleport: (uuid, body) => request(`/api/players/${encodeURIComponent(uuid)}/actions/teleport`, { method: 'POST', body }),
  actionGamemode: (uuid, gamemode) => request(`/api/players/${encodeURIComponent(uuid)}/actions/gamemode`, { method: 'POST', body: { gamemode } }),
  actionKill: (uuid) => request(`/api/players/${encodeURIComponent(uuid)}/actions/kill`, { method: 'POST' }),
  actionHeal: (uuid) => request(`/api/players/${encodeURIComponent(uuid)}/actions/heal`, { method: 'POST' }),
  actionFeed: (uuid) => request(`/api/players/${encodeURIComponent(uuid)}/actions/feed`, { method: 'POST' }),
  actionGive: (uuid, item, amount) => request(`/api/players/${encodeURIComponent(uuid)}/actions/give`, { method: 'POST', body: { item, amount } }),
  actionAddEffect: (uuid, body) => request(`/api/players/${encodeURIComponent(uuid)}/actions/effects`, { method: 'POST', body }),
  actionClearEffects: (uuid) => request(`/api/players/${encodeURIComponent(uuid)}/actions/effects`, { method: 'DELETE' }),
  actionVitals: (uuid, body) => request(`/api/players/${encodeURIComponent(uuid)}/actions/vitals`, { method: 'POST', body }),
  actionClearInventory: (uuid) => request(`/api/players/${encodeURIComponent(uuid)}/actions/inventory/clear`, { method: 'POST' }),
  actionWipe: (uuid, confirmName) => request(`/api/players/${encodeURIComponent(uuid)}/actions/wipe`, { method: 'POST', body: { confirmName } }),
  actionResetStats: (uuid) => request(`/api/players/${encodeURIComponent(uuid)}/actions/stats/reset`, { method: 'POST' }),
  actionResetAdvancements: (uuid) => request(`/api/players/${encodeURIComponent(uuid)}/actions/advancements/reset`, { method: 'POST' }),
  cancelPendingAction: (id) => request(`/api/actions/pending/${encodeURIComponent(id)}`, { method: 'DELETE' }),
  revokePunishment: (id) => request(`/api/punishments/${encodeURIComponent(id)}/revoke`, { method: 'POST' }),
  activePunishments: () => request('/api/moderation/active'),
  audit: ({ target = '', action = '', page = 1, pageSize = 20 } = {}) => {
    const params = new URLSearchParams();
    if (target) {
      params.set('target', target);
    }
    if (action) {
      params.set('action', action);
    }
    if (page > 1) {
      params.set('page', String(page));
    }
    params.set('pageSize', String(pageSize));
    return request(`/api/audit?${params.toString()}`);
  },
  auditExportUrl: ({ target = '', action = '', format = 'csv', limit = 5000 } = {}) => {
    const params = new URLSearchParams();
    if (target) {
      params.set('target', target);
    }
    if (action) {
      params.set('action', action);
    }
    params.set('format', format);
    params.set('limit', String(limit));
    return `/api/audit/export?${params.toString()}`;
  },

  economy: (uuid) => request(`/api/players/${encodeURIComponent(uuid)}/economy`),
  economyAction: (uuid, op, amount) => request(`/api/players/${encodeURIComponent(uuid)}/actions/economy`, { method: 'POST', body: { op, amount } }),
  luckperms: (uuid) => request(`/api/players/${encodeURIComponent(uuid)}/luckperms`),
  skinHistory: (uuid) => request(`/api/players/${encodeURIComponent(uuid)}/skin-history`),
  integrations: () => request('/api/integrations'),
  settings: () => request('/api/settings'),
  saveSettings: (values, acceptEula) => request('/api/settings', { method: 'PUT', body: { values, acceptEula: Boolean(acceptEula) } }),
  settingsAbout: () => request('/api/settings/about'),
  settingsChangelog: () => request('/api/settings/changelog'),
  settingsPluginLogs: () => request('/api/settings/plugin-logs'),

  // First-run wizard (setup-code session; 401s are handled by the wizard itself).
  wizardUnlock: (code) => request('/api/wizard/unlock', { method: 'POST', body: { code }, silentOn401: true }),
  wizardState: () => request('/api/wizard/state', { silentOn401: true }),
  wizardEula: (accepted) => request('/api/wizard/eula', { method: 'POST', body: { accepted }, silentOn401: true }),
  wizardAssets: () => request('/api/wizard/assets', { method: 'POST', silentOn401: true }),
  wizardAssetStatus: () => request('/api/wizard/assets/status', { silentOn401: true }),

  backups: (uuid) => request(`/api/players/${encodeURIComponent(uuid)}/backups`),
  restoreBackup: (uuid, backupId) => request(
      `/api/players/${encodeURIComponent(uuid)}/backups/${encodeURIComponent(backupId)}/restore`,
      { method: 'POST', body: {} }),
  playtimeHistory: (uuid, days = 30) => request(
      `/api/players/${encodeURIComponent(uuid)}/playtime-history?days=${encodeURIComponent(days)}`),

  tokens: ({ revoked = '' } = {}) => request(`/api/tokens${revoked ? `?revoked=${encodeURIComponent(revoked)}` : ''}`),
  createToken: (name, permissions, expiresDays) => request('/api/tokens', {
    method: 'POST',
    body: { name, permissions, expiresDays: expiresDays ?? null },
  }),
  revokeToken: (id) => request(`/api/tokens/${encodeURIComponent(id)}`, { method: 'DELETE' }),
  permissionCatalog: () => request('/api/staff/permission-catalog'),

  securityOverview: () => request('/api/security/overview'),
  revokeSession: (id) => request(`/api/security/sessions/${encodeURIComponent(id)}`, { method: 'DELETE' }),

  logsStatus: () => request('/api/logs/status'),
  logs: ({ type = 'blocks', player = '', hours = 24, page = 1 } = {}) => {
    const params = new URLSearchParams();
    params.set('type', type);
    if (player) {
      params.set('player', player);
    }
    params.set('hours', String(hours));
    if (page > 1) {
      params.set('page', String(page));
    }
    return request(`/api/logs?${params.toString()}`);
  },
  logsExportUrl: ({ type = 'blocks', player = '', hours = 24 } = {}) => {
    const params = new URLSearchParams();
    params.set('type', type);
    if (player) {
      params.set('player', player);
    }
    params.set('hours', String(hours));
    return `/api/logs/export.csv?${params.toString()}`;
  },
};
