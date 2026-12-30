package dev.aloramia.playermanager.actions;

import dev.aloramia.playermanager.moderation.Permissions;
import dev.aloramia.playermanager.web.ApiException;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ActionRulesTest {

    @Test
    void validatesMessages() {
        assertEquals("Hello there", ActionRules.message("  Hello there  ").get("message"));
        assertBadRequest(() -> ActionRules.message("   "));
        assertBadRequest(() -> ActionRules.message("x".repeat(ActionRules.MAX_MESSAGE_LENGTH + 1)));
    }

    @Test
    void validatesTeleportModesAndCoordinates() {
        Map<String, Object> spawn = ActionRules.teleport("spawn", " ", null, null, null, null, null);
        assertEquals("spawn", spawn.get("mode"));
        assertFalse(spawn.containsKey("world"));

        Map<String, Object> coords = ActionRules.teleport("coordinates", "world_nether", 10.5, 64.0, -20.0, 90f, 10f);
        assertEquals("coordinates", coords.get("mode"));
        assertEquals("world_nether", coords.get("world"));
        assertEquals(10.5, coords.get("x"));
        assertEquals(64.0, coords.get("y"));
        assertEquals(-20.0, coords.get("z"));

        assertBadRequest(() -> ActionRules.teleport("teleport", null, 1.0, 2.0, 3.0, null, null));
        assertBadRequest(() -> ActionRules.teleport("coordinates", null, 1.0, null, 3.0, null, null));
        assertBadRequest(() -> ActionRules.teleport("coordinates", null, 40_000_000.0, 64.0, 0.0, null, null));
        assertBadRequest(() -> ActionRules.teleport("coordinates", null, 0.0, 5000.0, 0.0, null, null));
        assertBadRequest(() -> ActionRules.teleport("coordinates", null, Double.NaN, 64.0, 0.0, null, null));
    }

    @Test
    void validatesGameModes() {
        assertEquals("CREATIVE", ActionRules.gamemode("creative").get("gamemode"));
        assertBadRequest(() -> ActionRules.gamemode("hardcore"));
        assertBadRequest(() -> ActionRules.gamemode(null));
    }

    @Test
    void validatesGiveItemsAndAmounts() {
        Map<String, Object> payload = ActionRules.give("minecraft:diamond", 12, ActionRulesTest::resolveItem);
        assertEquals("minecraft:diamond", payload.get("item"));
        assertEquals(12, payload.get("amount"));
        assertEquals(1, ActionRules.give("stone", null, ActionRulesTest::resolveItem).get("amount"));

        assertBadRequest(() -> ActionRules.give("not_a_real_item", 1, ActionRulesTest::resolveItem));
        assertBadRequest(() -> ActionRules.give("air", 1, ActionRulesTest::resolveItem));
        assertBadRequest(() -> ActionRules.give("diamond", 0, ActionRulesTest::resolveItem));
        assertBadRequest(() -> ActionRules.give("diamond", ActionRules.MAX_GIVE_AMOUNT + 1, ActionRulesTest::resolveItem));
    }

    @Test
    void validatesEffects() {
        Map<String, Object> payload = ActionRules.effect("speed", 30, 1, true, false, ActionRulesTest::resolveEffect);
        assertEquals("minecraft:speed", payload.get("effect"));
        assertEquals(30, payload.get("durationSeconds"));
        assertEquals(1, payload.get("amplifier"));
        assertEquals(true, payload.get("ambient"));
        assertEquals(false, payload.get("particles"));

        Map<String, Object> defaults = ActionRules.effect("minecraft:night_vision", null, null, null, null,
                ActionRulesTest::resolveEffect);
        assertEquals(60, defaults.get("durationSeconds"));
        assertEquals(0, defaults.get("amplifier"));
        assertEquals(true, defaults.get("particles"));

        assertBadRequest(() -> ActionRules.effect("not_an_effect", 30, 0, null, null, ActionRulesTest::resolveEffect));
        assertBadRequest(() -> ActionRules.effect("speed", 0, 0, null, null, ActionRulesTest::resolveEffect));
        assertBadRequest(() -> ActionRules.effect("speed", ActionRules.MAX_DURATION_SECONDS + 1, 0, null, null, ActionRulesTest::resolveEffect));
        assertBadRequest(() -> ActionRules.effect("speed", 30, -1, null, null, ActionRulesTest::resolveEffect));
        assertBadRequest(() -> ActionRules.effect("speed", 30, 300, null, null, ActionRulesTest::resolveEffect));
    }

    @Test
    void validatesVitals() {
        Map<String, Object> payload = ActionRules.vitals(12.5, 8, 30);
        assertEquals(12.5, payload.get("health"));
        assertEquals(8, payload.get("food"));
        assertEquals(30, payload.get("xpLevel"));
        assertEquals(Map.of("food", 20), ActionRules.vitals(null, 20, null));

        assertBadRequest(() -> ActionRules.vitals(null, null, null));
        assertBadRequest(() -> ActionRules.vitals(0.0, null, null));
        assertBadRequest(() -> ActionRules.vitals(21.0, null, null));
        assertBadRequest(() -> ActionRules.vitals(null, 21, null));
        assertBadRequest(() -> ActionRules.vitals(null, -1, null));
        assertBadRequest(() -> ActionRules.vitals(null, null, -1));
    }

    @Test
    void requiresExactNameToConfirmWipe() {
        ActionRules.confirmWipe("Alice", "Alice");
        ActionRules.confirmWipe(" alice ", "Alice");
        assertBadRequest(() -> ActionRules.confirmWipe("Bob", "Alice"));
        assertBadRequest(() -> ActionRules.confirmWipe("", "Alice"));
        assertBadRequest(() -> ActionRules.confirmWipe(null, "Alice"));
    }

    @Test
    void mapsActionsToPermissionsAndOfflineEligibility() {
        assertEquals(Permissions.ACTION_MESSAGE, ActionRules.permissionFor("message"));
        assertEquals(Permissions.ACTION_TELEPORT, ActionRules.permissionFor("teleport"));
        assertEquals(Permissions.ACTION_EFFECTS, ActionRules.permissionFor("effects.add"));
        assertEquals(Permissions.ACTION_EFFECTS, ActionRules.permissionFor("effects.clear"));
        assertEquals(Permissions.ACTION_WIPE, ActionRules.permissionFor("wipe"));
        assertEquals(Permissions.ACTION_STATS_RESET, ActionRules.permissionFor("stats.reset"));
        assertEquals(Permissions.ACTION_ADVANCEMENTS_RESET, ActionRules.permissionFor("advancements.reset"));
        assertEquals("action.give", ActionRules.auditAction("give"));

        assertFalse(ActionRules.eligibleOffline("kill"));
        assertTrue(ActionRules.eligibleOffline("message"));
        assertTrue(ActionRules.eligibleOffline("wipe"));
        assertTrue(ActionRules.eligibleOffline("teleport"));
        assertTrue(ActionRules.eligibleOffline("stats.reset"));
        assertTrue(ActionRules.eligibleOffline("advancements.reset"));
    }

    @Test
    void describesQueuedActionsForThePanel() {
        assertEquals("Message: Hello", ActionRules.describe("message", Map.of("message", "Hello")));
        assertEquals("Teleport to world spawn", ActionRules.describe("teleport", Map.of("mode", "spawn")));
        assertEquals("Teleport to 1, 64, -2 in world", ActionRules.describe("teleport",
                Map.of("mode", "coordinates", "x", 1.0, "y", 64.0, "z", -2.0, "world", "world")));
        assertEquals("Set game mode to Creative", ActionRules.describe("gamemode", Map.of("gamemode", "CREATIVE")));
        assertEquals("Give 16 × Diamond Sword", ActionRules.describe("give",
                Map.of("item", "minecraft:diamond_sword", "amount", 16.0)));
        assertEquals("Add Speed II for 60s", ActionRules.describe("effects.add",
                Map.of("effect", "minecraft:speed", "amplifier", 1.0, "durationSeconds", 60.0)));
        assertEquals("Set health 10, hunger 5, XP level 7", ActionRules.describe("vitals",
                Map.of("health", 10.0, "food", 5.0, "xpLevel", 7.0)));
        assertEquals("Wipe player data", ActionRules.describe("wipe", Map.of()));
        assertEquals("Reset statistics", ActionRules.describe("stats.reset", Map.of()));
        assertEquals("Reset advancements", ActionRules.describe("advancements.reset", Map.of()));
    }

    private static String resolveItem(String requested) {
        if (requested.equals("air") || requested.equals("not_a_real_item")) {
            return null;
        }
        return requested.contains(":") ? requested : "minecraft:" + requested;
    }

    private static String resolveEffect(String requested) {
        if (requested.equals("minecraft:not_an_effect")) {
            return null;
        }
        return requested;
    }

    private static void assertBadRequest(ThrowingRunnable call) {
        ApiException exception = assertThrows(ApiException.class, call::run);
        assertEquals(400, exception.status());
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run();
    }
}
