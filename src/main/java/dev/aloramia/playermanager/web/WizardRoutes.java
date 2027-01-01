package dev.aloramia.playermanager.web;

import dev.aloramia.playermanager.assets.AssetService;
import dev.aloramia.playermanager.auth.AuthService;
import dev.aloramia.playermanager.auth.RateLimiter;
import dev.aloramia.playermanager.auth.SessionContext;
import dev.aloramia.playermanager.auth.SetupService;
import dev.aloramia.playermanager.config.ConfigFileEditor;
import dev.aloramia.playermanager.moderation.AuditService;
import dev.aloramia.playermanager.setup.SetupCoordinator;
import dev.aloramia.playermanager.setup.SetupSessionService;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * First-run wizard endpoints: unlock with the console setup code, accept the
 * Minecraft EULA, and drive the icon-asset download with live status.
 *
 * <p>These routes run only while the plugin is in setup mode and are
 * authorized by the in-memory setup session (never by an account — there is
 * none yet). Mutations require the setup cookie plus its CSRF token; unlock
 * attempts are rate-limited per IP. The EULA acceptance is explicit and
 * writes {@code assets.accept-download: true} to config.yml, audited as
 * {@code security.eula_accept}.</p>
 */
public final class WizardRoutes {

    public record UnlockRequest(String code) {
    }

    public record EulaRequest(Boolean accepted) {
    }

    private static final int COOKIE_MAX_AGE_SECONDS = 12 * 60 * 60;

    private final SetupCoordinator coordinator;
    private final SetupService setupService;
    private final AuthService authService;
    private final ConfigFileEditor configEditor;
    private final AuditService audit;
    private final Path configFile;
    private final boolean secureCookies;
    private final RateLimiter unlockLimiter = new RateLimiter(10, Duration.ofMinutes(10));

    public WizardRoutes(SetupCoordinator coordinator, SetupService setupService, AuthService authService,
                        ConfigFileEditor configEditor, AuditService audit, Path configFile,
                        boolean secureCookies) {
        this.coordinator = coordinator;
        this.setupService = setupService;
        this.authService = authService;
        this.configEditor = configEditor;
        this.audit = audit;
        this.configFile = configFile;
        this.secureCookies = secureCookies;
    }

    public void register(Router router) {
        router.post("/api/wizard/unlock", false, this::unlock);
        router.get("/api/wizard/state", false, this::state);
        router.post("/api/wizard/eula", false, this::acceptEula);
        router.post("/api/wizard/assets", false, this::startAssets);
        router.get("/api/wizard/assets/status", false, this::assetStatus);
    }

    private Response unlock(RequestContext context) {
        requireSetupMode();
        // An already-signed-in owner (the EULA-re-acceptance case, where no
        // setup code exists because the account table is not empty) unlocks
        // with their session — the strongest credential there is, and no
        // brute-force surface.
        String sessionToken = Router.cookie(context.exchange(), Router.SESSION_COOKIE);
        Optional<SessionContext> session = authService.resolveSession(sessionToken);
        boolean ownerSession = session.isPresent() && session.get().account().isOwner();
        if (!ownerSession) {
            String key = "unlock|" + context.remoteIp();
            if (!unlockLimiter.allow(key)) {
                throw ApiException.tooManyRequests("Too many setup attempts. Wait a few minutes and try again.");
            }
            UnlockRequest request = context.json(UnlockRequest.class);
            String code = request.code() == null ? "" : request.code().trim();
            if (!setupService.verifyCode(code)) {
                throw new ApiException(403, "invalid_setup_code",
                        "That setup code is not valid. Check the server console.");
            }
            unlockLimiter.reset(key);
        }

        SetupSessionService.Issued issued = coordinator.sessions().issue();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", true);
        body.put("csrfToken", issued.csrfToken());
        body.put("state", coordinator.wizardState(true));
        return Response.json(200, body).withCookie(setupCookie(issued.token()));
    }

