package dev.aloramia.playermanager.actions;

import dev.aloramia.playermanager.PlayerManagerPlugin;
import dev.aloramia.playermanager.auth.Account;
import dev.aloramia.playermanager.auth.SessionContext;
import dev.aloramia.playermanager.inventory.InventoryRules;
import dev.aloramia.playermanager.inventory.InventoryService;
import dev.aloramia.playermanager.inventory.ItemCodec;
import dev.aloramia.playermanager.moderation.AuditService;
import dev.aloramia.playermanager.moderation.Permissions;
import dev.aloramia.playermanager.player.PlayerDirectory;
import dev.aloramia.playermanager.stats.StatsReader;
import dev.aloramia.playermanager.stats.StatsService;
import dev.aloramia.playermanager.web.ApiException;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Statistic;
import org.bukkit.World;
import org.bukkit.advancement.Advancement;
import org.bukkit.advancement.AdvancementProgress;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ArmorMeta;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.meta.trim.TrimMaterial;
import org.bukkit.inventory.meta.trim.TrimPattern;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Level;

/**
 * Player actions. Online players are edited on the main thread right away;
 * safe actions for offline players are stored and replayed on their next join.
 */
public final class ActionService {

    public record ActionOutcome(boolean queued, String action, String summary, Long pendingId, Long backupId) {
    }

    public record PendingView(
            long id,
            String action,
            String summary,
            Map<String, Object> payload,
            String actorName,
            long createdAt
    ) {
    }

    public record ContextResult(
            boolean online,
            List<PendingView> pending,
            List<String> worlds,
            List<String> effects,
            Map<String, Object> live
    ) {
    }

    private record ContextSnapshot(List<String> worlds, List<String> effects, Map<String, Object> live) {
    }

    private final PlayerManagerPlugin plugin;
    private final PlayerDirectory players;
    private final AuditService audit;
    private final PendingActionService pending;
    private final PlayerBackupService backups;
    private final InventoryService inventory;
    private final StatsService stats;
    private final Consumer<UUID> onPlayerChange;

    public ActionService(PlayerManagerPlugin plugin,
                         PlayerDirectory players,
                         AuditService audit,
                         PendingActionService pending,
                         PlayerBackupService backups,
                         InventoryService inventory,
                         StatsService stats,
                         Consumer<UUID> onPlayerChange) {
        this.plugin = plugin;
        this.players = players;
        this.audit = audit;
        this.pending = pending;
        this.backups = backups;
        this.inventory = inventory;
        this.stats = stats;
        this.onPlayerChange = onPlayerChange;
    }

    // ------------------------------------------------------------- operations

    public ActionOutcome sendMessage(SessionContext actor, String targetUuid, String message) {
        requirePermission(actor, Permissions.ACTION_MESSAGE);
        Map<String, Object> payload = ActionRules.message(message);
        return submit(actor, requireTarget(targetUuid), "message", payload, false);
    }

    public ActionOutcome teleport(SessionContext actor, String targetUuid, String mode, String world,
                                  Double x, Double y, Double z, Float yaw, Float pitch) {
        requirePermission(actor, Permissions.ACTION_TELEPORT);
        Map<String, Object> payload = ActionRules.teleport(mode, world, x, y, z, yaw, pitch);
        return submit(actor, requireTarget(targetUuid), "teleport", payload, false);
    }

    public ActionOutcome gamemode(SessionContext actor, String targetUuid, String mode) {
        requirePermission(actor, Permissions.ACTION_GAMEMODE);
        Map<String, Object> payload = ActionRules.gamemode(mode);
        return submit(actor, requireTarget(targetUuid), "gamemode", payload, false);
    }

    public ActionOutcome kill(SessionContext actor, String targetUuid) {
        requirePermission(actor, Permissions.ACTION_KILL);
        return submit(actor, requireTarget(targetUuid), "kill", ActionRules.empty(), false);
    }

    public ActionOutcome heal(SessionContext actor, String targetUuid) {
        requirePermission(actor, Permissions.ACTION_HEAL);
        return submit(actor, requireTarget(targetUuid), "heal", ActionRules.empty(), false);
    }

    public ActionOutcome feed(SessionContext actor, String targetUuid) {
        requirePermission(actor, Permissions.ACTION_FEED);
        return submit(actor, requireTarget(targetUuid), "feed", ActionRules.empty(), false);
    }

