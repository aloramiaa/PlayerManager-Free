package dev.aloramia.playermanager.web;

import dev.aloramia.playermanager.moderation.Permissions;
import dev.aloramia.playermanager.skin.SkinHistoryService;
import dev.aloramia.playermanager.skin.SkinHistoryService.SkinHistoryEntry;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Panel endpoint for the skin-change history ("real tracking skin" timeline)
 * recorded by SkinHistoryService.
 */
public final class SkinRoutes {

    private final SkinHistoryService history;

    public SkinRoutes(SkinHistoryService history) {
        this.history = history;
    }

    public void register(Router router) {
        router.get("/api/players/{uuid}/skin-history", true, this::entries);
    }

    private Response entries(RequestContext context) {
        dev.aloramia.playermanager.auth.SessionContext actor = context.requireSession();
        if (!Permissions.can(actor.account(), Permissions.VIEW)) {
            throw ApiException.forbidden("permission_denied", "Your account cannot do that.");
        }
        UUID uuid;
        try {
            uuid = UUID.fromString(context.pathParam("uuid"));
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("That does not look like a player UUID.");
        }

        List<Map<String, Object>> entries = new ArrayList<>();
        for (SkinHistoryEntry entry : history.list(uuid.toString())) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", entry.id());
            item.put("model", entry.model());
            item.put("source", entry.source());
            item.put("firstSeenAt", entry.firstSeenAt());
            item.put("lastSeenAt", entry.lastSeenAt());
            item.put("current", entry.current());
            entries.add(item);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("enabled", history.enabled());
        body.put("entries", entries);
        return Response.json(200, body);
    }
}