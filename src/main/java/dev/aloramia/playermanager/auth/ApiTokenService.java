package dev.aloramia.playermanager.auth;

import dev.aloramia.playermanager.db.Database;
import dev.aloramia.playermanager.web.ApiException;
import dev.aloramia.playermanager.web.Json;

import java.security.SecureRandom;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

/**
 * API tokens for scripts and integrations. Tokens are 30 random bytes with a
 * {@code pmf_} prefix, stored only as SHA-256 hashes, shown exactly once at
 * creation, scoped to a subset of their creator's permissions, and optionally
 * time-limited. Usage is recorded (throttled) with last-used time and IP.
 */
public final class ApiTokenService {

    public record TokenView(
            long id,
            String name,
            List<String> permissions,
            Long createdByAccountId,
            String createdBy,
            long createdAt,
            Long lastUsedAt,
            String lastUsedIp,
            Long expiresAt,
            Long revokedAt,
            String revokedBy
    ) {
    }

    public record Created(TokenView view, String rawToken) {
    }

    public record Resolved(TokenView view, Account account) {
    }

    private static final long TOUCH_INTERVAL_MS = 60_000L;

    private final Database database;
    private final SecureRandom random = new SecureRandom();

    public ApiTokenService(Database database) {
        this.database = database;
    }

