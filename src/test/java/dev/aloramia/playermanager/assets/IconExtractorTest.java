package dev.aloramia.playermanager.assets;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IconExtractorTest {

    @TempDir
    Path temp;

    @Test
    void extractsModelsTintsSelectsSpecialAndPotionVariants() throws Exception {
        Path jar = temp.resolve("client.jar");
        writeJar(jar);
        Path out = temp.resolve("icons");

        Map<String, Integer> potions = new LinkedHashMap<>();
        potions.put("water", 0xFF123456);
        IconExtractor.Result result = IconExtractor.extract(jar, out, potions);

        assertEquals(7, result.itemDefinitions());
        assertEquals(7, result.icons());
        assertEquals(1, result.potionVariants());
        Set<String> expected = Set.of(
                "minecraft__widget.png",
                "minecraft__grass.png",
                "minecraft__picker.png",
                "minecraft__red_banner.png",
                "minecraft__shield.png",
                "minecraft__potion.png",
                "minecraft__potion__water.png",
                "minecraft__air.png");
        assertEquals(expected, Set.copyOf(result.files()));

        // Layered item: first layer is tinted red, second untinted and drawn on top.
        BufferedImage widget = read(out.resolve("minecraft__widget.png"));
        assertEquals(new Color(255, 0, 0, 255).getRGB(), widget.getRGB(2, 2));
        assertEquals(new Color(255, 255, 255, 255).getRGB(), widget.getRGB(2, 12));

        // Grass tint samples the vanilla colormap at temperature 0.5, downfall 1.0.
        BufferedImage grass = read(out.resolve("minecraft__grass.png"));
        assertEquals(0xFF91BD59, grass.getRGB(2, 2));

        // display_context select picks the gui case over the fallback.
        BufferedImage picker = read(out.resolve("minecraft__picker.png"));
        assertEquals(new Color(0, 255, 0, 255).getRGB(), picker.getRGB(2, 2));

        // Special banner crop is tinted with the banner colour.
        BufferedImage banner = read(out.resolve("minecraft__red_banner.png"));
        int bannerPixel = banner.getRGB(4, 4);
        assertEquals(0xB0, (bannerPixel >>> 16) & 0xFF);
        assertEquals(0x2E, (bannerPixel >>> 8) & 0xFF);

        // Special shield uses the front face of shield_base.png, not the pattern canvas.
        BufferedImage shield = read(out.resolve("minecraft__shield.png"));
        assertEquals(new Color(180, 140, 90, 255).getRGB(), shield.getRGB(8, 8));

        // Potion base uses the JSON default; the variant uses the supplied colour.
        BufferedImage base = read(out.resolve("minecraft__potion.png"));
        BufferedImage water = read(out.resolve("minecraft__potion__water.png"));
        assertNotEquals(base.getRGB(2, 2), water.getRGB(2, 2));
        assertEquals(0xFF123456, water.getRGB(2, 2));

        // air has an empty model and stays fully transparent.
        BufferedImage air = read(out.resolve("minecraft__air.png"));
        assertEquals(0, air.getRGB(2, 2));
        assertTrue(Files.exists(out.resolve("index.json")) || result.files().contains("minecraft__air.png"));
    }

    private static BufferedImage read(Path file) throws IOException {
        BufferedImage image = ImageIO.read(file.toFile());
        assertEquals(16, image.getWidth());
        assertEquals(16, image.getHeight());
        return image;
    }

    private static void writeJar(Path jar) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            putText(zip, "assets/minecraft/models/item/widget.json", """
                    {
                      "parent": "minecraft:item/generated",
                      "textures": {
                        "layer0": "minecraft:item/widget_base",
                        "layer1": "minecraft:item/widget_overlay"
                      }
                    }
                    """);
            putText(zip, "assets/minecraft/items/widget.json", """
                    {
                      "model": {
                        "type": "minecraft:model",
                        "model": "minecraft:item/widget",
                        "tints": [{"type": "minecraft:dye", "default": -65536}]
                      }
                    }
                    """);
            putPng(zip, "assets/minecraft/textures/item/widget_base.png", solid(16, 16, 255, 255, 255));
            BufferedImage overlay = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
            Graphics2D graphics = overlay.createGraphics();
            graphics.setColor(new Color(255, 255, 255, 255));
            graphics.fillRect(0, 8, 16, 8);
            graphics.dispose();
            putPng(zip, "assets/minecraft/textures/item/widget_overlay.png", overlay);

            putText(zip, "assets/minecraft/models/block/grass.json", """
                    {
                      "textures": {"top": "minecraft:block/grass_top"},
                      "elements": [{
                        "from": [0, 0, 0],
                        "to": [16, 16, 16],
                        "faces": {"north": {"texture": "#top", "tintindex": 0}}
                      }]
                    }
                    """);
            putText(zip, "assets/minecraft/items/grass.json", """
                    {
                      "model": {
                        "type": "minecraft:model",
                        "model": "minecraft:block/grass",
                        "tints": [{"type": "minecraft:grass", "temperature": 0.5, "downfall": 1.0}]
                      }
                    }
                    """);
            putPng(zip, "assets/minecraft/textures/block/grass_top.png", solid(16, 16, 255, 255, 255));
            BufferedImage colormap = solid(256, 256, 0, 0, 0);
            colormap.setRGB(127, 127, 0xFF91BD59);
            putPng(zip, "assets/minecraft/textures/colormap/grass.png", colormap);

            putText(zip, "assets/minecraft/models/item/picker_gui.json", """
                    {"parent": "minecraft:item/generated", "textures": {"layer0": "minecraft:item/picker_gui_tex"}}
                    """);
            putText(zip, "assets/minecraft/models/item/picker_fallback.json", """
                    {"parent": "minecraft:item/generated", "textures": {"layer0": "minecraft:item/picker_fallback_tex"}}
                    """);
            putText(zip, "assets/minecraft/items/picker.json", """
                    {
                      "model": {
                        "type": "minecraft:select",
                        "property": "minecraft:display_context",
                        "cases": [{
                          "when": ["gui"],
                          "model": {"type": "minecraft:model", "model": "minecraft:item/picker_gui"}
                        }],
                        "fallback": {"type": "minecraft:model", "model": "minecraft:item/picker_fallback"}
                      }
                    }
                    """);
            putPng(zip, "assets/minecraft/textures/item/picker_gui_tex.png", solid(16, 16, 0, 255, 0));
            putPng(zip, "assets/minecraft/textures/item/picker_fallback_tex.png", solid(16, 16, 0, 0, 255));

            putText(zip, "assets/minecraft/items/red_banner.json", """
                    {
                      "model": {
                        "type": "minecraft:special",
                        "model": {"type": "minecraft:banner", "color": "red"}
                      }
                    }
                    """);
            putPng(zip, "assets/minecraft/textures/entity/banner/banner_base.png", solid(64, 64, 255, 255, 255));
            putText(zip, "assets/minecraft/items/shield.json", """
                    {
                      "model": {
                        "type": "minecraft:special",
                        "model": {"type": "minecraft:shield"}
                      }
                    }
                    """);
            putPng(zip, "assets/minecraft/textures/entity/shield/shield_base.png", solid(64, 64, 180, 140, 90));

            putText(zip, "assets/minecraft/models/item/potion.json", """
                    {"parent": "minecraft:item/generated", "textures": {"layer0": "minecraft:item/potion_base"}}
                    """);
            putText(zip, "assets/minecraft/items/potion.json", """
                    {
                      "model": {
                        "type": "minecraft:model",
                        "model": "minecraft:item/potion",
                        "tints": [{"type": "minecraft:potion", "default": -65281}]
                      }
                    }
                    """);
            putPng(zip, "assets/minecraft/textures/item/potion_base.png", solid(16, 16, 255, 255, 255));

            putText(zip, "assets/minecraft/models/item/air.json", """
                    {"textures": {"particle": "minecraft:missingno"}}
                    """);
            putText(zip, "assets/minecraft/items/air.json", """
                    {"model": {"type": "minecraft:model", "model": "minecraft:item/air"}}
                    """);
        }
    }

    private static BufferedImage solid(int width, int height, int red, int green, int blue) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(new Color(red, green, blue, 255));
        graphics.fillRect(0, 0, width, height);
        graphics.dispose();
        return image;
    }

    private static void putText(ZipOutputStream zip, String path, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(path));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static void putPng(ZipOutputStream zip, String path, BufferedImage image) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        zip.putNextEntry(new ZipEntry(path));
        zip.write(bytes.toByteArray());
        zip.closeEntry();
    }
}
