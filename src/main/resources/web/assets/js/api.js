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

async function request(path, { method = 'GET', body, auth = true } = {}) {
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
    if (response.status === 401 && auth) {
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
};
