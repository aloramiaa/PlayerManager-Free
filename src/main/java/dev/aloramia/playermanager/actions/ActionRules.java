package dev.aloramia.playermanager.actions;

import dev.aloramia.playermanager.inventory.InventoryRules;
import dev.aloramia.playermanager.moderation.Permissions;
import dev.aloramia.playermanager.web.ApiException;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * Validation and payload shaping for player actions. Kept free of scheduler
 * and player access so each rule can be unit tested on its own.
 */
public final class ActionRules {

    public static final int MAX_MESSAGE_LENGTH = 500;
    public static final int MIN_DURATION_SECONDS = 1;
    public static final int MAX_DURATION_SECONDS = 604_800;
    public static final int MAX_AMPLIFIER = 255;
    public static final int MAX_GIVE_AMOUNT = 2304;
    public static final int MAX_XP_LEVEL = 100_000;
    public static final double MIN_HEALTH = 1.0;
    public static final double MAX_HEALTH = 20.0;
    public static final int MAX_FOOD = 20;
    private static final double MAX_HORIZONTAL = 30_000_000.0;
    private static final double MIN_Y = -2048.0;
    private static final double MAX_Y = 2048.0;

    private ActionRules() {
    }

    public static Map<String, Object> message(String raw) {
        String message = raw == null ? "" : raw.trim();
        if (message.isEmpty()) {
            throw ApiException.badRequest("A message is required.");
        }
        if (message.length() > MAX_MESSAGE_LENGTH) {
            throw ApiException.badRequest("The message must be " + MAX_MESSAGE_LENGTH + " characters or fewer.");
        }
        return payload("message", message);
    }

