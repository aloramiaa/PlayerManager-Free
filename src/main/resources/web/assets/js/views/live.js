import { api } from '../api.js';
import { escapeHtml, toast } from '../dom.js';
import { formatDateTime, relativeTime } from '../format.js';
import { icon } from '../icons.js';
import { can } from './moderation-ui.js';

const VIEW_PERMISSION = 'playermanager.moderation.view';
const CONSOLE_PERMISSION = 'playermanager.console';

export function mountLive(root, ctx) {
  const account = ctx.state.session?.account;
  const canView = can(account, VIEW_PERMISSION);
  const canConsole = can(account, CONSOLE_PERMISSION) && ctx.state.consoleEnabled !== false;

  let disposed = false;
  let messages = [];
  let lastId = 0;
  let consoleLines = [];
  let loading = true;
  let error = null;
  let eventSource = null;
  let pollTimer = null;
  let searchQuery = '';
  let searchResults = [];
  let searching = false;
  let searchTimer = null;

  root.innerHTML = `
    <div class="page-head">
      <div>
        <span class="eyebrow">Monitoring</span>
        <h1>Live Chat & Console</h1>
        <p>Real-time server chat and console access.</p>
      </div>
    </div>
    <div class="live-page">
      <section class="panel" aria-labelledby="chat-heading">
        <header class="panel__header">
          <div>
            <h2 class="panel__title" id="chat-heading">Live Chat</h2>
            <p class="panel__subtitle">Player messages as they happen.</p>
          </div>
          <div class="chat-header-tools">
            <div class="chat-search">
              ${icon('search', 15)}
              <input type="search" id="chat-search-input" class="chat-search__input"
                     placeholder="Search history…" autocomplete="off" aria-label="Search chat history">
            </div>
            <div class="live-status" id="chat-status">
              <span class="live-status__dot"></span>
              <span class="live-status__text">Connecting…</span>
            </div>
          </div>
        </header>
        <div id="chat-body" class="live-chat"></div>
      </section>
      ${canConsole ? `
      <section class="panel" aria-labelledby="console-heading">
        <header class="panel__header">
          <div>
            <h2 class="panel__title" id="console-heading">Console</h2>
            <p class="panel__subtitle">Send commands to the server console.</p>
          </div>
        </header>
        <div id="console-output" class="console-output"></div>
        <form id="console-form" class="console-form">
          <input type="text" id="console-input" class="input" placeholder="Enter command (without /)" autocomplete="off">
          <button type="submit" class="btn btn--primary btn--sm">${icon('send', 14)}<span>Send</span></button>
        </form>
      </section>
      ` : ''}
    </div>
  `;

  const chatBody = root.querySelector('#chat-body');
  const chatStatus = root.querySelector('#chat-status');
  const chatSearchInput = root.querySelector('#chat-search-input');
  const consoleOutputEl = root.querySelector('#console-output');
  const consoleForm = root.querySelector('#console-form');
  const consoleInput = root.querySelector('#console-input');

  const chatRowHtml = (msg) => `
    <div class="chat-message" data-message-id="${msg.id}">
      <span class="chat-message__time" title="${escapeHtml(formatDateTime(msg.createdAt) || '')}">${escapeHtml(relativeTime(msg.createdAt) || '')}</span>
      <span class="chat-message__name">${escapeHtml(msg.playerName || msg.name)}</span>
      <span class="chat-message__text">${escapeHtml(msg.message)}</span>
    </div>`;

  const renderChat = () => {
    if (!canView) {
      chatBody.innerHTML = `<div class="empty-state"><span class="empty-state__icon">${icon('lock', 24)}</span><h3>Access required</h3><p>You need the ${escapeHtml(VIEW_PERMISSION)} permission.</p></div>`;
      return;
    }
    if (searching) {
      const note = `
        <div class="chat-search-note">
          <span>${searchResults.length} match${searchResults.length === 1 ? '' : 'es'} for &ldquo;${escapeHtml(searchQuery)}&rdquo;</span>
          <button type="button" class="chat-search-note__clear" data-action="clear-chat-search">Clear</button>
        </div>`;
      if (!searchResults.length) {
        chatBody.innerHTML = note + `<div class="empty-state"><span class="empty-state__icon">${icon('search', 22)}</span><h3>No matches</h3><p>Try a different word or player name.</p></div>`;
      } else {
        chatBody.innerHTML = note + searchResults.map(chatRowHtml).join('');
        chatBody.scrollTop = 0;
      }
      return;
    }
    if (loading && !messages.length) {
      chatBody.innerHTML = '<div class="skeleton-list"><div class="skeleton skeleton--line"></div><div class="skeleton skeleton--line"></div></div>';
      return;
    }
    if (error && !messages.length) {
      chatBody.innerHTML = `<div class="empty-state"><span class="empty-state__icon">${icon('alert', 24)}</span><h3>Could not load chat</h3><p>${escapeHtml(error)}</p></div>`;
      return;
    }
    if (messages.length === 0) {
      chatBody.innerHTML = `<div class="empty-state"><span class="empty-state__icon">${icon('message', 24)}</span><h3>No chat messages yet</h3><p>Messages will appear here as players chat.</p></div>`;
      return;
    }
    chatBody.innerHTML = messages.map(chatRowHtml).join('');
    chatBody.scrollTop = chatBody.scrollHeight;
  };

  const runSearch = async (query) => {
    if (!query) {
      searching = false;
      searchResults = [];
      renderChat();
      return;
    }
    try {
      const data = await api.chatMessages({ q: query, limit: 50 });
      if (disposed || searchQuery !== query) {
        return;
      }
      searchResults = data.messages || [];
      searching = true;
      renderChat();
    } catch (err) {
      if (!disposed && err.status !== 401) {
        toast(err.message, 'danger');
      }
    }
  };

  const renderConsole = () => {
    if (!canConsole || !consoleOutputEl) return;
    if (consoleLines.length === 0) {
      consoleOutputEl.innerHTML = '<div class="console-empty">No commands sent yet.</div>';
      return;
    }
    consoleOutputEl.innerHTML = consoleLines.map((line) => `
      <div class="console-line ${line.error ? 'console-line--error' : ''}">
        <span class="console-line__time">${escapeHtml(line.time)}</span>
        <span class="console-line__text">${escapeHtml(line.text)}</span>
      </div>
    `).join('');
    consoleOutputEl.scrollTop = consoleOutputEl.scrollHeight;
  };

  const setChatStatus = (connected) => {
    const dot = chatStatus?.querySelector('.live-status__dot');
    const text = chatStatus?.querySelector('.live-status__text');
    if (dot) dot.classList.toggle('live-status__dot--connected', connected);
    if (text) text.textContent = connected ? 'Live' : 'Disconnected';
  };

  const loadInitial = async () => {
    if (!canView) {
      loading = false;
      renderChat();
      return;
    }
    loading = true;
    error = null;
    renderChat();
    try {
      const data = await api.chatMessages({ limit: 50 });
      if (disposed) return;
      messages = data.messages || [];
      lastId = messages.length > 0 ? Math.max(...messages.map((m) => m.id || 0)) : 0;
      loading = false;
      renderChat();
    } catch (err) {
      if (disposed) return;
      loading = false;
      error = err.message;
      renderChat();
    }
  };

  const connectSSE = () => {
    if (!canView) return;
    try {
      eventSource = new EventSource('/api/events', { withCredentials: true });
      eventSource.addEventListener('connected', () => {
        setChatStatus(true);
      });
      eventSource.addEventListener('chat.message', (event) => {
        try {
          const msg = JSON.parse(event.data);
          messages.push(msg);
          if (messages.length > 200) messages.shift();
          lastId = Math.max(lastId, msg.id || 0);
          // Keep the live buffer current, but do not yank the view away from
          // an active search.
          if (!searching) {
            renderChat();
          }
        } catch (e) {
          // Ignore parse errors
        }
      });
      eventSource.onerror = () => {
        setChatStatus(false);
        // Fallback to polling
        if (!pollTimer) {
          pollTimer = setInterval(async () => {
            if (disposed || !canView || searching) return;
            try {
              const data = await api.chatMessages({ after: lastId, limit: 50 });
              if (disposed) return;
              const newMessages = data.messages || [];
              if (newMessages.length > 0) {
                messages.push(...newMessages);
                if (messages.length > 200) messages = messages.slice(-200);
                lastId = Math.max(lastId, ...newMessages.map((m) => m.id || 0));
                renderChat();
              }
            } catch (e) {
              // Ignore polling errors
            }
          }, 5000);
        }
      };
    } catch (e) {
      setChatStatus(false);
    }
  };

  const sendCommand = async (event) => {
    event.preventDefault();
    if (!canConsole || !consoleInput) return;
    const command = consoleInput.value.trim();
    if (!command) return;
    consoleInput.value = '';
    consoleLines.push({ time: new Date().toLocaleTimeString(), text: `> ${command}`, error: false });
    renderConsole();
    try {
      const result = await api.sendConsoleCommand(command);
      if (result.ok) {
        consoleLines.push({ time: new Date().toLocaleTimeString(), text: 'Command executed.', error: false });
      } else {
        consoleLines.push({ time: new Date().toLocaleTimeString(), text: 'Command failed or unknown.', error: true });
      }
    } catch (err) {
      consoleLines.push({ time: new Date().toLocaleTimeString(), text: err.message, error: true });
    }
    renderConsole();
  };

  if (consoleForm) {
    consoleForm.addEventListener('submit', sendCommand);
  }

  const onSearchInput = () => {
    window.clearTimeout(searchTimer);
    const value = chatSearchInput.value.trim();
    searchTimer = window.setTimeout(() => {
      searchQuery = value;
      runSearch(value);
    }, 300);
  };

  const onRootClick = (event) => {
    if (event.target.closest('[data-action="clear-chat-search"]')) {
      if (chatSearchInput) {
        chatSearchInput.value = '';
      }
      window.clearTimeout(searchTimer);
      searchQuery = '';
      searching = false;
      searchResults = [];
      renderChat();
    }
  };

  chatSearchInput?.addEventListener('input', onSearchInput);
  root.addEventListener('click', onRootClick);

  loadInitial();
  connectSSE();

  return () => {
    disposed = true;
    window.clearTimeout(searchTimer);
    if (eventSource) eventSource.close();
    if (pollTimer) clearInterval(pollTimer);
    if (consoleForm) consoleForm.removeEventListener('submit', sendCommand);
    chatSearchInput?.removeEventListener('input', onSearchInput);
    root.removeEventListener('click', onRootClick);
  };
}