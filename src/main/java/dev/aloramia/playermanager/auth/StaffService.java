package dev.aloramia.playermanager.auth;

import dev.aloramia.playermanager.db.Database;
import dev.aloramia.playermanager.moderation.Permissions;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Staff account and role management. Roles define permission sets; accounts
 * are assigned roles. Owner accounts always have "*" and cannot be modified.
 */
public final class StaffService {

    public record Role(
            long id,
            String name,
            List<String> permissions,
            long createdAt
    ) {
    }

    public record StaffAccount(
            long id,
            String username,
            String displayName,
            String role,
            boolean disabled,
            long createdAt,
            Long lastLoginAt
    ) {
    }

    private final Database database;
    private final PasswordHasher hasher;

    public StaffService(Database database, PasswordHasher hasher) {
        this.database = database;
        this.hasher = hasher;
    }

    public List<Role> listRoles() {
        return database.with(connection -> {
            List<Role> roles = new ArrayList<>();
            try (Statement statement = connection.createStatement();
                 ResultSet result = statement.executeQuery(
                         "SELECT id, name, permissions, created_at FROM staff_roles ORDER BY name")) {
                while (result.next()) {
                    roles.add(new Role(
                            result.getLong("id"),
                            result.getString("name"),
                            parsePermissions(result.getString("permissions")),
                            result.getLong("created_at")
                    ));
                }
            }
            return roles;
        });
    }

