package dev.aloramia.playermanager.compat;

import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;

import java.lang.reflect.Field;

/**
 * The max-health attribute constant was renamed between server generations
 * ({@code GENERIC_MAX_HEALTH} on 1.20–1.21.1, {@code MAX_HEALTH} on 1.21.3+).
 * Resolve it reflectively so one jar never links against a removed field.
 */
public final class AttributeCompat {

    private static volatile Attribute maxHealth;

    private AttributeCompat() {
    }

    public static Attribute maxHealthAttribute() {
        Attribute cached = maxHealth;
        if (cached != null) {
            return cached;
        }
        synchronized (AttributeCompat.class) {
            if (maxHealth != null) {
                return maxHealth;
            }
            Attribute resolved = fromField("MAX_HEALTH");
            if (resolved == null) {
                resolved = fromField("GENERIC_MAX_HEALTH");
            }
            if (resolved == null) {
                resolved = fromRegistry("max_health");
            }
            if (resolved == null) {
                resolved = fromRegistry("generic.max_health");
            }
            maxHealth = resolved;
            return resolved;
        }
    }

    private static Attribute fromField(String name) {
        try {
            Field field = Attribute.class.getField(name);
            Object value = field.get(null);
            if (value instanceof Attribute attribute) {
                return attribute;
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Try the next generation's name.
        }
        return null;
    }

    private static Attribute fromRegistry(String key) {
        try {
            NamespacedKey namespaced = NamespacedKey.fromString(key.contains(":") ? key : "minecraft:" + key);
            if (namespaced == null) {
                return null;
            }
            Attribute attribute = Registry.ATTRIBUTE.get(namespaced);
            return attribute;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    public static double maxHealth(Player player, double fallback) {
        if (player == null) {
            return fallback;
        }
        try {
            Attribute attribute = maxHealthAttribute();
            if (attribute == null) {
                return fallback;
            }
            AttributeInstance instance = player.getAttribute(attribute);
            return instance == null ? fallback : instance.getValue();
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }
}
