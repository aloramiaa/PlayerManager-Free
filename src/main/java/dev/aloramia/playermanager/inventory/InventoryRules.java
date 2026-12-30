package dev.aloramia.playermanager.inventory;

import dev.aloramia.playermanager.actions.ActionRules;
import dev.aloramia.playermanager.web.ApiException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/**
 * Validation and payload shaping for inventory edits. Kept free of live
 * Bukkit registries so every rule can be unit tested with injected resolvers.
 */
public final class InventoryRules {

    public static final String TAB_INVENTORY = "inventory";
    public static final String TAB_ARMOR = "armor";
    public static final String TAB_OFFHAND = "offhand";
    public static final String TAB_ENDER_CHEST = "enderChest";
    public static final List<String> TABS = List.of(TAB_INVENTORY, TAB_ARMOR, TAB_OFFHAND, TAB_ENDER_CHEST);

    public static final int INVENTORY_SLOTS = 36;
    public static final int ARMOR_SLOTS = 4;
    public static final int OFFHAND_SLOTS = 1;
    public static final int ENDER_CHEST_SLOTS = 27;
    public static final int MAX_AMOUNT = 99;
    public static final int MAX_ENCHANTMENT_LEVEL = 255;
    public static final int MAX_ENCHANTMENTS = 32;

    public static final Set<String> ACTIONS = Set.of(
            "inventory.slot.set",
            "inventory.slot.clear",
            "inventory.tab.clear",
            "inventory.enchant",
            "inventory.trim",
            "inventory.replace");

    public record Resolvers(
            Function<String, String> material,
            ToIntFunction<String> maxStack,
            Function<String, String> enchantment,
            Function<String, String> trimPattern,
            Function<String, String> trimMaterial,
            Predicate<String> trimmable
    ) {
    }

    private InventoryRules() {
    }

    public static boolean isInventoryAction(String action) {
        return "inventory.clear".equals(action) || (action != null && ACTIONS.contains(action));
    }