    public Optional<Role> findRole(String name) {
        return database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT id, name, permissions, created_at FROM staff_roles WHERE name = ? COLLATE NOCASE")) {
                statement.setString(1, name);
                try (ResultSet result = statement.executeQuery()) {
                    if (!result.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(new Role(
                            result.getLong("id"),
                            result.getString("name"),
                            parsePermissions(result.getString("permissions")),
                            result.getLong("created_at")
                    ));
                }
            }
        });
    }

    public Role createRole(String name, List<String> permissions) {
        String roleName = validateRoleName(name);
        List<String> safePermissions = validatePermissions(permissions);
        long now = System.currentTimeMillis();
        String permissionsJson = permissionsToJson(safePermissions);

        return database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO staff_roles (name, permissions, created_at) VALUES (?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                statement.setString(1, roleName);
                statement.setString(2, permissionsJson);
                statement.setLong(3, now);
                statement.executeUpdate();
                try (ResultSet keys = statement.getGeneratedKeys()) {
                    if (!keys.next()) {
                        throw new SQLException("No role id was returned");
                    }
                    return new Role(keys.getLong(1), roleName, safePermissions, now);
                }
            }
        });
    }

    public Role updateRole(long id, String name, List<String> permissions) {
        String roleName = validateRoleName(name);
        List<String> safePermissions = validatePermissions(permissions);
        String permissionsJson = permissionsToJson(safePermissions);

        database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "UPDATE staff_roles SET name = ?, permissions = ? WHERE id = ?")) {
                statement.setString(1, roleName);
                statement.setString(2, permissionsJson);
                statement.setLong(3, id);
                return statement.executeUpdate();
            }
        });

        return findRole(roleName).orElseThrow(() -> new IllegalArgumentException("Role not found after update."));
    }

    public void deleteRole(long id) {
        Role role = findRoleById(id).orElseThrow(() -> new IllegalArgumentException("Role not found."));
        if ("owner".equalsIgnoreCase(role.name())) {
            throw new IllegalArgumentException("The owner role cannot be deleted.");
        }
        database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "DELETE FROM staff_roles WHERE id = ?")) {
                statement.setLong(1, id);
                return statement.executeUpdate();
            }
        });
    }

    public List<StaffAccount> listStaff() {
        return database.with(connection -> {
            List<StaffAccount> accounts = new ArrayList<>();
            try (Statement statement = connection.createStatement();
                 ResultSet result = statement.executeQuery("""
                         SELECT id, username, display_name, role, disabled, created_at, last_login_at
                         FROM accounts ORDER BY username
                         """)) {
                while (result.next()) {
                    accounts.add(new StaffAccount(
                            result.getLong("id"),
                            result.getString("username"),
                            result.getString("display_name"),
                            result.getString("role"),
                            result.getInt("disabled") != 0,
                            result.getLong("created_at"),
                            nullableLong(result, "last_login_at")
                    ));
                }
            }
            return accounts;
        });
    }

    public StaffAccount createStaff(String username, String password, String displayName, String role) {
        String safeUsername = AuthService.validateUsername(username);
        AuthService.validatePassword(password);
        String safeDisplayName = displayName == null || displayName.isBlank() ? safeUsername : displayName.trim();
        String safeRole = validateRoleName(role);
        long now = System.currentTimeMillis();
        String hash = hasher.hash(password);

        return database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO accounts (username, display_name, password_hash, role, created_at) VALUES (?, ?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                statement.setString(1, safeUsername);
                statement.setString(2, safeDisplayName);
                statement.setString(3, hash);
                statement.setString(4, safeRole);
                statement.setLong(5, now);
                statement.executeUpdate();
                try (ResultSet keys = statement.getGeneratedKeys()) {
                    if (!keys.next()) {
                        throw new SQLException("No account id was returned");
                    }
                    return new StaffAccount(keys.getLong(1), safeUsername, safeDisplayName, safeRole, false, now, null);
                }
            }
        });
    }

    public void updateStaff(long id, String displayName, String role, boolean disabled) {
        String safeDisplayName = displayName == null || displayName.isBlank() ? null : displayName.trim();
        String safeRole = validateRoleName(role);

        database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "UPDATE accounts SET display_name = COALESCE(?, display_name), role = ?, disabled = ? WHERE id = ?")) {
                statement.setString(1, safeDisplayName);
                statement.setString(2, safeRole);
                statement.setInt(3, disabled ? 1 : 0);
                statement.setLong(4, id);
                return statement.executeUpdate();
            }
        });
    }

    public void deleteStaff(long id) {
        Account account = findAccountById(id).orElseThrow(() -> new IllegalArgumentException("Account not found."));
        if (account.isOwner()) {
            throw new IllegalArgumentException("The owner account cannot be deleted.");
        }
        database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "DELETE FROM accounts WHERE id = ?")) {
                statement.setLong(1, id);
                return statement.executeUpdate();
            }
        });
    }

    public void resetStaffPassword(long id, String newPassword) {
        AuthService.validatePassword(newPassword);
        String hash = hasher.hash(newPassword);
        database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "UPDATE accounts SET password_hash = ? WHERE id = ?")) {
                statement.setString(1, hash);
                statement.setLong(2, id);
                return statement.executeUpdate();
            }
        });
    }

    public List<String> permissionsForRole(String roleName) {
        if ("owner".equalsIgnoreCase(roleName)) {
            return List.of("*");
        }
        return findRole(roleName)
                .map(Role::permissions)
                .orElse(List.of());
    }

    private Optional<Role> findRoleById(long id) {
        return database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT id, name, permissions, created_at FROM staff_roles WHERE id = ?")) {
                statement.setLong(1, id);
                try (ResultSet result = statement.executeQuery()) {
                    if (!result.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(new Role(
                            result.getLong("id"),
                            result.getString("name"),
                            parsePermissions(result.getString("permissions")),
                            result.getLong("created_at")
                    ));
                }
            }
        });
    }

    private Optional<Account> findAccountById(long id) {
        return database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT id, username, display_name, password_hash, role, disabled, created_at, last_login_at FROM accounts WHERE id = ?")) {
                statement.setLong(1, id);
                try (ResultSet result = statement.executeQuery()) {
                    if (!result.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(new Account(
                            result.getLong("id"),
                            result.getString("username"),
                            result.getString("display_name"),
                            result.getString("password_hash"),
                            result.getString("role"),
                            result.getInt("disabled") != 0,
                            result.getLong("created_at"),
                            nullableLong(result, "last_login_at"),
                            List.of()
                    ));
                }
            }
        });
    }

    private static String validateRoleName(String rawName) {
        String name = rawName == null ? "" : rawName.trim();
        if (name.isEmpty() || name.length() > 32) {
            throw new IllegalArgumentException("Role name must be 1-32 characters.");
        }
        if (!name.matches("[A-Za-z0-9][A-Za-z0-9 _.-]*")) {
            throw new IllegalArgumentException("Role name can only contain letters, numbers, spaces, dots, dashes and underscores.");
        }
        return name;
    }

    private static List<String> validatePermissions(List<String> permissions) {
        if (permissions == null) {
            return List.of();
        }
        List<String> safe = new ArrayList<>();
        for (String permission : permissions) {
            if (permission == null || permission.isBlank()) {
                continue;
            }
            String trimmed = permission.trim();
            if (!trimmed.startsWith("playermanager.") && !trimmed.equals("*")) {
                throw new IllegalArgumentException("Permission must start with 'playermanager.' or be '*'.");
            }
            safe.add(trimmed);
        }
        return List.copyOf(safe);
    }

    private static String permissionsToJson(List<String> permissions) {
        if (permissions == null || permissions.isEmpty()) {
            return "[]";
        }
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < permissions.size(); i++) {
            if (i > 0) {
                sb.append(",");
            }
            sb.append("\"").append(permissions.get(i).replace("\"", "\\\"")).append("\"");
        }
        sb.append("]");
        return sb.toString();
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

    private static Long nullableLong(ResultSet result, String column) throws SQLException {
        long value = result.getLong(column);
        return result.wasNull() ? null : value;
    }
}