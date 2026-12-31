package dev.aloramia.playermanager.web;

import dev.aloramia.playermanager.moderation.AuditService;
import dev.aloramia.playermanager.moderation.ModerationService;
import dev.aloramia.playermanager.moderation.Permissions;
import dev.aloramia.playermanager.moderation.PlayerIpRepository;
import dev.aloramia.playermanager.moderation.Punishment;
import dev.aloramia.playermanager.moderation.PunishmentService;
import dev.aloramia.playermanager.moderation.StaffNoteService;
import dev.aloramia.playermanager.player.PlayerDirectory;
import dev.aloramia.playermanager.server.ServerStatusService;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Panel endpoints for moderation: actions against a player, punishment and
 * note history, the active punishment list and the audit log. Permission
 * checks live in ModerationService; this class only shapes requests and
 * responses.
 */
public final class ModerationRoutes {

    public record ModerationRequest(String reason, Integer durationMinutes) {
    }

    public record NoteRequest(String body) {
    }

    public record OperatorRequest(Boolean operator) {
    }

    public record WhitelistMemberRequest(Boolean whitelisted) {
    }

    public record WhitelistRequest(Boolean enabled) {
    }

    private final ModerationService moderation;
    private final PunishmentService punishments;
    private final AuditService audit;
    private final StaffNoteService notes;
    private final PlayerIpRepository ips;
    private final ServerStatusService statusService;
    private final LiveEvents events;

    public ModerationRoutes(ModerationService moderation,
                            PunishmentService punishments,
                            AuditService audit,
                            StaffNoteService notes,
                            PlayerIpRepository ips,
                            ServerStatusService statusService,
                            LiveEvents events) {
        this.moderation = moderation;
        this.punishments = punishments;
        this.audit = audit;
        this.notes = notes;
        this.ips = ips;
        this.statusService = statusService;
        this.events = events;
    }

    public void register(Router router) {
        router.post("/api/players/{uuid}/kick", true, this::kick);
        router.post("/api/players/{uuid}/warn", true, this::warn);
        router.post("/api/players/{uuid}/mute", true, this::mute);
        router.delete("/api/players/{uuid}/mute", true, this::unmute);
        router.post("/api/players/{uuid}/ban", true, this::ban);
        router.post("/api/players/{uuid}/ipban", true, this::ipBan);
        router.post("/api/players/{uuid}/pardon", true, this::pardon);
        router.post("/api/players/{uuid}/operator", true, this::setOperator);
        router.post("/api/players/{uuid}/whitelist", true, this::setWhitelisted);

        router.get("/api/players/{uuid}/punishments", true, this::punishmentHistory);
        router.get("/api/players/{uuid}/notes", true, this::noteList);
        router.post("/api/players/{uuid}/notes", true, this::addNote);
        router.get("/api/players/{uuid}/ip", true, this::playerIp);

        router.delete("/api/notes/{id}", true, this::deleteNote);
        router.post("/api/punishments/{id}/revoke", true, this::revoke);

        router.get("/api/moderation/active", true, this::activePunishments);
        router.get("/api/audit", true, this::auditLog);
        router.get("/api/audit/export", true, this::auditExport);

        router.put("/api/server/whitelist", true, this::setWhitelistEnabled);
    }

    private Response auditExport(RequestContext context) {
        requireView(context);
        String target = context.query("target", "");
        String action = context.query("action", "");
        String format = context.query("format", "csv").toLowerCase(java.util.Locale.ROOT);
        int limit = context.queryInt("limit", 5000, 1, 10_000);
        String body;
        String contentType;
        String filename;
        if ("json".equals(format)) {
            body = audit.exportJson(target.isBlank() ? null : target, action.isBlank() ? null : action, limit);
            contentType = "application/json; charset=utf-8";
            filename = "playermanager-audit.json";
        } else {
            body = audit.exportCsv(target.isBlank() ? null : target, action.isBlank() ? null : action, limit);
            contentType = "text/csv; charset=utf-8";
            filename = "playermanager-audit.csv";
        }
        return Response.bytes(200, contentType, body.getBytes(java.nio.charset.StandardCharsets.UTF_8), "no-store")
                .withHeader("Content-Disposition", "attachment; filename=\"" + filename + "\"");
    }

    // ---------------------------------------------------------------- actions

    private Response kick(RequestContext context) {
        ModerationRequest request = context.json(ModerationRequest.class);
        moderation.kick(context.requireSession(), context.pathParam("uuid"), request.reason());
        return Response.noContent();
    }

    private Response warn(RequestContext context) {
        ModerationRequest request = context.json(ModerationRequest.class);
        return json(moderation.warn(context.requireSession(), context.pathParam("uuid"), request.reason()));
    }

    private Response mute(RequestContext context) {
        ModerationRequest request = context.json(ModerationRequest.class);
        return json(moderation.mute(context.requireSession(), context.pathParam("uuid"),
                request.reason(), request.durationMinutes()));
    }

    private Response unmute(RequestContext context) {
        moderation.unmute(context.requireSession(), context.pathParam("uuid"));
        return Response.noContent();
    }

    private Response ban(RequestContext context) {
        ModerationRequest request = context.json(ModerationRequest.class);
        return json(moderation.ban(context.requireSession(), context.pathParam("uuid"),
                request.reason(), request.durationMinutes()));
    }

    private Response ipBan(RequestContext context) {
        ModerationRequest request = context.json(ModerationRequest.class);
        moderation.ipBan(context.requireSession(), context.pathParam("uuid"), request.reason());
        return Response.noContent();
    }