    public ActionOutcome give(SessionContext actor, String targetUuid, String item, Integer amount) {
        requirePermission(actor, Permissions.ACTION_GIVE);
        Map<String, Object> payload = ActionRules.give(item, amount, ActionService::resolveItemKey);
        return submit(actor, requireTarget(targetUuid), "give", payload, false);
    }

    public ActionOutcome addEffect(SessionContext actor, String targetUuid, String effect,
                                   Integer durationSeconds, Integer amplifier, Boolean ambient, Boolean particles) {
        requirePermission(actor, Permissions.ACTION_EFFECTS);
        Map<String, Object> payload = ActionRules.effect(effect, durationSeconds, amplifier, ambient, particles,
                ActionService::resolveEffectKey);
        return submit(actor, requireTarget(targetUuid), "effects.add", payload, false);
    }

    public ActionOutcome clearEffects(SessionContext actor, String targetUuid) {
        requirePermission(actor, Permissions.ACTION_EFFECTS);
        return submit(actor, requireTarget(targetUuid), "effects.clear", ActionRules.empty(), false);
    }

    public ActionOutcome vitals(SessionContext actor, String targetUuid, Double health, Integer food, Integer xpLevel) {
        requirePermission(actor, Permissions.ACTION_VITALS);
        Map<String, Object> payload = ActionRules.vitals(health, food, xpLevel);
        return submit(actor, requireTarget(targetUuid), "vitals", payload, false);
    }

    public ActionOutcome clearInventory(SessionContext actor, String targetUuid) {
        requirePermission(actor, Permissions.ACTION_INVENTORY);
        return submit(actor, requireTarget(targetUuid), "inventory.clear", ActionRules.empty(), false);
    }

    public ActionOutcome wipe(SessionContext actor, String targetUuid, String confirmName) {
        requirePermission(actor, Permissions.ACTION_WIPE);
        PlayerDirectory.PlayerSummary target = requireTarget(targetUuid);
        ActionRules.confirmWipe(confirmName, target.name());
        return submit(actor, target, "wipe", ActionRules.empty(), true);
    }

    public ActionOutcome resetStats(SessionContext actor, String targetUuid) {
        requirePermission(actor, Permissions.ACTION_STATS_RESET);
        return submit(actor, requireTarget(targetUuid), "stats.reset", ActionRules.empty(), true);
    }

    public ActionOutcome resetAdvancements(SessionContext actor, String targetUuid) {
        requirePermission(actor, Permissions.ACTION_ADVANCEMENTS_RESET);
        return submit(actor, requireTarget(targetUuid), "advancements.reset", ActionRules.empty(), true);
    }

    public Map<String, Object> inventoryContext(SessionContext actor, String rawTargetUuid) {
        requirePermission(actor, Permissions.INVENTORY_VIEW);
        return inventory.view(requireTarget(rawTargetUuid));
    }

    public ActionOutcome setInventorySlot(SessionContext actor, String targetUuid, String tab, int slot,
                                          String material, Integer amount, Map<String, Integer> enchantments,
                                          String trimPattern, String trimMaterial) {
        requirePermission(actor, Permissions.INVENTORY_EDIT);
        PlayerDirectory.PlayerSummary target = requireTarget(targetUuid);
        Map<String, Object> payload = callOnMainThread("validate inventory item", () ->
                InventoryRules.setSlot(tab, slot, material, amount, enchantments, trimPattern, trimMaterial,
                        inventoryResolvers()));
        return submit(actor, target, "inventory.slot.set", payload, false);
    }

    public ActionOutcome clearInventorySlot(SessionContext actor, String targetUuid, String tab, int slot) {
        requirePermission(actor, Permissions.INVENTORY_EDIT);
        PlayerDirectory.PlayerSummary target = requireTarget(targetUuid);
        Map<String, Object> payload = InventoryRules.slotRef(tab, slot);
        return submit(actor, target, "inventory.slot.clear", payload, false);
    }

    public ActionOutcome clearInventoryTab(SessionContext actor, String targetUuid, String tab) {
        requirePermission(actor, Permissions.INVENTORY_EDIT);
        PlayerDirectory.PlayerSummary target = requireTarget(targetUuid);
        Map<String, Object> payload = InventoryRules.clearTab(tab);
        return submit(actor, target, "inventory.tab.clear", payload, false);
    }

