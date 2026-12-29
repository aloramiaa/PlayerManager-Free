package dev.aloramia.playermanager.actions;

import dev.aloramia.playermanager.db.Database;
import dev.aloramia.playermanager.web.Json;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Storage for action requests made against offline players. Queued rows wait
 * until the player joins, then move to APPLIED or FAILED.
 */
public final class PendingActionService {

    public static final String PENDING = "PENDING";
    public static final String APPLIED = "APPLIED";
    public static final String FAILED = "FAILED";
    public static final String CANCELLED = "CANCELLED";

    public record PendingAction(
            long id,
            String targetUuid,
            String targetName,
            String action,
            Map<String, Object> payload,
            Long actorAccountId,
            String actorName,
            long createdAt,
            Long resolvedAt,
            String status,
            String error
    ) {
        public boolean isPending() {
            return PENDING.equals(status);
        }
    }

    private final Database database;

    public PendingActionService(Database database) {
        this.database = database;
    }

    public PendingAction enqueue(String targetUuid, String targetName, String action, Map<String, Object> payload,
                                 Long actorAccountId, String actorName, long now) {
        String payloadJson = Json.GSON.toJson(payload == null ? Map.of() : payload);
        long id = database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO pending_actions
                        (target_uuid, target_name, action, payload, actor_account_id, actor_name, created_at, status)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """, PreparedStatement.RETURN_GENERATED_KEYS)) {
                statement.setString(1, targetUuid);
                statement.setString(2, targetName);
                statement.setString(3, action);
                statement.setString(4, payloadJson);
                if (actorAccountId == null) {
                    statement.setNull(5, Types.INTEGER);
                } else {
                    statement.setLong(5, actorAccountId);
                }
                statement.setString(6, actorName);
                statement.setLong(7, now);
                statement.setString(8, PENDING);
                statement.executeUpdate();
                try (ResultSet keys = statement.getGeneratedKeys()) {
                    return keys.next() ? keys.getLong(1) : -1L;
                }
            }
        });
        return new PendingAction(id, targetUuid, targetName, action,
                new LinkedHashMap<>(payload == null ? Map.of() : payload),
                actorAccountId, actorName, now, null, PENDING, null);
    }

    public List<PendingAction> listPending(String targetUuid) {
        return database.with(connection -> {
            List<PendingAction> actions = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement("""
                    SELECT * FROM pending_actions
                    WHERE target_uuid = ? AND status = ?
                    ORDER BY created_at ASC, id ASC
                    """)) {
                statement.setString(1, targetUuid);
                statement.setString(2, PENDING);
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        actions.add(mapRow(result));
                    }
                }
            }
            return actions;
        });
    }

    public Optional<PendingAction> find(long id) {
        return database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT * FROM pending_actions WHERE id = ?")) {
                statement.setLong(1, id);
                try (ResultSet result = statement.executeQuery()) {
                    return result.next() ? Optional.of(mapRow(result)) : Optional.empty();
                }
            }
        });
    }

    public boolean markApplied(long id, long now) {
        return resolve(id, APPLIED, now, null);
    }

    public boolean markFailed(long id, long now, String error) {
        return resolve(id, FAILED, now, error);
    }

    public boolean markCancelled(long id, long now) {
        return resolve(id, CANCELLED, now, null);
    }

    private boolean resolve(long id, String status, long now, String error) {
        return database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement("""
                    UPDATE pending_actions SET status = ?, resolved_at = ?, error = ?
                    WHERE id = ? AND status = ?
                    """)) {
                statement.setString(1, status);
                statement.setLong(2, now);
                statement.setString(3, error);
                statement.setLong(4, id);
                statement.setString(5, PENDING);
                return statement.executeUpdate() == 1;
            }
        });
    }

    private static PendingAction mapRow(ResultSet result) throws SQLException {
        long actorId = result.getLong("actor_account_id");
        Long actorAccountId = result.wasNull() ? null : actorId;
        long resolved = result.getLong("resolved_at");
        Long resolvedAt = result.wasNull() ? null : resolved;
        return new PendingAction(
                result.getLong("id"),
                result.getString("target_uuid"),
                result.getString("target_name"),
                result.getString("action"),
                parsePayload(result.getString("payload")),
                actorAccountId,
                result.getString("actor_name"),
                result.getLong("created_at"),
                resolvedAt,
                result.getString("status"),
                result.getString("error")
        );
    }

    private static Map<String, Object> parsePayload(String raw) {
        Map<String, Object> payload = new LinkedHashMap<>();
        if (raw == null || raw.isBlank()) {
            return payload;
        }
        Map<?, ?> parsed = Json.GSON.fromJson(raw, Map.class);
        if (parsed != null) {
            parsed.forEach((key, value) -> payload.put(String.valueOf(key), value));
        }
        return payload;
    }
}
