package dev.aloramia.playermanager.moderation;

import dev.aloramia.playermanager.db.Database;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Storage and lifecycle for punishments. Purely database backed so it can be
 * unit tested without a server; the in game side lives in ModerationService.
 */
public final class PunishmentService {

    private static final String ACTIVE_CONDITION = "revoked_at IS NULL AND (expires_at IS NULL OR expires_at > ?)";

    private final Database database;
    private final ConcurrentHashMap<String, Long> activeMutes = new ConcurrentHashMap<>();

    public PunishmentService(Database database) {
        this.database = database;
    }

    public long create(PunishmentType type, String targetUuid, String targetName, String reason,
                       Long staffAccountId, String staffName, long now, Long expiresAt) {
        long id = database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO punishments (type, target_uuid, target_name, reason, staff_account_id, staff_name, created_at, expires_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """, PreparedStatement.RETURN_GENERATED_KEYS)) {
                statement.setString(1, type.name());
                statement.setString(2, targetUuid);
                statement.setString(3, targetName);
                statement.setString(4, reason);
                if (staffAccountId == null) {
                    statement.setNull(5, Types.INTEGER);
                } else {
                    statement.setLong(5, staffAccountId);
                }
                statement.setString(6, staffName);
                statement.setLong(7, now);
                if (expiresAt == null) {
                    statement.setNull(8, Types.INTEGER);
                } else {
                    statement.setLong(8, expiresAt);
                }
                statement.executeUpdate();
                try (ResultSet keys = statement.getGeneratedKeys()) {
                    return keys.next() ? keys.getLong(1) : -1L;
                }
            }
        });
        if (type == PunishmentType.MUTE && (expiresAt == null || expiresAt > now)) {
            activeMutes.put(targetUuid, expiresAt == null ? Long.MAX_VALUE : expiresAt);
        }
        return id;
    }

    public Optional<Punishment> find(long id) {
        return database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT * FROM punishments WHERE id = ?")) {
                statement.setLong(1, id);
                try (ResultSet result = statement.executeQuery()) {
                    return result.next() ? Optional.of(mapRow(result)) : Optional.empty();
                }
            }
        });
    }

    public List<Punishment> listByTarget(String targetUuid) {
        return query("""
                SELECT * FROM punishments WHERE target_uuid = ?
                ORDER BY created_at DESC, id DESC
                """, targetUuid);
    }

    public List<Punishment> listActiveByTarget(String targetUuid, long now) {
        return query("SELECT * FROM punishments WHERE target_uuid = ? AND " + ACTIVE_CONDITION
                + " ORDER BY created_at DESC, id DESC", targetUuid, now);
    }

    public List<Punishment> listActive(long now) {
        return query("SELECT * FROM punishments WHERE " + ACTIVE_CONDITION
                + " ORDER BY created_at DESC, id DESC", now);
    }

    /**
     * Active name based bans for one player. IP bans are matched by address
     * instead, so they are not part of this check.
     */
    public boolean hasActiveJoinBan(String targetUuid, long now) {
        return database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT 1 FROM punishments WHERE target_uuid = ? AND type IN ('BAN', 'TEMP_BAN') "
                            + "AND " + ACTIVE_CONDITION + " LIMIT 1")) {
                statement.setString(1, targetUuid);
                statement.setLong(2, now);
                try (ResultSet result = statement.executeQuery()) {
                    return result.next();
                }
            }
        });
    }

    /**
     * Whether the player has an active IP ban. Used by the join check that
     * matches a connecting address against banned addresses.
     */
    public boolean hasActiveIpBan(String targetUuid, long now) {
        return database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT 1 FROM punishments WHERE target_uuid = ? AND type = 'IP_BAN' "
                            + "AND " + ACTIVE_CONDITION + " LIMIT 1")) {
                statement.setString(1, targetUuid);
                statement.setLong(2, now);
                try (ResultSet result = statement.executeQuery()) {
                    return result.next();
                }
            }
        });
    }

    public List<Punishment> activeIpBans(long now) {
        return query("SELECT * FROM punishments WHERE type = 'IP_BAN' AND " + ACTIVE_CONDITION
                + " ORDER BY created_at DESC", now);
    }

    /**
     * Marks a punishment as revoked. Returns false when the punishment does
     * not exist or was already revoked or expired.
     */
    public boolean revoke(long id, String revokedBy, long now) {
        Optional<Punishment> punishment = find(id);
        if (punishment.isEmpty() || !punishment.get().isActive(now)) {
            return false;
        }
        Punishment record = punishment.get();
        boolean revoked = database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "UPDATE punishments SET revoked_at = ?, revoked_by = ? WHERE id = ? AND revoked_at IS NULL")) {
                statement.setLong(1, now);
                statement.setString(2, revokedBy);
                statement.setLong(3, id);
                return statement.executeUpdate() == 1;
            }
        });
        if (revoked && record.type() == PunishmentType.MUTE) {
            activeMutes.remove(record.targetUuid());
        }
        return revoked;
    }

    public boolean isMuted(String targetUuid, long now) {
        Long expiresAt = activeMutes.get(targetUuid);
        if (expiresAt == null) {
            return false;
        }
        if (expiresAt != Long.MAX_VALUE && expiresAt <= now) {
            activeMutes.remove(targetUuid);
            return false;
        }
        return true;
    }

    /**
     * Rebuilds the mute cache from stored punishments, for example at startup.
     */
    public void loadMuteCache(long now) {
        activeMutes.clear();
        for (Punishment punishment : database.with(connection -> {
            List<Punishment> rows = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT * FROM punishments WHERE type = 'MUTE' AND " + ACTIVE_CONDITION)) {
                statement.setLong(1, now);
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        rows.add(mapRow(result));
                    }
                }
            }
            return rows;
        })) {
            activeMutes.put(punishment.targetUuid(),
                    punishment.expiresAt() == null ? Long.MAX_VALUE : punishment.expiresAt());
        }
    }

    private List<Punishment> query(String sql, Object... parameters) {
        return database.with(connection -> {
            List<Punishment> rows = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                for (int i = 0; i < parameters.length; i++) {
                    Object parameter = parameters[i];
                    if (parameter instanceof Long value) {
                        statement.setLong(i + 1, value);
                    } else {
                        statement.setString(i + 1, String.valueOf(parameter));
                    }
                }
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        rows.add(mapRow(result));
                    }
                }
            }
            return rows;
        });
    }

    private static Punishment mapRow(ResultSet result) throws SQLException {
        return new Punishment(
                result.getLong("id"),
                PunishmentType.valueOf(result.getString("type")),
                result.getString("target_uuid"),
                result.getString("target_name"),
                result.getString("reason"),
                nullableLong(result, "staff_account_id"),
                result.getString("staff_name"),
                result.getLong("created_at"),
                nullableLong(result, "expires_at"),
                nullableLong(result, "revoked_at"),
                result.getString("revoked_by")
        );
    }

    private static Long nullableLong(ResultSet result, String column) throws SQLException {
        long value = result.getLong(column);
        return result.wasNull() ? null : value;
    }
}