    public ActionOutcome editInventoryEnchantments(SessionContext actor, String targetUuid, String tab, int slot,
                                                    Map<String, Integer> enchantments) {
        requirePermission(actor, Permissions.INVENTORY_EDIT);
        PlayerDirectory.PlayerSummary target = requireTarget(targetUuid);
        Map<String, Object> payload = callOnMainThread("validate enchantments", () ->
                InventoryRules.enchant(tab, slot, enchantments, ActionService::resolveEnchantmentKey));
        return submit(actor, target, "inventory.enchant", payload, false);
    }

    public ActionOutcome editInventoryTrim(SessionContext actor, String targetUuid, String tab, int slot,
                                           String pattern, String material) {
        requirePermission(actor, Permissions.INVENTORY_EDIT);
        PlayerDirectory.PlayerSummary target = requireTarget(targetUuid);
        Map<String, Object> payload = callOnMainThread("validate armor trim", () ->
                InventoryRules.trim(tab, slot, pattern, material,
                        ActionService::resolveTrimPatternKey, ActionService::resolveTrimMaterialKey));
        return submit(actor, target, "inventory.trim", payload, false);
    }

    public ActionOutcome replaceInventoryItems(SessionContext actor, String targetUuid, String from, String to,
                                               List<String> tabs) {
        requirePermission(actor, Permissions.INVENTORY_EDIT);
        PlayerDirectory.PlayerSummary target = requireTarget(targetUuid);
        Map<String, Object> payload = callOnMainThread("validate item replace", () ->
                InventoryRules.replace(from, to, tabs, inventoryResolvers()));
        return submit(actor, target, "inventory.replace", payload, false);
    }

    public ContextResult context(SessionContext actor, String rawTargetUuid) {
        requirePermission(actor, Permissions.VIEW);
        PlayerDirectory.PlayerSummary target = requireTarget(rawTargetUuid);
        List<PendingView> pendingViews = pending.listPending(target.uuid()).stream()
                .map(row -> new PendingView(
                        row.id(),
                        row.action(),
                        ActionRules.describe(row.action(), row.payload()),
                        publicPayload(row.payload()),
                        row.actorName(),
                        row.createdAt()))
                .toList();
        ContextSnapshot snapshot = callOnMainThread("action context", () -> {
            List<String> worlds = Bukkit.getWorlds().stream()
                    .map(World::getName)
                    .sorted()
                    .toList();
            List<String> effects = new ArrayList<>();
            for (PotionEffectType type : Registry.EFFECT) {
                effects.add(type.getKey().toString());
            }
            effects.sort(Comparator.naturalOrder());
            Map<String, Object> live = null;
            Player online = Bukkit.getPlayer(UUID.fromString(target.uuid()));
            if (online != null) {
                live = new LinkedHashMap<>();
                live.put("health", online.getHealth());
                live.put("maxHealth", maxHealth(online));
                live.put("food", online.getFoodLevel());
                live.put("saturation", online.getSaturation());
                live.put("xpLevel", online.getLevel());
                live.put("xpProgress", online.getExp());
                live.put("gameMode", online.getGameMode().name());
                Location location = online.getLocation();
                live.put("world", location.getWorld() == null ? null : location.getWorld().getName());
                live.put("x", location.getX());
                live.put("y", location.getY());
                live.put("z", location.getZ());
                List<Map<String, Object>> activeEffects = new ArrayList<>();
                for (PotionEffect effect : online.getActivePotionEffects()) {
                    Map<String, Object> entry = new LinkedHashMap<>();
                    entry.put("effect", effect.getType().getKey().toString());
                    entry.put("amplifier", effect.getAmplifier());
                    entry.put("duration", effect.getDuration());
                    activeEffects.add(entry);
                }
                live.put("effects", activeEffects);
            }
            return new ContextSnapshot(worlds, effects, live);
        });
        return new ContextResult(target.online(), pendingViews, snapshot.worlds(), snapshot.effects(), snapshot.live());
    }

