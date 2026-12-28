package dev.aloramia.playermanager.moderation;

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

/**
 * Append-only log of every moderation action taken through the panel.
 */
public final class AuditService {

    public record AuditEntry(
            long id,
            long createdAt,
            String actorName,
            String action,
            String targetUuid,
            String targetName,
            Map<String, Object> detail
    ) {
    }

    public record AuditPage(List<AuditEntry> items, int page, int pageSize, int total, int totalPages) {
    }

    private final Database database;

    public AuditService(Database database) {
        this.database = database;
    }

    public void record(Long actorAccountId, String actorName, String action,
                       String targetUuid, String targetName, Map<String, Object> detail) {
        String detailJson = detail == null || detail.isEmpty() ? null : Json.GSON.toJson(detail);
        database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO audit_log (created_at, actor_account_id, actor_name, action, target_uuid, target_name, detail)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """)) {
                statement.setLong(1, System.currentTimeMillis());
                if (actorAccountId == null) {
                    statement.setNull(2, Types.INTEGER);
                } else {
                    statement.setLong(2, actorAccountId);
                }
                statement.setString(3, actorName);
                statement.setString(4, action);
                statement.setString(5, targetUuid);
                statement.setString(6, targetName);
                statement.setString(7, detailJson);
                return statement.executeUpdate();
            }
        });
    }

    public AuditPage list(String targetUuid, String action, int page, int pageSize) {
        List<String> conditions = new ArrayList<>();
        List<Object> parameters = new ArrayList<>();
        if (targetUuid != null && !targetUuid.isBlank()) {
            conditions.add("target_uuid = ?");
            parameters.add(targetUuid);
        }
        if (action != null && !action.isBlank()) {
            conditions.add("action = ?");
            parameters.add(action);
        }
        String where = conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions);

        int total = count("SELECT COUNT(*) FROM audit_log" + where, parameters);
        int totalPages = Math.max(1, (int) Math.ceil(total / (double) pageSize));
        int safePage = Math.min(Math.max(1, page), totalPages);
        int offset = (safePage - 1) * pageSize;

        List<Object> pageParameters = new ArrayList<>(parameters);
        pageParameters.add(pageSize);
        pageParameters.add(offset);
        List<AuditEntry> items = database.with(connection -> {
            List<AuditEntry> rows = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT * FROM audit_log" + where + " ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?")) {
                bind(statement, pageParameters);
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        rows.add(mapRow(result));
                    }
                }
            }
            return rows;
        });
        return new AuditPage(items, safePage, pageSize, total, totalPages);
    }

    private int count(String sql, List<Object> parameters) {
        return database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                bind(statement, parameters);
                try (ResultSet result = statement.executeQuery()) {
                    return result.next() ? result.getInt(1) : 0;
                }
            }
        });
    }

    private static void bind(PreparedStatement statement, List<Object> parameters) throws SQLException {
        for (int i = 0; i < parameters.size(); i++) {
            Object parameter = parameters.get(i);
            if (parameter instanceof Long value) {
                statement.setLong(i + 1, value);
            } else if (parameter instanceof Integer value) {
                statement.setInt(i + 1, value);
            } else {
                statement.setString(i + 1, String.valueOf(parameter));
            }
        }
    }

    private static AuditEntry mapRow(ResultSet result) throws SQLException {
        String detailJson = result.getString("detail");
        Map<String, Object> detail = new LinkedHashMap<>();
        if (detailJson != null && !detailJson.isBlank()) {
            Map<?, ?> parsed = Json.GSON.fromJson(detailJson, Map.class);
            if (parsed != null) {
                parsed.forEach((key, value) -> detail.put(String.valueOf(key), value));
            }
        }
        return new AuditEntry(
                result.getLong("id"),
                result.getLong("created_at"),
                result.getString("actor_name"),
                result.getString("action"),
                result.getString("target_uuid"),
                result.getString("target_name"),
                detail.isEmpty() ? null : detail
        );
    }
}