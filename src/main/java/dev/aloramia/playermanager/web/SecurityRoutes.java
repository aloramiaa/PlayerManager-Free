package dev.aloramia.playermanager.web;

import dev.aloramia.playermanager.auth.Account;
import dev.aloramia.playermanager.db.Database;
import dev.aloramia.playermanager.moderation.AuditService;
import dev.aloramia.playermanager.moderation.Permissions;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Owner-only security surface: active panel sessions (revocable) and recent
 * failed sign-ins from the audit log. Session token hashes are never exposed;
 * the caller's own session is flagged with {@code isCurrent}.
 */
public final class SecurityRoutes {

    private static final int FAILURE_LIMIT = 20;

    private final Database database;
    private final AuditService audit;

    public SecurityRoutes(Database database, AuditService audit) {
        this.database = database;
        this.audit = audit;
    }

    public void register(Router router) {
        router.get("/api/security/overview", true, this::overview);
        router.delete("/api/security/sessions/{id}", true, this::revokeSession);
    }

    private Response overview(RequestContext context) {
        Account account = requireOwner(context);
        long now = System.currentTimeMillis();
        String currentHash = context.requireSession().tokenHash();

        List<Map<String, Object>> sessions = database.with(connection -> {
            List<Map<String, Object>> rows = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement("""
                    SELECT s.rowid AS session_id, s.token_hash, s.created_at, s.expires_at, s.last_seen_at, s.ip,
                           a.username, a.display_name
                    FROM web_sessions s
                    JOIN accounts a ON a.id = s.account_id
                    WHERE s.expires_at > ?
                    ORDER BY s.last_seen_at DESC
                    """)) {
                statement.setLong(1, now);
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        Map<String, Object> row = new LinkedHashMap<>();
                        row.put("id", result.getLong("session_id"));
                        row.put("username", result.getString("username"));
                        row.put("displayName", result.getString("display_name"));
                        row.put("createdAt", result.getLong("created_at"));
                        row.put("expiresAt", result.getLong("expires_at"));
                        row.put("lastSeenAt", result.getLong("last_seen_at"));
                        row.put("ip", result.getString("ip"));
                        row.put("isCurrent", currentHash.equals(result.getString("token_hash")));
                        rows.add(row);
                    }
                }
            }
            return rows;
        });

        List<Map<String, Object>> failures = audit.list(null, "security.login_failed", 1, FAILURE_LIMIT)
                .items().stream()
                .map(entry -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", entry.id());
                    row.put("createdAt", entry.createdAt());
                    row.put("username", entry.actorName());
                    Map<String, Object> detail = entry.detail();
                    row.put("ip", detail == null ? null : detail.get("ip"));
                    return row;
                })
                .toList();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sessions", sessions);
        body.put("failures", failures);
        body.put("account", account.username());
        return Response.json(200, body);
    }

    private Response revokeSession(RequestContext context) {
        Account owner = requireOwner(context);
        long sessionId;
        try {
            sessionId = Long.parseLong(context.pathParam("id"));
        } catch (NumberFormatException e) {
            throw ApiException.badRequest("The session id must be a number.");
        }
        String username = database.with(connection -> {
            try (PreparedStatement lookup = connection.prepareStatement("""
                    SELECT a.username FROM web_sessions s
                    JOIN accounts a ON a.id = s.account_id
                    WHERE s.rowid = ?
                    """)) {
                lookup.setLong(1, sessionId);
                try (ResultSet result = lookup.executeQuery()) {
                    if (!result.next()) {
                        throw ApiException.notFound("That session no longer exists.");
                    }
                    return result.getString("username");
                }
            }
        });
        database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "DELETE FROM web_sessions WHERE rowid = ?")) {
                statement.setLong(1, sessionId);
                return statement.executeUpdate();
            }
        });
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("sessionId", sessionId);
        audit.record(owner.id(), staffName(owner), "security.session_revoke", null, username, detail);
        return Response.noContent();
    }

    private Account requireOwner(RequestContext context) {
        Account account = context.requireSession().account();
        if (!Permissions.can(account, "*")) {
            throw ApiException.forbidden("permission_denied", "Only the owner can view panel security.");
        }
        return account;
    }

    private static String staffName(Account account) {
        String displayName = account.displayName();
        return displayName == null || displayName.isBlank() ? account.username() : displayName;
    }
}