    public void cancelPending(SessionContext actor, long pendingId) {
        PendingActionService.PendingAction item = pending.find(pendingId)
                .orElseThrow(() -> ApiException.notFound("Queued action not found."));
        requirePermission(actor, ActionRules.permissionFor(item.action()));
        if (!item.isPending()) {
            throw ApiException.conflict("action_not_pending",
                    "That queued action has already been " + item.status().toLowerCase() + ".");
        }
        long now = System.currentTimeMillis();
        if (!pending.markCancelled(pendingId, now)) {
            throw ApiException.conflict("action_not_pending", "That queued action was already handled.");
        }
        Long backupId = longValue(item.payload().get("_backupId"));
        if (backupId != null) {
            backups.cancel(backupId);
        }
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("pendingId", pendingId);
        detail.put("action", item.action());
        audit.record(actor.account().id(), staffName(actor), "action.pending.cancel",
                item.targetUuid(), item.targetName(), detail);
        onPlayerChange.accept(UUID.fromString(item.targetUuid()));
    }

    /**
     * Replays queued actions in the order they were requested. Runs on the
     * main thread one tick after the player joins.
     */
    public void applyPending(Player player) {
        if (!Bukkit.isPrimaryThread()) {
            try {
                Bukkit.getScheduler().runTask(plugin, () -> applyPending(player));
            } catch (RuntimeException ignored) {
                // Server is shutting down.
            }
            return;
        }
        UUID uuid = player.getUniqueId();
        List<PendingActionService.PendingAction> queued = pending.listPending(uuid.toString());
        if (queued.isEmpty()) {
            return;
        }
        for (PendingActionService.PendingAction item : queued) {
            if (!player.isOnline()) {
                break;
            }
            Map<String, Object> payload = new LinkedHashMap<>(item.payload());
            long now = System.currentTimeMillis();
            try {
                Long backupId = longValue(payload.get("_backupId"));
                if (backupId != null) {
                    backups.attachSnapshot(backupId, player);
                }
                applyToPlayer(player, item.action(), payload, item.actorName());
                pending.markApplied(item.id(), now);
            } catch (Throwable throwable) {
                String error = throwable.getMessage() == null
                        ? throwable.getClass().getSimpleName() : throwable.getMessage();
                plugin.getLogger().log(Level.WARNING,
                        "Queued action '" + item.action() + "' failed for " + player.getName() + ": " + error, throwable);
                pending.markFailed(item.id(), now, error);
            }
        }
        onPlayerChange.accept(uuid);
    }

    // --------------------------------------------------------------- internals

    private ActionOutcome submit(SessionContext actor, PlayerDirectory.PlayerSummary target, String action,
                                 Map<String, Object> payload, boolean needsBackup) {
        String actorName = staffName(actor);
        UUID uuid = UUID.fromString(target.uuid());
        String summary = ActionRules.describe(action, payload);
        Map<String, Object> stored = new LinkedHashMap<>(payload);

        if (target.online()) {
            AtomicReference<Long> backupRef = new AtomicReference<>();
            runOnMainThread("action " + action, () -> {
                Player online = Bukkit.getPlayer(uuid);
                if (online == null) {
                    throw ApiException.conflict("player_not_online", target.name() + " left before the action landed.");
                }
                if (needsBackup) {
                    long backupId = backups.captureNow(online, action, actorName, System.currentTimeMillis());
                    stored.put("_backupId", backupId);
                    backupRef.set(backupId);
                }
                applyToPlayer(online, action, stored, actorName);
            });
            audit.record(actor.account().id(), actorName, ActionRules.auditAction(action),
                    target.uuid(), target.name(), auditDetail(stored, false, null, backupRef.get()));
            onPlayerChange.accept(uuid);
            return new ActionOutcome(false, action, summary, null, backupRef.get());
        }

        if (!ActionRules.eligibleOffline(action)) {
            throw ApiException.conflict("player_not_online", target.name() + " must be online for that action.");
        }
        if (payload.get("world") instanceof String worldName) {
            Boolean exists = callOnMainThread("validate world", () -> Bukkit.getWorld(worldName) != null);
            if (!Boolean.TRUE.equals(exists)) {
                throw ApiException.badRequest("World '" + worldName + "' does not exist.");
            }
        }

        Long backupId = null;
        if (needsBackup) {
            backupId = backups.createPlaceholder(target.uuid(), target.name(), action,
                    actorName, System.currentTimeMillis()).id();
            stored.put("_backupId", backupId);
        }
        PendingActionService.PendingAction queued = pending.enqueue(target.uuid(), target.name(), action, stored,
                actor.account().id(), actorName, System.currentTimeMillis());
        audit.record(actor.account().id(), actorName, ActionRules.auditAction(action),
                target.uuid(), target.name(), auditDetail(stored, true, queued.id(), backupId));
        onPlayerChange.accept(uuid);
        return new ActionOutcome(true, action, summary, queued.id(), backupId);
    }

