package dev.aloramia.playermanager.stats;

import dev.aloramia.playermanager.PlayerManagerPlugin;
import dev.aloramia.playermanager.actions.PendingActionService;
import dev.aloramia.playermanager.auth.SessionContext;
import dev.aloramia.playermanager.moderation.Permissions;
import dev.aloramia.playermanager.player.PlayerDirectory;
import dev.aloramia.playermanager.web.ApiException;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import java.util.logging.Level;

/**
 * Reads player statistics live for online players, serves cached snapshots for
 * offline players, keeps those snapshots fresh with join/quit/heartbeat hooks
 * and builds leaderboards from the cached rows.
 */
public final class StatsService {

    private final PlayerManagerPlugin plugin;
    private final StatsSnapshotService snapshots;
    private final PendingActionService pending;
    private final PlayerDirectory players;
    private final int checkpointSeconds;
    private BukkitTask captureTask;
    private volatile boolean running;

    public StatsService(PlayerManagerPlugin plugin,
                        StatsSnapshotService snapshots,
                        PendingActionService pending,
                        PlayerDirectory players,
                        int checkpointSeconds) {
        this.plugin = plugin;
        this.snapshots = snapshots;
        this.pending = pending;
        this.players = players;
        this.checkpointSeconds = checkpointSeconds;
    }

    public void start() {
        if (running) {
            return;
        }
        running = true;
        long ticks = Math.max(10, checkpointSeconds) * 20L;
        captureTask = Bukkit.getScheduler().runTaskTimer(plugin, this::captureOnline, ticks, ticks);
    }

    public void stop() {
        if (captureTask != null) {
            captureTask.cancel();
            captureTask = null;
        }
        running = false;
        captureOnline();
    }

