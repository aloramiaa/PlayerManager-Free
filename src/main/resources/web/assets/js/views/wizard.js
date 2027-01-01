import { api, setCsrfToken } from '../api.js';
import { escapeHtml, toast } from '../dom.js';
import { icon } from '../icons.js';
import { createSettingsEditor } from './settings-editor.js';

/**
 * First-run setup wizard: EULA acceptance → icon assets with live progress →
 * optional settings → owner account → the plugin finishes starting without a
 * restart. Unlocked with the one-time setup code from the server console;
 * the rest of the API stays closed until setup completes.
 */
export function mountWizard(root, ctx) {
  const session = ctx.state.session || {};
  let wizard = { ...(session.wizard || {}) };
  let unlocked = Boolean(wizard.unlocked);
  let skippedAssets = false;
  let ownerCreated = false;
  let step = null;
  let settingsEditor = null;
  let assetTimer = null;
  let finishing = false;
  let disposed = false;

  const STEPS = [
    { id: 'eula', label: 'EULA' },
    { id: 'assets', label: 'Icons' },
    { id: 'settings', label: 'Settings' },
    { id: 'owner', label: 'Owner' },
  ];

  const eulaUrl = wizard.eulaUrl || 'https://aka.ms/MinecraftEULA';

  const stepVisible = (id) => id !== 'owner' || (!wizard.ownerExists && !ownerCreated);

  const stepDone = (id) => {
    if (id === 'eula') {
      return Boolean(wizard.eulaAccepted);
    }
    if (id === 'assets') {
      return Boolean(wizard.assets?.done) || skippedAssets;
    }
    if (id === 'settings') {
      return true; // optional — never blocks
    }
    return ownerCreated;
  };

  const visibleSteps = () => STEPS.filter((s) => stepVisible(s.id));

  const firstIncomplete = () => {
    for (const s of visibleSteps()) {
      if (!stepDone(s.id)) {
        return s.id;
      }
    }
    return null; // everything done
  };

  const stopAssetPolling = () => {
    if (assetTimer) {
      window.clearInterval(assetTimer);
      assetTimer = null;
    }
  };

  const destroySettingsEditor = () => {
    if (settingsEditor) {
      settingsEditor.destroy();
      settingsEditor = null;
    }
  };

  // ------------------------------------------------------------------ unlock

  const unlockHtml = () => `
    <div class="wizard-shell">
      <div class="wizard-card">
        <div class="wizard-brand">${brandMarkSafe()}</div>
        <h1 class="wizard-title">First-run setup</h1>
        <p class="wizard-subtitle">
          Enter the one-time setup code printed in the server console to unlock the
          setup wizard. Everything else stays closed until setup completes.
        </p>
        <form class="wizard-form" data-wizard-unlock>
          <label class="field" for="wizard-code">
            <span class="field__label">Setup code</span>
            <input class="input input--code" id="wizard-code" name="code" autocomplete="one-time-code"
                   placeholder="XXXXX-XXXXX" required>
          </label>
          <p class="field-hint" data-unlock-error hidden></p>
          <button type="submit" class="btn btn--primary" data-unlock-submit>
            ${icon('key', 15)}<span>Unlock setup</span>
          </button>
        </form>
        <p class="field-hint wizard-footnote">
          Lost the code? Run <code>/playermanager code</code> in the server console, or restart
          the server — the code is printed on startup.
          ${wizard.ownerExists
            ? '<br><a href="/login">Sign in with the owner account</a> to finish setup without a code.'
            : ''}
        </p>
      </div>
    </div>`;

  function brandMarkSafe() {
    // The brand mark lives in icons.js; fall back to a plain glyph if unavailable.
    return icon('spark', 28);
  }

  const bindUnlock = () => {
    const form = root.querySelector('[data-wizard-unlock]');
    if (!form) {
      return;
    }
    form.addEventListener('submit', async (event) => {
      event.preventDefault();
      const input = form.querySelector('#wizard-code');
      const errorSlot = form.querySelector('[data-unlock-error]');
      const button = form.querySelector('[data-unlock-submit]');
      const code = String(input?.value || '').trim();
      if (!code) {
        return;
      }
      if (button) {
        button.disabled = true;
      }
      errorSlot.hidden = true;
      try {
        const result = await api.wizardUnlock(code);
        if (disposed) {
          return;
        }
        unlocked = true;
        if (result.csrfToken) {
          setCsrfToken(result.csrfToken);
        }
        if (result.state) {
          wizard = { ...wizard, ...result.state };
        }
        step = firstIncomplete();
        render();
      } catch (error) {
        if (disposed) {
          return;
        }
        errorSlot.textContent = error.message;
        errorSlot.hidden = false;
        if (button) {
          button.disabled = false;
        }
      }
    });
  };

  // ------------------------------------------------------------------- steps

  const stepperHtml = () => {
    const steps = visibleSteps();
    const items = steps.map((s, index) => {
      const done = stepDone(s.id);
      const current = step === s.id;
      const stateClass = done ? ' wizard-step--done' : current ? ' wizard-step--current' : ' wizard-step--todo';
      const marker = done ? icon('check', 13) : String(index + 1);
      const clickable = done || current;
      return `<li class="wizard-step${stateClass}">
        <button type="button" class="wizard-step__button" data-goto-step="${s.id}" ${clickable ? '' : 'disabled'}>
          <span class="wizard-step__num">${marker}</span>
          <span class="wizard-step__label">${escapeHtml(s.label)}</span>
        </button>
      </li>`;
    }).join('<li class="wizard-step__connector" aria-hidden="true"></li>');
    return `<ol class="wizard-steps" aria-label="Setup steps">${items}</ol>`;
  };

  const eulaStepHtml = () => {
    if (wizard.eulaAccepted) {
      return `<div class="wizard-step-body">
        <div class="wizard-done-mark">${icon('check', 22)}</div>
        <h2>Minecraft EULA accepted</h2>
        <p class="wizard-text">Thanks — the plugin may download the official client jar to extract item icons.</p>
        <div class="wizard-actions">
          <button type="button" class="btn btn--primary" data-next-step>${icon('arrow-right', 15)}<span>Continue</span></button>
        </div>
      </div>`;
    }
    return `<div class="wizard-step-body">
      <h2>Accept the Minecraft EULA</h2>
      <p class="wizard-text">
        PlayerManager-Free does not bundle any Mojang files. To show real item icons it downloads
        the official Minecraft client jar for your server version from Mojang and extracts the
        icons locally — the same approach BlueMap uses. Enabling this means you accept the
        Minecraft End User License Agreement.
      </p>
      <p class="wizard-text">
        <a href="${escapeHtml(eulaUrl)}" target="_blank" rel="noopener noreferrer">Read the Minecraft EULA</a>
        — nothing is accepted until you check the box below. Your acceptance is audit-logged.
      </p>
      <label class="setting-check wizard-eula-check" for="wizard-eula-box">
        <input type="checkbox" id="wizard-eula-box" data-eula-accept>
        <span>I accept the Minecraft EULA</span>
      </label>
      <p class="field-hint">Prefer the file? Set <code>assets.accept-download: true</code> in
        <code>config.yml</code> and restart instead.</p>
      <div class="wizard-actions">
        <button type="button" class="btn btn--primary" data-eula-submit disabled>
          ${icon('check', 15)}<span>Accept &amp; continue</span>
        </button>
      </div>
    </div>`;
  };

  const formatBytes = (bytes) => {
    if (bytes == null) {
      return '—';
    }
    if (bytes >= 1024 * 1024) {
      return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
    }
    return `${Math.max(1, Math.round(bytes / 1024))} KB`;
  };

  const assetsStepHtml = () => {
    const assets = wizard.assets || {};
    const phase = assets.phase || 'idle';
    if (stepDone('assets')) {
      const count = assets.extractedIcons != null
        ? `${assets.extractedIcons.toLocaleString()} item icons`
        : 'Item icons';
      return `<div class="wizard-step-body">
        <div class="wizard-done-mark">${icon('check', 22)}</div>
        <h2>${skippedAssets && !assets.done ? 'Continuing without icons' : `${escapeHtml(count)} ready`}</h2>
        <p class="wizard-text">${skippedAssets && !assets.done
          ? 'The panel will use placeholder icons. You can extract real icons later by restarting after placing the client jar, or by re-running asset preparation.'
          : 'Icons are extracted from the official client jar and served locally by the panel.'}</p>
        <div class="wizard-actions">
          <button type="button" class="btn btn--primary" data-next-step>${icon('arrow-right', 15)}<span>Continue</span></button>
        </div>
      </div>`;
    }
    let body;
    if (phase === 'downloading') {
      const total = assets.totalBytes;
      const downloaded = assets.downloadedBytes || 0;
      const pct = total ? Math.min(100, Math.round((downloaded / total) * 100)) : null;
      body = `
        <div class="wizard-progress" role="status">
          ${pct != null
            ? `<div class="wizard-progress__bar"><div class="wizard-progress__fill" style="width:${pct}%"></div></div>
               <p class="wizard-text">${pct}% — ${escapeHtml(formatBytes(downloaded))} of ${escapeHtml(formatBytes(total))}</p>`
            : `<div class="wizard-progress__bar wizard-progress__bar--indeterminate"><div class="wizard-progress__fill"></div></div>
               <p class="wizard-text">Downloading client jar — ${escapeHtml(formatBytes(downloaded))} so far…</p>`}
        </div>`;
    } else if (phase === 'extracting') {
      body = `<div class="wizard-progress" role="status">
        <div class="wizard-spinner" aria-hidden="true">${icon('rotate', 18)}</div>
        <p class="wizard-text">Extracting item icons from the client jar…</p>
      </div>`;
    } else if (phase === 'failed') {
      body = `
        <div class="wizard-error">
          <span class="wizard-error__icon">${icon('alert', 16)}</span>
          <span>${escapeHtml(assets.error || 'Icon preparation failed.')}</span>
        </div>
        <p class="field-hint">Check outbound access to piston-meta.mojang.com / piston-data.mojang.com,
          or place the client jar at <code>plugins/PlayerManager-Free/assets/clients/</code> and retry.</p>
        <div class="wizard-actions">
          <button type="button" class="btn btn--primary" data-assets-start>${icon('rotate', 15)}<span>Retry</span></button>
          <button type="button" class="btn btn--ghost" data-assets-skip>Continue without icons</button>
        </div>`;
    } else {
      body = `
        <p class="wizard-text">
          This downloads the official Minecraft client jar for your server version (~40 MB, one time)
          from Mojang and extracts the item icons locally. Offline servers can instead place the
          client jar in <code>plugins/PlayerManager-Free/assets/clients/</code> beforehand.
        </p>
        <div class="wizard-actions">
          <button type="button" class="btn btn--primary" data-assets-start>${icon('download', 15)}<span>Download &amp; extract icons</span></button>
          <button type="button" class="btn btn--ghost" data-assets-skip>Continue without icons</button>
        </div>`;
    }
    return `<div class="wizard-step-body">
      <h2>Item icons</h2>
      ${body}
    </div>`;
  };

  const settingsStepHtml = () => `
    <div class="wizard-step-body">
      <h2>Tune the panel <span class="wizard-optional">(optional)</span></h2>
      <p class="wizard-text">
        Adjust integrations, limits and panel behaviour now, or skip and do it later from
        <strong>Settings</strong>. Everything is saved to <code>config.yml</code> and applies on restart.
      </p>
      <div class="wizard-settings-host" data-settings-host></div>
      <div class="wizard-actions">
        <button type="button" class="btn btn--ghost" data-next-step>Skip for now</button>
      </div>
    </div>`;

  const ownerStepHtml = () => {
    if (ownerCreated) {
      return `<div class="wizard-step-body">
        <div class="wizard-done-mark">${icon('check', 22)}</div>
        <h2>Owner account created</h2>
        <p class="wizard-text">Finishing setup…</p>
      </div>`;
    }
    return `<div class="wizard-step-body">
      <h2>Create the owner account</h2>
      <p class="wizard-text">
        This is the panel's master account — it keeps the <code>*</code> permission and cannot be
        deleted or demoted. You can add staff with limited roles afterwards from the Staff page.
      </p>
      <form class="wizard-form" data-owner-form>
        <label class="field" for="owner-username">
          <span class="field__label">Username</span>
          <input class="input" id="owner-username" name="username" autocomplete="username" required minlength="3" maxlength="32">
        </label>
        <label class="field" for="owner-password">
          <span class="field__label">Password</span>
          <input class="input" id="owner-password" name="password" type="password" autocomplete="new-password" required minlength="10">
        </label>
        <label class="field" for="owner-confirm">
          <span class="field__label">Confirm password</span>
          <input class="input" id="owner-confirm" name="confirm" type="password" autocomplete="new-password" required>
        </label>
        <p class="field-hint" data-owner-error hidden></p>
        <button type="submit" class="btn btn--primary" data-owner-submit>
          ${icon('user', 15)}<span>Create owner &amp; finish</span>
        </button>
      </form>
    </div>`;
  };

  const stepBodyHtml = () => {
    if (finishing) {
      return `<div class="wizard-step-body">
        <div class="wizard-spinner" aria-hidden="true">${icon('rotate', 20)}</div>
        <h2>Finishing setup…</h2>
        <p class="wizard-text">Starting the panel services. This takes a moment.</p>
      </div>`;
    }
    switch (step) {
      case 'eula':
        return eulaStepHtml();
      case 'assets':
        return assetsStepHtml();
      case 'settings':
        return settingsStepHtml();
      case 'owner':
        return ownerStepHtml();
      default:
        return `<div class="wizard-step-body">
          <div class="wizard-done-mark">${icon('check', 22)}</div>
          <h2>Setup complete</h2>
          <p class="wizard-text">The panel is ready. Sign in with the owner account you just created.</p>
          <div class="wizard-actions">
            <button type="button" class="btn btn--primary" data-enter-panel>${icon('arrow-right', 15)}<span>Enter the panel</span></button>
          </div>
        </div>`;
    }
  };

  const render = () => {
    if (disposed) {
      return;
    }
    stopAssetPolling();
    destroySettingsEditor();

    if (!unlocked) {
      root.innerHTML = unlockHtml();
      bindUnlock();
      return;
    }

    root.innerHTML = `
      <div class="wizard-shell">
        <div class="wizard-card">
          <div class="wizard-brand">${brandMarkSafe()}</div>
          <h1 class="wizard-title">First-run setup</h1>
          ${stepperHtml()}
          <div data-wizard-step>${stepBodyHtml()}</div>
        </div>
      </div>`;

    bindStepEvents();
    if (step === 'settings') {
      const host = root.querySelector('[data-settings-host]');
      if (host) {
        settingsEditor = createSettingsEditor({ container: host });
        settingsEditor.load();
      }
    }
    if (step === 'assets') {
      const phase = wizard.assets?.phase;
      if (phase === 'downloading' || phase === 'extracting') {
        startAssetPolling();
      }
    }
  };

  const goTo = (id) => {
    if (disposed) {
      return;
    }
    step = id;
    render();
  };

  const advance = () => {
    const steps = visibleSteps();
    const index = steps.findIndex((s) => s.id === step);
    if (index === -1) {
      goTo(firstIncomplete() || '__done__');
      return;
    }
    const next = steps[index + 1];
    goTo(next ? next.id : (firstIncomplete() || '__done__'));
  };

  // ------------------------------------------------------------ step events

  const bindStepEvents = () => {
    root.querySelectorAll('[data-goto-step]').forEach((button) => {
      button.addEventListener('click', () => {
        if (!button.disabled) {
          goTo(button.dataset.gotoStep);
        }
      });
    });
    root.querySelectorAll('[data-next-step]').forEach((button) => {
      button.addEventListener('click', advance);
    });
    const enterButton = root.querySelector('[data-enter-panel]');
    if (enterButton) {
      enterButton.addEventListener('click', () => window.location.reload());
    }

    // EULA
    const eulaBox = root.querySelector('[data-eula-accept]');
    const eulaSubmit = root.querySelector('[data-eula-submit]');
    if (eulaBox && eulaSubmit) {
      eulaBox.addEventListener('change', () => {
        eulaSubmit.disabled = !eulaBox.checked;
      });
      eulaSubmit.addEventListener('click', async () => {
        eulaSubmit.disabled = true;
        try {
          const result = await api.wizardEula(true);
          if (disposed) {
            return;
          }
          if (result.state) {
            wizard = { ...wizard, ...result.state };
          } else {
            wizard = { ...wizard, eulaAccepted: true };
          }
          toast('Minecraft EULA accepted.', 'success');
          maybeFinishOrAdvance();
        } catch (error) {
          if (!disposed) {
            toast(error.message, 'danger');
            eulaSubmit.disabled = false;
          }
        }
      });
    }

    // Assets
    const assetsStart = root.querySelector('[data-assets-start]');
    if (assetsStart) {
      assetsStart.addEventListener('click', async () => {
        assetsStart.disabled = true;
        try {
          await api.wizardAssets();
          if (disposed) {
            return;
          }
          wizard = {
            ...wizard,
            assets: { ...(wizard.assets || {}), phase: 'downloading', done: false, error: null },
          };
          render();
        } catch (error) {
          if (!disposed) {
            toast(error.message, 'danger');
            assetsStart.disabled = false;
          }
        }
      });
    }
    const assetsSkip = root.querySelector('[data-assets-skip]');
    if (assetsSkip) {
      assetsSkip.addEventListener('click', () => {
        skippedAssets = true;
        advance();
      });
    }

    // Owner
    const ownerForm = root.querySelector('[data-owner-form]');
    if (ownerForm) {
      ownerForm.addEventListener('submit', async (event) => {
        event.preventDefault();
        const errorSlot = ownerForm.querySelector('[data-owner-error]');
        const button = ownerForm.querySelector('[data-owner-submit]');
        const username = String(ownerForm.querySelector('#owner-username')?.value || '').trim();
        const password = String(ownerForm.querySelector('#owner-password')?.value || '');
        const confirm = String(ownerForm.querySelector('#owner-confirm')?.value || '');
        errorSlot.hidden = true;
        if (password !== confirm) {
          errorSlot.textContent = 'Passwords do not match.';
          errorSlot.hidden = false;
          return;
        }
        if (button) {
          button.disabled = true;
        }
        try {
          await api.setup({ code: '', username, password, confirmPassword: confirm });
          if (disposed) {
            return;
          }
          ownerCreated = true;
          wizard = { ...wizard, ownerExists: true };
          beginFinishing();
        } catch (error) {
          if (disposed) {
            return;
          }
          errorSlot.textContent = error.message;
          errorSlot.hidden = false;
          if (button) {
            button.disabled = false;
          }
        }
      });
    }
  };

  // ---------------------------------------------------------------- finishing

  const maybeFinishOrAdvance = () => {
    // EULA accepted while an owner already exists: the plugin completes itself.
    if (wizard.ownerExists && stepDone('eula') && step === 'eula') {
      beginFinishing();
      return;
    }
    advance();
  };

  const beginFinishing = () => {
    if (finishing || disposed) {
      return;
    }
    finishing = true;
    render();
    const started = Date.now();
    const poll = async () => {
      if (disposed) {
        return;
      }
      try {
        const data = await api.session();
        if (disposed) {
          return;
        }
        const needed = Boolean(data.wizard?.needed);
        if (data.authenticated && !needed) {
          window.location.reload();
          return;
        }
      } catch {
        // Transient; keep polling.
      }
      if (Date.now() - started > 30000) {
        finishing = false;
        toast('Setup is taking longer than expected. Reload the page to continue.', 'danger');
        render();
        return;
      }
      window.setTimeout(poll, 800);
    };
    window.setTimeout(poll, 600);
  };

  // ------------------------------------------------------------- asset polling

  const startAssetPolling = () => {
    stopAssetPolling();
    assetTimer = window.setInterval(async () => {
      if (disposed) {
        stopAssetPolling();
        return;
      }
      try {
        const status = await api.wizardAssetStatus();
        if (disposed) {
          return;
        }
        const previous = wizard.assets || {};
        wizard = { ...wizard, assets: { ...previous, ...status } };
        const phase = status.phase;
        if (phase === 'done') {
          stopAssetPolling();
          render();
          window.setTimeout(() => {
            if (!disposed && step === 'assets') {
              advance();
            }
          }, 1100);
          return;
        }
        if (phase === 'failed') {
          stopAssetPolling();
          render();
          return;
        }
        // Keep the current step UI in sync without a full re-render when possible.
        syncAssetProgress();
      } catch (err) {
        if (err?.code === 'not_in_setup') {
          // The plugin left setup mode while this page was open (e.g. the
          // EULA was re-accepted elsewhere): jump to the running panel.
          window.location.reload();
          return;
        }
        // Transient polling error; the next tick retries.
      }
    }, 900);
  };

  const syncAssetProgress = () => {
    const assets = wizard.assets || {};
    const host = root.querySelector('[data-wizard-step]');
    if (!host || (assets.phase !== 'downloading' && assets.phase !== 'extracting')) {
      return;
    }
    // Re-render just the step body so progress numbers update live.
    host.innerHTML = stepBodyHtml();
    bindAssetLiveEvents();
  };

  const bindAssetLiveEvents = () => {
    const skip = root.querySelector('[data-assets-skip]');
    if (skip && !skip.dataset.bound) {
      skip.dataset.bound = '1';
    }
  };

  // -------------------------------------------------------------------- boot

  if (unlocked) {
    step = firstIncomplete();
  }
  render();

  // A signed-in owner (EULA re-acceptance case) needs no setup code: the
  // session itself unlocks the wizard.
  const sessionAccount = session.account;
  if (!unlocked && sessionAccount && (sessionAccount.permissions || []).includes('*')) {
    (async () => {
      try {
        const result = await api.wizardUnlock('');
        if (disposed) {
          return;
        }
        unlocked = true;
        if (result.csrfToken) {
          setCsrfToken(result.csrfToken);
        }
        if (result.state) {
          wizard = { ...wizard, ...result.state };
        }
        step = firstIncomplete();
        render();
      } catch {
        // Fall back to the code entry screen.
      }
    })();
  }

  return () => {
    disposed = true;
    stopAssetPolling();
    destroySettingsEditor();
  };
}