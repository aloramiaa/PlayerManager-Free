package dev.aloramia.playermanager.web;

import dev.aloramia.playermanager.actions.ActionRules;
import dev.aloramia.playermanager.actions.ActionService;
import dev.aloramia.playermanager.actions.ActionService.ActionOutcome;
import dev.aloramia.playermanager.actions.ActionService.ContextResult;
import dev.aloramia.playermanager.actions.ActionService.PendingView;
import org.bukkit.Material;
import org.bukkit.Registry;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Panel endpoints for player actions. Validation and permission checks live
 * in ActionService; the routes only translate JSON requests to action calls.
 */
public final class ActionRoutes {

    public record MessageRequest(String message) {
    }

    public record TeleportRequest(String mode, String world, Double x, Double y, Double z, Float yaw, Float pitch) {
    }

    public record GamemodeRequest(String gamemode) {
    }

    public record GiveRequest(String item, Integer amount) {
    }

    public record EffectRequest(String effect, Integer durationSeconds, Integer amplifier,
                                Boolean ambient, Boolean particles) {
    }

    public record VitalsRequest(Double health, Integer food, Integer xpLevel) {
    }

    public record WipeRequest(String confirmName) {
    }

    private final ActionService actions;

    public ActionRoutes(ActionService actions) {
        this.actions = actions;
    }

    public void register(Router router) {
        router.get("/api/items", true, this::items);
        router.get("/api/players/{uuid}/actions", true, this::context);

        router.post("/api/players/{uuid}/actions/message", true, this::message);
        router.post("/api/players/{uuid}/actions/teleport", true, this::teleport);
        router.post("/api/players/{uuid}/actions/gamemode", true, this::gamemode);
        router.post("/api/players/{uuid}/actions/kill", true, this::kill);
        router.post("/api/players/{uuid}/actions/heal", true, this::heal);
        router.post("/api/players/{uuid}/actions/feed", true, this::feed);
        router.post("/api/players/{uuid}/actions/give", true, this::give);
        router.post("/api/players/{uuid}/actions/effects", true, this::addEffect);
        router.delete("/api/players/{uuid}/actions/effects", true, this::clearEffects);
        router.post("/api/players/{uuid}/actions/vitals", true, this::vitals);
        router.post("/api/players/{uuid}/actions/inventory/clear", true, this::clearInventory);
        router.post("/api/players/{uuid}/actions/wipe", true, this::wipe);
        router.post("/api/players/{uuid}/actions/stats/reset", true, this::resetStats);
        router.post("/api/players/{uuid}/actions/advancements/reset", true, this::resetAdvancements);

        router.get("/api/players/{uuid}/backups", true, this::backups);
        router.post("/api/players/{uuid}/backups/{id}/restore", true, this::restoreBackup);

        router.delete("/api/actions/pending/{id}", true, this::cancelPending);
    }