    /**
     * Captures the current statistics for a player into the cache. Safe to call
     * from any thread; the Paper read itself happens on the main thread.
     */
    public void capture(Player player) {
        if (player == null) {
            return;
        }
        if (!Bukkit.isPrimaryThread()) {
            try {
                Bukkit.getScheduler().runTask(plugin, () -> capture(player));
            } catch (RuntimeException ignored) {
                // Server is shutting down.
            }
            return;
        }
        try {
            StatsSnapshot snapshot = StatsReader.read(player, System.currentTimeMillis());
            snapshots.save(snapshot);
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING,
                    "Could not capture stats for " + player.getName() + ": " + e.getMessage(), e);
        }
    }

    public void captureOnline() {
        if (!Bukkit.isPrimaryThread()) {
            return;
        }
        for (Player player : List.copyOf(Bukkit.getOnlinePlayers())) {
            capture(player);
        }
    }

    public Map<String, Object> view(SessionContext actor, String rawTargetUuid) {
        requirePermission(actor, Permissions.STATS_VIEW);
        PlayerDirectory.PlayerSummary target = requireTarget(rawTargetUuid);

        StatsSnapshot snapshot = null;
        boolean live = false;
        String source = "empty";
        if (target.online()) {
            UUID uuid = UUID.fromString(target.uuid());
            snapshot = callOnMainThread("read player stats", () -> {
                Player player = Bukkit.getPlayer(uuid);
                if (player == null || !player.isOnline()) {
                    return null;
                }
                return StatsReader.read(player, System.currentTimeMillis());
            });
            if (snapshot != null) {
                live = true;
                source = "live";
            }
        }
        if (snapshot == null) {
            Optional<StatsSnapshot> stored = snapshots.find(target.uuid());
            if (stored.isPresent()) {
                snapshot = stored.get();
                source = "snapshot";
            }
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("uuid", target.uuid());
        body.put("name", target.name());
        body.put("online", target.online() || live);
        body.put("source", source);
        body.put("capturedAt", snapshot == null ? null : snapshot.capturedAt());
        body.put("stats", statsBody(snapshot));
        body.put("position", snapshot == null ? null : positionBody(snapshot));
        body.put("spawn", snapshot == null ? null : spawnBody(snapshot));
        body.put("advancements", snapshot == null ? List.of() : advancementsBody(snapshot));
        body.put("queued", queuedBody(target.uuid()));
        return body;
    }

    public Map<String, Object> leaderboard(SessionContext actor, String rawMetric, int limit) {
        requirePermission(actor, Permissions.STATS_VIEW);
        StatsRules.Metric metric = StatsRules.metric(rawMetric);
        if (metric == null) {
            throw ApiException.badRequest("Unknown stats metric '" + rawMetric + "'.");
        }
        List<StatsSnapshotService.Candidate> stored = snapshots.listCandidates();
        Map<String, StatsRules.Values> liveValues = readLiveValues(stored);
        List<StatsRules.Candidate> candidates = new ArrayList<>();
        for (StatsSnapshotService.Candidate candidate : stored) {
            boolean online = players.isOnline(candidate.uuid());
            StatsRules.Values values = liveValues.getOrDefault(candidate.uuid(), candidate.values());
            candidates.add(new StatsRules.Candidate(candidate.uuid(), candidate.name(), online, values));
        }
        List<StatsRules.Candidate> ranked = StatsRules.rank(metric.id(), candidates, limit);
        List<Map<String, Object>> entries = new ArrayList<>(ranked.size());
        for (int index = 0; index < ranked.size(); index++) {
            StatsRules.Candidate candidate = ranked.get(index);
            StatsRules.Values values = candidate.values();
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("rank", index + 1);
            entry.put("uuid", candidate.uuid());
            entry.put("name", candidate.name());
            entry.put("online", candidate.online());
            entry.put("value", presentationValue(metric, values));
            entry.put("kills", values.kills());
            entry.put("deaths", values.deaths());
            entries.add(entry);
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("metric", metric.id());
        body.put("label", metric.label());
        body.put("kind", metric.kind());
        body.put("limit", Math.max(1, Math.min(limit, StatsRules.MAX_LIMIT)));
        body.put("entries", entries);
        body.put("metrics", metricsBody());
        return body;
    }

    /**
     * Overlays fresh values for online players on top of the cached rows so a
     * leaderboard never serves stale numbers for someone currently playing.
     */
    private Map<String, StatsRules.Values> readLiveValues(List<StatsSnapshotService.Candidate> stored) {
        List<UUID> online = new ArrayList<>();
        for (StatsSnapshotService.Candidate candidate : stored) {
            if (!players.isOnline(candidate.uuid())) {
                continue;
            }
            try {
                online.add(UUID.fromString(candidate.uuid()));
            } catch (IllegalArgumentException ignored) {
                // Ignore malformed rows from older databases.
            }
        }
        if (online.isEmpty()) {
            return Map.of();
        }
        try {
            return callOnMainThread("read online leaderboard stats", () -> {
                Map<String, StatsRules.Values> live = new LinkedHashMap<>();
                long now = System.currentTimeMillis();
                for (UUID uuid : online) {
                    Player player = Bukkit.getPlayer(uuid);
                    if (player != null && player.isOnline()) {
                        live.put(uuid.toString(), StatsReader.read(player, now).values());
                    }
                }
                return live;
            });
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING,
                    "Could not read live leaderboard values; using cached snapshots", e);
            return Map.of();
        }
    }

    private static Object presentationValue(StatsRules.Metric metric, StatsRules.Values values) {
        double value = values.value(metric.id());
        return switch (metric.kind()) {
            case "decimal", "distance" -> StatsRules.roundKd(value);
            default -> Math.round(value);
        };
    }

    private static Map<String, Object> statsBody(StatsSnapshot snapshot) {
        StatsRules.Values values = snapshot == null
                ? new StatsRules.Values(0, 0, 0, 0, 0, 0, 0, 0)
                : snapshot.values();
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("kills", values.kills());
        stats.put("deaths", values.deaths());
        stats.put("kd", StatsRules.roundKd(values.kd()));
        stats.put("mobKills", values.mobKills());
        stats.put("distanceCm", values.distanceCm());
        stats.put("distanceBlocks", StatsRules.roundKd(values.distanceCm() / 100.0));
        stats.put("blocksMined", values.blocksMined());
        stats.put("itemsUsed", values.itemsUsed());
        stats.put("itemsPickedUp", values.itemsPickedUp());
        stats.put("advancementsCompleted", snapshot == null ? 0 : snapshot.advancementsCompleted());
        stats.put("advancementsTotal", snapshot == null ? 0 : snapshot.advancementsTotal());
        return stats;
    }

    private static Map<String, Object> positionBody(StatsSnapshot snapshot) {
        Map<String, Object> position = new LinkedHashMap<>();
        position.put("world", snapshot.world());
        position.put("x", snapshot.x());
        position.put("y", snapshot.y());
        position.put("z", snapshot.z());
        position.put("yaw", snapshot.yaw());
        position.put("pitch", snapshot.pitch());
        return position;
    }

    private static Map<String, Object> spawnBody(StatsSnapshot snapshot) {
        Map<String, Object> spawn = new LinkedHashMap<>();
        spawn.put("world", snapshot.spawnWorld());
        spawn.put("x", snapshot.spawnX());
        spawn.put("y", snapshot.spawnY());
        spawn.put("z", snapshot.spawnZ());
        return spawn;
    }

    private static List<Map<String, Object>> advancementsBody(StatsSnapshot snapshot) {
        List<Map<String, Object>> advancements = new ArrayList<>();
        for (StatsSnapshot.AdvancementEntry entry : snapshot.advancements()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("key", entry.key());
            item.put("title", entry.title());
            item.put("description", entry.description());
            item.put("icon", entry.icon());
            item.put("frame", entry.frame());
            if (entry.firstSeen() > 0) {
                item.put("firstSeen", entry.firstSeen());
            }
            advancements.add(item);
        }
        return advancements;
    }

    private Map<String, Object> queuedBody(String uuid) {
        boolean resetStats = false;
        boolean resetAdvancements = false;
        for (PendingActionService.PendingAction action : pending.listPending(uuid)) {
            if ("stats.reset".equals(action.action())) {
                resetStats = true;
            } else if ("advancements.reset".equals(action.action())) {
                resetAdvancements = true;
            }
        }
        Map<String, Object> queued = new LinkedHashMap<>();
        queued.put("resetStats", resetStats);
        queued.put("resetAdvancements", resetAdvancements);
        return queued;
    }

    private static List<Map<String, Object>> metricsBody() {
        List<Map<String, Object>> metrics = new ArrayList<>();
        for (StatsRules.Metric metric : StatsRules.METRICS) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("id", metric.id());
            entry.put("label", metric.label());
            entry.put("kind", metric.kind());
            metrics.add(entry);
        }
        return metrics;
    }

    private PlayerDirectory.PlayerSummary requireTarget(String rawUuid) {
        if (!PlayerDirectory.isUuid(rawUuid)) {
            throw ApiException.notFound("Player not found.");
        }
        return players.findByUuid(rawUuid)
                .orElseThrow(() -> ApiException.notFound("Player not found."));
    }

    /**
     * Daily playtime history for a player, derived from recorded join/leave
     * sessions (see PlayerDirectory.playtimeHistory). Requires the stats
     * permission like every other stats read.
     */
    public Map<String, Object> playtimeHistory(SessionContext actor, String rawTargetUuid, int days) {
        requirePermission(actor, Permissions.STATS_VIEW);
        PlayerDirectory.PlayerSummary target = requireTarget(rawTargetUuid);
        List<PlayerDirectory.PlaytimeDay> history = players.playtimeHistory(target.uuid(), days);
        long total = 0;
        for (PlayerDirectory.PlaytimeDay entry : history) {
            total += entry.seconds();
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("days", history);
        body.put("totalSeconds", total);
        return body;
    }

    private static void requirePermission(SessionContext actor, String permission) {
        if (!Permissions.can(actor.account(), permission)) {
            throw ApiException.forbidden("permission_denied", "Your account cannot do that.");
        }
    }

    private <T> T callOnMainThread(String action, Supplier<T> supplier) {
        if (Bukkit.isPrimaryThread()) {
            try {
                return supplier.get();
            } catch (ApiException e) {
                throw e;
            } catch (RuntimeException e) {
                plugin.getLogger().log(Level.WARNING, "Stats read failed (" + action + ")", e);
                throw new ApiException(500, "stats_failed", "The server could not read those statistics.");
            }
        }
        CompletableFuture<T> completed = new CompletableFuture<>();
        try {
            Bukkit.getScheduler().runTask(plugin, () -> {
                try {
                    completed.complete(supplier.get());
                } catch (Throwable throwable) {
                    completed.completeExceptionally(throwable);
                }
            });
        } catch (RuntimeException e) {
            throw new ApiException(503, "server_unavailable", "The server is shutting down. Try again later.");
        }
        try {
            return completed.get(10, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            throw new ApiException(503, "server_busy", "The server did not respond in time. Try again.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(503, "server_busy", "The request was interrupted.");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof ApiException apiException) {
                throw apiException;
            }
            plugin.getLogger().log(Level.WARNING, "Stats read failed (" + action + ")", cause);
            throw new ApiException(500, "stats_failed", "The server could not read those statistics.");
        }
    }
}
