package dev.aloramia.playermanager.inventory;

import dev.aloramia.playermanager.PlayerManagerPlugin;
import dev.aloramia.playermanager.actions.ActionRules;
import dev.aloramia.playermanager.actions.PendingActionService;
import dev.aloramia.playermanager.inventory.InventorySnapshotService.StoredSnapshot;
import dev.aloramia.playermanager.player.PlayerDirectory;
import dev.aloramia.playermanager.skin.SkinService;
import dev.aloramia.playermanager.web.ApiException;
import dev.aloramia.playermanager.web.Json;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.trim.TrimMaterial;
import org.bukkit.inventory.meta.trim.TrimPattern;
import org.bukkit.Registry;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import java.util.logging.Level;

/**
 * Reads inventory state for the panel, overlays queued offline edits for
 * display, applies validated mutations on the main thread and caches the last
 * seen inventory snapshot for offline viewing. Never reads .dat files.
 */
public final class InventoryService {

    private static final EquipmentSlot[] ARMOR_SLOTS = {
            EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD
    };

    private final PlayerManagerPlugin plugin;
    private final PendingActionService pending;
    private final InventorySnapshotService snapshots;
    private final SkinService skins;

    public InventoryService(PlayerManagerPlugin plugin, PendingActionService pending,
                            InventorySnapshotService snapshots, SkinService skins) {
        this.plugin = plugin;
        this.pending = pending;
        this.snapshots = snapshots;
        this.skins = skins;
    }

