package dev.aloramia.playermanager.web;

import dev.aloramia.playermanager.stats.StatsRules;
import dev.aloramia.playermanager.stats.StatsService;

/**
 * Panel endpoints for player statistics and leaderboards. Permission checks
 * live in StatsService so every route is protected the same way.
 */
public final class StatsRoutes {

    private final StatsService stats;

    public StatsRoutes(StatsService stats) {
        this.stats = stats;
    }

    public void register(Router router) {
        router.get("/api/players/{uuid}/stats", true, this::playerStats);
        router.get("/api/players/{uuid}/playtime-history", true, this::playtimeHistory);
        router.get("/api/stats/leaderboards", true, this::leaderboards);
    }

    private Response playerStats(RequestContext context) {
        return Response.json(200, stats.view(context.requireSession(), context.pathParam("uuid")));
    }

    private Response playtimeHistory(RequestContext context) {
        int days = context.queryInt("days", 30, 1, 365);
        return Response.json(200, stats.playtimeHistory(context.requireSession(), context.pathParam("uuid"), days));
    }

    private Response leaderboards(RequestContext context) {
        String metric = context.query("metric", StatsRules.DEFAULT_METRIC);
        int limit = context.queryInt("limit", StatsRules.DEFAULT_LIMIT, 1, StatsRules.MAX_LIMIT);
        return Response.json(200, stats.leaderboard(context.requireSession(), metric, limit));
    }
}
