package dev.aloramia.playermanager.stats;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Pure statistics math, leaderboard metrics and ranking rules. Kept free of
 * Bukkit so it can be unit tested directly.
 */
public final class StatsRules {

    public record Metric(String id, String label, String kind) {
    }

    public static final String DEFAULT_METRIC = "kills";
    public static final int DEFAULT_LIMIT = 25;
    public static final int MAX_LIMIT = 100;

    public static final List<Metric> METRICS = List.of(
            new Metric("kills", "Player kills", "number"),
            new Metric("kd", "K/D ratio", "decimal"),
            new Metric("mob_kills", "Mobs killed", "number"),
            new Metric("deaths", "Deaths", "number"),
            new Metric("blocks_mined", "Blocks mined", "number"),
            new Metric("distance", "Distance travelled", "distance"),
            new Metric("items_used", "Items used", "number"),
            new Metric("items_picked_up", "Items picked up", "number"),
            new Metric("advancements", "Advancements completed", "number")
    );

    public record Values(
            long kills,
            long deaths,
            long mobKills,
            long distanceCm,
            long blocksMined,
            long itemsUsed,
            long itemsPickedUp,
            long advancements
    ) {

        public double kd() {
            if (deaths <= 0) {
                return (double) kills;
            }
            return (double) kills / (double) deaths;
        }

        public double value(String metricId) {
            return switch (metricId) {
                case "kills" -> kills;
                case "kd" -> kd();
                case "mob_kills" -> mobKills;
                case "deaths" -> deaths;
                case "blocks_mined" -> blocksMined;
                case "distance" -> distanceCm / 100.0;
                case "items_used" -> itemsUsed;
                case "items_picked_up" -> itemsPickedUp;
                case "advancements" -> advancements;
                default -> throw new IllegalArgumentException("Unknown metric: " + metricId);
            };
        }
    }

    public record Candidate(String uuid, String name, boolean online, Values values) {
    }

    private StatsRules() {
    }

    public static Metric metric(String rawId) {
        String id = rawId == null ? "" : rawId.trim().toLowerCase(Locale.ROOT);
        if (id.isEmpty()) {
            id = DEFAULT_METRIC;
        }
        for (Metric metric : METRICS) {
            if (metric.id().equals(id)) {
                return metric;
            }
        }
        return null;
    }

    public static double roundKd(double value) {
        if (!Double.isFinite(value)) {
            return 0.0;
        }
        return Math.round(value * 100.0) / 100.0;
    }

    public static List<Candidate> rank(String metricId, Collection<Candidate> candidates, int limit) {
        Metric metric = metric(metricId);
        if (metric == null) {
            throw new IllegalArgumentException("Unknown metric: " + metricId);
        }
        String id = metric.id();
        Comparator<Candidate> order = (left, right) -> {
            int compared = Double.compare(
                    right.values().value(id),
                    left.values().value(id));
            if (compared != 0) {
                return compared;
            }
            if ("kd".equals(id)) {
                compared = Long.compare(right.values().kills(), left.values().kills());
                if (compared != 0) {
                    return compared;
                }
                compared = Long.compare(left.values().deaths(), right.values().deaths());
                if (compared != 0) {
                    return compared;
                }
            }
            compared = left.name().compareToIgnoreCase(right.name());
            if (compared != 0) {
                return compared;
            }
            return left.uuid().compareTo(right.uuid());
        };

        int safeLimit = Math.max(1, Math.min(limit, MAX_LIMIT));
        List<Candidate> filtered = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Candidate candidate : candidates) {
            if (candidate == null) {
                continue;
            }
            String key = candidate.uuid() == null ? "" : candidate.uuid().toLowerCase(Locale.ROOT);
            if (!seen.add(key)) {
                continue;
            }
            if (candidate.values().value(id) <= 0.0) {
                continue;
            }
            filtered.add(candidate);
        }
        filtered.sort(order);
        if (filtered.size() > safeLimit) {
            return List.copyOf(filtered.subList(0, safeLimit));
        }
        return List.copyOf(filtered);
    }
}
