package dev.aloramia.playermanager.setup;

import dev.aloramia.playermanager.assets.AssetService;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * First-run setup state machine shared by the plugin lifecycle, the router
 * gate and the wizard endpoints.
 *
 * <p>Setup mode keeps the panel reachable but restricted while the owner has
 * not yet accepted the Minecraft EULA and created the account. Creating the
 * owner triggers {@link #notifyOwnerCreated()}, which runs the deferred full
 * startup exactly once (the plugin schedules it on the main thread).</p>
 */
public final class SetupCoordinator {

    private final AtomicBoolean setupMode = new AtomicBoolean(true);
    private final AtomicBoolean fullStarted = new AtomicBoolean(false);
    private final AtomicBoolean eulaAccepted = new AtomicBoolean(false);
    private final SetupSessionService sessions = new SetupSessionService();

    private volatile AssetService assetService;
    private volatile Runnable onOwnerCreated;
    private volatile Runnable onEulaAccepted;

    public boolean isSetupMode() {
        return setupMode.get();
    }

    public void enterSetupMode() {
        setupMode.set(true);
    }

    public void exitSetupMode() {
        setupMode.set(false);
    }

    public void markEulaAccepted(boolean accepted) {
        eulaAccepted.set(accepted);
    }

    public boolean eulaAccepted() {
        return eulaAccepted.get();
    }

    public void attachAssetService(AssetService service) {
        this.assetService = service;
    }

    public AssetService assetService() {
        return assetService;
    }

    public SetupSessionService sessions() {
        return sessions;
    }

    public void setOnOwnerCreated(Runnable hook) {
        this.onOwnerCreated = hook;
    }

    public void setOnEulaAccepted(Runnable hook) {
        this.onEulaAccepted = hook;
    }

    /**
     * Called after an EULA acceptance that happened while an owner account
     * already exists (e.g. the flag was turned off and is being re-accepted):
     * the plugin can complete without an account-creation step.
     */
    public void notifyEulaAccepted() {
        Runnable hook = onEulaAccepted;
        if (hook != null) {
            hook.run();
        }
    }

    /**
     * Called by the setup route right after the owner account is created:
     * revokes every setup token and triggers the deferred full start.
     */
    public void notifyOwnerCreated() {
        sessions.revokeAll();
        Runnable hook = onOwnerCreated;
        if (hook != null) {
            hook.run();
        }
    }

    /** True once the full plugin has started (or never ran in setup mode). */
    public boolean isFull() {
        return fullStarted.get();
    }

    public void markFullStarted() {
        fullStarted.set(true);
    }

    /** Wizard state for the session endpoint and the wizard UI (no secrets). */
    public Map<String, Object> wizardState(boolean unlocked) {
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("needed", setupMode.get());
        state.put("eulaAccepted", eulaAccepted.get());
        state.put("unlocked", unlocked);
        AssetService assets = assetService;
        Map<String, Object> assetState = new LinkedHashMap<>();
        if (assets != null) {
            AssetService.AssetStatus status = assets.status();
            assetState.put("phase", status.phase());
            assetState.put("done", status.done());
            assetState.put("error", status.error());
            assetState.put("downloadedBytes", status.downloadedBytes());
            assetState.put("totalBytes", status.totalBytes());
            assetState.put("extractedIcons", status.extractedIcons());
        } else {
            assetState.put("phase", "idle");
            assetState.put("done", false);
        }
        state.put("assets", assetState);
        return state;
    }
}