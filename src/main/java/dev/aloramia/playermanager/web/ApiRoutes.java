package dev.aloramia.playermanager.web;

import dev.aloramia.playermanager.auth.Account;
import dev.aloramia.playermanager.auth.AuthService;
import dev.aloramia.playermanager.auth.RateLimiter;
import dev.aloramia.playermanager.setup.SetupSessionService;
import dev.aloramia.playermanager.auth.SessionContext;
import dev.aloramia.playermanager.auth.SetupService;
import dev.aloramia.playermanager.config.PluginConfig;
import dev.aloramia.playermanager.moderation.AuditService;
import dev.aloramia.playermanager.player.PlayerDirectory;
import dev.aloramia.playermanager.server.ServerStatusService;
import dev.aloramia.playermanager.skin.SkinService;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public final class ApiRoutes {

    public record SetupRequest(String code, String username, String password, String confirmPassword) {
    }

    public record LoginRequest(String username, String password) {
    }

    public record PasswordRequest(String currentPassword, String newPassword) {
    }

    private static final DateTimeFormatter HTTP_DATE = DateTimeFormatter.RFC_1123_DATE_TIME.withZone(ZoneOffset.UTC);

    private final AuthService authService;
    private final SetupService setupService;
    private final PlayerDirectory players;
    private final SkinService skins;
    private final ServerStatusService statusService;
    private final LiveEvents events;
    private final PluginConfig config;
    private final AuditService audit;
    private final dev.aloramia.playermanager.setup.SetupCoordinator coordinator;

    private final RateLimiter loginIpLimiter = new RateLimiter(30, Duration.ofMinutes(5));
    private final RateLimiter loginAccountLimiter = new RateLimiter(6, Duration.ofMinutes(5));
    private final RateLimiter setupLimiter = new RateLimiter(10, Duration.ofMinutes(10));

    public ApiRoutes(AuthService authService, SetupService setupService, PlayerDirectory players, SkinService skins,
                     ServerStatusService statusService, LiveEvents events, PluginConfig config, AuditService audit,
                     dev.aloramia.playermanager.setup.SetupCoordinator coordinator) {
        this.authService = authService;
        this.setupService = setupService;
        this.players = players;
        this.skins = skins;
        this.statusService = statusService;
        this.events = events;
        this.config = config;
        this.audit = audit;
        this.coordinator = coordinator;
    }

    public void register(Router router) {
        router.get("/api/session", false, this::session);
        router.post("/api/setup", false, this::setup);
        router.post("/api/login", false, this::login);
        router.post("/api/logout", true, this::logout);
        router.post("/api/session/password", true, this::changeOwnPassword);

        router.get("/api/server/status", true, context -> Response.json(200, statusService.status()));

        router.get("/api/players", true, this::listPlayers);
        router.get("/api/players/{uuid}", true, this::playerProfile);
        router.get("/api/players/{uuid}/head", true, this::playerHead);
        router.get("/api/players/{uuid}/skin", true, this::playerSkin);

        router.get("/api/events", true, events::stream);
    }

    public void prune() {
        loginIpLimiter.prune();
        loginAccountLimiter.prune();
        setupLimiter.prune();
        authService.cleanupExpiredSessions();
    }

    private Response session(RequestContext context) {
        String token = Router.cookie(context.exchange(), Router.SESSION_COOKIE);
        Optional<SessionContext> resolved = authService.resolveSession(token);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("setupRequired", setupService.needsSetup());
        body.put("version", statusService.status().pluginVersion());
        // First-run wizard state (no secrets): drives the wizard vs. sign-in UI.
        Map<String, Object> wizard = new LinkedHashMap<>(
                coordinator.wizardState(coordinator.sessions()
                        .isValid(Router.cookie(context.exchange(), SetupSessionService.COOKIE))));
        wizard.put("ownerExists", !setupService.needsSetup());
        body.put("wizard", wizard);
        if (resolved.isPresent()) {
            SessionContext session = resolved.get();
            body.put("authenticated", true);
            body.put("account", accountBody(session.account()));
            body.put("csrfToken", session.csrfToken());
            body.put("consoleEnabled", config.consoleEnabled());
            return Response.json(200, body);
        }
        body.put("authenticated", false);
        body.put("account", null);
        body.put("csrfToken", null);
        Response response = Response.json(200, body);
        if (token != null) {
            response = response.withCookie(clearCookie());
        }
        return response;
    }

    private Response setup(RequestContext context) {
        String ip = context.remoteIp();
        if (!setupLimiter.allow("setup|" + ip)) {
            throw ApiException.tooManyRequests("Too many setup attempts. Wait a few minutes and try again.");
        }
        if (!setupService.needsSetup()) {
            throw ApiException.conflict("setup_complete", "This panel is already set up. Sign in instead.");
        }

        SetupRequest request = context.json(SetupRequest.class);
        // The wizard unlocks with the code first and keeps a setup-session
        // cookie, so both the code and a valid setup session authorize this.
        boolean codeValid = request.code() != null && setupService.verifyCode(request.code());
        boolean setupSessionValid = coordinator.sessions()
                .isValid(Router.cookie(context.exchange(), SetupSessionService.COOKIE));
        if (!codeValid && !setupSessionValid) {
            throw new ApiException(403, "invalid_setup_code", "That setup code is not valid. Check the server console.");
        }
        // The EULA must be accepted before the panel is fully enabled —
        // enforce the wizard's order server-side, not just in the UI.
        if (!coordinator.eulaAccepted()) {
            throw ApiException.conflict("eula_required",
                    "Accept the Minecraft EULA in the setup wizard before creating the owner account.");
        }
        if (request.password() == null || !request.password().equals(request.confirmPassword())) {
            throw ApiException.badRequest("Passwords do not match.");
        }

        Account account;
        try {
            account = authService.createOwner(request.username(), request.password());
        } catch (IllegalStateException e) {
            throw ApiException.conflict("setup_complete", "This panel is already set up. Sign in instead.");
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest(e.getMessage());
        }
        setupService.invalidate();
        // Owner exists: revoke setup tokens and (when the EULA is already
        // accepted) start the deferred full plugin on the main thread.
        coordinator.notifyOwnerCreated();

        AuthService.CreatedSession created = authService.createSession(account, ip);
        return Response.json(201, sessionBody(created)).withCookie(sessionCookie(created.token()));
    }

    private Response login(RequestContext context) {
        LoginRequest request = context.json(LoginRequest.class);
        String ip = context.remoteIp();
        String username = request.username() == null ? "" : request.username().trim().toLowerCase(Locale.ROOT);
        String accountKey = ip + "|" + username;

        if (!loginIpLimiter.allow("login|" + ip) || !loginAccountLimiter.allow("login|" + accountKey)) {
            throw ApiException.tooManyRequests("Too many sign-in attempts. Wait a few minutes and try again.");
        }

        Optional<Account> account = authService.authenticate(request.username(), request.password(), ip);
        if (account.isEmpty()) {
            // Record the failure for the owner's Security page. Login rate
            // limits bound how many rows a single IP can generate.
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("username", username.isEmpty() ? "(empty)" : username);
            detail.put("ip", ip);
            audit.record(null, username.isEmpty() ? "unknown" : username, "security.login_failed",
                    null, null, detail);
            throw new ApiException(401, "invalid_credentials", "Incorrect username or password.");
        }

        loginIpLimiter.reset("login|" + ip);
        loginAccountLimiter.reset("login|" + accountKey);
        AuthService.CreatedSession created = authService.createSession(account.get(), ip);
        return Response.json(200, sessionBody(created)).withCookie(sessionCookie(created.token()));
    }

    private Response logout(RequestContext context) {
        SessionContext session = context.requireSession();
        authService.deleteSessionHash(session.tokenHash());
        events.closeSession(session.tokenHash());
        return Response.noContent().withCookie(clearCookie());
    }

    /**
     * Self-service password change for the signed-in account. Verifies the
     * current password, updates the hash and closes every other session.
     * The owner account uses this too — staff management never touches it.
     */
    private Response changeOwnPassword(RequestContext context) {
        SessionContext session = context.requireSession();
        PasswordRequest request = context.json(PasswordRequest.class);
        try {
            authService.changePassword(
                    session.account().id(),
                    request.currentPassword(),
                    request.newPassword(),
                    session.tokenHash());
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest(e.getMessage());
        }
        return Response.noContent();
    }

    private Response listPlayers(RequestContext context) {
        String filter = context.query("filter", "all").toLowerCase(Locale.ROOT);
        if (!PlayerDirectory.FILTERS.contains(filter)) {
            throw ApiException.badRequest("Unknown player filter '" + filter + "'.");
        }
        int page = context.queryInt("page", 1, 1, 100_000);
        int pageSize = context.queryInt("pageSize", 20, 1, 100);
        String query = context.query("q", "");
        if (query.length() > 64) {
            query = query.substring(0, 64);
        }
        return Response.json(200, players.list(filter, query, page, pageSize));
    }

    private Response playerProfile(RequestContext context) {
        String uuid = context.pathParam("uuid");
        if (!PlayerDirectory.isUuid(uuid)) {
            throw ApiException.notFound("Player not found.");
        }
        PlayerDirectory.PlayerSummary summary = players.findByUuid(uuid)
                .orElseThrow(() -> ApiException.notFound("Player not found."));
        return Response.json(200, summary);
    }

    private Response playerHead(RequestContext context) {
        String rawUuid = context.pathParam("uuid");
        if (!PlayerDirectory.isUuid(rawUuid)) {
            throw ApiException.notFound("Player not found.");
        }
        UUID uuid = UUID.fromString(rawUuid.toLowerCase(Locale.ROOT));
        SkinService.HeadResult head = skins.getHead(uuid);

        String etag = "\"" + (head.cacheable() ? "skin-" + head.lastModified() : "fallback") + "-" + uuid + "\"";
        String cacheControl = "private, max-age=300";
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Cache-Control", cacheControl);
        headers.put("ETag", etag);
        if (head.cacheable() && head.lastModified() > 0) {
            headers.put("Last-Modified", HTTP_DATE.format(Instant.ofEpochMilli(head.lastModified())));
        }

        String ifNoneMatch = context.header("If-None-Match");
        if (ifNoneMatch != null && etag.equals(ifNoneMatch.trim())) {
            return Response.notModified(headers);
        }

        Map<String, String> responseHeaders = new LinkedHashMap<>(headers);
        Response response = Response.bytes(200, "image/png", head.png(), cacheControl);
        for (Map.Entry<String, String> header : responseHeaders.entrySet()) {
            if (!"Cache-Control".equals(header.getKey())) {
                response = response.withHeader(header.getKey(), header.getValue());
            }
        }
        return response;
    }

    private Response playerSkin(RequestContext context) {
        String rawUuid = context.pathParam("uuid");
        if (!PlayerDirectory.isUuid(rawUuid)) {
            throw ApiException.notFound("Player not found.");
        }
        UUID uuid = UUID.fromString(rawUuid.toLowerCase(Locale.ROOT));
        SkinService.FullSkin skin = skins.getFullSkin(uuid);
        String etag = "\"" + (skin.cacheable() ? "skin-" + skin.lastModified() : "placeholder") + "-" + uuid + "\"";
        String cacheControl = "private, max-age=300";
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Cache-Control", cacheControl);
        headers.put("ETag", etag);
        if (skin.cacheable() && skin.lastModified() > 0) {
            headers.put("Last-Modified", HTTP_DATE.format(Instant.ofEpochMilli(skin.lastModified())));
        }
        String ifNoneMatch = context.header("If-None-Match");
        if (ifNoneMatch != null && etag.equals(ifNoneMatch.trim())) {
            return Response.notModified(headers);
        }
        Response response = Response.bytes(200, "image/png", skin.png(), cacheControl);
        response = response.withHeader("ETag", etag);
        if (skin.cacheable() && skin.lastModified() > 0) {
            response = response.withHeader("Last-Modified",
                    HTTP_DATE.format(Instant.ofEpochMilli(skin.lastModified())));
        }
        return response;
    }

    private Map<String, Object> sessionBody(AuthService.CreatedSession created) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("authenticated", true);
        body.put("setupRequired", false);
        body.put("version", statusService.status().pluginVersion());
        body.put("account", accountBody(created.context().account()));
        body.put("csrfToken", created.context().csrfToken());
        body.put("consoleEnabled", config.consoleEnabled());
        // The frontend needs the wizard state right after login/setup too:
        // an owner that signs in while setup is still incomplete must see
        // the wizard, not a shell whose API calls would all answer 409.
        Map<String, Object> wizard = new LinkedHashMap<>(coordinator.wizardState(false));
        wizard.put("ownerExists", !setupService.needsSetup());
        body.put("wizard", wizard);
        return body;
    }

    private static Map<String, Object> accountBody(Account account) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", account.id());
        body.put("username", account.username());
        body.put("displayName", account.displayName());
        body.put("role", account.role());
        body.put("permissions", account.permissions());
        body.put("lastLoginAt", account.lastLoginAt());
        return body;
    }

    private String sessionCookie(String token) {
        return Router.SESSION_COOKIE + "=" + token
                + "; Path=/; HttpOnly; SameSite=Strict; Max-Age=" + config.sessionDuration().toSeconds()
                + (config.secureCookies() ? "; Secure" : "");
    }

    private String clearCookie() {
        return Router.SESSION_COOKIE + "=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0"
                + (config.secureCookies() ? "; Secure" : "");
    }
}
