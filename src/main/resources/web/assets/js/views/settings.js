import { api } from '../api.js';
import { escapeHtml } from '../dom.js';
import { formatDateTime } from '../format.js';
import { icon } from '../icons.js';
import { createSettingsEditor } from './settings-editor.js';

/**
 * Owner-only settings page: the full interactive settings editor plus an
 * info area (About, changelog, plugin logs). The editor itself lives in
 * settings-editor.js so the first-run wizard can reuse it.
 */
export function mountSettings(root, ctx) {
  const account = ctx.state.session?.account;
  const isOwner = (account?.permissions || []).includes('*');

  root.innerHTML = `
    <div class="page-head">
      <div>
        <span class="eyebrow">Owner only</span>
        <h1>Settings</h1>
        <p>Plugin configuration, integrations, and diagnostics — edited safely from the panel.</p>
      </div>
      <div class="page-head__actions">
        <button type="button" class="btn btn--secondary btn--sm" data-action="refresh">
          ${icon('refresh', 14)}<span>Refresh</span>
        </button>
      </div>
    </div>
    <div id="settings-body"></div>
  `;

  const body = root.querySelector('#settings-body');

  if (!isOwner) {
    body.innerHTML = `<section class="panel empty-panel">
      <span class="empty-state__icon">${icon('lock', 24)}</span>
      <h1>Owner only</h1>
      <p>Plugin settings can only be edited by the owner account.</p>
      <a class="btn btn--primary" href="/overview" data-link>Back to overview</a>
    </section>`;
    return () => undefined;
  }

  let disposed = false;
  let editor = null;

  const LEVEL_TONES = {
    SEVERE: 'danger',
    WARNING: 'warning',
    INFO: 'neutral',
  };

  const aboutCardHtml = (about) => {
    if (!about) {
      return infoErrorCard('About', 'Could not load plugin info.');
    }
    const plugin = about.plugin || {};
    const server = about.server || {};
    const rows = [
      ['Plugin', `${plugin.name || 'PlayerManager-Free'} v${plugin.version || '?'}`],
      ['Author', plugin.author || 'aloramia'],
      ['License', plugin.license || 'MIT'],
      ['Server', server.serverVersion || 'unknown'],
      ['Minecraft', server.minecraftVersion || 'unknown'],
      ['Java', server.javaVersion || 'unknown'],
      ['Online mode', server.onlineMode === 'true' ? 'Yes' : 'No'],
    ];
    return `<section class="panel settings-info-card" aria-labelledby="about-heading">
      <header class="panel__header">
        <div>
          <h2 class="panel__title" id="about-heading">About</h2>
          <p class="panel__subtitle">What is running right now.</p>
        </div>
      </header>
      <dl class="detail-list">
        ${rows.map(([label, value]) => `<div class="detail-row"><dt>${escapeHtml(label)}</dt><dd>${escapeHtml(String(value))}</dd></div>`).join('')}
      </dl>
      <footer class="panel__footer panel__footnote">
        <a href="${escapeHtml(plugin.repository || '#')}" target="_blank" rel="noopener noreferrer">Repository</a> ·
        <a href="${escapeHtml(plugin.issues || '#')}" target="_blank" rel="noopener noreferrer">Issues</a> ·
        <a href="${escapeHtml(about.eulaUrl || 'https://aka.ms/MinecraftEULA')}" target="_blank" rel="noopener noreferrer">Minecraft EULA</a>
      </footer>
    </section>`;
  };

  const changelogCardHtml = (changelog) => {
    const text = changelog?.text || '';
    return `<section class="panel settings-info-card" aria-labelledby="changelog-heading">
      <header class="panel__header">
        <div>
          <h2 class="panel__title" id="changelog-heading">Changelog</h2>
          <p class="panel__subtitle">What landed in each version.</p>
        </div>
      </header>
      <div class="settings-changelog">
        <details>
          <summary>Show the full changelog</summary>
          <pre class="settings-changelog__text">${escapeHtml(text.trim() || 'No changelog bundled with this build.')}</pre>
        </details>
      </div>
    </section>`;
  };

  const logsCardHtml = (logs) => {
    const entries = (logs?.entries || []).slice(-200);
    const list = entries.length ? entries.map((entry) => {
      const tone = LEVEL_TONES[entry.level] || 'neutral';
      return `<div class="plugin-log-row">
        <span class="pill pill--${tone === 'danger' ? 'danger' : tone === 'warning' ? 'neutral' : 'neutral'} pill--sm">${escapeHtml(entry.level)}</span>
        <span class="plugin-log-row__time" title="${escapeHtml(formatDateTime(entry.timeMillis) || '')}">${escapeHtml(formatDateTime(entry.timeMillis) || '')}</span>
        <span class="plugin-log-row__message">${escapeHtml(entry.message)}</span>
      </div>`;
    }).join('') : `<div class="empty-state">
        <span class="empty-state__icon">${icon('logs', 22)}</span>
        <h3>No plugin log output yet</h3>
        <p>This panel records PlayerManager-Free log lines from startup.</p>
      </div>`;
    return `<section class="panel settings-info-card" aria-labelledby="plugin-logs-heading">
      <header class="panel__header">
        <div>
          <h2 class="panel__title" id="plugin-logs-heading">Plugin logs</h2>
          <p class="panel__subtitle">This plugin's own log output, in memory (last ${entries.length}).</p>
        </div>
        <button type="button" class="btn btn--ghost btn--sm" data-action="refresh-logs">${icon('refresh', 14)}<span>Refresh</span></button>
      </header>
      <div class="plugin-log-list">${list}</div>
    </section>`;
  };

  const infoErrorCard = (title, message) => `<section class="panel settings-info-card">
    <header class="panel__header"><div><h2 class="panel__title">${escapeHtml(title)}</h2></div></header>
    <p class="field-hint">${escapeHtml(message)}</p>
  </section>`;

  const loadInfo = async () => {
    const slot = body.querySelector('#settings-info');
    if (!slot) {
      return;
    }
    slot.innerHTML = `<div class="skeleton-list">
      <div class="skeleton skeleton--line"></div>
      <div class="skeleton skeleton--line"></div>
    </div>`;
    const [about, changelog, logs] = await Promise.all([
      api.settingsAbout().catch(() => null),
      api.settingsChangelog().catch(() => null),
      api.settingsPluginLogs().catch(() => null),
    ]);
    if (disposed || !body.querySelector('#settings-info')) {
      return;
    }
    slot.innerHTML = aboutCardHtml(about) + changelogCardHtml(changelog) + logsCardHtml(logs);
  };

  const mount = () => {
    body.innerHTML = `
      <div id="settings-editor"></div>
      <div id="settings-info"></div>`;
    editor = createSettingsEditor({
      container: body.querySelector('#settings-editor'),
    });
    editor.load();
    loadInfo();
  };

  root.addEventListener('click', (event) => {
    const target = event.target.closest('[data-action]');
    if (!target) {
      return;
    }
    const action = target.dataset.action;
    if (action === 'refresh') {
      editor?.load();
      loadInfo();
    } else if (action === 'refresh-logs') {
      loadInfo();
    }
  });

  mount();

  return () => {
    disposed = true;
    editor?.destroy();
  };
}