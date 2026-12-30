package dev.aloramia.playermanager.auth;

import dev.aloramia.playermanager.db.Database;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

public final class AuthService {

    public record CreatedSession(String token, SessionContext context) {
    }

    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.-]{2,31}");
    private static final int MIN_PASSWORD_LENGTH = 10;
    private static final int MAX_PASSWORD_LENGTH = 200;
    private static final long SESSION_TOUCH_INTERVAL_MS = 60_000L;

    private final Database database;
    private final PasswordHasher hasher;
    private final SecureRandom random = new SecureRandom();
    private final long sessionTtlMillis;
    private final String dummyHash;

    public AuthService(Database database, Duration sessionTtl) {
        this(database, new PasswordHasher(), sessionTtl);
    }

    AuthService(Database database, PasswordHasher hasher, Duration sessionTtl) {
        this.database = database;
        this.hasher = hasher;
        this.sessionTtlMillis = sessionTtl.toMillis();
        this.dummyHash = hasher.hash("PlayerManager-Free-dummy-password");
    }

    public long countAccounts() {
        return database.with(connection -> {
            try (Statement statement = connection.createStatement();
                 ResultSet result = statement.executeQuery("SELECT COUNT(*) FROM accounts")) {
                return result.next() ? result.getLong(1) : 0L;
            }
        });
    }

    public synchronized Account createOwner(String rawUsername, String password) {
        if (countAccounts() > 0) {
            throw new IllegalStateException("Setup has already been completed.");
        }
        String username = validateUsername(rawUsername);
        validatePassword(password);
        long now = System.currentTimeMillis();
        String hash = hasher.hash(password);

        return database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO accounts (username, display_name, password_hash, role, created_at) VALUES (?, ?, ?, 'owner', ?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                statement.setString(1, username);
                statement.setString(2, username);
                statement.setString(3, hash);
                statement.setLong(4, now);
                statement.executeUpdate();
                try (ResultSet keys = statement.getGeneratedKeys()) {
                    if (!keys.next()) {
                        throw new SQLException("No account id was returned");
                    }
                    return new Account(keys.getLong(1), username, username, hash, "owner", false, now, null, List.of("*"));
                }
            }
        });
    }

    public Optional<Account> authenticate(String rawUsername, String password, String ip) {
        String username = rawUsername == null ? "" : rawUsername.trim();
        String candidate = password == null ? "" : password;
        Optional<Account> found = findByUsername(username);

        if (found.isEmpty()) {
            hasher.verify(candidate, dummyHash);
            return Optional.empty();
        }

        Account account = found.get();
        if (!hasher.verify(candidate, account.passwordHash())) {
            return Optional.empty();
        }
        if (account.disabled()) {
            return Optional.empty();
        }

        long now = System.currentTimeMillis();
        database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "UPDATE accounts SET last_login_at = ?, last_login_ip = ? WHERE id = ?")) {
                statement.setLong(1, now);
                statement.setString(2, ip);
                statement.setLong(3, account.id());
                statement.executeUpdate();
            }
            return null;
        });

        List<String> permissions = loadPermissions(account.role());
        return Optional.of(new Account(
                account.id(), account.username(), account.displayName(), account.passwordHash(),
                account.role(), false, account.createdAt(), now, permissions));
    }

    public CreatedSession createSession(Account account, String ip) {
        long now = System.currentTimeMillis();
        long expiresAt = now + sessionTtlMillis;
        String token = randomToken(32);
        String csrfToken = randomToken(24);
        String tokenHash = sha256(token);

        database.transaction(connection -> {
            try (PreparedStatement cleanup = connection.prepareStatement("DELETE FROM web_sessions WHERE expires_at <= ?")) {
                cleanup.setLong(1, now);
                cleanup.executeUpdate();
            }
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO web_sessions (token_hash, account_id, csrf_token, created_at, expires_at, last_seen_at, ip) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
                statement.setString(1, tokenHash);
                statement.setLong(2, account.id());
                statement.setString(3, csrfToken);
                statement.setLong(4, now);
                statement.setLong(5, expiresAt);
                statement.setLong(6, now);
                statement.setString(7, ip);
                statement.executeUpdate();
            }
        });

        Session session = new Session(tokenHash, csrfToken, account.id(), now, expiresAt, now);
        return new CreatedSession(token, new SessionContext(session, account));
    }

    public Optional<SessionContext> resolveSession(String token) {
        if (token == null || token.isBlank() || token.length() > 200) {
            return Optional.empty();
        }
        String tokenHash = sha256(token);
        long now = System.currentTimeMillis();

        Optional<ResolvedSession> resolved = database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement("""
                    SELECT s.token_hash, s.csrf_token, s.created_at, s.expires_at, s.last_seen_at,
                           a.id, a.username, a.display_name, a.password_hash, a.role, a.disabled,
                           a.created_at, a.last_login_at, r.permissions
                    FROM web_sessions s
                    JOIN accounts a ON a.id = s.account_id
                    LEFT JOIN staff_roles r ON r.name = a.role COLLATE NOCASE
                    WHERE s.token_hash = ?
                    """)) {
                statement.setString(1, tokenHash);
                try (ResultSet result = statement.executeQuery()) {
                    if (!result.next()) {
                        return Optional.empty();
                    }
                    String roleName = result.getString("role");
                    List<String> permissions = "owner".equalsIgnoreCase(roleName)
                            ? List.of("*")
                            : parsePermissions(result.getString("permissions") != null ? result.getString("permissions") : "[]");
                    return Optional.of(new ResolvedSession(
                            new Session(
                                    result.getString("token_hash"),
                                    result.getString("csrf_token"),
                                    result.getLong("id"),
                                    result.getLong("created_at"),
                                    result.getLong("expires_at"),
                                    result.getLong("last_seen_at")
                            ),
                            new Account(
                                    result.getLong("id"),
                                    result.getString("username"),
                                    result.getString("display_name"),
                                    result.getString("password_hash"),
                                    roleName,
                                    result.getInt("disabled") != 0,
                                    result.getLong("created_at"),
                                    nullableLong(result, "last_login_at"),
                                    permissions
                            )
                    ));
                }
            }
        });

        if (resolved.isEmpty()) {
            return Optional.empty();
        }

        ResolvedSession value = resolved.get();
        if (value.session().expiresAt() <= now || value.account().disabled()) {
            deleteSessionHash(tokenHash);
            return Optional.empty();
        }

        if (now - value.session().lastSeenAt() > SESSION_TOUCH_INTERVAL_MS) {
            database.with(connection -> {
                try (PreparedStatement statement = connection.prepareStatement(
                        "UPDATE web_sessions SET last_seen_at = ? WHERE token_hash = ?")) {
                    statement.setLong(1, now);
                    statement.setString(2, tokenHash);
                    statement.executeUpdate();
                }
                return null;
            });
            value = new ResolvedSession(new Session(
                    value.session().tokenHash(), value.session().csrfToken(), value.session().accountId(),
                    value.session().createdAt(), value.session().expiresAt(), now), value.account());
        }

        return Optional.of(new SessionContext(value.session(), value.account()));
    }

    public void cleanupExpiredSessions() {
        long now = System.currentTimeMillis();
        database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement("DELETE FROM web_sessions WHERE expires_at <= ?")) {
                statement.setLong(1, now);
                return statement.executeUpdate();
            }
        });
    }

    public void deleteSession(String token) {
        if (token != null && !token.isBlank()) {
            deleteSessionHash(sha256(token));
        }
    }

    public void deleteSessionHash(String tokenHash) {
        database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement("DELETE FROM web_sessions WHERE token_hash = ?")) {
                statement.setString(1, tokenHash);
                return statement.executeUpdate();
            }
        });
    }

    public void changePassword(long accountId, String currentPassword, String newPassword, String currentTokenHash) {
        Account account = findById(accountId)
                .orElseThrow(() -> new IllegalArgumentException("Account no longer exists."));
        if (!hasher.verify(currentPassword == null ? "" : currentPassword, account.passwordHash())) {
            throw new IllegalArgumentException("Current password is incorrect.");
        }
        validatePassword(newPassword);
        if (hasher.verify(newPassword, account.passwordHash())) {
            throw new IllegalArgumentException("New password must be different from the current password.");
        }
        String newHash = hasher.hash(newPassword);

        database.transaction(connection -> {
            try (PreparedStatement update = connection.prepareStatement("UPDATE accounts SET password_hash = ? WHERE id = ?")) {
                update.setString(1, newHash);
                update.setLong(2, accountId);
                update.executeUpdate();
            }
            try (PreparedStatement sessions = connection.prepareStatement(
                    "DELETE FROM web_sessions WHERE account_id = ? AND token_hash <> ?")) {
                sessions.setLong(1, accountId);
                sessions.setString(2, currentTokenHash);
                sessions.executeUpdate();
            }
        });
    }

    public static String validateUsername(String rawUsername) {
        String username = rawUsername == null ? "" : rawUsername.trim();
        if (!USERNAME.matcher(username).matches()) {
            throw new IllegalArgumentException("Username must be 3-32 characters using letters, numbers, dots, dashes or underscores.");
        }
        return username;
    }

    public static void validatePassword(String password) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("Password must be at least " + MIN_PASSWORD_LENGTH + " characters long.");
        }
        if (password.length() > MAX_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("Password must be at most " + MAX_PASSWORD_LENGTH + " characters long.");
        }
        if (password.isBlank()) {
            throw new IllegalArgumentException("Password cannot be only spaces.");
        }
    }

    private List<String> loadPermissions(String roleName) {
        if ("owner".equalsIgnoreCase(roleName)) {
            return List.of("*");
        }
        return database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT permissions FROM staff_roles WHERE name = ? COLLATE NOCASE")) {
                statement.setString(1, roleName);
                try (ResultSet result = statement.executeQuery()) {
                    if (!result.next()) {
                        return List.of();
                    }
                    String json = result.getString("permissions");
                    return parsePermissions(json);
                }
            }
        });
    }

    private static List<String> parsePermissions(String json) {
        if (json == null || json.isBlank() || json.equals("[]")) {
            return List.of();
        }
        List<String> permissions = new ArrayList<>();
        String cleaned = json.replace("[", "").replace("]", "").replace("\"", "");
        for (String part : cleaned.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                permissions.add(trimmed);
            }
        }
        return List.copyOf(permissions);
    }

    private Optional<Account> findByUsername(String username) {
        if (username.isEmpty()) {
            return Optional.empty();
        }
        return database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement("""
                    SELECT id, username, display_name, password_hash, role, disabled, created_at, last_login_at
                    FROM accounts WHERE username = ? COLLATE NOCASE
                    """)) {
                statement.setString(1, username);
                try (ResultSet result = statement.executeQuery()) {
                    return result.next() ? Optional.of(mapAccount(result)) : Optional.empty();
                }
            }
        });
    }

    private Optional<Account> findById(long id) {
        return database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement("""
                    SELECT id, username, display_name, password_hash, role, disabled, created_at, last_login_at
                    FROM accounts WHERE id = ?
                    """)) {
                statement.setLong(1, id);
                try (ResultSet result = statement.executeQuery()) {
                    return result.next() ? Optional.of(mapAccount(result)) : Optional.empty();
                }
            }
        });
    }

    private static Account mapAccount(ResultSet result) throws SQLException {
        return new Account(
                result.getLong("id"),
                result.getString("username"),
                result.getString("display_name"),
                result.getString("password_hash"),
                result.getString("role"),
                result.getInt("disabled") != 0,
                result.getLong("created_at"),
                nullableLong(result, "last_login_at"),
                List.of()
        );
    }

    private static Long nullableLong(ResultSet result, String column) throws SQLException {
        long value = result.getLong(column);
        return result.wasNull() ? null : value;
    }

    private String randomToken(int bytes) {
        byte[] buffer = new byte[bytes];
        random.nextBytes(buffer);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(buffer);
    }

    static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private record ResolvedSession(Session session, Account account) {
    }
}
