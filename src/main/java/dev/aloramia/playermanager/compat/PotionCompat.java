package dev.aloramia.playermanager.compat;

import org.bukkit.Color;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionData;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Potion metadata moved from {@link PotionData} (base type + extended/upgraded
 * flags) to keyed {@link PotionType} variants in 1.20.5+. This class hides the
 * difference with reflection and a small legacy key table so the same code
 * works on 1.20 through 26.4.1.
 */
public final class PotionCompat {

    public static final int DEFAULT_WATER_COLOR = 0xFF385DC6;

    private static final Map<String, String> LEGACY_KEYS = Map.ofEntries(
            Map.entry("UNCRAFTABLE", "empty"),
            Map.entry("WATER", "water"),
            Map.entry("MUNDANE", "mundane"),
            Map.entry("THICK", "thick"),
            Map.entry("AWKWARD", "awkward"),
            Map.entry("NIGHT_VISION", "night_vision"),
            Map.entry("INVISIBILITY", "invisibility"),
            Map.entry("JUMP", "leaping"),
            Map.entry("FIRE_RESISTANCE", "fire_resistance"),
            Map.entry("SPEED", "swiftness"),
            Map.entry("SLOWNESS", "slowness"),
            Map.entry("WATER_BREATHING", "water_breathing"),
            Map.entry("INSTANT_HEAL", "healing"),
            Map.entry("INSTANT_DAMAGE", "harming"),
            Map.entry("POISON", "poison"),
            Map.entry("REGEN", "regeneration"),
            Map.entry("STRENGTH", "strength"),
            Map.entry("WEAKNESS", "weakness"),
            Map.entry("LUCK", "luck"),
            Map.entry("TURTLE_MASTER", "turtle_master"),
            Map.entry("SLOW_FALLING", "slow_falling"),
            Map.entry("HEALING", "healing"),
            Map.entry("HARMING", "harming"),
            Map.entry("LEAPING", "leaping"),
            Map.entry("SWIFTNESS", "swiftness"),
            Map.entry("REGENERATION", "regeneration"));

    private static final Method GET_BASE_POTION_TYPE = method(PotionMeta.class, "getBasePotionType");
    private static final Method SET_BASE_POTION_TYPE = method(PotionMeta.class, "setBasePotionType", PotionType.class);
    private static final Method POTION_TYPE_GET_KEY = method(PotionType.class, "getKey");
    private static final Object POTION_REGISTRY = registryField("POTION");

    private PotionCompat() {
    }

    private static Method method(Class<?> owner, String name, Class<?>... parameters) {
        try {
            return owner.getMethod(name, parameters);
        } catch (NoSuchMethodException | RuntimeException e) {
            return null;
        }
    }

