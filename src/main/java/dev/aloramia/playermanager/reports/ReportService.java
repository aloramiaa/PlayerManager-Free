package dev.aloramia.playermanager.reports;

import dev.aloramia.playermanager.db.Database;
import dev.aloramia.playermanager.web.LiveEvents;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-game player reports with cooldown, inbox and Discord alerting.
 */
public final class ReportService {

    public record Report(
            long id,
            String reporterUuid,
            String reporterName,
            String targetUuid,
            String targetName,
            String reason,
            String status,
            long createdAt,
            Long resolvedAt,
            String resolvedBy
    ) {
    }

    private static final long COOLDOWN_MS = 60_000L; // 1 minute per reporter

    private final Database database;
    private final LiveEvents liveEvents;
    private final DiscordService discord;
    private final ConcurrentHashMap<String, Long> lastReportAt = new ConcurrentHashMap<>();

    public ReportService(Database database, LiveEvents liveEvents, DiscordService discord) {
        this.database = database;
        this.liveEvents = liveEvents;
        this.discord = discord;
    }

    public Report createReport(String reporterUuid, String reporterName, String targetUuid, String targetName, String reason) {
        long now = System.currentTimeMillis();

        // Check cooldown
        Long last = lastReportAt.get(reporterUuid);
        if (last != null && now - last < COOLDOWN_MS) {
            long remaining = (COOLDOWN_MS - (now - last)) / 1000;
            throw new IllegalArgumentException("You must wait " + remaining + " seconds before reporting again.");
        }

        String safeReason = reason == null ? "" : reason.trim();
        if (safeReason.isEmpty() || safeReason.length() > 500) {
            throw new IllegalArgumentException("Report reason must be 1-500 characters.");
        }

        lastReportAt.put(reporterUuid, now);

        Report report = database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO reports (reporter_uuid, reporter_name, target_uuid, target_name, reason, status, created_at) VALUES (?, ?, ?, ?, ?, 'OPEN', ?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                statement.setString(1, reporterUuid);
                statement.setString(2, reporterName);
                statement.setString(3, targetUuid);
                statement.setString(4, targetName);
                statement.setString(5, safeReason);
                statement.setLong(6, now);
                statement.executeUpdate();
                try (ResultSet keys = statement.getGeneratedKeys()) {
                    if (!keys.next()) {
                        throw new SQLException("No report id was returned");
                    }
                    return new Report(keys.getLong(1), reporterUuid, reporterName, targetUuid, targetName, safeReason, "OPEN", now, null, null);
                }
            }
        });

        // Stream to panel
        liveEvents.send("report.created", Map.of(
                "id", report.id(),
                "reporterName", report.reporterName(),
                "targetName", report.targetName(),
                "reason", report.reason(),
                "createdAt", report.createdAt()
        ));

        // Discord alert
        discord.sendReportAlert(report);

        return report;
    }

    public List<Report> listReports(String status, int page, int pageSize) {
        int safePage = Math.max(1, page);
        int safePageSize = Math.max(1, Math.min(pageSize, 100));
        int offset = (safePage - 1) * safePageSize;

        return database.with(connection -> {
            List<Report> reports = new ArrayList<>();
            String where = "";
            if (status != null && !status.isBlank() && !"all".equalsIgnoreCase(status)) {
                where = " WHERE status = ?";
            }

            String sql = "SELECT id, reporter_uuid, reporter_name, target_uuid, target_name, reason, status, created_at, resolved_at, resolved_by FROM reports" + where + " ORDER BY created_at DESC LIMIT ? OFFSET ?";
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                int paramIndex = 1;
                if (!where.isEmpty()) {
                    statement.setString(paramIndex++, status);
                }
                statement.setInt(paramIndex++, safePageSize);
                statement.setInt(paramIndex, offset);

                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        reports.add(mapReport(result));
                    }
                }
            }
            return reports;
        });
    }

    public int countReports(String status) {
        return database.with(connection -> {
            String sql = "SELECT COUNT(*) FROM reports";
            if (status != null && !status.isBlank() && !"all".equalsIgnoreCase(status)) {
                sql += " WHERE status = ?";
            }
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                if (status != null && !status.isBlank() && !"all".equalsIgnoreCase(status)) {
                    statement.setString(1, status);
                }
                try (ResultSet result = statement.executeQuery()) {
                    return result.next() ? result.getInt(1) : 0;
                }
            }
        });
    }

    public Optional<Report> resolveReport(long id, String resolvedBy) {
        long now = System.currentTimeMillis();
        return database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "UPDATE reports SET status = 'RESOLVED', resolved_at = ?, resolved_by = ? WHERE id = ? AND status = 'OPEN'")) {
                statement.setLong(1, now);
                statement.setString(2, resolvedBy);
                statement.setLong(3, id);
                int updated = statement.executeUpdate();
                if (updated == 0) {
                    return Optional.empty();
                }
            }
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT id, reporter_uuid, reporter_name, target_uuid, target_name, reason, status, created_at, resolved_at, resolved_by FROM reports WHERE id = ?")) {
                statement.setLong(1, id);
                try (ResultSet result = statement.executeQuery()) {
                    if (!result.next()) {
                        return Optional.empty();
                    }
                    Report report = mapReport(result);
                    liveEvents.send("report.resolved", Map.of(
                            "id", report.id(),
                            "resolvedBy", report.resolvedBy() != null ? report.resolvedBy() : ""
                    ));
                    return Optional.of(report);
                }
            }
        });
    }

    private static Report mapReport(ResultSet result) throws SQLException {
        long resolvedAt = result.getLong("resolved_at");
        return new Report(
                result.getLong("id"),
                result.getString("reporter_uuid"),
                result.getString("reporter_name"),
                result.getString("target_uuid"),
                result.getString("target_name"),
                result.getString("reason"),
                result.getString("status"),
                result.getLong("created_at"),
                result.wasNull() ? null : resolvedAt,
                result.getString("resolved_by")
        );
    }
}