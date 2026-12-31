import { api } from '../api.js';
import { brandMark, icon } from '../icons.js';
import { bindPasswordToggles, escapeHtml, setButtonBusy } from '../dom.js';

const USERNAME_PATTERN = /^[A-Za-z0-9][A-Za-z0-9_.-]{2,31}$/;

function showAlert(alert, message) {
  alert.innerHTML = `${icon('alert', 17)}<span>${escapeHtml(message)}</span>`;
  alert.hidden = false;
}

function fieldMarkup({ id, label, type = 'text', value = '', hint = '', autocomplete = 'off', placeholder = '', toggle = false, inputmode = '', maxlength = '', extraClass = '' }) {
  const attrs = [
    `id="${id}"`,
    `name="${id}"`,
    `type="${type}"`,
    `class="input ${extraClass}"`,
    `autocomplete="${autocomplete}"`,
    placeholder ? `placeholder="${escapeHtml(placeholder)}"` : '',
    inputmode ? `inputmode="${inputmode}"` : '',
    maxlength ? `maxlength="${maxlength}"` : '',
    value ? `value="${escapeHtml(value)}"` : '',
  ].filter(Boolean).join(' ');

  const input = toggle
    ? `<div class="input-wrap">
        <input ${attrs}>
        <button type="button" class="input-action" data-toggle-password="${id}" aria-label="Show password" aria-pressed="false">${icon('eye', 17)}</button>
      </div>`
    : `<input ${attrs}>`;

  return `<div class="field">
    <label for="${id}">${escapeHtml(label)}</label>
    ${input}
    ${hint ? `<p class="field-hint" id="${id}-hint">${escapeHtml(hint)}</p>` : ''}
  </div>`;
}