    private Response pardon(RequestContext context) {
        moderation.pardon(context.requireSession(), context.pathParam("uuid"));
        return Response.noContent();
    }

    private Response setOperator(RequestContext context) {
        OperatorRequest request = context.json(OperatorRequest.class);
        if (request.operator() == null) {
            throw ApiException.badRequest("An operator flag is required.");
        }
        moderation.setOperator(context.requireSession(), context.pathParam("uuid"), request.operator());
        return Response.noContent();
    }

    private Response setWhitelisted(RequestContext context) {
        WhitelistMemberRequest request = context.json(WhitelistMemberRequest.class);
        if (request.whitelisted() == null) {
            throw ApiException.badRequest("A whitelisted flag is required.");
        }
        moderation.setWhitelisted(context.requireSession(), context.pathParam("uuid"), request.whitelisted());
        return Response.noContent();
    }

    private Response setWhitelistEnabled(RequestContext context) {
        WhitelistRequest request = context.json(WhitelistRequest.class);
        if (request.enabled() == null) {
            throw ApiException.badRequest("An enabled flag is required.");
        }
        moderation.setWhitelistEnabled(context.requireSession(), request.enabled());
        // The toggle ran on the main thread; capture the new whitelist flag
        // there too and publish it so every open panel updates at once.
        statusService.captureAndPublish(fresh -> events.send("server.status", fresh));
        return Response.noContent();
    }

    // ------------------------------------------------------------------ reads

    private Response punishmentHistory(RequestContext context) {
        requireView(context);
        requireKnownPlayer(context);
        List<Map<String, Object>> history = punishments.listByTarget(context.pathParam("uuid")).stream()
                .map(ModerationRoutes::punishmentBody)
                .toList();
        return Response.json(200, history);
    }

    private Response activePunishments(RequestContext context) {
        requireView(context);
        List<Map<String, Object>> active = punishments.listActive(System.currentTimeMillis()).stream()
                .map(ModerationRoutes::punishmentBody)
                .toList();
        return Response.json(200, active);
    }

    private Response noteList(RequestContext context) {
        requireView(context);
        requireKnownPlayer(context);
        return Response.json(200, notes.listByTarget(context.pathParam("uuid")));
    }

    private Response playerIp(RequestContext context) {
        requireView(context);
        requireKnownPlayer(context);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ip", ips.findIp(context.pathParam("uuid")).orElse(null));
        return Response.json(200, body);
    }

    private Response auditLog(RequestContext context) {
        requireView(context);
        String target = context.query("target", "");
        String action = context.query("action", "");
        int page = context.queryInt("page", 1, 1, 100_000);
        int pageSize = context.queryInt("pageSize", 20, 1, 100);
        return Response.json(200, audit.list(target.isBlank() ? null : target,
                action.isBlank() ? null : action, page, pageSize));
    }

    // ------------------------------------------------------------------ notes

    private Response addNote(RequestContext context) {
        NoteRequest request = context.json(NoteRequest.class);
        StaffNoteService.StaffNote note = moderation.addNote(context.requireSession(),
                context.pathParam("uuid"), request.body());
        return Response.json(201, noteBody(note));
    }

    private Response deleteNote(RequestContext context) {
        moderation.deleteNote(context.requireSession(), pathId(context, "id"));
        return Response.noContent();
    }

    private Response revoke(RequestContext context) {
        moderation.revoke(context.requireSession(), pathId(context, "id"));
        return Response.noContent();
    }

    // -------------------------------------------------------------- internals

    /**
     * Sensitive reads (IPs, punishment history, staff notes, the audit trail)
     * require the moderation view permission. A valid session alone is never
     * enough: roles exist precisely to restrict these.
     */
    private static void requireView(RequestContext context) {
        if (!Permissions.can(context.requireSession().account(), Permissions.VIEW)) {
            throw ApiException.forbidden("permission_denied", "Your account cannot access moderation data.");
        }
    }

    private void requireKnownPlayer(RequestContext context) {
        String uuid = context.pathParam("uuid");
        if (!PlayerDirectory.isUuid(uuid)) {
            throw ApiException.notFound("Player not found.");
        }
    }

    private static long pathId(RequestContext context, String name) {
        String raw = context.pathParam(name);
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            throw ApiException.badRequest("The " + name + " must be a number.");
        }
    }

    private static Response json(Object body) {
        return Response.json(200, body);
    }

    private static Map<String, Object> punishmentBody(Punishment punishment) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", punishment.id());
        body.put("type", punishment.type().name());
        body.put("typeLabel", punishment.type().label());
        body.put("targetUuid", punishment.targetUuid());
        body.put("targetName", punishment.targetName());
        body.put("reason", punishment.reason());
        body.put("staffAccountId", punishment.staffAccountId());
        body.put("staffName", punishment.staffName());
        body.put("createdAt", punishment.createdAt());
        body.put("expiresAt", punishment.expiresAt());
        body.put("state", punishment.state(System.currentTimeMillis()).name());
        body.put("revokedAt", punishment.revokedAt());
        body.put("revokedBy", punishment.revokedBy());
        return body;
    }

    private static Map<String, Object> noteBody(StaffNoteService.StaffNote note) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", note.id());
        body.put("targetUuid", note.targetUuid());
        body.put("authorName", note.authorName());
        body.put("body", note.body());
        body.put("createdAt", note.createdAt());
        return body;
    }
}