    public Map<String, Object> view(PlayerDirectory.PlayerSummary target) {
        UUID uuid = UUID.fromString(target.uuid());
        StoredSnapshot stored = target.online() ? null : snapshots.find(target.uuid()).orElse(null);
        List<PendingActionService.PendingAction> queued = target.online()
                ? List.of() : pending.listPending(target.uuid());

        Map<String, Object> mainThread = callOnMainThread("read inventory", () -> {
            Player player = target.online() ? Bukkit.getPlayer(uuid) : null;
            boolean live = player != null && player.isOnline();
            Map<String, Object> tabs;
            String source;
            Long capturedAt;
            if (live) {
                tabs = describeTabs(new PlayerSlotStore(player));
                source = "live";
                capturedAt = System.currentTimeMillis();
            } else {
                ArraySlotStore store = stored != null ? ArraySlotStore.decode(stored.data()) : new ArraySlotStore();
                applyPendingOverlay(store, queued);
                tabs = describeTabs(store);
                source = stored != null ? "snapshot" : "empty";
                capturedAt = stored != null ? stored.capturedAt() : null;
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("online", live);
            result.put("source", source);
            result.put("capturedAt", capturedAt);
            result.put("tabs", tabs);
            result.put("catalog", catalog());
            return result;
        });

        Map<String, Object> model = new LinkedHashMap<>();
        model.put("url", "/api/players/" + target.uuid() + "/skin");
        model.put("variant", skins.skinModel(uuid));
        mainThread.put("model", model);
        mainThread.put("queuedCount", queued.stream()
                .filter(item -> InventoryRules.isInventoryAction(item.action()))
                .count());
        return mainThread;
    }

    /**
     * Equipment summary for the profile's Equipment card and the 3D model:
     * the four armor pieces, the main hand and the off hand. Online players
     * are read live; offline players fall back to their latest snapshot —
     * including the held slot it captured, so the main hand stays accurate
     * after the player leaves. Pending offline edits are overlaid, same as
     * the inventory view.
     */
    public Map<String, Object> equipment(PlayerDirectory.PlayerSummary target) {
        UUID uuid = UUID.fromString(target.uuid());
        StoredSnapshot stored = target.online() ? null : snapshots.find(target.uuid()).orElse(null);
        List<PendingActionService.PendingAction> queued = target.online()
                ? List.of() : pending.listPending(target.uuid());
        return callOnMainThread("read equipment", () -> {
            Player player = target.online() ? Bukkit.getPlayer(uuid) : null;
            boolean live = player != null && player.isOnline();
            Map<String, Object> slots = new LinkedHashMap<>();
            if (live) {
                PlayerSlotStore store = new PlayerSlotStore(player);
                slots.put("helmet", ItemCodec.describe(store.get(InventoryRules.TAB_ARMOR, 3)));
                slots.put("chestplate", ItemCodec.describe(store.get(InventoryRules.TAB_ARMOR, 2)));
                slots.put("leggings", ItemCodec.describe(store.get(InventoryRules.TAB_ARMOR, 1)));
                slots.put("boots", ItemCodec.describe(store.get(InventoryRules.TAB_ARMOR, 0)));
                slots.put("mainHand", ItemCodec.describe(player.getInventory().getItemInMainHand()));
                slots.put("offHand", ItemCodec.describe(store.get(InventoryRules.TAB_OFFHAND, 0)));
            } else {
                ArraySlotStore store = stored != null ? ArraySlotStore.decode(stored.data()) : new ArraySlotStore();
                applyPendingOverlay(store, queued);
                slots.put("helmet", ItemCodec.describe(store.get(InventoryRules.TAB_ARMOR, 3)));
                slots.put("chestplate", ItemCodec.describe(store.get(InventoryRules.TAB_ARMOR, 2)));
                slots.put("leggings", ItemCodec.describe(store.get(InventoryRules.TAB_ARMOR, 1)));
                slots.put("boots", ItemCodec.describe(store.get(InventoryRules.TAB_ARMOR, 0)));
                int selected = store.selectedSlot();
                slots.put("mainHand", selected >= 0
                        ? ItemCodec.describe(store.get(InventoryRules.TAB_INVENTORY, selected)) : null);
                slots.put("offHand", ItemCodec.describe(store.get(InventoryRules.TAB_OFFHAND, 0)));
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("online", live);
            out.put("source", live ? "live" : stored != null ? "snapshot" : "empty");
            out.put("capturedAt", live ? System.currentTimeMillis() : stored != null ? stored.capturedAt() : null);
            out.put("slots", slots);
            return out;
        });
    }

    public void capture(Player player) {
        if (player == null || !plugin.isEnabled()) {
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
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("version", 1);
            data.put("inventory", encodePlayerContents(player));
            // Which hotbar slot was held — lets offline equipment (and the 3D
            // model's held item) stay accurate after the player leaves.
            data.put("selectedSlot", player.getInventory().getHeldItemSlot());
            List<String> ender = new ArrayList<>(InventoryRules.ENDER_CHEST_SLOTS);
            for (int slot = 0; slot < InventoryRules.ENDER_CHEST_SLOTS; slot++) {
                ender.add(ItemCodec.encode(player.getEnderChest().getItem(slot)));
            }
            data.put("enderChest", ender);
            snapshots.save(player.getUniqueId().toString(), Json.GSON.toJson(data), System.currentTimeMillis());
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING,
                    "Could not save inventory snapshot for " + player.getName() + ": " + e.getMessage(), e);
        }
    }

    public void applyToPlayer(Player player, String action, Map<String, Object> payload) {
        applyToStore(new PlayerSlotStore(player), action, payload);
        capture(player);
    }

    private static List<String> encodePlayerContents(Player player) {
        PlayerInventory inventory = player.getInventory();
        List<String> encoded = new ArrayList<>(41);
        for (int slot = 0; slot < InventoryRules.INVENTORY_SLOTS; slot++) {
            encoded.add(ItemCodec.encode(inventory.getItem(slot)));
        }
        for (EquipmentSlot armorSlot : ARMOR_SLOTS) {
            encoded.add(ItemCodec.encode(inventory.getItem(armorSlot)));
        }
        encoded.add(ItemCodec.encode(inventory.getItem(EquipmentSlot.OFF_HAND)));
        return encoded;
    }

    private Map<String, Object> describeTabs(SlotStore store) {
        Map<String, Object> tabs = new LinkedHashMap<>();
        for (String tab : InventoryRules.TABS) {
            int count = InventoryRules.slotCount(tab);
            List<Map<String, Object>> items = new ArrayList<>(count);
            for (int slot = 0; slot < count; slot++) {
                items.add(ItemCodec.describe(store.get(tab, slot)));
            }
            tabs.put(tab, items);
        }
        return tabs;
    }

    private static Map<String, Object> catalog() {
        List<Map<String, Object>> enchantments = new ArrayList<>();
        for (Enchantment enchantment : Registry.ENCHANTMENT) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("id", enchantment.getKey().toString());
            entry.put("maxLevel", enchantment.getMaxLevel());
            enchantments.add(entry);
        }
        enchantments.sort(Comparator.comparing(entry -> String.valueOf(entry.get("id"))));

        List<Map<String, Object>> trimPatterns = new ArrayList<>();
        for (TrimPattern pattern : Registry.TRIM_PATTERN) {
            String id = pattern.getKey().toString();
            trimPatterns.add(Map.of("id", id, "label", ActionRules.prettyKey(id)));
        }
        trimPatterns.sort(Comparator.comparing(entry -> String.valueOf(entry.get("id"))));

        List<Map<String, Object>> trimMaterials = new ArrayList<>();
        for (TrimMaterial material : Registry.TRIM_MATERIAL) {
            String id = material.getKey().toString();
            trimMaterials.add(Map.of("id", id, "label", ActionRules.prettyKey(id)));
        }
        trimMaterials.sort(Comparator.comparing(entry -> String.valueOf(entry.get("id"))));

        Map<String, Object> catalog = new LinkedHashMap<>();
        catalog.put("enchantments", enchantments);
        catalog.put("trimPatterns", trimPatterns);
        catalog.put("trimMaterials", trimMaterials);
        return catalog;
    }

