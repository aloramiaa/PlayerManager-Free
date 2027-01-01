package dev.aloramia.playermanager.web;

import dev.aloramia.playermanager.actions.ActionService;
import dev.aloramia.playermanager.actions.ActionService.ActionOutcome;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Panel endpoints for inventory browsing and edits. Validation and permission
 * checks live in ActionService; routes translate JSON requests to action calls.
 */
public final class InventoryRoutes {

    public record ItemRequest(String material, Integer amount, Map<String, Integer> enchantments,
                              String trimPattern, String trimMaterial) {
    }

    public record EnchantmentsRequest(Map<String, Integer> enchantments) {
    }

    public record TrimRequest(String pattern, String material) {
    }

    public record ReplaceRequest(String from, String to, List<String> tabs) {
    }

    private final ActionService actions;

    public InventoryRoutes(ActionService actions) {
        this.actions = actions;
    }

    public void register(Router router) {
        router.get("/api/players/{uuid}/inventory", true, this::inventory);
        router.get("/api/players/{uuid}/equipment", true, this::equipment);
        router.put("/api/players/{uuid}/inventory/{tab}/{slot}", true, this::setSlot);
        router.delete("/api/players/{uuid}/inventory/{tab}/{slot}", true, this::clearSlot);
        router.post("/api/players/{uuid}/inventory/{tab}/clear", true, this::clearTab);
        router.post("/api/players/{uuid}/inventory/{tab}/{slot}/enchantments", true, this::enchant);
        router.post("/api/players/{uuid}/inventory/{tab}/{slot}/trim", true, this::trim);
        router.post("/api/players/{uuid}/inventory/replace", true, this::replace);
    }

    private Response inventory(RequestContext context) {
        return Response.json(200, actions.inventoryContext(context.requireSession(), context.pathParam("uuid")));
    }

    private Response equipment(RequestContext context) {
        return Response.json(200, actions.equipment(context.requireSession(), context.pathParam("uuid")));
    }

    private Response setSlot(RequestContext context) {
        ItemRequest request = context.json(ItemRequest.class);
        int slot = slotParam(context);
        return outcome(actions.setInventorySlot(context.requireSession(), context.pathParam("uuid"),
                context.pathParam("tab"), slot, request.material(), request.amount(),
                request.enchantments(), request.trimPattern(), request.trimMaterial()));
    }

    private Response clearSlot(RequestContext context) {
        int slot = slotParam(context);
        return outcome(actions.clearInventorySlot(context.requireSession(), context.pathParam("uuid"),
                context.pathParam("tab"), slot));
    }

    private Response clearTab(RequestContext context) {
        return outcome(actions.clearInventoryTab(context.requireSession(), context.pathParam("uuid"),
                context.pathParam("tab")));
    }

    private Response enchant(RequestContext context) {
        EnchantmentsRequest request = context.json(EnchantmentsRequest.class);
        int slot = slotParam(context);
        return outcome(actions.editInventoryEnchantments(context.requireSession(), context.pathParam("uuid"),
                context.pathParam("tab"), slot, request.enchantments()));
    }

    private Response trim(RequestContext context) {
        TrimRequest request = context.json(TrimRequest.class);
        int slot = slotParam(context);
        return outcome(actions.editInventoryTrim(context.requireSession(), context.pathParam("uuid"),
                context.pathParam("tab"), slot, request.pattern(), request.material()));
    }

    private Response replace(RequestContext context) {
        ReplaceRequest request = context.json(ReplaceRequest.class);
        return outcome(actions.replaceInventoryItems(context.requireSession(), context.pathParam("uuid"),
                request.from(), request.to(), request.tabs()));
    }

    private static int slotParam(RequestContext context) {
        try {
            return Integer.parseInt(context.pathParam("slot"));
        } catch (NumberFormatException e) {
            throw ApiException.badRequest("The inventory slot must be a number.");
        }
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
