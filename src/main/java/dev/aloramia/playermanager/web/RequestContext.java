package dev.aloramia.playermanager.web;

import com.google.gson.JsonParseException;
import com.sun.net.httpserver.HttpExchange;
import dev.aloramia.playermanager.auth.Account;
import dev.aloramia.playermanager.auth.SessionContext;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

public final class RequestContext {

    private final HttpExchange exchange;
    private final String method;
    private final String path;
    private final Map<String, String> pathParams;
    private final Map<String, String> query;
    private final byte[] body;
    private SessionContext session;
    private boolean bearerAuth;
    private Long bearerTokenId;

    RequestContext(HttpExchange exchange, String method, String path, Map<String, String> pathParams,
                   Map<String, String> query, byte[] body) {
        this.exchange = exchange;
        this.method = method;
        this.path = path;
        this.pathParams = pathParams;
        this.query = query;
        this.body = body;
    }

    public String method() {
        return method;
    }

    public String path() {
        return path;
    }

    public String pathParam(String name) {
        return pathParams.get(name);
    }

    public String query(String name) {
        return query.get(name);
    }

    public String query(String name, String fallback) {
        String value = query.get(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    public int queryInt(String name, int fallback, int min, int max) {
        String raw = query(name);
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        int value;
        try {
            value = Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            throw ApiException.badRequest("Query parameter '" + name + "' must be a number.");
        }
        if (value < min || value > max) {
            throw ApiException.badRequest("Query parameter '" + name + "' must be between " + min + " and " + max + ".");
        }
        return value;
    }

    public String header(String name) {
        return exchange.getRequestHeaders().getFirst(name);
    }

    public <T> T json(Class<T> type) {
        if (body.length == 0) {
            throw ApiException.badRequest("A JSON request body is required.");
        }
        T value;
        try {
            value = Json.GSON.fromJson(new String(body, StandardCharsets.UTF_8), type);
        } catch (JsonParseException e) {
            throw ApiException.badRequest("Request body is not valid JSON.");
        }
        if (value == null) {
            throw ApiException.badRequest("A JSON request body is required.");
        }
        return value;
    }

    public SessionContext session() {
        return session;
    }

    public Account account() {
        return requireSession().account();
    }

    public SessionContext requireSession() {
        if (session == null) {
            throw ApiException.unauthorized("Sign in to continue.");
        }
        return session;
    }

    void setSession(SessionContext session) {
        this.session = session;
    }

    /** True when this request was authenticated with an API bearer token. */
    public boolean bearerAuth() {
        return bearerAuth;
    }

    /** The API token id behind a bearer request, when applicable. */
    public Long bearerTokenId() {
        return bearerTokenId;
    }

    void setBearerTokenId(Long tokenId) {
        this.bearerAuth = tokenId != null;
        this.bearerTokenId = tokenId;
    }

    public String remoteIp() {
        return exchange.getRemoteAddress().getAddress().getHostAddress();
    }

    HttpExchange exchange() {
        return exchange;
    }

    public String userAgent() {
        String value = header("User-Agent");
        if (value == null) {
            return null;
        }
        return value.length() > 250 ? value.substring(0, 250) : value;
    }

    static Map<String, String> parseQuery(String rawQuery) {
        Map<String, String> values = new LinkedHashMap<>();
        if (rawQuery == null || rawQuery.isEmpty()) {
            return values;
        }
        for (String pair : rawQuery.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int equals = pair.indexOf('=');
            String key = equals >= 0 ? pair.substring(0, equals) : pair;
            String value = equals >= 0 ? pair.substring(equals + 1) : "";
            try {
                values.put(URLDecoder.decode(key, StandardCharsets.UTF_8), URLDecoder.decode(value, StandardCharsets.UTF_8));
            } catch (IllegalArgumentException ignored) {
                // Malformed escapes are treated as an unknown parameter.
            }
        }
        return values;
    }
}
