package dev.aloramia.playermanager.web;

import dev.aloramia.playermanager.auth.SessionContext;
import dev.aloramia.playermanager.economy.EconomyService;
import dev.aloramia.playermanager.economy.EconomyService.BalanceView;
import dev.aloramia.playermanager.moderation.Permissions;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Panel endpoints for the optional Vault economy integration. Validation,
 * permission checks and audit live in EconomyService; the routes only
 * translate JSON requests.
 */
public final class EconomyRoutes {

    public record EconomyActionRequest(String op, Double amount) {
    }

    private final EconomyService economy;

    public EconomyRoutes(EconomyService economy) {
        this.economy = economy;
    }

    public void register(Router router) {
        router.get("/api/players/{uuid}/economy", true, this::balance);
        router.post("/api/players/{uuid}/actions/economy", true, this::act);
    }

    private Response balance(RequestContext context) {
        requireView(context);
        BalanceView view = economy.balance(context.pathParam("uuid"));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("available", view.available());
        if (view.available()) {
            body.put("balance", view.balance());
            body.put("currency", view.currency());
            body.put("backend", view.backend());
        } else {
            body.put("reason", view.reason());
        }
        return Response.json(200, body);
    }

    private Response act(RequestContext context) {
        EconomyActionRequest request = context.json(EconomyActionRequest.class);
        Map<String, Object> result = economy.act(context.requireSession(), context.pathParam("uuid"),
                request.op(), request.amount());
        return Response.json(200, result);
    }

    private static void requireView(RequestContext context) {
        SessionContext actor = context.requireSession();
        if (!Permissions.can(actor.account(), Permissions.ECONOMY_VIEW)) {
            throw ApiException.forbidden("permission_denied", "Your account cannot do that.");
        }
    }
}