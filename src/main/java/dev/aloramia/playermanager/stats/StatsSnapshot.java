package dev.aloramia.playermanager.stats;

import java.util.List;

/**
 * A point-in-time view of a player's Paper statistics and advancements.
 * Snapshots are always read through the Paper API while the player is on the
 * main thread; nothing here touches player data files.
 */
public record StatsSnapshot(
        String uuid,
        long capturedAt,
        String world,
        double x,
        double y,
        double z,
        float yaw,
        float pitch,
        String spawnWorld,
        double spawnX,
        double spawnY,
        double spawnZ,
        long kills,
        long deaths,
        long mobKills,
        long blocksMined,
        long distanceCm,
        long itemsUsed,
        long itemsPickedUp,
        int advancementsCompleted,
        int advancementsTotal,
        List<AdvancementEntry> advancements
) {

    public record AdvancementEntry(
            String key,
            String title,
            String description,
            String icon,
            String frame,
            long firstSeen
    ) {
    }

    public StatsSnapshot {
        advancements = advancements == null ? List.of() : List.copyOf(advancements);
    }

    public StatsRules.Values values() {
        return new StatsRules.Values(
                kills,
                deaths,
                mobKills,
                distanceCm,
                blocksMined,
                itemsUsed,
                itemsPickedUp,
                advancementsCompleted);
    }

    public StatsSnapshot withAdvancements(List<AdvancementEntry> entries) {
        return new StatsSnapshot(
                uuid, capturedAt, world, x, y, z, yaw, pitch,
                spawnWorld, spawnX, spawnY, spawnZ,
                kills, deaths, mobKills, blocksMined, distanceCm, itemsUsed, itemsPickedUp,
                advancementsCompleted, advancementsTotal, entries);
    }
}
