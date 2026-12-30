package dev.aloramia.playermanager.stats;

import dev.aloramia.playermanager.inventory.ItemCodec;
import io.papermc.paper.advancement.AdvancementDisplay;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Statistic;
import org.bukkit.World;
import org.bukkit.advancement.Advancement;
import org.bukkit.advancement.AdvancementProgress;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Iterator;

/**
 * Reads Paper statistics, position and advancements on the main thread. All
 * material/entity lists are cached once and legacy materials are skipped so
 * Paper's data fixer is never triggered.
 */
public final class StatsReader {

    private record AdvancementResult(List<StatsSnapshot.AdvancementEntry> completed, int total) {
    }

    private static volatile List<Material> blockMaterials;
    private static volatile List<Material> itemMaterials;
    private static volatile List<EntityType> entityTypes;
    private static volatile List<Statistic> distanceStatistics;

    private StatsReader() {
    }

    public static StatsSnapshot read(Player player, long capturedAt) {
        Location location = player.getLocation();
        World world = location.getWorld();
        Location spawn = world == null ? null : world.getSpawnLocation();
        String worldName = world == null ? null : world.getName();
        String spawnWorld = spawn == null || spawn.getWorld() == null
                ? worldName : spawn.getWorld().getName();

        long kills = untyped(player, Statistic.PLAYER_KILLS);
        long deaths = untyped(player, Statistic.DEATHS);
        long distance = 0;
        for (Statistic statistic : distanceStatistics()) {
            distance += untyped(player, statistic);
        }

        long blocksMined = 0;
        for (Material material : blockMaterials()) {
            blocksMined += typed(player, Statistic.MINE_BLOCK, material);
        }

        long itemsUsed = 0;
        long itemsPickedUp = 0;
        for (Material material : itemMaterials()) {
            itemsUsed += typed(player, Statistic.USE_ITEM, material);
            itemsPickedUp += typed(player, Statistic.PICKUP, material);
        }

        long mobKills = 0;
        for (EntityType type : entityTypes()) {
            if (type == EntityType.PLAYER) {
                continue;
            }
            mobKills += typed(player, Statistic.KILL_ENTITY, type);
        }

        AdvancementResult advancementResult = readAdvancements(player);
        return new StatsSnapshot(
                player.getUniqueId().toString(),
                capturedAt,
                worldName,
                location.getX(),
                location.getY(),
                location.getZ(),
                location.getYaw(),
                location.getPitch(),
                spawnWorld,
                spawn == null ? 0.0 : spawn.getX(),
                spawn == null ? 0.0 : spawn.getY(),
                spawn == null ? 0.0 : spawn.getZ(),
                kills,
                deaths,
                mobKills,
                blocksMined,
                distance,
                itemsUsed,
                itemsPickedUp,
                advancementResult.completed().size(),
                advancementResult.total(),
                advancementResult.completed());
    }

    private static AdvancementResult readAdvancements(Player player) {
        Map<String, StatsSnapshot.AdvancementEntry> completed = new LinkedHashMap<>();
        int total = 0;
        try {
            Iterator<Advancement> iterator = Bukkit.advancementIterator();
            while (iterator.hasNext()) {
                Advancement advancement;
                try {
                    advancement = iterator.next();
                } catch (RuntimeException ignored) {
                    continue;
                }
                if (advancement == null) {
                    continue;
                }
                AdvancementDisplay display;
                try {
                    display = advancement.getDisplay();
                } catch (RuntimeException ignored) {
                    continue;
                }
                if (display == null) {
                    continue;
                }
                total++;
                AdvancementProgress progress;
                try {
                    progress = player.getAdvancementProgress(advancement);
                    if (!progress.isDone()) {
                        continue;
                    }
                } catch (RuntimeException ignored) {
                    continue;
                }
                String key = advancement.getKey().toString();
                String title = componentText(display.title());
                if (title.isBlank()) {
                    title = componentText(advancement.displayName());
                }
                if (title.isBlank()) {
                    title = key;
                }
                String description = componentText(display.description());
                String icon = "";
                try {
                    ItemStack stack = display.icon();
                    if (stack != null) {
                        icon = ItemCodec.iconFile(stack);
                    }
                } catch (RuntimeException ignored) {
                    // Keep the advancement without an icon if the item is unusual.
                }
                String frame = display.frame() == null ? "TASK" : display.frame().name();
                completed.put(key, new StatsSnapshot.AdvancementEntry(
                        key, title, description, icon, frame, 0L));
            }
        } catch (RuntimeException ignored) {
            // Advancements are best-effort; keep whatever was collected.
        }

        List<StatsSnapshot.AdvancementEntry> entries = new ArrayList<>(completed.values());
        entries.sort(Comparator
                .comparing(StatsSnapshot.AdvancementEntry::title, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(StatsSnapshot.AdvancementEntry::key));
        return new AdvancementResult(List.copyOf(entries), total);
    }

    private static String componentText(Component component) {
        if (component == null) {
            return "";
        }
        return PlainTextComponentSerializer.plainText().serialize(component).trim();
    }

    private static long untyped(Player player, Statistic statistic) {
        try {
            return player.getStatistic(statistic);
        } catch (IllegalArgumentException ignored) {
            return 0;
        }
    }

    private static long typed(Player player, Statistic statistic, Material material) {
        try {
            return player.getStatistic(statistic, material);
        } catch (IllegalArgumentException ignored) {
            return 0;
        }
    }

    private static long typed(Player player, Statistic statistic, EntityType entityType) {
        try {
            return player.getStatistic(statistic, entityType);
        } catch (IllegalArgumentException ignored) {
            return 0;
        }
    }

    public static List<Material> blockMaterials() {
        List<Material> cached = blockMaterials;
        if (cached == null) {
            List<Material> values = new ArrayList<>();
            for (Material material : Material.values()) {
                if (!material.isLegacy() && material.isBlock()) {
                    values.add(material);
                }
            }
            cached = List.copyOf(values);
            blockMaterials = cached;
        }
        return cached;
    }

    public static List<Material> itemMaterials() {
        List<Material> cached = itemMaterials;
        if (cached == null) {
            List<Material> values = new ArrayList<>();
            for (Material material : Material.values()) {
                // Legacy materials trigger Paper's data fixer and are not
                // valid statistic keys; skip them before probing isItem().
                if (!material.isLegacy() && material.isItem()) {
                    values.add(material);
                }
            }
            cached = List.copyOf(values);
            itemMaterials = cached;
        }
        return cached;
    }

    public static List<EntityType> entityTypes() {
        List<EntityType> cached = entityTypes;
        if (cached == null) {
            List<EntityType> values = new ArrayList<>();
            for (EntityType type : EntityType.values()) {
                if (type != null) {
                    values.add(type);
                }
            }
            cached = List.copyOf(values);
            entityTypes = cached;
        }
        return cached;
    }

    public static List<Statistic> distanceStatistics() {
        List<Statistic> cached = distanceStatistics;
        if (cached == null) {
            List<Statistic> values = new ArrayList<>();
            for (Statistic statistic : Statistic.values()) {
                if (statistic.getType() == Statistic.Type.UNTYPED
                        && statistic.name().endsWith("_ONE_CM")) {
                    values.add(statistic);
                }
            }
            cached = List.copyOf(values);
            distanceStatistics = cached;
        }
        return cached;
    }
}
