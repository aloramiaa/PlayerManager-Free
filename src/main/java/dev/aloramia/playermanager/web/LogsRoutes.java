package dev.aloramia.playermanager.web;

import dev.aloramia.playermanager.auth.Account;
import dev.aloramia.playermanager.logs.LogsSupport;
import dev.aloramia.playermanager.logs.PlayerLogsService;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Endpoints for the optional CoreProtect-backed Player Logs feature.
 *
 *   GET /api/logs/status                 - availability + visible types + page config
 *   GET /api/logs?type=blocks&player=..&hours=24&page=1
 *                                        - one page of log entries (permission-checked)
 *   GET /api/logs/export.csv?...(global) - CSV export (bounded to 5000 rows)
 *
 * The UI never talks to CoreProtect directly; every query is time-bounded,
 * paged and authorized here (sensitive types additionally require
 * logs-sensitive / a configured sensitive role — enforced in the service).
 */
public final class LogsRoutes {

    private final PlayerLogsService service;

    /** @param service null when CoreProtect is unavailable — every handler then reports an empty state. */
    public LogsRoutes(PlayerLogsService service) {
        this.service = service;
    }

    public void register(Router router) {
        router.get("/api/logs/status", true, this::status);
        router.get("/api/logs", true, this::page);
        router.get("/api/logs/export.csv", true, this::exportCsv);
    }

    // ───────────────────────────────────────────────────────────── endpoints

    private Response status(RequestContext context) {
        requireSession(context);
        Account account = account(context);
        if (service == null) {
            List<Map<String, Object>> types = new ArrayList<>();
            for (LogsSupport.LogType type : LogsSupport.LogType.values()) {
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("id", type.id());
                entry.put("label", type.label());
                entry.put("sensitive", type.sensitive());
                entry.put("visible", false);
                types.add(entry);
            }
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("available", false);
            body.put("types", types);
            body.put("sensitiveVisible", false);
            body.put("hours", Map.of("default", 24, "max", 168));
            body.put("pageSize", 50);
            return Response.json(200, body);
        }
        boolean available = service.available();
        List<Map<String, Object>> types = new ArrayList<>();
        for (LogsSupport.LogType type : LogsSupport.LogType.values()) {
            boolean sensitive = type.sensitive();
            boolean visible = sensitive ? service.canSeeSensitive(account) : service.canView(account);
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("id", type.id());
            entry.put("label", type.label());
            entry.put("sensitive", sensitive);
            entry.put("visible", visible);
            types.add(entry);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("available", available);
        body.put("types", types);
        body.put("sensitiveVisible", service.canSeeSensitive(account));
        body.put("hours", Map.of("default", service.defaultHours(), "max", service.maxHours()));
        body.put("pageSize", service.pageSize());
        return Response.json(200, body);
    }

    private Response page(RequestContext context) {
        requireSession(context);
        Account account = account(context);
        String rawType = context.query("type", "blocks");
        String playerFilter = context.query("player", null);
        int hours = LogsSupport.clampHours(context.queryInt("hours", service == null ? 24 : service.defaultHours(), 1, service == null ? 168 : service.maxHours()),
                service == null ? 24 : service.defaultHours(), service == null ? 168 : service.maxHours());
        int page = Math.max(1, context.queryInt("page", 1, 1, 10_000));
        if (service == null) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("available", false);
            body.put("type", rawType.trim().toLowerCase(java.util.Locale.ROOT));
            body.put("player", playerFilter);
            body.put("hours", hours);
            body.put("page", page);
            body.put("pageSize", 0);
            body.put("hasMore", false);
            body.put("items", List.of());
            body.put("exportUrl", exportUrl(rawType, playerFilter, hours));
            return Response.json(200, body);
        }
        try {
            LogsSupport.LogPage result = service.query(account, rawType, playerFilter, hours, page, 0);
            List<Map<String, Object>> items = new ArrayList<>(result.items().size());
            for (LogsSupport.LogEntry entry : result.items()) {
                items.add(entryJson(entry));
            }
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("available", result.available());
            body.put("type", rawType.trim().toLowerCase(java.util.Locale.ROOT));
            body.put("player", result.playerFilter());
            body.put("hours", result.hours());
            body.put("page", result.page());
            body.put("pageSize", result.pageSize());
            body.put("hasMore", result.hasMore());
            body.put("items", items);
            body.put("exportUrl", exportUrl(rawType, playerFilter, hours));
            return Response.json(200, body);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest(e.getMessage());
        } catch (SecurityException e) {
            throw ApiException.forbidden("permission_denied", e.getMessage());
        }
    }

    private Response exportCsv(RequestContext context) {
        requireSession(context);
        Account account = account(context);
        String rawType = context.query("type", "blocks");
        String playerFilter = context.query("player", null);
        int hours = LogsSupport.clampHours(context.queryInt("hours", service == null ? 24 : service.defaultHours(), 1, service == null ? 168 : service.maxHours()),
                service == null ? 24 : service.defaultHours(), service == null ? 168 : service.maxHours());
        if (service == null) {
            return Response.bytes(200, "text/csv; charset=utf-8",
                    "time,player,action,world,x,y,z,rolled_back,detail\n".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                    "no-store");
        }
        try {
            String csv = service.exportCsv(account, rawType, playerFilter, hours);
            String type = LogsSupport.parseType(rawType) == null ? "logs" : LogsSupport.parseType(rawType).id();
            String playerPart = (playerFilter == null || playerFilter.isBlank()) ? "all" : playerFilter.trim();
            String filename = "playermanager-logs-" + type + "-" + safeFilename(playerPart) + ".csv";
            return Response.bytes(200, "text/csv; charset=utf-8", csv.getBytes(java.nio.charset.StandardCharsets.UTF_8), "no-store")
                    .withHeader("Content-Disposition", "attachment; filename=\"" + filename + "\"");
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest(e.getMessage());
        } catch (SecurityException e) {
            throw ApiException.forbidden("permission_denied", e.getMessage());
        }
    }

    // ───────────────────────────────────────────────────────────── helpers

    private static Account account(RequestContext context) {
        return context.requireSession().account();
    }

    private static void requireSession(RequestContext context) {
        context.requireSession();
    }

    private static Map<String, Object> entryJson(LogsSupport.LogEntry entry) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("time", entry.timeMillis());
        map.put("player", entry.player());
        map.put("action", entry.action());
        map.put("world", entry.world());
        map.put("x", entry.x());
        map.put("y", entry.y());
        map.put("z", entry.z());
        map.put("detail", entry.detail());
        map.put("rolledBack", entry.rolledBack());
        return map;
    }

    private static String exportUrl(String rawType, String playerFilter, int hours) {
        StringBuilder sb = new StringBuilder("/api/logs/export.csv?type=").append(urlEncode(rawType == null ? "blocks" : rawType));
        if (playerFilter != null && !playerFilter.isBlank()) {
            sb.append("&player=").append(urlEncode(playerFilter.trim()));
        }
        sb.append("&hours=").append(hours);
        return sb.toString();
    }

    private static String urlEncode(String value) {
        return java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8);
    }

    private static String safeFilename(String value) {
        StringBuilder sb = new StringBuilder();
        for (char c : value.toCharArray()) {
            sb.append(Character.isLetterOrDigit(c) || c == '-' || c == '_' ? c : '_');
        }
        return sb.toString();
    }
}