    public static String tab(String raw) {
        String value = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case "inventory" -> TAB_INVENTORY;
            case "armor" -> TAB_ARMOR;
            case "offhand" -> TAB_OFFHAND;
            case "enderchest", "ender_chest", "ender-chest" -> TAB_ENDER_CHEST;
            default -> throw ApiException.badRequest("Unknown inventory tab '" + (raw == null ? "" : raw) + "'.");
        };
    }

    public static int slotCount(String tab) {
        return switch (tab) {
            case TAB_INVENTORY -> INVENTORY_SLOTS;
            case TAB_ARMOR -> ARMOR_SLOTS;
            case TAB_OFFHAND -> OFFHAND_SLOTS;
            case TAB_ENDER_CHEST -> ENDER_CHEST_SLOTS;
            default -> throw ApiException.badRequest("Unknown inventory tab '" + tab + "'.");
        };
    }

    public static int slot(String rawTab, int slot) {
        String tab = tab(rawTab);
        int count = slotCount(tab);
        if (slot < 0 || slot >= count) {
            throw ApiException.badRequest("Slot must be between 0 and " + (count - 1) + " for " + tabLabel(tab) + ".");
        }
        return slot;
    }

    public static String tabLabel(String tab) {
        return switch (tab) {
            case TAB_INVENTORY -> "inventory";
            case TAB_ARMOR -> "armor";
            case TAB_OFFHAND -> "off-hand";
            case TAB_ENDER_CHEST -> "ender chest";
            default -> tab;
        };
    }

    public static String material(String raw, Function<String, String> resolver) {
        String requested = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (requested.isEmpty()) {
            throw ApiException.badRequest("Choose an item.");
        }
        String key = resolver.apply(requested);
        if (key == null || key.isBlank()) {
            throw ApiException.badRequest("'" + raw + "' is not a valid item.");
        }
        return key;
    }

    public static Map<String, Integer> enchantments(Map<String, Integer> raw,
                                                    Function<String, String> resolver) {
        Map<String, Integer> result = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) {
            return result;
        }
        if (raw.size() > MAX_ENCHANTMENTS) {
            throw ApiException.badRequest("An item can have at most " + MAX_ENCHANTMENTS + " enchantments.");
        }
        for (Map.Entry<String, Integer> entry : raw.entrySet()) {
            String requested = entry.getKey() == null ? "" : entry.getKey().trim().toLowerCase(Locale.ROOT);
            if (requested.isEmpty()) {
                throw ApiException.badRequest("Enchantment names cannot be empty.");
            }
            String key = resolver.apply(requested);
            if (key == null || key.isBlank()) {
                throw ApiException.badRequest("'" + entry.getKey() + "' is not a valid enchantment.");
            }
            Integer level = entry.getValue();
            if (level == null || level < 1 || level > MAX_ENCHANTMENT_LEVEL) {
                throw ApiException.badRequest("Enchantment levels must be between 1 and " + MAX_ENCHANTMENT_LEVEL + ".");
            }
            result.put(key, level);
        }
        return result;
    }

    public static Map<String, String> trim(String rawPattern, String rawMaterial,
                                           Function<String, String> patternResolver,
                                           Function<String, String> materialResolver) {
        String pattern = rawPattern == null ? "" : rawPattern.trim().toLowerCase(Locale.ROOT);
        String material = rawMaterial == null ? "" : rawMaterial.trim().toLowerCase(Locale.ROOT);
        if (pattern.isEmpty() && material.isEmpty()) {
            return Map.of();
        }
        if (pattern.isEmpty() || material.isEmpty()) {
            throw ApiException.badRequest("Choose both a trim pattern and a trim material, or leave both empty.");
        }
        String resolvedPattern = patternResolver.apply(pattern);
        if (resolvedPattern == null || resolvedPattern.isBlank()) {
            throw ApiException.badRequest("'" + rawPattern + "' is not a valid armor trim pattern.");
        }
        String resolvedMaterial = materialResolver.apply(material);
        if (resolvedMaterial == null || resolvedMaterial.isBlank()) {
            throw ApiException.badRequest("'" + rawMaterial + "' is not a valid armor trim material.");
        }
        Map<String, String> result = new LinkedHashMap<>();
        result.put("pattern", resolvedPattern);
        result.put("material", resolvedMaterial);
        return result;
    }

    public static Map<String, Object> setSlot(String rawTab, int slot, String rawMaterial, Integer rawAmount,
                                              Map<String, Integer> rawEnchantments,
                                              String rawTrimPattern, String rawTrimMaterial,
                                              Resolvers resolvers) {
        String tab = tab(rawTab);
        int safeSlot = slot(tab, slot);
        String material = material(rawMaterial, resolvers.material());
        int amount = rawAmount == null ? 1 : rawAmount;
        int maxStack = Math.max(1, Math.min(MAX_AMOUNT, resolvers.maxStack().applyAsInt(material)));
        if (amount < 1 || amount > maxStack) {
            throw ApiException.badRequest("Amount must be between 1 and " + maxStack + " for that item.");
        }
        Map<String, Integer> enchantments = enchantments(rawEnchantments, resolvers.enchantment());
        Map<String, String> trim = trim(rawTrimPattern, rawTrimMaterial,
                resolvers.trimPattern(), resolvers.trimMaterial());
        if (!trim.isEmpty() && !resolvers.trimmable().test(material)) {
            throw ApiException.badRequest("Armor trims can only be applied to armor.");
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tab", tab);
        payload.put("slot", safeSlot);
        payload.put("material", material);
        payload.put("amount", amount);
        payload.put("enchantments", enchantments);
        if (!trim.isEmpty()) {
            payload.put("trimPattern", trim.get("pattern"));
            payload.put("trimMaterial", trim.get("material"));
        }
        return payload;
    }

    public static Map<String, Object> slotRef(String rawTab, int slot) {
        String tab = tab(rawTab);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tab", tab);
        payload.put("slot", slot(tab, slot));
        return payload;
    }

    public static Map<String, Object> clearTab(String rawTab) {
        String tab = tab(rawTab);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tab", tab);
        return payload;
    }

    public static Map<String, Object> enchant(String rawTab, int slot, Map<String, Integer> rawEnchantments,
                                              Function<String, String> resolver) {
        String tab = tab(rawTab);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tab", tab);
        payload.put("slot", slot(tab, slot));
        payload.put("enchantments", enchantments(rawEnchantments, resolver));
        return payload;
    }

    public static Map<String, Object> trim(String rawTab, int slot, String rawPattern, String rawMaterial,
                                           Function<String, String> patternResolver,
                                           Function<String, String> materialResolver) {
        String tab = tab(rawTab);
        Map<String, String> trim = trim(rawPattern, rawMaterial, patternResolver, materialResolver);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tab", tab);
        payload.put("slot", slot(tab, slot));
        payload.put("pattern", trim.getOrDefault("pattern", ""));
        payload.put("material", trim.getOrDefault("material", ""));
        return payload;
    }

    public static Map<String, Object> replace(String rawFrom, String rawTo, List<String> rawTabs,
                                              Resolvers resolvers) {
        String from = material(rawFrom, resolvers.material());
        String to = material(rawTo, resolvers.material());
        if (from.equals(to)) {
            throw ApiException.badRequest("Choose a different item to replace it with.");
        }
        List<String> tabs;
        if (rawTabs == null || rawTabs.isEmpty()) {
            tabs = List.of(TAB_INVENTORY, TAB_ARMOR, TAB_OFFHAND);
        } else {
            Set<String> unique = new LinkedHashSet<>();
            for (String raw : rawTabs) {
                unique.add(tab(raw));
            }
            tabs = new ArrayList<>(unique);
            if (tabs.isEmpty()) {
                throw ApiException.badRequest("Choose at least one inventory tab to search.");
            }
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("from", from);
        payload.put("to", to);
        payload.put("tabs", tabs);
        return payload;
    }

    public static String payloadTab(Map<String, Object> payload) {
        return tab(ActionRules.stringValue(payload.get("tab")));
    }

    public static int payloadSlot(Map<String, Object> payload, String tab) {
        int raw = ActionRules.intValue(payload.get("slot"), -1);
        return slot(tab, raw);
    }

    public static int payloadAmount(Map<String, Object> payload) {
        return Math.max(1, Math.min(MAX_AMOUNT, ActionRules.intValue(payload.get("amount"), 1)));
    }

    public static Map<String, Integer> payloadEnchantments(Object raw) {
        Map<String, Integer> result = new LinkedHashMap<>();
        if (!(raw instanceof Map<?, ?> map)) {
            return result;
        }
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (entry.getKey() == null) {
                continue;
            }
            int level = ActionRules.intValue(entry.getValue(), 0);
            if (level >= 1) {
                result.put(String.valueOf(entry.getKey()), Math.min(MAX_ENCHANTMENT_LEVEL, level));
            }
        }
        return result;
    }

    public static List<String> payloadTabs(Object raw) {
        List<String> tabs = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object entry : list) {
                if (entry != null) {
                    try {
                        String resolved = tab(String.valueOf(entry));
                        if (!tabs.contains(resolved)) {
                            tabs.add(resolved);
                        }
                    } catch (ApiException ignored) {
                        // Drop unknown tabs from stored payloads instead of breaking the overlay.
                    }
                }
            }
        }
        if (tabs.isEmpty()) {
            tabs.addAll(List.of(TAB_INVENTORY, TAB_ARMOR, TAB_OFFHAND));
        }
        return tabs;
    }

    public static String describe(String action, Map<String, Object> payload) {
        Map<String, Object> data = payload == null ? Map.of() : payload;
        return switch (action) {
            case "inventory.clear" -> "Clear inventory, armor and off-hand";
            case "inventory.slot.set" -> describeSet(data);
            case "inventory.slot.clear" -> describeSlotRef("Clear ", data);
            case "inventory.tab.clear" -> "Clear " + tabLabel(ActionRules.stringValue(data.get("tab")));
            case "inventory.enchant" -> describeEnchant(data);
            case "inventory.trim" -> describeTrim(data);
            case "inventory.replace" -> describeReplace(data);
            default -> action;
        };
    }

    private static String describeSet(Map<String, Object> data) {
        String slot = describeSlotRef("", data);
        String amount = Integer.toString(ActionRules.intValue(data.get("amount"), 1));
        return "Set " + slot + " to " + amount + " × " + ActionRules.prettyKey(ActionRules.stringValue(data.get("material")));
    }

    private static String describeSlotRef(String prefix, Map<String, Object> data) {
        String tab = safeTabLabel(data.get("tab"));
        int slot = ActionRules.intValue(data.get("slot"), 0) + 1;
        return prefix + tab + " slot " + slot;
    }

    private static String describeEnchant(Map<String, Object> data) {
        String target = describeSlotRef("", data);
        Map<String, Integer> enchantments = payloadEnchantments(data.get("enchantments"));
        if (enchantments.isEmpty()) {
            return "Clear enchantments on " + target;
        }
        StringBuilder list = new StringBuilder();
        for (Map.Entry<String, Integer> entry : enchantments.entrySet()) {
            if (!list.isEmpty()) {
                list.append(", ");
            }
            list.append(ActionRules.prettyKey(entry.getKey()))
                    .append(' ')
                    .append(ActionRules.romanLevel(entry.getValue()));
        }
        return "Set enchantments on " + target + ": " + list;
    }

    private static String describeTrim(Map<String, Object> data) {
        String target = describeSlotRef("", data);
        String pattern = ActionRules.stringValue(data.get("pattern"));
        String material = ActionRules.stringValue(data.get("material"));
        if (pattern.isEmpty() && material.isEmpty()) {
            return "Remove armor trim from " + target;
        }
        return "Set armor trim on " + target + " to "
                + ActionRules.prettyKey(material) + " " + ActionRules.prettyKey(pattern);
    }

    private static String describeReplace(Map<String, Object> data) {
        String tabs = payloadTabs(data.get("tabs")).stream()
                .map(InventoryRules::tabLabel)
                .reduce((left, right) -> left + ", " + right)
                .orElse("");
        return "Replace " + ActionRules.prettyKey(ActionRules.stringValue(data.get("from")))
                + " with " + ActionRules.prettyKey(ActionRules.stringValue(data.get("to")))
                + " in " + tabs;
    }

    private static String safeTabLabel(Object raw) {
        try {
            return tabLabel(tab(ActionRules.stringValue(raw)));
        } catch (ApiException e) {
            return ActionRules.stringValue(raw);
        }
    }
}