    private void applyPendingOverlay(ArraySlotStore store, List<PendingActionService.PendingAction> queued) {
        for (PendingActionService.PendingAction item : queued) {
            if (!InventoryRules.isInventoryAction(item.action())) {
                continue;
            }
            try {
                applyToStore(store, item.action(), item.payload());
            } catch (RuntimeException ignored) {
                // An invalid queued edit simply is not shown in the preview.
            }
        }
    }

    static void applyToStore(SlotStore store, String action, Map<String, Object> payload) {
        switch (action) {
            case "inventory.clear" -> {
                clearTab(store, InventoryRules.TAB_INVENTORY);
                clearTab(store, InventoryRules.TAB_ARMOR);
                clearTab(store, InventoryRules.TAB_OFFHAND);
            }
            case "inventory.slot.set" -> {
                String tab = InventoryRules.payloadTab(payload);
                int slot = InventoryRules.payloadSlot(payload, tab);
                String material = ActionRules.stringValue(payload.get("material"));
                int amount = InventoryRules.payloadAmount(payload);
                Map<String, Integer> enchantments = InventoryRules.payloadEnchantments(payload.get("enchantments"));
                String trimPattern = optionalString(payload.get("trimPattern"));
                String trimMaterial = optionalString(payload.get("trimMaterial"));
                store.set(tab, slot,
                        ItemCodec.buildStack(material, amount, enchantments, trimPattern, trimMaterial));
            }
            case "inventory.slot.clear" -> {
                String tab = InventoryRules.payloadTab(payload);
                int slot = InventoryRules.payloadSlot(payload, tab);
                store.set(tab, slot, null);
            }
            case "inventory.tab.clear" -> clearTab(store, InventoryRules.payloadTab(payload));
            case "inventory.enchant" -> {
                String tab = InventoryRules.payloadTab(payload);
                int slot = InventoryRules.payloadSlot(payload, tab);
                ItemStack stack = requireItem(store, tab, slot);
                ItemCodec.applyEnchantments(stack, InventoryRules.payloadEnchantments(payload.get("enchantments")));
                store.set(tab, slot, stack);
            }
            case "inventory.trim" -> {
                String tab = InventoryRules.payloadTab(payload);
                int slot = InventoryRules.payloadSlot(payload, tab);
                ItemStack stack = requireItem(store, tab, slot);
                ItemCodec.applyTrim(stack,
                        optionalString(payload.get("pattern")),
                        optionalString(payload.get("material")));
                store.set(tab, slot, stack);
            }
            case "inventory.replace" -> {
                String from = ActionRules.stringValue(payload.get("from"));
                String to = ActionRules.stringValue(payload.get("to"));
                for (String tab : InventoryRules.payloadTabs(payload.get("tabs"))) {
                    int count = InventoryRules.slotCount(tab);
                    for (int slot = 0; slot < count; slot++) {
                        ItemStack stack = store.get(tab, slot);
                        if (ItemCodec.isMaterial(stack, from)) {
                            store.set(tab, slot, ItemCodec.replaceStack(stack, to));
                        }
                    }
                }
            }
            default -> throw new IllegalStateException("Unknown inventory action: " + action);
        }
    }

    private static void clearTab(SlotStore store, String tab) {
        int count = InventoryRules.slotCount(tab);
        for (int slot = 0; slot < count; slot++) {
            store.set(tab, slot, null);
        }
    }

    private static ItemStack requireItem(SlotStore store, String tab, int slot) {
        ItemStack stack = store.get(tab, slot);
        if (stack == null || stack.getType().isAir()) {
            throw ApiException.badRequest("There is no item in that slot.");
        }
        return stack;
    }

