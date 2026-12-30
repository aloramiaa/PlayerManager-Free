package dev.aloramia.playermanager.inventory;

import dev.aloramia.playermanager.web.ApiException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InventoryRulesTest {

    private static final InventoryRules.Resolvers RESOLVERS = new InventoryRules.Resolvers(
            requested -> switch (requested) {
                case "diamond_sword", "minecraft:diamond_sword" -> "minecraft:diamond_sword";
                case "diamond_chestplate", "minecraft:diamond_chestplate" -> "minecraft:diamond_chestplate";
                case "diamond", "minecraft:diamond" -> "minecraft:diamond";
                case "ender_pearl", "minecraft:ender_pearl" -> "minecraft:ender_pearl";
                case "netherite_sword", "minecraft:netherite_sword" -> "minecraft:netherite_sword";
                default -> null;
            },
            material -> switch (material) {
                case "minecraft:diamond" -> 64;
                case "minecraft:ender_pearl" -> 16;
                default -> 1;
            },
            requested -> switch (requested) {
                case "sharpness", "minecraft:sharpness" -> "minecraft:sharpness";
                case "unbreaking", "minecraft:unbreaking" -> "minecraft:unbreaking";
                default -> null;
            },
            requested -> switch (requested) {
                case "sentry", "minecraft:sentry" -> "minecraft:sentry";
                default -> null;
            },
            requested -> switch (requested) {
                case "gold", "minecraft:gold" -> "minecraft:gold";
                default -> null;
            },
            material -> material.endsWith("_chestplate")
    );

    @Test
    void normalizesTabsAndValidatesSlots() {
        assertEquals("inventory", InventoryRules.tab(" Inventory "));
        assertEquals("enderChest", InventoryRules.tab("ender_chest"));
        assertEquals("enderChest", InventoryRules.tab("enderchest"));
        assertEquals("armor", InventoryRules.tab("ARMOR"));
        assertEquals(36, InventoryRules.slotCount("inventory"));
        assertEquals(4, InventoryRules.slotCount("armor"));
        assertEquals(1, InventoryRules.slotCount("offhand"));
        assertEquals(27, InventoryRules.slotCount("enderChest"));
        assertEquals(35, InventoryRules.slot("inventory", 35));
        assertEquals(3, InventoryRules.slot("armor", 3));
        assertBadRequest(() -> InventoryRules.tab("backpack"));
        assertBadRequest(() -> InventoryRules.slot("inventory", 36));
        assertBadRequest(() -> InventoryRules.slot("inventory", -1));
        assertBadRequest(() -> InventoryRules.slot("offhand", 1));
    }

    @Test
    void validatesSetSlotPayloads() {
        Map<String, Integer> enchantments = new LinkedHashMap<>();
        enchantments.put("sharpness", 5);
        enchantments.put("unbreaking", 3);

        Map<String, Object> payload = InventoryRules.setSlot("inventory", 0, "diamond_sword", null,
                enchantments, null, null, RESOLVERS);
        assertEquals("inventory", payload.get("tab"));
        assertEquals(0, payload.get("slot"));
        assertEquals("minecraft:diamond_sword", payload.get("material"));
        assertEquals(1, payload.get("amount"));
        assertEquals(Map.of("minecraft:sharpness", 5, "minecraft:unbreaking", 3), payload.get("enchantments"));
        assertFalse(payload.containsKey("trimPattern"));

        Map<String, Object> armor = InventoryRules.setSlot("armor", 2, "diamond_chestplate", 1,
                Map.of(), "sentry", "gold", RESOLVERS);
        assertEquals("armor", armor.get("tab"));
        assertEquals("minecraft:sentry", armor.get("trimPattern"));
        assertEquals("minecraft:gold", armor.get("trimMaterial"));

        Map<String, Object> stack = InventoryRules.setSlot("inventory", 5, "diamond", 64, null,
                null, null, RESOLVERS);
        assertEquals(64, stack.get("amount"));

        assertBadRequest(() -> InventoryRules.setSlot("inventory", 0, "nope", 1, null, null, null, RESOLVERS));
        assertBadRequest(() -> InventoryRules.setSlot("inventory", 0, "diamond_sword", 2, null, null, null, RESOLVERS));
        assertBadRequest(() -> InventoryRules.setSlot("inventory", 0, "diamond", 65, null, null, null, RESOLVERS));
        assertBadRequest(() -> InventoryRules.setSlot("inventory", 0, "diamond", 0, null, null, null, RESOLVERS));
        assertBadRequest(() -> InventoryRules.setSlot("inventory", 0, "diamond_sword", 1,
                Map.of("poison", 1), null, null, RESOLVERS));
        assertBadRequest(() -> InventoryRules.setSlot("inventory", 0, "diamond_sword", 1,
                Map.of("sharpness", 0), null, null, RESOLVERS));
        assertBadRequest(() -> InventoryRules.setSlot("inventory", 0, "diamond_sword", 1,
                Map.of("sharpness", 256), null, null, RESOLVERS));
        assertBadRequest(() -> InventoryRules.setSlot("inventory", 0, "diamond_sword", 1,
                null, "sentry", "gold", RESOLVERS));
        assertBadRequest(() -> InventoryRules.setSlot("armor", 2, "diamond_chestplate", 1,
                null, "sentry", null, RESOLVERS));
        assertBadRequest(() -> InventoryRules.setSlot("armor", 2, "diamond_chestplate", 1,
                null, "unknown", "gold", RESOLVERS));
        assertBadRequest(() -> InventoryRules.setSlot("armor", 2, "diamond_chestplate", 1,
                null, "sentry", "unknown", RESOLVERS));
    }

    @Test
    void validatesEnchantmentAndTrimPayloads() {
        Map<String, Object> enchant = InventoryRules.enchant("inventory", 3,
                Map.of("sharpness", 4), requested -> "sharpness".equals(requested) ? "minecraft:sharpness" : null);
        assertEquals("inventory", enchant.get("tab"));
        assertEquals(3, enchant.get("slot"));
        assertEquals(Map.of("minecraft:sharpness", 4), enchant.get("enchantments"));

        Map<String, Object> cleared = InventoryRules.enchant("inventory", 3, Map.of(), requested -> null);
        assertEquals(Map.of(), cleared.get("enchantments"));
        assertBadRequest(() -> InventoryRules.enchant("inventory", 3, Map.of("bad", 1), requested -> null));

        Map<String, Object> trim = InventoryRules.trim("armor", 3, "sentry", "gold",
                requested -> "minecraft:" + requested, requested -> "minecraft:" + requested);
        assertEquals("minecraft:sentry", trim.get("pattern"));
        assertEquals("minecraft:gold", trim.get("material"));

        Map<String, Object> remove = InventoryRules.trim("armor", 3, "", " ",
                requested -> null, requested -> null);
        assertEquals("", remove.get("pattern"));
        assertEquals("", remove.get("material"));
        assertBadRequest(() -> InventoryRules.trim("armor", 3, "sentry", "",
                requested -> "minecraft:" + requested, requested -> null));
    }

    @Test
    void validatesReplaceRequests() {
        Map<String, Object> defaults = InventoryRules.replace("diamond_sword", "netherite_sword", null, RESOLVERS);
        assertEquals("minecraft:diamond_sword", defaults.get("from"));
        assertEquals("minecraft:netherite_sword", defaults.get("to"));
        assertEquals(List.of("inventory", "armor", "offhand"), defaults.get("tabs"));

        Map<String, Object> selected = InventoryRules.replace("minecraft:diamond_sword", "netherite_sword",
                List.of("inventory", "ender_chest", "inventory", "armor"), RESOLVERS);
        assertEquals(List.of("inventory", "enderChest", "armor"), selected.get("tabs"));

        assertBadRequest(() -> InventoryRules.replace("diamond_sword", "diamond_sword", null, RESOLVERS));
        assertBadRequest(() -> InventoryRules.replace("nope", "netherite_sword", null, RESOLVERS));
        assertBadRequest(() -> InventoryRules.replace("diamond_sword", "netherite_sword",
                List.of("inventory", "backpack"), RESOLVERS));
    }

    @Test
    void handlesStoredPayloadsAndDescriptions() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tab", "inventory");
        payload.put("slot", 4.0);
        payload.put("material", "minecraft:diamond");
        payload.put("amount", 16.0);
        Map<String, Object> enchantments = new LinkedHashMap<>();
        enchantments.put("minecraft:unbreaking", 3.0);
        payload.put("enchantments", enchantments);

        assertEquals("inventory", InventoryRules.payloadTab(payload));
        assertEquals(4, InventoryRules.payloadSlot(payload, "inventory"));
        assertEquals(Map.of("minecraft:unbreaking", 3), InventoryRules.payloadEnchantments(payload.get("enchantments")));

        assertEquals("Set inventory slot 5 to 16 × Diamond",
                InventoryRules.describe("inventory.slot.set", payload));
        assertEquals("Clear inventory slot 5",
                InventoryRules.describe("inventory.slot.clear", payload));
        assertEquals("Clear armor", InventoryRules.describe("inventory.tab.clear", Map.of("tab", "armor")));
        assertEquals("Set enchantments on inventory slot 5: Unbreaking III",
                InventoryRules.describe("inventory.enchant", payload));
        assertEquals("Clear enchantments on inventory slot 5",
                InventoryRules.describe("inventory.enchant", Map.of(
                        "tab", "inventory", "slot", 4, "enchantments", Map.of())));
        assertEquals("Set armor trim on armor slot 4 to Gold Sentry",
                InventoryRules.describe("inventory.trim", Map.of(
                        "tab", "armor", "slot", 3, "pattern", "minecraft:sentry", "material", "minecraft:gold")));
        assertEquals("Remove armor trim from armor slot 4",
                InventoryRules.describe("inventory.trim", Map.of(
                        "tab", "armor", "slot", 3, "pattern", "", "material", "")));
        assertEquals("Replace Diamond Sword with Netherite Sword in inventory, off-hand",
                InventoryRules.describe("inventory.replace", Map.of(
                        "from", "minecraft:diamond_sword", "to", "minecraft:netherite_sword",
                        "tabs", new ArrayList<>(List.of("inventory", "offhand")))));
        assertEquals(List.of("inventory", "armor", "offhand"),
                InventoryRules.payloadTabs(List.of("inventory", "unknown", "armor", "offhand")));
        assertEquals(List.of("inventory", "armor", "offhand"), InventoryRules.payloadTabs(null));

        assertTrue(InventoryRules.isInventoryAction("inventory.clear"));
        assertTrue(InventoryRules.isInventoryAction("inventory.slot.set"));
        assertFalse(InventoryRules.isInventoryAction("give"));
        assertFalse(InventoryRules.isInventoryAction(null));
    }

    private static void assertBadRequest(Runnable call) {
        ApiException exception = assertThrows(ApiException.class, call::run);
        assertEquals(400, exception.status());
    }
}