    private Response state(RequestContext context) {
        requireSetupMode();
        Map<String, Object> body = new LinkedHashMap<>(coordinator.wizardState(isValidSetupSession(context)));
        String token = Router.cookie(context.exchange(), SetupSessionService.COOKIE);
        body.put("csrfToken", coordinator.sessions().csrfFor(token));
        return Response.json(200, body);
    }

    private Response acceptEula(RequestContext context) {
        requireSetupMode();
        requireSetupSession(context, true);
        EulaRequest request = context.json(EulaRequest.class);
        if (!Boolean.TRUE.equals(request.accepted())) {
            throw ApiException.badRequest("Accept the Minecraft EULA to continue — it is required to download "
                    + "the official client jar that item icons are extracted from.");
        }
        if (!coordinator.eulaAccepted()) {
            try {
                configEditor.setValue("assets.accept-download", true);
            } catch (IllegalArgumentException e) {
                throw ApiException.conflict("config_missing_key",
                        "config.yml is missing assets.accept-download — add it manually and restart.");
            }
            coordinator.markEulaAccepted(true);
            audit.record(null, "setup-wizard", "security.eula_accept", null, null, Map.of("accepted", true));
            // If an owner account already exists (the flag was turned off and
            // is being re-accepted), the plugin can complete right away.
            coordinator.notifyEulaAccepted();
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", true);
        body.put("state", coordinator.wizardState(true));
        return Response.json(200, body);
    }

    private Response startAssets(RequestContext context) {
        requireSetupMode();
        requireSetupSession(context, true);
        if (!coordinator.eulaAccepted()) {
            throw ApiException.conflict("eula_required", "Accept the Minecraft EULA first.");
        }
        AssetService assets = coordinator.assetService();
        if (assets == null) {
            throw ApiException.conflict("assets_unavailable", "The asset service is not ready yet. Try again.");
        }
        if ("failed".equals(assets.status().phase())) {
            assets.retry();
        } else {
            assets.start();
        }
        return assetSnapshot();
    }

    private Response assetStatus(RequestContext context) {
        requireSetupMode();
        return assetSnapshot();
    }

    private Response assetSnapshot() {
        AssetService assets = coordinator.assetService();
        Map<String, Object> body = new LinkedHashMap<>();
        if (assets == null) {
            body.put("phase", "idle");
            body.put("done", false);
        } else {
            AssetService.AssetStatus status = assets.status();
            body.put("phase", status.phase());
            body.put("done", status.done());
            body.put("error", status.error());
            body.put("downloadedBytes", status.downloadedBytes());
            body.put("totalBytes", status.totalBytes());
            body.put("extractedIcons", status.extractedIcons());
        }
        return Response.json(200, body);
    }

    private void requireSetupMode() {
        if (!coordinator.isSetupMode()) {
            throw ApiException.conflict("not_in_setup",
                    "The setup wizard is only available during first-run setup.");
        }
    }

    private boolean isValidSetupSession(RequestContext context) {
        return coordinator.sessions().isValid(Router.cookie(context.exchange(), SetupSessionService.COOKIE));
    }

    /** Setup-cookie authorization for wizard mutations; CSRF bound to the token. */
    private void requireSetupSession(RequestContext context, boolean mutation) {
        String token = Router.cookie(context.exchange(), SetupSessionService.COOKIE);
        if (!coordinator.sessions().isValid(token)) {
            throw ApiException.unauthorized("Setup session expired. Re-enter the setup code.");
        }
        if (mutation) {
            String supplied = context.header(Router.CSRF_HEADER);
            String expected = coordinator.sessions().csrfFor(token);
            if (supplied == null || expected == null || !MessageDigest.isEqual(
                    supplied.getBytes(StandardCharsets.UTF_8), expected.getBytes(StandardCharsets.UTF_8))) {
                throw ApiException.forbidden("csrf_invalid",
                        "Security token is missing or invalid. Refresh and try again.");
            }
        }
    }

    private String setupCookie(String token) {
        return SetupSessionService.COOKIE + "=" + token
                + "; Path=/; HttpOnly; SameSite=Strict; Max-Age=" + COOKIE_MAX_AGE_SECONDS
                + (secureCookies ? "; Secure" : "");
    }
}