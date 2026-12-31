package dev.aloramia.playermanager.compat;

import org.bukkit.Registry;
import org.bukkit.potion.PotionEffectType;

import java.lang.reflect.Field;

/**
 * Registry constant names moved between server generations
 * ({@code Registry.EFFECT} appeared in 1.20.4, {@code POTION_EFFECT_TYPE}
 * is the 1.20 name and remains as a legacy alias on newer APIs). Resolve
 * names reflectively so the jar never hard-links the wrong constant.
 */
public final class RegistryCompat {

    private static volatile Registry<PotionEffectType> effects;

    private RegistryCompat() {
    }

    @SuppressWarnings("unchecked")
    public static Registry<PotionEffectType> effects() {
        Registry<PotionEffectType> cached = effects;
        if (cached != null) {
            return cached;
        }
        synchronized (RegistryCompat.class) {
            if (effects != null) {
                return effects;
            }
            Object value = registryField("EFFECT");
            if (!(value instanceof Registry<?>)) {
                value = registryField("POTION_EFFECT_TYPE");
            }
            if (value instanceof Registry<?> registry) {
                effects = (Registry<PotionEffectType>) registry;
                return effects;
            }
        }
        // Every supported Paper version exposes one of the two fields above.
        return null;
    }

    private static Object registryField(String name) {
        try {
            Field field = Registry.class.getField(name);
            return field.get(null);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }
}