    private static String optionalString(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    interface SlotStore {
        ItemStack get(String tab, int slot);

        void set(String tab, int slot, ItemStack stack);
    }

    private static final class PlayerSlotStore implements SlotStore {
        private final Player player;

        private PlayerSlotStore(Player player) {
            this.player = player;
        }

        @Override
        public ItemStack get(String tab, int slot) {
            return switch (tab) {
                case InventoryRules.TAB_INVENTORY -> player.getInventory().getItem(slot);
                case InventoryRules.TAB_ARMOR -> player.getInventory().getItem(ARMOR_SLOTS[slot]);
                case InventoryRules.TAB_OFFHAND -> player.getInventory().getItem(EquipmentSlot.OFF_HAND);
                case InventoryRules.TAB_ENDER_CHEST -> player.getEnderChest().getItem(slot);
                default -> null;
            };
        }

        @Override
        public void set(String tab, int slot, ItemStack stack) {
            switch (tab) {
                case InventoryRules.TAB_INVENTORY -> player.getInventory().setItem(slot, stack);
                case InventoryRules.TAB_ARMOR -> player.getInventory().setItem(ARMOR_SLOTS[slot], stack);
                case InventoryRules.TAB_OFFHAND -> player.getInventory().setItem(EquipmentSlot.OFF_HAND, stack);
                case InventoryRules.TAB_ENDER_CHEST -> player.getEnderChest().setItem(slot, stack);
                default -> throw new IllegalArgumentException("Unknown inventory tab: " + tab);
            }
        }
    }

    private static final class ArraySlotStore implements SlotStore {
        private final Map<String, ItemStack[]> tabs = new LinkedHashMap<>();
        private int selectedSlot = -1;

        private ArraySlotStore() {
            for (String tab : InventoryRules.TABS) {
                tabs.put(tab, new ItemStack[InventoryRules.slotCount(tab)]);
            }
        }

        /** The hotbar slot the player held when the snapshot was taken, or -1. */
        int selectedSlot() {
            return selectedSlot;
        }

        static ArraySlotStore decode(String json) {
            ArraySlotStore store = new ArraySlotStore();
            if (json == null || json.isBlank()) {
                return store;
            }
            try {
                Map<?, ?> data = Json.GSON.fromJson(json, Map.class);
                if (data == null) {
                    return store;
                }
                List<?> inventory = data.get("inventory") instanceof List<?> list ? list : List.of();
                for (int index = 0; index < inventory.size(); index++) {
                    ItemStack stack = ItemCodec.decode(stringOrNull(inventory.get(index)));
                    if (stack == null) {
                        continue;
                    }
                    if (index < InventoryRules.INVENTORY_SLOTS) {
                        store.set(InventoryRules.TAB_INVENTORY, index, stack);
                    } else if (index < InventoryRules.INVENTORY_SLOTS + InventoryRules.ARMOR_SLOTS) {
                        store.set(InventoryRules.TAB_ARMOR, index - InventoryRules.INVENTORY_SLOTS, stack);
                    } else if (index == 40) {
                        store.set(InventoryRules.TAB_OFFHAND, 0, stack);
                    }
                }
                List<?> ender = data.get("enderChest") instanceof List<?> list ? list : List.of();
                for (int index = 0; index < ender.size() && index < InventoryRules.ENDER_CHEST_SLOTS; index++) {
                    ItemStack stack = ItemCodec.decode(stringOrNull(ender.get(index)));
                    if (stack != null) {
                        store.set(InventoryRules.TAB_ENDER_CHEST, index, stack);
                    }
                }
                // Snapshots captured before v2.3 have no selectedSlot; -1 means
                // "unknown" and the main hand stays empty for those.
                if (data.get("selectedSlot") instanceof Number number) {
                    int selected = number.intValue();
                    store.selectedSlot = selected >= 0 && selected < InventoryRules.INVENTORY_SLOTS
                            ? selected : -1;
                }
            } catch (RuntimeException ignored) {
                // Treat a corrupt snapshot as an empty preview.
            }
            return store;
        }

        private static String stringOrNull(Object value) {
            return value == null ? null : String.valueOf(value);
        }

        @Override
        public ItemStack get(String tab, int slot) {
            ItemStack[] slots = tabs.get(tab);
            if (slots == null || slot < 0 || slot >= slots.length) {
                return null;
            }
            return slots[slot];
        }

        @Override
        public void set(String tab, int slot, ItemStack stack) {
            ItemStack[] slots = tabs.get(tab);
            if (slots == null || slot < 0 || slot >= slots.length) {
                throw new IllegalArgumentException("Unknown inventory slot: " + tab + " " + slot);
            }
            slots[slot] = stack;
        }
    }

    private <T> T callOnMainThread(String label, Supplier<T> supplier) {
        if (Bukkit.isPrimaryThread()) {
            try {
                return supplier.get();
            } catch (ApiException e) {
                throw e;
            } catch (RuntimeException e) {
                plugin.getLogger().log(Level.WARNING, "Inventory read failed (" + label + ")", e);
                throw new ApiException(500, "inventory_failed", "The server could not read that inventory.");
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
            plugin.getLogger().log(Level.WARNING, "Inventory read failed (" + label + ")", cause);
            throw new ApiException(500, "inventory_failed", "The server could not read that inventory.");
        }
    }
}
