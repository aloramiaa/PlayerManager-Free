package dev.aloramia.playermanager.web;

import com.sun.net.httpserver.HttpExchange;
import dev.aloramia.playermanager.auth.Account;
import dev.aloramia.playermanager.auth.ApiTokenService;
import dev.aloramia.playermanager.auth.AuthService;
import dev.aloramia.playermanager.auth.Session;
import dev.aloramia.playermanager.auth.SessionContext;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Router {

    public static final String SESSION_COOKIE = "pm_session";
    public static final String CSRF_HEADER = "X-CSRF-Token";
    private static final String BEARER_PREFIX = "Bearer ";

    private static final int MAX_BODY_BYTES = 64 * 1024;
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^/}]+)}");

    /**
     * API paths reachable while the plugin is in first-run setup mode.
     * Everything else answers 409 setup_required until setup completes.
     * Login/logout stay open: an existing owner may need to sign in to
     * re-accept the EULA (the wizard then unlocks with their session).
     */
    private static final List<String> SETUP_ALLOWED_PREFIXES = List.of(
            "/api/session", "/api/setup", "/api/wizard", "/api/settings",
            "/api/login", "/api/logout");

    private final AuthService authService;
    private final ApiTokenService tokens;
    private final List<Route> routes = new ArrayList<>();
    private volatile java.util.function.BooleanSupplier setupMode;

    public Router(AuthService authService) {
        this(authService, null);
    }

    public Router(AuthService authService, ApiTokenService tokens) {
        this.authService = authService;
        this.tokens = tokens;
    }

    /**
     * Installs the first-run setup gate: while the supplier returns true,
     * only {@link #SETUP_ALLOWED_PREFIXES} paths are served.
     */
    public void setSetupGate(java.util.function.BooleanSupplier setupMode) {
        this.setupMode = setupMode;
    }

    public void get(String path, boolean authenticated, Handler handler) {
        add("GET", path, authenticated, handler);
    }

    public void post(String path, boolean authenticated, Handler handler) {
        add("POST", path, authenticated, handler);
    }

    public void put(String path, boolean authenticated, Handler handler) {
        add("PUT", path, authenticated, handler);
    }

    public void delete(String path, boolean authenticated, Handler handler) {
        add("DELETE", path, authenticated, handler);
    }

    private void add(String method, String template, boolean authenticated, Handler handler) {
        routes.add(new Route(method, template, compile(template), authenticated, handler));
    }

    public Response dispatch(HttpExchange exchange) {
        try {
            return dispatchOrThrow(exchange);
        } catch (ApiException e) {
            Response response = Response.error(e.status(), e.code(), e.getMessage());
            for (Map.Entry<String, String> header : e.headers().entrySet()) {
                response = response.withHeader(header.getKey(), header.getValue());
            }
            return response;
        }
    }

    private Response dispatchOrThrow(HttpExchange exchange) {
        String method = exchange.getRequestMethod().toUpperCase(Locale.ROOT);
        String path = normalizePath(exchange.getRequestURI().getPath());
        boolean pathExistsForOtherMethod = false;

        for (Route route : routes) {
            Matcher matcher = route.pattern().matcher(path);
            if (!matcher.matches()) {
                continue;
            }
            if (!route.method().equals(method)) {
                pathExistsForOtherMethod = true;
                continue;
            }

            // First-run setup gate: deny by default, allowlist only. Checked
            // before authentication so restricted callers get a clear reason.
            if (setupMode != null && setupMode.getAsBoolean() && !isSetupAllowed(path)) {
                throw ApiException.conflict("setup_required",
                        "Finish the first-run setup in the panel before using this endpoint.");
            }

            Map<String, String> pathParams = new LinkedHashMap<>();
            for (int i = 0; i < route.paramNames().size(); i++) {
                pathParams.put(route.paramNames().get(i), matcher.group(i + 1));
            }

            Map<String, String> query = RequestContext.parseQuery(exchange.getRequestURI().getRawQuery());
            byte[] body = readBody(exchange, method);
            if (body.length > 0) {
                String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
                if (contentType == null || !contentType.toLowerCase(Locale.ROOT).startsWith("application/json")) {
                    throw new ApiException(415, "unsupported_media_type", "Send JSON with Content-Type: application/json.");
                }
            }

            RequestContext context = new RequestContext(exchange, method, path, pathParams, query, body);
            if (route.authenticated()) {
                String token = cookie(exchange, SESSION_COOKIE);
                Optional<SessionContext> session = authService.resolveSession(token);
                boolean bearer = false;
                if (session.isEmpty() && tokens != null) {
                    Optional<SessionContext> bearerSession = resolveBearer(exchange, context);
                    if (bearerSession.isPresent()) {
                        session = bearerSession;
                        bearer = true;
                    }
                }
                if (session.isEmpty()) {
                    throw ApiException.unauthorized("Your session has expired. Sign in again.");
                }
                context.setSession(session.get());
                // Bearer requests carry no cookie, so there is no CSRF surface;
                // cookie sessions keep the constant-time header check.
                if (isMutating(method) && !bearer) {
                    String supplied = exchange.getRequestHeaders().getFirst(CSRF_HEADER);
                    if (!constantTimeEquals(supplied, session.get().csrfToken())) {
                        throw ApiException.forbidden("csrf_invalid", "Security token is missing or invalid. Refresh and try again.");
                    }
                }
            }

            try {
                Response response = route.handler().handle(context);
                if (response == null) {
                    throw new IllegalStateException("Route returned no response: " + method + " " + path);
                }
                return response;
            } catch (ApiException e) {
                throw e;
            } catch (Exception e) {
                throw new HandlerFailure(method + " " + path, e);
            }
        }

        if (pathExistsForOtherMethod) {
            throw new ApiException(405, "method_not_allowed", "Method not allowed.");
        }
        throw ApiException.notFound("Endpoint not found.");
    }

    /**
     * Resolves an {@code Authorization: Bearer <token>} header into a session
     * context backed by the API token service. Bearer identities use the
     * token's stored scopes on the creating account (or a synthetic account
     * when the creator was deleted).
     */
    private Optional<SessionContext> resolveBearer(HttpExchange exchange, RequestContext context) {
        String header = exchange.getRequestHeaders().getFirst("Authorization");
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            return Optional.empty();
        }
        String raw = header.substring(BEARER_PREFIX.length()).trim();
        long now = System.currentTimeMillis();
        return tokens.resolve(raw, now, context.remoteIp()).map(resolved -> {
            ApiTokenService.TokenView view = resolved.view();
            Account account = resolved.account();
            context.setBearerTokenId(view.id());
            Session pseudo = new Session(
                    "api-token:" + view.id(),
                    null,
                    account.id(),
                    view.createdAt(),
                    view.expiresAt() == null ? Long.MAX_VALUE : view.expiresAt(),
                    now);
            return new SessionContext(pseudo, account);
        });
    }

    private static byte[] readBody(HttpExchange exchange, String method) {
        if (method.equals("GET") || method.equals("HEAD")) {
            return new byte[0];
        }
        String contentLength = exchange.getRequestHeaders().getFirst("Content-Length");
        if (contentLength != null) {
            try {
                long length = Long.parseLong(contentLength);
                if (length > MAX_BODY_BYTES) {
                    throw new ApiException(413, "payload_too_large", "Request body is too large.");
                }
            } catch (NumberFormatException ignored) {
                // Fall through to the stream limit.
            }
        }
        try (InputStream input = exchange.getRequestBody()) {
            byte[] body = input.readNBytes(MAX_BODY_BYTES + 1);
            if (body.length > MAX_BODY_BYTES) {
                throw new ApiException(413, "payload_too_large", "Request body is too large.");
            }
            return body;
        } catch (IOException e) {
            throw new ApiException(400, "bad_request", "Could not read the request body.");
        }
    }

    private static boolean isMutating(String method) {
        return !method.equals("GET") && !method.equals("HEAD") && !method.equals("OPTIONS");
    }

    private static boolean constantTimeEquals(String supplied, String expected) {
        if (supplied == null || expected == null) {
            return false;
        }
        return MessageDigest.isEqual(
                supplied.getBytes(StandardCharsets.UTF_8),
                expected.getBytes(StandardCharsets.UTF_8));
    }

    public static String cookie(HttpExchange exchange, String name) {
        List<String> headers = exchange.getRequestHeaders().get("Cookie");
        if (headers == null) {
            return null;
        }
        for (String header : headers) {
            for (String part : header.split(";")) {
                String trimmed = part.trim();
                int equals = trimmed.indexOf('=');
                if (equals > 0 && trimmed.substring(0, equals).equals(name)) {
                    return trimmed.substring(equals + 1);
                }
            }
        }
        return null;
    }

    private static boolean isSetupAllowed(String path) {
        for (String prefix : SETUP_ALLOWED_PREFIXES) {
            if (path.equals(prefix) || path.startsWith(prefix + "/")) {
                return true;
            }
        }
        return false;
    }

    private static String normalizePath(String path) {
        if (path == null || path.isEmpty()) {
            return "/";
        }
        String normalized = path.startsWith("/") ? path : "/" + path;
        while (normalized.length() > 1 && normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    private static CompiledRoute compile(String template) {
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuilder regex = new StringBuilder("^");
        List<String> names = new ArrayList<>();
        int position = 0;
        while (matcher.find()) {
            regex.append(Pattern.quote(template.substring(position, matcher.start())));
            regex.append("([^/]+)");
            names.add(matcher.group(1));
            position = matcher.end();
        }
        regex.append(Pattern.quote(template.substring(position))).append("$");
        return new CompiledRoute(Pattern.compile(regex.toString()), List.copyOf(names));
    }

    @FunctionalInterface
    public interface Handler {
        Response handle(RequestContext context) throws Exception;
    }

    private record Route(String method, String template, CompiledRoute compiled, boolean authenticated, Handler handler) {
        Pattern pattern() {
            return compiled.pattern();
        }

        List<String> paramNames() {
            return compiled.paramNames();
        }
    }

    private record CompiledRoute(Pattern pattern, List<String> paramNames) {
    }

    public static final class HandlerFailure extends RuntimeException {
        public HandlerFailure(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