export function renderAuth(root, mode, { version = '', notice = '', onAuthenticated }) {
  const isSetup = mode === 'setup';
  document.title = `${isSetup ? 'Set up' : 'Sign in'} · PlayerManager-Free`;

  root.innerHTML = `
    <div class="auth">
      <div class="auth-card">
        <aside class="auth-aside">
          <div class="auth-aside__orb" aria-hidden="true"></div>
          <div class="auth-brand">
            ${brandMark(38)}
            <div>
              <strong>PlayerManager-Free</strong>
              <span>Panel by aloramia</span>
            </div>
          </div>
          <div class="auth-pitch">
            <span class="eyebrow">Paper 1.20–26.4 panel</span>
            <h1>Your server's players,<br>all in one place.</h1>
            <p>See who is online, open detailed player profiles and keep an eye on your Paper server from a clean, private dashboard.</p>
            <ul class="auth-points">
              <li>
                <span class="auth-point__icon">${icon('shield', 17)}</span>
                <span><strong>Moderation &amp; safety</strong><small>Bans, mutes, staff notes, a full audit trail and the report inbox.</small></span>
              </li>
              <li>
                <span class="auth-point__icon">${icon('box', 17)}</span>
                <span><strong>Inventory &amp; statistics</strong><small>Edit inventories and check kills, distance, advancements and leaderboards.</small></span>
              </li>
              <li>
                <span class="auth-point__icon">${icon('radio', 17)}</span>
                <span><strong>Live chat &amp; console</strong><small>Watch chat in real time and run console commands without leaving the panel.</small></span>
              </li>
            </ul>
          </div>
          <div class="auth-aside__foot">${icon('shield', 15)}<span>Runs locally inside your server. No external requests.</span></div>
        </aside>

        <main class="auth-main">
          <div class="auth-mobile-brand">
            ${brandMark(32)}
            <span>PlayerManager-Free</span>
          </div>
          <div class="auth-form-head">
            <span class="eyebrow">${isSetup ? 'First-run setup' : 'Owner sign in'}</span>
            <h2>${isSetup ? 'Create your owner account' : 'Welcome back'}</h2>
            <p>${isSetup
              ? 'Enter the one-time code printed in your server console, then choose the login for this panel.'
              : 'Sign in to manage players on your Paper server.'}</p>
          </div>

          <form id="auth-form" class="auth-form" novalidate>
            <div id="auth-alert" class="form-alert" role="alert" hidden></div>
            ${notice ? `<div class="form-note">${icon('info', 16)}<span>${escapeHtml(notice)}</span></div>` : ''}
            ${isSetup ? fieldMarkup({
              id: 'code',
              label: 'Setup code',
              placeholder: 'XXXXX-XXXXX',
              hint: 'Printed in the server console on first start. Run /playermanager code to show it again.',
              autocomplete: 'one-time-code',
              maxlength: '16',
              extraClass: 'input--code',
            }) : ''}
            ${fieldMarkup({
              id: 'username',
              label: 'Username',
              placeholder: isSetup ? 'Choose a username' : 'Your panel username',
              autocomplete: 'username',
              maxlength: '32',
              hint: isSetup ? '3–32 characters: letters, numbers, dots, dashes or underscores.' : '',
            })}
            ${fieldMarkup({
              id: 'password',
              label: 'Password',
              type: 'password',
              placeholder: isSetup ? 'At least 10 characters' : 'Your password',
              autocomplete: isSetup ? 'new-password' : 'current-password',
              hint: isSetup ? 'Use at least 10 characters. Longer is better.' : '',
              toggle: true,
            })}
            ${isSetup ? fieldMarkup({
              id: 'confirmPassword',
              label: 'Confirm password',
              type: 'password',
              placeholder: 'Repeat your password',
              autocomplete: 'new-password',
              toggle: true,
            }) : ''}
            <button type="submit" id="auth-submit" class="btn btn--primary btn--block btn--lg">
              ${isSetup ? 'Create owner account' : 'Sign in'}
            </button>
          </form>

          <div class="auth-foot">
            ${icon('lock', 14)}
            <span>${isSetup
              ? 'The setup code stops working once the owner account is created.'
              : 'Panel accounts are separate from Minecraft accounts.'}</span>
          </div>
          ${version ? `<div class="auth-version">PlayerManager-Free v${escapeHtml(version)}</div>` : ''}
        </main>
      </div>
    </div>
  `;

  bindPasswordToggles(root);

  const form = root.querySelector('#auth-form');
  const alert = root.querySelector('#auth-alert');
  const submit = root.querySelector('#auth-submit');

  const clearInvalid = (input) => {
    input.removeAttribute('aria-invalid');
    const field = input.closest('.field');
    const old = field ? field.querySelector('.field-error') : null;
    if (old) {
      old.remove();
    }
  };

  const markInvalid = (input, message) => {
    input.setAttribute('aria-invalid', 'true');
    const field = input.closest('.field');
    if (field && !field.querySelector('.field-error')) {
      const error = document.createElement('p');
      error.className = 'field-error';
      error.textContent = message;
      field.appendChild(error);
    }
  };

  form.querySelectorAll('input').forEach((input) => {
    input.addEventListener('input', () => {
      clearInvalid(input);
      alert.hidden = true;
    });
  });

  form.addEventListener('submit', async (event) => {
    event.preventDefault();
    alert.hidden = true;
    const values = Object.fromEntries(new FormData(form).entries());
    let firstInvalid = null;

    const fail = (input, message) => {
      markInvalid(input, message);
      firstInvalid = firstInvalid || input;
    };

    const usernameInput = form.querySelector('#username');
    const passwordInput = form.querySelector('#password');
    const username = String(values.username || '').trim();
    const password = String(values.password || '');

    if (isSetup) {
      const codeInput = form.querySelector('#code');
      const confirmInput = form.querySelector('#confirmPassword');
      const code = String(values.code || '').trim();
      const confirmPassword = String(values.confirmPassword || '');

      if (!code) {
        fail(codeInput, 'Enter the setup code from the server console.');
      } else if (!/^[A-Za-z0-9-]{8,16}$/.test(code)) {
        fail(codeInput, 'That does not look like a setup code.');
      }
      if (!USERNAME_PATTERN.test(username)) {
        fail(usernameInput, 'Use 3–32 letters, numbers, dots, dashes or underscores.');
      }
      if (password.length < 10) {
        fail(passwordInput, 'Password must be at least 10 characters long.');
      } else if (password.length > 200) {
        fail(passwordInput, 'Password is too long.');
      }
      if (confirmPassword !== password) {
        fail(confirmInput, 'Passwords do not match.');
      }
    } else {
      if (!username) {
        fail(usernameInput, 'Enter your username.');
      }
      if (!password) {
        fail(passwordInput, 'Enter your password.');
      }
    }

    if (firstInvalid) {
      showAlert(alert, firstInvalid.closest('.field').querySelector('.field-error')?.textContent || 'Check the highlighted fields.');
      firstInvalid.focus();
      return;
    }

    setButtonBusy(submit, true, isSetup ? 'Creating account…' : 'Signing in…');
    try {
      const payload = isSetup
        ? { code: String(values.code || '').trim(), username, password, confirmPassword: String(values.confirmPassword || '') }
        : { username, password };
      const result = isSetup ? await api.setup(payload) : await api.login(payload);
      onAuthenticated(result, isSetup);
    } catch (error) {
      showAlert(alert, error.message || 'Something went wrong. Try again.');
      setButtonBusy(submit, false);
      if (error.code === 'invalid_setup_code') {
        form.querySelector('#code')?.focus();
      } else if (error.code === 'invalid_credentials') {
        form.querySelector('#password')?.focus();
      }
    }
  });
}
