package dev.aloramia.playermanager.assets;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.aloramia.playermanager.compat.MathCompat;

import java.awt.image.BufferedImage;

/**
 * Resolves item model tint sources to ARGB colours and multiplies them onto
 * textures the same way the vanilla item renderer does.
 */
public final class TintResolver {

    private TintResolver() {
    }

    public record Tint(String type, int color) {
    }

    public static Tint parse(JsonObject source) {
        return parse(source, null);
    }

    public static Tint parse(JsonObject source, BufferedImage grassColormap) {
        String type = string(source, "type", "");
        int color = switch (type) {
            case "minecraft:constant" -> intValue(source, "value", 0xFFFFFFFF);
            case "minecraft:dye", "minecraft:potion", "minecraft:firework" ->
                    intValue(source, "default", 0xFFFFFFFF);
            case "minecraft:grass" -> grassColor(
                    doubleValue(source, "temperature", 0.5),
                    doubleValue(source, "downfall", 1.0),
                    grassColormap);
            default -> intValue(source, "default", 0xFFFFFFFF);
        };
        return new Tint(type, color);
    }

    /**
     * Samples the vanilla grass colormap (256x256, loaded from the client
     * jar) exactly like {@code GrassColor.get(temp, downfall)}. When the
     * colormap is unavailable an approximate HSV colour is returned.
     */
    public static int grassColor(double temperature, double downfall, BufferedImage colormap) {
        double t = MathCompat.clamp(temperature, 0.0, 1.0);
        double d = MathCompat.clamp(downfall, 0.0, 1.0);
        if (colormap != null && colormap.getWidth() >= 256 && colormap.getHeight() >= 256) {
            double rain = d * t;
            int x = (int) ((1.0 - t) * 255.0);
            int y = (int) ((1.0 - rain) * 255.0);
            return 0xFF000000 | (colormap.getRGB(x, y) & 0xFFFFFF);
        }
        float hue = 0.2857143F;
        float saturation = 0.45F + 0.1F * (float) (d - 0.5);
        float value = 0.85F + 0.05F * (float) (t - 0.5);
        return 0xFF000000 | hsvToRgb(hue, saturation, value);
    }

    public static int grassColor(double temperature, double downfall) {
        return grassColor(temperature, downfall, null);
    }

    /** Multiplies RGB channels by the tint colour and keeps the alpha channel. */
    public static BufferedImage apply(BufferedImage source, Tint tint) {
        if (tint == null) {
            return source;
        }
        int tr = (tint.color() >> 16) & 0xFF;
        int tg = (tint.color() >> 8) & 0xFF;
        int tb = tint.color() & 0xFF;
        int width = source.getWidth();
        int height = source.getHeight();
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int pixel = source.getRGB(x, y);
                int alpha = (pixel >>> 24) & 0xFF;
                if (alpha == 0) {
                    out.setRGB(x, y, 0);
                    continue;
                }
                int r = (((pixel >> 16) & 0xFF) * tr) / 255;
                int g = (((pixel >> 8) & 0xFF) * tg) / 255;
                int b = ((pixel & 0xFF) * tb) / 255;
                out.setRGB(x, y, (alpha << 24) | (r << 16) | (g << 8) | b);
            }
        }
        return out;
    }

    private static int hsvToRgb(float hue, float saturation, float value) {
        float h = (hue % 1.0F + 1.0F) % 1.0F * 6.0F;
        int sector = (int) Math.floor(h);
        float f = h - sector;
        float p = value * (1.0F - saturation);
        float q = value * (1.0F - saturation * f);
        float t = value * (1.0F - saturation * (1.0F - f));
        float r;
        float g;
        float b;
        switch (sector % 6) {
            case 0 -> {
                r = value;
                g = t;
                b = p;
            }
            case 1 -> {
                r = q;
                g = value;
                b = p;
            }
            case 2 -> {
                r = p;
                g = value;
                b = t;
            }
            case 3 -> {
                r = p;
                g = q;
                b = value;
            }
            case 4 -> {
                r = t;
                g = p;
                b = value;
            }
            default -> {
                r = value;
                g = p;
                b = q;
            }
        }
        return (clampByte(r) << 16) | (clampByte(g) << 8) | clampByte(b);
    }

    private static int clampByte(float value) {
        return MathCompat.clamp(Math.round(value * 255.0F), 0, 255);
    }

    private static String string(JsonObject object, String key, String fallback) {
        JsonElement value = object == null ? null : object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : fallback;
    }

    private static int intValue(JsonObject object, String key, int fallback) {
        JsonElement value = object == null ? null : object.get(key);
        if (value == null || !value.isJsonPrimitive()) {
            return fallback;
        }
        try {
            return value.getAsInt();
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static double doubleValue(JsonObject object, String key, double fallback) {
        JsonElement value = object == null ? null : object.get(key);
        if (value == null || !value.isJsonPrimitive()) {
            return fallback;
        }
        try {
            return value.getAsDouble();
        } catch (RuntimeException e) {
            return fallback;
        }
    }
}