    public Created create(String name, List<String> permissions, Integer expiryDays,
                         Account creator, String creatorName, long now) {
        String safeName = ApiTokenRules.validateName(name);
        List<String> scopes = ApiTokenRules.validateScopes(permissions, creator.permissions());
        Integer days = ApiTokenRules.validateExpiryDays(expiryDays);
        Long expiresAt = days == null ? null : now + days * 86_400_000L;

        byte[] buffer = new byte[ApiTokenRules.TOKEN_RANDOM_BYTES];
        random.nextBytes(buffer);
        String rawToken = ApiTokenRules.TOKEN_PREFIX
                + Base64.getUrlEncoder().withoutPadding().encodeToString(buffer);
        String tokenHash = AuthService.sha256(rawToken);
        String permissionsJson = Json.GSON.toJson(scopes);

        Long id = database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO api_tokens
                        (name, token_hash, permissions, created_by_account_id, created_by, created_at, expires_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, PreparedStatement.RETURN_GENERATED_KEYS)) {
                statement.setString(1, safeName);
                statement.setString(2, tokenHash);
                statement.setString(3, permissionsJson);
                if (creator == null) {
                    statement.setNull(4, Types.INTEGER);
                } else {
                    statement.setLong(4, creator.id());
                }
                statement.setString(5, creatorName);
                statement.setLong(6, now);
                if (expiresAt == null) {
                    statement.setNull(7, Types.INTEGER);
                } else {
                    statement.setLong(7, expiresAt);
                }
                statement.executeUpdate();
                try (ResultSet keys = statement.getGeneratedKeys()) {
                    return keys.next() ? keys.getLong(1) : null;
                }
            }
        });
        if (id == null) {
            throw new IllegalStateException("No token id was returned");
        }
        TokenView view = new TokenView(id, safeName, scopes, creator == null ? null : creator.id(),
                creatorName, now, null, null, expiresAt, null, null);
        return new Created(view, rawToken);
    }

    public List<TokenView> list(boolean includeRevoked) {
        return database.with(connection -> {
            List<TokenView> tokens = new ArrayList<>();
            String sql = "SELECT * FROM api_tokens" + (includeRevoked ? "" : " WHERE revoked_at IS NULL")
                    + " ORDER BY created_at DESC, id DESC";
            try (PreparedStatement statement = connection.prepareStatement(sql);
                 ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    tokens.add(mapRow(result));
                }
            }
            return tokens;
        });
    }

    public TokenView revoke(long id, String actorName, long now) {
        TokenView existing = find(id).orElseThrow(() -> ApiException.notFound("Token not found."));
        if (existing.revokedAt() != null) {
            throw ApiException.conflict("already_revoked", "That token is already revoked.");
        }
        database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "UPDATE api_tokens SET revoked_at = ?, revoked_by = ? WHERE id = ? AND revoked_at IS NULL")) {
                statement.setLong(1, now);
                statement.setString(2, actorName);
                statement.setLong(3, id);
                return statement.executeUpdate();
            }
        });
        return new TokenView(existing.id(), existing.name(), existing.permissions(), existing.createdByAccountId(),
                existing.createdBy(), existing.createdAt(), existing.lastUsedAt(), existing.lastUsedIp(),
                existing.expiresAt(), now, actorName);
    }

    public Optional<TokenView> find(long id) {
        return database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement("SELECT * FROM api_tokens WHERE id = ?")) {
                statement.setLong(1, id);
                try (ResultSet result = statement.executeQuery()) {
                    return result.next() ? Optional.of(mapRow(result)) : Optional.empty();
                }
            }
        });
    }

    /**
     * Resolves a raw bearer token to its scopes plus the creating account
     * (permissions replaced by the token's scopes). Revoked, expired and
     * deleted-creator-disabled tokens resolve to empty. Usage is recorded
     * (throttled to once a minute per token) with time and IP.
     */
    public Optional<Resolved> resolve(String rawToken, long now, String ip) {
        if (rawToken == null || rawToken.isBlank() || rawToken.length() > 200) {
            return Optional.empty();
        }
        String tokenHash = AuthService.sha256(rawToken);
        Optional<TokenRow> row = database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT * FROM api_tokens WHERE token_hash = ?")) {
                statement.setString(1, tokenHash);
                try (ResultSet result = statement.executeQuery()) {
                    if (!result.next()) {
                        return Optional.empty();
                    }
                    TokenView view = mapRow(result);
                    long createdBy = result.getLong("created_by_account_id");
                    Long creatorId = result.wasNull() ? null : createdBy;
                    return Optional.of(new TokenRow(view, creatorId));
                }
            }
        });
        if (row.isEmpty()) {
            return Optional.empty();
        }
        TokenRow tokenRow = row.get();
        TokenView view = tokenRow.view();
        if (view.revokedAt() != null || (view.expiresAt() != null && view.expiresAt() <= now)) {
            return Optional.empty();
        }

        Account account;
        if (tokenRow.createdByAccountId() != null) {
            final Long creatorId = tokenRow.createdByAccountId();
            Account found = database.with(connection -> {
                try (PreparedStatement statement = connection.prepareStatement("""
                        SELECT id, username, display_name, password_hash, role, disabled, created_at, last_login_at
                        FROM accounts WHERE id = ?
                        """)) {
                    statement.setLong(1, creatorId);
                    try (ResultSet result = statement.executeQuery()) {
                        if (!result.next()) {
                            return null;
                        }
                        long lastLogin = result.getLong("last_login_at");
                        Long lastLoginAt = result.wasNull() ? null : lastLogin;
                        return new Account(
                                result.getLong("id"),
                                result.getString("username"),
                                result.getString("display_name"),
                                result.getString("password_hash"),
                                result.getString("role"),
                                result.getInt("disabled") != 0,
                                result.getLong("created_at"),
                                lastLoginAt,
                                List.of());
                    }
                }
            });
            if (found == null || found.disabled()) {
                return Optional.empty();
            }
            account = found;
        } else {
            // Creator account was deleted; the token keeps its stored scopes.
            account = new Account(0, "api-token", "API token", "", "api", false,
                    view.createdAt(), null, List.of());
        }

        touch(view.id(), view.lastUsedAt(), now, ip);
        return Optional.of(new Resolved(view, account.withPermissions(view.permissions())));
    }

    private void touch(long tokenId, Long lastUsedAt, long now, String ip) {
        if (lastUsedAt != null && now - lastUsedAt < TOUCH_INTERVAL_MS) {
            return;
        }
        database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "UPDATE api_tokens SET last_used_at = ?, last_used_ip = ? WHERE id = ?")) {
                statement.setLong(1, now);
                statement.setString(2, ip);
                statement.setLong(3, tokenId);
                return statement.executeUpdate();
            }
        });
    }

    private record TokenRow(TokenView view, Long createdByAccountId) {
    }

    private static TokenView mapRow(ResultSet result) throws SQLException {
        List<String> permissions = StaffService.parsePermissions(result.getString("permissions"));
        long createdBy = result.getLong("created_by_account_id");
        boolean createdByNull = result.wasNull();
        long lastUsed = result.getLong("last_used_at");
        boolean lastUsedNull = result.wasNull();
        long expires = result.getLong("expires_at");
        boolean expiresNull = result.wasNull();
        long revoked = result.getLong("revoked_at");
        boolean revokedNull = result.wasNull();
        return new TokenView(
                result.getLong("id"),
                result.getString("name"),
                permissions,
                createdByNull ? null : createdBy,
                result.getString("created_by"),
                result.getLong("created_at"),
                lastUsedNull ? null : lastUsed,
                result.getString("last_used_ip"),
                expiresNull ? null : expires,
                revokedNull ? null : revoked,
                result.getString("revoked_by")
        );
    }
}