    private Response items(RequestContext context) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (Material material : Registry.MATERIAL) {
            if (material == null || material.isAir() || !material.isItem() || material.isLegacy()
                    || material.getKey() == null) {
                continue;
            }
            String id = material.getKey().toString();
            String base = material.getKey().getKey();
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("id", id);
            entry.put("label", ActionRules.prettyKey(id));
            entry.put("file", "minecraft__" + base + ".png");
            items.add(entry);
        }
        items.sort(Comparator.comparing((Map<String, Object> item) -> String.valueOf(item.get("label")),
                        String.CASE_INSENSITIVE_ORDER)
                .thenComparing(item -> String.valueOf(item.get("id"))));
        return Response.json(200, Map.of("items", items));
    }

    private Response backups(RequestContext context) {
        return Response.json(200, Map.of(
                "backups", actions.listBackups(context.requireSession(), context.pathParam("uuid"))));
    }

    private Response restoreBackup(RequestContext context) {
        long backupId;
        try {
            backupId = Long.parseLong(context.pathParam("id"));
        } catch (NumberFormatException e) {
            throw ApiException.badRequest("The backup ID must be a number.");
        }
        return outcome(actions.restore(context.requireSession(), context.pathParam("uuid"), backupId));
    }

    private Response context(RequestContext context) {
        ContextResult result = actions.context(context.requireSession(), context.pathParam("uuid"));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("online", result.online());
        List<Map<String, Object>> pending = new ArrayList<>();
        for (PendingView view : result.pending()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", view.id());
            item.put("action", view.action());
            item.put("summary", view.summary());
            item.put("payload", view.payload());
            item.put("actorName", view.actorName());
            item.put("createdAt", view.createdAt());
            pending.add(item);
        }
        body.put("pending", pending);
        body.put("worlds", result.worlds());
        body.put("effects", result.effects());
        body.put("live", result.live());
        return Response.json(200, body);
    }

    private Response message(RequestContext context) {
        MessageRequest request = context.json(MessageRequest.class);
        return outcome(actions.sendMessage(context.requireSession(), context.pathParam("uuid"), request.message()));
    }

    private Response teleport(RequestContext context) {
        TeleportRequest request = context.json(TeleportRequest.class);
        return outcome(actions.teleport(context.requireSession(), context.pathParam("uuid"),
                request.mode(), request.world(), request.x(), request.y(), request.z(),
                request.yaw(), request.pitch()));
    }

    private Response gamemode(RequestContext context) {
        GamemodeRequest request = context.json(GamemodeRequest.class);
        return outcome(actions.gamemode(context.requireSession(), context.pathParam("uuid"), request.gamemode()));
    }

    private Response kill(RequestContext context) {
        return outcome(actions.kill(context.requireSession(), context.pathParam("uuid")));
    }

    private Response heal(RequestContext context) {
        return outcome(actions.heal(context.requireSession(), context.pathParam("uuid")));
    }

    private Response feed(RequestContext context) {
        return outcome(actions.feed(context.requireSession(), context.pathParam("uuid")));
    }

    private Response give(RequestContext context) {
        GiveRequest request = context.json(GiveRequest.class);
        return outcome(actions.give(context.requireSession(), context.pathParam("uuid"),
                request.item(), request.amount()));
    }

    private Response addEffect(RequestContext context) {
        EffectRequest request = context.json(EffectRequest.class);
        return outcome(actions.addEffect(context.requireSession(), context.pathParam("uuid"),
                request.effect(), request.durationSeconds(), request.amplifier(),
                request.ambient(), request.particles()));
    }

    private Response clearEffects(RequestContext context) {
        return outcome(actions.clearEffects(context.requireSession(), context.pathParam("uuid")));
    }

    private Response vitals(RequestContext context) {
        VitalsRequest request = context.json(VitalsRequest.class);
        return outcome(actions.vitals(context.requireSession(), context.pathParam("uuid"),
                request.health(), request.food(), request.xpLevel()));
    }

    private Response clearInventory(RequestContext context) {
        return outcome(actions.clearInventory(context.requireSession(), context.pathParam("uuid")));
    }

    private Response wipe(RequestContext context) {
        WipeRequest request = context.json(WipeRequest.class);
        return outcome(actions.wipe(context.requireSession(), context.pathParam("uuid"), request.confirmName()));
    }

    private Response resetStats(RequestContext context) {
        return outcome(actions.resetStats(context.requireSession(), context.pathParam("uuid")));
    }

    private Response resetAdvancements(RequestContext context) {
        return outcome(actions.resetAdvancements(context.requireSession(), context.pathParam("uuid")));
    }

    private Response cancelPending(RequestContext context) {
        long id;
        try {
            id = Long.parseLong(context.pathParam("id"));
        } catch (NumberFormatException e) {
            throw ApiException.badRequest("The pending action ID must be a number.");
        }
        actions.cancelPending(context.requireSession(), id);
        return Response.noContent();
    }

    private static Response outcome(ActionOutcome outcome) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("queued", outcome.queued());
        body.put("action", outcome.action());
        body.put("summary", outcome.summary());
        if (outcome.pendingId() != null) {
            body.put("pendingId", outcome.pendingId());
        }
        if (outcome.backupId() != null) {
            body.put("backupId", outcome.backupId());
        }
        return Response.json(outcome.queued() ? 202 : 200, body);
    }
}