    private void applyToPlayer(Player player, String action, Map<String, Object> payload, String actorName) {
        switch (action) {
            case "message" -> player.sendMessage(Component.text(
                    "Message from " + actorName + ": " + ActionRules.stringValue(payload.get("message")),
                    NamedTextColor.AQUA));
            case "teleport" -> player.teleport(resolveTeleport(player, payload));
            case "gamemode" -> player.setGameMode(GameMode.valueOf(ActionRules.stringValue(payload.get("gamemode"))));
            case "kill" -> player.setHealth(0.0);
            case "heal" -> {
                player.setFireTicks(0);
                player.setHealth(maxHealth(player));
            }
            case "feed" -> {
                player.setFoodLevel(20);
                player.setSaturation(20f);
                player.setExhaustion(0f);
            }
            case "give" -> giveItem(player, payload);
            case "effects.add" -> addPotionEffect(player, payload);
            case "effects.clear" -> player.clearActivePotionEffects();
            case "vitals" -> applyVitals(player, payload);
            case "inventory.clear", "inventory.slot.set", "inventory.slot.clear", "inventory.tab.clear",
                 "inventory.enchant", "inventory.trim", "inventory.replace" ->
                    inventory.applyToPlayer(player, action, payload);
            case "stats.reset" -> {
                resetStatistics(player);
                stats.capture(player);
            }
            case "advancements.reset" -> {
                resetAdvancements(player);
                stats.capture(player);
            }
            case "wipe" -> {
                wipePlayer(player);
                stats.capture(player);
            }
            default -> throw new IllegalStateException("Unknown action: " + action);
        }
    }

    private static Location resolveTeleport(Player player, Map<String, Object> payload) {
        String mode = ActionRules.stringValue(payload.get("mode"));
        World world = resolveWorld(player, payload);
        if ("spawn".equals(mode)) {
            Location spawn = world.getSpawnLocation().clone();
            spawn.setYaw(player.getLocation().getYaw());
            spawn.setPitch(player.getLocation().getPitch());
            return spawn;
        }
        Location current = player.getLocation();
        double x = ActionRules.doubleValue(payload.get("x"), current.getX());
        double y = ActionRules.doubleValue(payload.get("y"), current.getY());
        double z = ActionRules.doubleValue(payload.get("z"), current.getZ());
        float yaw = payload.get("yaw") == null
                ? current.getYaw() : (float) ActionRules.doubleValue(payload.get("yaw"), current.getYaw());
        float pitch = payload.get("pitch") == null
                ? current.getPitch() : (float) ActionRules.doubleValue(payload.get("pitch"), current.getPitch());
        return new Location(world, x, y, z, yaw, pitch);
    }

    private static World resolveWorld(Player player, Map<String, Object> payload) {
        String worldName = ActionRules.stringValue(payload.get("world"));
        if (worldName.isEmpty()) {
            return player.getWorld();
        }
        World world = Bukkit.getWorld(worldName);
        if (world == null) {
            throw ApiException.badRequest("World '" + worldName + "' does not exist.");
        }
        return world;
    }