    private static Object registryField(String name) {
        try {
            Field field = Registry.class.getField(name);
            return field.get(null);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /** Canonical potion key (without the minecraft namespace) for a stack's meta. */
    public static String keyOf(PotionMeta meta) {
        if (meta == null) {
            return null;
        }
        PotionType modern = basePotionType(meta);
        if (modern != null) {
            return keyOf(modern);
        }
        try {
            PotionData data = meta.getBasePotionData();
            if (data == null) {
                return null;
            }
            return keyOf(data);
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static String keyOf(PotionData data) {
        if (data == null || data.getType() == null) {
            return null;
        }
        String base = keyOf(data.getType());
        if (data.isExtended()) {
            return "long_" + base;
        }
        if (data.isUpgraded()) {
            return "strong_" + base;
        }
        return base;
    }

    public static String keyOf(PotionType type) {
        if (type == null) {
            return null;
        }
        if (POTION_TYPE_GET_KEY != null) {
            try {
                Object key = POTION_TYPE_GET_KEY.invoke(type);
                if (key instanceof NamespacedKey namespaced) {
                    return namespaced.getKey();
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Fall back to the enum-name table below.
            }
        }
        return legacyKey(type.name());
    }

    public static String legacyKey(String enumName) {
        String name = enumName == null ? "" : enumName.toUpperCase(Locale.ROOT);
        if (name.startsWith("LONG_")) {
            return "long_" + legacyBaseKey(name.substring("LONG_".length()));
        }
        if (name.startsWith("STRONG_")) {
            return "strong_" + legacyBaseKey(name.substring("STRONG_".length()));
        }
        return legacyBaseKey(name);
    }

    private static String legacyBaseKey(String name) {
        String mapped = LEGACY_KEYS.get(name);
        return mapped != null ? mapped : name.toLowerCase(Locale.ROOT);
    }

    private static PotionType basePotionType(PotionMeta meta) {
        if (GET_BASE_POTION_TYPE == null) {
            return null;
        }
        try {
            Object value = GET_BASE_POTION_TYPE.invoke(meta);
            return value instanceof PotionType type ? type : null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /**
     * Sets the base potion on a meta from a key like "night_vision" or
     * "long_night_vision". Unknown keys return false without changing the meta.
     */
    public static boolean applyBasePotion(PotionMeta meta, String rawKey) {
        if (meta == null || rawKey == null || rawKey.isBlank()) {
            return false;
        }
        String key = rawKey.trim().toLowerCase(Locale.ROOT);
        if (key.startsWith("minecraft:")) {
            key = key.substring("minecraft:".length());
        }
        if (SET_BASE_POTION_TYPE != null) {
            PotionType type = resolveModernType(key);
            if (type != null) {
                try {
                    SET_BASE_POTION_TYPE.invoke(meta, type);
                    return true;
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // Try the legacy PotionData path below.
                }
            }
        }
        return applyLegacyPotion(meta, key);
    }

    private static PotionType resolveModernType(String key) {
        if (POTION_REGISTRY instanceof Registry<?> registry) {
            try {
                NamespacedKey namespaced = NamespacedKey.fromString("minecraft:" + key);
                if (namespaced != null) {
                    Object value = registry.get(namespaced);
                    if (value instanceof PotionType type) {
                        return type;
                    }
                }
            } catch (RuntimeException ignored) {
                // Some servers do not expose the potion registry.
            }
        }
        for (PotionType candidate : PotionType.values()) {
            if (key.equals(keyOf(candidate))) {
                return candidate;
            }
        }
        return null;
    }

    @SuppressWarnings("deprecation")
    private static boolean applyLegacyPotion(PotionMeta meta, String key) {
        String baseKey = key;
        boolean extended = false;
        boolean upgraded = false;
        if (baseKey.startsWith("long_")) {
            extended = true;
            baseKey = baseKey.substring("long_".length());
        } else if (baseKey.startsWith("strong_")) {
            upgraded = true;
            baseKey = baseKey.substring("strong_".length());
        }
        PotionType base = resolveLegacyBase(baseKey);
        if (base == null) {
            return false;
        }
        try {
            meta.setBasePotionData(new PotionData(base, extended, upgraded));
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static PotionType resolveLegacyBase(String baseKey) {
        for (PotionType candidate : PotionType.values()) {
            String name = candidate.name();
            if (name.startsWith("LONG_") || name.startsWith("STRONG_")) {
                // Modern enum: match full keys directly during normal resolution.
                continue;
            }
            if (baseKey.equals(legacyKey(name))) {
                return candidate;
            }
        }
        // Last resort: match the raw enum name.
        try {
            return PotionType.valueOf(baseKey.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    /**
     * Builds a colour table keyed by the same potion keys used for icon files.
     * Uses the server's exact data-component colour when available, otherwise
     * computes the vanilla average effect colour via the stable API.
     */
    public static Map<String, Integer> captureColors() {
        Map<String, Integer> colors = new LinkedHashMap<>();
        try {
            Object registry = POTION_REGISTRY;
            if (registry instanceof Registry<?> potionRegistry) {
                for (Object value : potionRegistry) {
                    if (value instanceof PotionType type) {
                        putColor(colors, keyOf(type), colorOf(type));
                    }
                }
            } else {
                for (PotionType type : PotionType.values()) {
                    String key = keyOf(type);
                    int color = colorOf(type);
                    putColor(colors, key, color);
                    if (!key.startsWith("long_") && !key.startsWith("strong_")) {
                        if (type.isExtendable()) {
                            putColor(colors, "long_" + key, color);
                        }
                        if (type.isUpgradeable()) {
                            putColor(colors, "strong_" + key, color);
                        }
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // Leave the table empty; base icons still extract with JSON defaults.
        }
        return colors;
    }

    private static void putColor(Map<String, Integer> colors, String key, int color) {
        if (key != null && !key.isBlank()) {
            colors.putIfAbsent(key, color);
        }
    }

    private static int colorOf(PotionType type) {
        Integer exact = exactColor(type);
        if (exact != null) {
            return exact;
        }
        try {
            PotionEffectType effect = type.getEffectType();
            if (effect == null) {
                return DEFAULT_WATER_COLOR;
            }
            Color color = effect.getColor();
            if (color == null) {
                return DEFAULT_WATER_COLOR;
            }
            return 0xFF000000 | color.asRGB();
        } catch (RuntimeException e) {
            return DEFAULT_WATER_COLOR;
        }
    }

    /**
     * Uses Paper's PotionContents colour helper when the running server ships
     * it (1.20.5+), preserving exact vanilla colours. Returns null otherwise.
     */
    private static Integer exactColor(PotionType type) {
        try {
            Class<?> contentsClass = Class.forName("io.papermc.paper.datacomponent.item.PotionContents");
            Object builder = contentsClass.getMethod("potionContents").invoke(null);
            Method potionMethod = builder.getClass().getMethod("potion", PotionType.class);
            Object updated = potionMethod.invoke(builder, type);
            Object built = updated.getClass().getMethod("build").invoke(updated);
            Method colorMethod = contentsClass.getMethod("computeEffectiveColor");
            Object color = colorMethod.invoke(built);
            if (color instanceof Color c) {
                return 0xFF000000 | c.asRGB();
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Older server or API shape; use the effect-colour fallback.
        }
        return null;
    }
}