    public static Map<String, Object> teleport(String rawMode, String rawWorld, Double x, Double y, Double z,
                                               Float yaw, Float pitch) {
        String mode = rawMode == null ? "" : rawMode.trim().toLowerCase(Locale.ROOT);
        String world = cleanWorld(rawWorld);
        if (mode.equals("spawn")) {
            Map<String, Object> payload = payload("mode", "spawn");
            if (world != null) {
                payload.put("world", world);
            }
            return payload;
        }
        if (!mode.equals("coordinates")) {
            throw ApiException.badRequest("Teleport mode must be 'spawn' or 'coordinates'.");
        }
        if (x == null || y == null || z == null) {
            throw ApiException.badRequest("X, Y and Z coordinates are required.");
        }
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            throw ApiException.badRequest("Coordinates must be valid numbers.");
        }
        if (Math.abs(x) > MAX_HORIZONTAL || Math.abs(z) > MAX_HORIZONTAL) {
            throw ApiException.badRequest("X and Z must be between -30,000,000 and 30,000,000.");
        }
        if (y < MIN_Y || y > MAX_Y) {
            throw ApiException.badRequest("Y must be between -2048 and 2048.");
        }
        if (yaw != null && !Float.isFinite(yaw)) {
            throw ApiException.badRequest("Yaw must be a valid number.");
        }
        if (pitch != null && !Float.isFinite(pitch)) {
            throw ApiException.badRequest("Pitch must be a valid number.");
        }
        Map<String, Object> payload = payload("mode", "coordinates");
        if (world != null) {
            payload.put("world", world);
        }
        payload.put("x", x);
        payload.put("y", y);
        payload.put("z", z);
        if (yaw != null) {
            payload.put("yaw", yaw);
        }
        if (pitch != null) {
            payload.put("pitch", pitch);
        }
        return payload;
    }

    public static Map<String, Object> gamemode(String raw) {
        String value = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!value.equals("SURVIVAL") && !value.equals("CREATIVE")
                && !value.equals("ADVENTURE") && !value.equals("SPECTATOR")) {
            throw ApiException.badRequest("Choose a valid game mode: survival, creative, adventure or spectator.");
        }
        return payload("gamemode", value);
    }

    public static Map<String, Object> give(String rawItem, Integer rawAmount,
                                           Function<String, String> itemResolver) {
        String requested = rawItem == null ? "" : rawItem.trim().toLowerCase(Locale.ROOT);
        if (requested.isEmpty()) {
            throw ApiException.badRequest("Choose an item to give.");
        }
        String key = itemResolver.apply(requested);
        if (key == null) {
            throw ApiException.badRequest("'" + rawItem + "' is not a valid item.");
        }
        int amount = rawAmount == null ? 1 : rawAmount;
        if (amount < 1 || amount > MAX_GIVE_AMOUNT) {
            throw ApiException.badRequest("Amount must be between 1 and " + MAX_GIVE_AMOUNT + ".");
        }
        Map<String, Object> payload = payload("item", key);
        payload.put("amount", amount);
        return payload;
    }

    public static Map<String, Object> effect(String rawEffect, Integer rawDurationSeconds, Integer rawAmplifier,
                                             Boolean ambient, Boolean particles,
                                             Function<String, String> effectResolver) {
        String requested = rawEffect == null ? "" : rawEffect.trim().toLowerCase(Locale.ROOT).replace(' ', '_');
        if (requested.isEmpty()) {
            throw ApiException.badRequest("Choose a potion effect.");
        }
        if (!requested.contains(":")) {
            requested = "minecraft:" + requested;
        }
        String key = effectResolver.apply(requested);
        if (key == null) {
            throw ApiException.badRequest("'" + rawEffect + "' is not a valid potion effect.");
        }
        int duration = rawDurationSeconds == null ? 60 : rawDurationSeconds;
        if (duration < MIN_DURATION_SECONDS || duration > MAX_DURATION_SECONDS) {
            throw ApiException.badRequest("Duration must be between " + MIN_DURATION_SECONDS
                    + " and " + MAX_DURATION_SECONDS + " seconds.");
        }
        int amplifier = rawAmplifier == null ? 0 : rawAmplifier;
        if (amplifier < 0 || amplifier > MAX_AMPLIFIER) {
            throw ApiException.badRequest("Amplifier must be between 0 and " + MAX_AMPLIFIER + ".");
        }
        Map<String, Object> payload = payload("effect", key);
        payload.put("durationSeconds", duration);
        payload.put("amplifier", amplifier);
        payload.put("ambient", Boolean.TRUE.equals(ambient));
        payload.put("particles", particles == null || particles);
        return payload;
    }

    public static Map<String, Object> vitals(Double health, Integer food, Integer xpLevel) {
        if (health == null && food == null && xpLevel == null) {
            throw ApiException.badRequest("Set at least one of health, hunger or XP level.");
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        if (health != null) {
            if (!Double.isFinite(health) || health < MIN_HEALTH || health > MAX_HEALTH) {
                throw ApiException.badRequest("Health must be between " + (int) MIN_HEALTH + " and " + (int) MAX_HEALTH + ".");
            }
            payload.put("health", health);
        }
        if (food != null) {
            if (food < 0 || food > MAX_FOOD) {
                throw ApiException.badRequest("Hunger must be between 0 and " + MAX_FOOD + ".");
            }
            payload.put("food", food);
        }
        if (xpLevel != null) {
            if (xpLevel < 0 || xpLevel > MAX_XP_LEVEL) {
                throw ApiException.badRequest("XP level must be between 0 and " + MAX_XP_LEVEL + ".");
            }
            payload.put("xpLevel", xpLevel);
        }
        return payload;
    }

    public static Map<String, Object> empty() {
        return new LinkedHashMap<>();
    }

    public static void confirmWipe(String confirmName, String targetName) {
        if (confirmName == null || targetName == null
                || !confirmName.trim().equalsIgnoreCase(targetName.trim())) {
            throw ApiException.badRequest("Type the player's name exactly to confirm the wipe.");
        }
    }

    public static boolean eligibleOffline(String action) {
        return !"kill".equals(action);
    }

    public static String auditAction(String action) {
        return "action." + action;
    }

    public static String permissionFor(String action) {
        return switch (action) {
            case "message" -> Permissions.ACTION_MESSAGE;
            case "teleport" -> Permissions.ACTION_TELEPORT;
            case "gamemode" -> Permissions.ACTION_GAMEMODE;
            case "kill" -> Permissions.ACTION_KILL;
            case "heal" -> Permissions.ACTION_HEAL;
            case "feed" -> Permissions.ACTION_FEED;
            case "give" -> Permissions.ACTION_GIVE;
            case "effects.add", "effects.clear" -> Permissions.ACTION_EFFECTS;
            case "vitals" -> Permissions.ACTION_VITALS;
            case "inventory.clear" -> Permissions.ACTION_INVENTORY;
            case "inventory.slot.set", "inventory.slot.clear", "inventory.tab.clear",
                 "inventory.enchant", "inventory.trim", "inventory.replace" -> Permissions.INVENTORY_EDIT;
            case "wipe" -> Permissions.ACTION_WIPE;
            case "stats.reset" -> Permissions.ACTION_STATS_RESET;
            case "advancements.reset" -> Permissions.ACTION_ADVANCEMENTS_RESET;
            case "restore" -> Permissions.ACTION_RESTORE;
            default -> null;
        };
    }

    public static String describe(String action, Map<String, Object> payload) {
        Map<String, Object> data = payload == null ? Map.of() : payload;
        return switch (action) {
            case "message" -> "Message: " + stringValue(data.get("message"));
            case "teleport" -> describeTeleport(data);
            case "gamemode" -> "Set game mode to " + titleCase(stringValue(data.get("gamemode")));
            case "kill" -> "Kill player";
            case "heal" -> "Heal to full health";
            case "feed" -> "Restore hunger";
            case "give" -> "Give " + intValue(data.get("amount"), 1) + " × "
                    + prettyKey(stringValue(data.get("item")));
            case "effects.add" -> "Add " + prettyKey(stringValue(data.get("effect")))
                    + " " + romanLevel(intValue(data.get("amplifier"), 0) + 1)
                    + " for " + intValue(data.get("durationSeconds"), 60) + "s";
            case "effects.clear" -> "Clear all potion effects";
            case "vitals" -> describeVitals(data);
            case "inventory.clear" -> "Clear inventory";
            case "wipe" -> "Wipe player data";
            case "stats.reset" -> "Reset statistics";
            case "advancements.reset" -> "Reset advancements";
            case "restore" -> "Restore player data from " + prettyKey(stringValue(data.get("kind"))) + " backup";
            default -> action.startsWith("inventory.") ? InventoryRules.describe(action, data) : action;
        };
    }

    private static String describeTeleport(Map<String, Object> data) {
        String mode = stringValue(data.get("mode"));
        if (mode.equals("spawn")) {
            String world = stringValue(data.get("world"));
            return world.isEmpty() ? "Teleport to world spawn" : "Teleport to " + world + " spawn";
        }
        String world = stringValue(data.get("world"));
        String coords = formatNumber(data.get("x")) + ", " + formatNumber(data.get("y")) + ", " + formatNumber(data.get("z"));
        return world.isEmpty() ? "Teleport to " + coords : "Teleport to " + coords + " in " + world;
    }

    private static String describeVitals(Map<String, Object> data) {
        StringBuilder parts = new StringBuilder();
        if (data.get("health") != null) {
            parts.append("health ").append(formatNumber(data.get("health")));
        }
        if (data.get("food") != null) {
            appendPart(parts, "hunger " + intValue(data.get("food"), 20));
        }
        if (data.get("xpLevel") != null) {
            appendPart(parts, "XP level " + intValue(data.get("xpLevel"), 0));
        }
        return "Set " + parts;
    }

    private static void appendPart(StringBuilder builder, String part) {
        if (!builder.isEmpty()) {
            builder.append(", ");
        }
        builder.append(part);
    }

    public static String prettyKey(String raw) {
        String value = raw == null ? "" : raw;
        int colon = value.indexOf(':');
        if (colon >= 0) {
            value = value.substring(colon + 1);
        }
        value = value.replace('_', ' ').trim();
        if (value.isEmpty()) {
            return raw == null ? "" : raw;
        }
        StringBuilder builder = new StringBuilder(value.length());
        boolean capitalize = true;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isWhitespace(c)) {
                capitalize = true;
                builder.append(c);
            } else if (capitalize) {
                builder.append(Character.toUpperCase(c));
                capitalize = false;
            } else {
                builder.append(c);
            }
        }
        return builder.toString();
    }

    public static String romanLevel(int level) {
        if (level <= 0) {
            return "";
        }
        if (level > 10) {
            return Integer.toString(level);
        }
        String[] romans = {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
        return romans[level];
    }

    private static String titleCase(String raw) {
        String value = raw == null ? "" : raw.toLowerCase(Locale.ROOT);
        return value.isEmpty() ? "" : Character.toUpperCase(value.charAt(0)) + value.substring(1);
    }

    private static String cleanWorld(String raw) {
        if (raw == null) {
            return null;
        }
        String world = raw.trim();
        if (world.isEmpty()) {
            return null;
        }
        if (world.length() > 128) {
            throw ApiException.badRequest("World name is too long.");
        }
        return world;
    }

    private static Map<String, Object> payload(String key, Object value) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(key, value);
        return payload;
    }

    public static String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    public static int intValue(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value == null) {
            return fallback;
        }
        try {
            return (int) Math.round(Double.parseDouble(value.toString()));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public static double doubleValue(Object value, double fallback) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value == null) {
            return fallback;
        }
        try {
            return Double.parseDouble(value.toString());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String formatNumber(Object value) {
        double number = doubleValue(value, 0);
        if (number == Math.rint(number)) {
            return Long.toString((long) number);
        }
        return Double.toString(Math.round(number * 100.0) / 100.0);
    }
}
