package dev.aloramia.playermanager.assets;

import io.papermc.paper.datacomponent.item.PotionContents;
import org.bukkit.Color;
import org.bukkit.Registry;
import org.bukkit.potion.PotionType;

import java.util.LinkedHashMap;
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
        Map<String, Integer> colors = new LinkedHashMap<>();
        try {
            for (PotionType type : Registry.POTION) {
                if (type == null || type.getKey() == null) {
                    continue;
                }
                try {
                    PotionContents contents = PotionContents.potionContents().potion(type).build();
                    Color color = contents.computeEffectiveColor();
                    if (color != null) {
                        colors.put(type.getKey().getKey(), 0xFF000000 | color.asRGB());
                    }
                } catch (RuntimeException ignored) {
                    // Skip a potion type the server cannot compute a colour for.
                }
            }
        } catch (RuntimeException ignored) {
            // Leave the table empty; base icons still extract with JSON defaults.
        }
        return colors;
    }
}