    private static void giveItem(Player player, Map<String, Object> payload) {
        Material material = Material.matchMaterial(ActionRules.stringValue(payload.get("item")), false);
        if (material == null || !material.isItem() || material.isAir()) {
            throw ApiException.badRequest("That item is not available on this server.");
        }
        int remaining = Math.max(1, ActionRules.intValue(payload.get("amount"), 1));
        int maxStack = Math.max(1, material.getMaxStackSize());
        while (remaining > 0) {
            int size = Math.min(remaining, maxStack);
            Map<Integer, ItemStack> leftovers = player.getInventory().addItem(new ItemStack(material, size));
            for (ItemStack leftover : leftovers.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), leftover);
            }
            remaining -= size;
        }
    }

    private static void addPotionEffect(Player player, Map<String, Object> payload) {
        NamespacedKey key = NamespacedKey.fromString(ActionRules.stringValue(payload.get("effect")));
        PotionEffectType type = key == null ? null : Registry.EFFECT.get(key);
        if (type == null) {
            throw ApiException.badRequest("That potion effect is not available on this server.");
        }
        int durationTicks = ActionRules.intValue(payload.get("durationSeconds"), 60) * 20;
        int amplifier = ActionRules.intValue(payload.get("amplifier"), 0);
        boolean ambient = Boolean.TRUE.equals(payload.get("ambient"));
        boolean particles = !Boolean.FALSE.equals(payload.get("particles"));
        player.addPotionEffect(new PotionEffect(type, durationTicks, amplifier, ambient, particles, true), true);
    }

    private static void applyVitals(Player player, Map<String, Object> payload) {
        if (payload.get("health") != null) {
            double requested = ActionRules.doubleValue(payload.get("health"), 20.0);
            double max = maxHealth(player);
            double health = Math.max(ActionRules.MIN_HEALTH, Math.min(requested, max));
            player.setHealth(health);
        }
        if (payload.get("food") != null) {
            player.setFoodLevel(Math.max(0, Math.min(20, ActionRules.intValue(payload.get("food"), 20))));
        }
        if (payload.get("xpLevel") != null) {
            int level = Math.max(0, ActionRules.intValue(payload.get("xpLevel"), 0));
            player.setLevel(level);
            player.setExp(0f);
            player.setTotalExperience(totalExperienceForLevel(level));
        }
    }

    private static void wipePlayer(Player player) {
        if (player.isDead()) {
            player.spigot().respawn();
        }
        player.closeInventory();
        player.getInventory().clear();
        player.getEnderChest().clear();
        player.clearActivePotionEffects();
        player.setFireTicks(0);
        player.setFallDistance(0f);
        player.setExp(0f);
        player.setLevel(0);
        player.setTotalExperience(0);
        player.setFoodLevel(20);
        player.setSaturation(5f);
        player.setExhaustion(0f);
        player.setHealth(maxHealth(player));
        resetStatistics(player);
        resetAdvancements(player);
        World overworld = Bukkit.getWorlds().stream()
                .filter(world -> world.getEnvironment() == World.Environment.NORMAL)
                .findFirst()
                .orElse(player.getWorld());
        player.teleport(overworld.getSpawnLocation().clone());
    }

    private static void resetStatistics(Player player) {
        for (Statistic statistic : Statistic.values()) {
            try {
                switch (statistic.getType()) {
                    case UNTYPED -> player.setStatistic(statistic, 0);
                    case BLOCK -> {
                        for (Material material : StatsReader.blockMaterials()) {
                            try {
                                player.setStatistic(statistic, material, 0);
                            } catch (IllegalArgumentException ignored) {
                                // Not every block is valid for every block statistic.
                            }
                        }
                    }
                    case ITEM -> {
                        for (Material material : StatsReader.itemMaterials()) {
                            try {
                                player.setStatistic(statistic, material, 0);
                            } catch (IllegalArgumentException ignored) {
                                // Not every item is valid for every item statistic.
                            }
                        }
                    }
                    case ENTITY -> {
                        for (EntityType entityType : StatsReader.entityTypes()) {
                            try {
                                player.setStatistic(statistic, entityType, 0);
                            } catch (IllegalArgumentException ignored) {
                                // Not every entity type is valid for every entity statistic.
                            }
                        }
                    }
                }
            } catch (IllegalArgumentException ignored) {
                // Statistics added by newer server versions are handled on a best-effort basis.
            }
        }
    }

    private static void resetAdvancements(Player player) {
        Iterator<Advancement> iterator = Bukkit.advancementIterator();
        while (iterator.hasNext()) {
            try {
                Advancement advancement = iterator.next();
                if (advancement == null) {
                    continue;
                }
                AdvancementProgress progress = player.getAdvancementProgress(advancement);
                if (progress == null) {
                    continue;
                }
                for (String criteria : List.copyOf(progress.getAwardedCriteria())) {
                    progress.revokeCriteria(criteria);
                }
            } catch (RuntimeException ignored) {
                // Advancements are best-effort; keep clearing the remaining ones.
            }
        }
    }

    private static String resolveItemKey(String requested) {
        Material material = Material.matchMaterial(requested, false);
        return material == null || !material.isItem() || material.isAir() ? null : material.getKey().toString();
    }

    private static String resolveEffectKey(String requested) {
        NamespacedKey key = NamespacedKey.fromString(requested);
        PotionEffectType type = key == null ? null : Registry.EFFECT.get(key);
        return type == null ? null : type.getKey().toString();
    }

    private static InventoryRules.Resolvers inventoryResolvers() {
        return new InventoryRules.Resolvers(
                ActionService::resolveItemKey,
                key -> {
                    Material material = Material.matchMaterial(key, false);
                    return material == null ? 1 : material.getMaxStackSize();
                },
                ActionService::resolveEnchantmentKey,
                ActionService::resolveTrimPatternKey,
                ActionService::resolveTrimMaterialKey,
                key -> {
                    Material material = Material.matchMaterial(key, false);
                    return material != null && material.isItem() && !material.isAir()
                            && new ItemStack(material).getItemMeta() instanceof ArmorMeta;
                });
    }

    private static String resolveEnchantmentKey(String requested) {
        Enchantment enchantment = ItemCodec.resolveEnchantment(requested);
        return enchantment == null ? null : enchantment.getKey().toString();
    }

    private static String resolveTrimPatternKey(String requested) {
        TrimPattern pattern = ItemCodec.resolveTrimPattern(requested);
        return pattern == null ? null : Registry.TRIM_PATTERN.getKeyOrThrow(pattern).toString();
    }

    private static String resolveTrimMaterialKey(String requested) {
        TrimMaterial material = ItemCodec.resolveTrimMaterial(requested);
        return material == null ? null : Registry.TRIM_MATERIAL.getKeyOrThrow(material).toString();
    }

    private static int totalExperienceForLevel(int level) {
        double total;
        if (level <= 16) {
            total = (double) level * level + 6.0 * level;
        } else if (level <= 31) {
            total = 2.5 * level * level - 40.5 * level + 360.0;
        } else {
            total = 4.5 * level * level - 162.5 * level + 2220.0;
        }
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0, Math.round(total)));
    }

    private static double maxHealth(Player player) {
        AttributeInstance attribute = player.getAttribute(Attribute.MAX_HEALTH);
        return attribute == null ? 20.0 : attribute.getValue();
    }

    private PlayerDirectory.PlayerSummary requireTarget(String rawUuid) {
        if (!PlayerDirectory.isUuid(rawUuid)) {
            throw ApiException.notFound("Player not found.");
        }
        return players.findByUuid(rawUuid)
                .orElseThrow(() -> ApiException.notFound("Player not found."));
    }

    private static void requirePermission(SessionContext actor, String permission) {
        if (!Permissions.can(actor.account(), permission)) {
            throw ApiException.forbidden("permission_denied", "Your account cannot do that.");
        }
    }

    private static String staffName(SessionContext actor) {
        Account account = actor.account();
        String displayName = account.displayName();
        return displayName == null || displayName.isBlank() ? account.username() : displayName;
    }

    private static Map<String, Object> auditDetail(Map<String, Object> payload, boolean queued,
                                                   Long pendingId, Long backupId) {
        Map<String, Object> detail = publicPayload(payload);
        detail.put("queued", queued);
        if (pendingId != null) {
            detail.put("pendingId", pendingId);
        }
        if (backupId != null) {
            detail.put("backupId", backupId);
        }
        return detail;
    }

    private static Map<String, Object> publicPayload(Map<String, Object> payload) {
        Map<String, Object> copy = new LinkedHashMap<>();
        if (payload != null) {
            payload.forEach((key, value) -> {
                if (key != null && !key.startsWith("_")) {
                    copy.put(key, value);
                }
            });
        }
        return copy;
    }

    private static Long longValue(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null) {
            return null;
        }
        try {
            return Long.parseLong(value.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void runOnMainThread(String action, Runnable task) {
        callOnMainThread(action, () -> {
            task.run();
            return null;
        });
    }

    private <T> T callOnMainThread(String action, Supplier<T> supplier) {
        if (Bukkit.isPrimaryThread()) {
            try {
                return supplier.get();
            } catch (ApiException e) {
                throw e;
            } catch (RuntimeException e) {
                plugin.getLogger().log(Level.WARNING, "Player action failed (" + action + ")", e);
                throw new ApiException(500, "action_failed", "The server could not complete that action.");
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
            plugin.getLogger().log(Level.WARNING, "Player action failed (" + action + ")", cause);
            throw new ApiException(500, "action_failed", "The server could not complete that action.");
        }
    }
}
