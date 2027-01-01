package dev.aloramia.playermanager.web;

import dev.aloramia.playermanager.luckperms.LuckPermsHook;
import dev.aloramia.playermanager.moderation.Permissions;
import net.luckperms.api.model.group.Group;
import net.luckperms.api.model.user.User;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Panel endpoint for the optional LuckPerms integration: the groups a
 * player resolves to (explicit plus inherited), read-only.
 */
public final class LuckPermsRoutes {

    private final LuckPermsHook hook;

    public LuckPermsRoutes(LuckPermsHook hook) {
        this.hook = hook;
    }

    public void register(Router router) {
        router.get("/api/players/{uuid}/luckperms", true, this::groups);
    }

    private Response groups(RequestContext context) {
        dev.aloramia.playermanager.auth.SessionContext actor = context.requireSession();
        if (!Permissions.can(actor.account(), Permissions.LUCKPERMS_VIEW)) {
            throw ApiException.forbidden("permission_denied", "Your account cannot do that.");
        }
        UUID uuid;
        try {
            uuid = UUID.fromString(context.pathParam("uuid"));
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("That does not look like a player UUID.");
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("available", hook.available());
        if (!hook.available()) {
            body.put("reason", hook.unavailableReason());
            return Response.json(200, body);
        }
        body.put("backend", hook.pluginVersion());
        User user = hook.user(uuid);
        if (user == null) {
            body.put("known", false);
            body.put("groups", List.of());
            return Response.json(200, body);
        }
        body.put("known", true);
        String primary = user.getPrimaryGroup();
        body.put("primary", primary);
        List<Map<String, Object>> groups = new ArrayList<>();
        for (Group group : hook.groupsOf(user)) {
            String name = group.getName();
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("name", name);
            entry.put("primary", name != null && name.equals(primary));
            groups.add(entry);
        }
        groups.sort(Comparator
                .comparing((Map<String, Object> group) -> Boolean.TRUE.equals(group.get("primary")) ? 0 : 1)
                .thenComparing(group -> String.valueOf(group.get("name")), String.CASE_INSENSITIVE_ORDER));
        body.put("groups", groups);
        return Response.json(200, body);
    }
}