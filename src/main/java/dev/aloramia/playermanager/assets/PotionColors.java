package dev.aloramia.playermanager.assets;

import dev.aloramia.playermanager.compat.PotionCompat;

import java.util.Map;

/**
 * Captures the vanilla potion effect colours for the running server version
 * on the main thread. Extraction uses these to tint potion, splash potion,
 * lingering potion and tipped arrow variants.
 */
public final class PotionColors {

    private PotionColors() {
    }

    public static Map<String, Integer> capture() {
        return PotionCompat.captureColors();
    }
}
