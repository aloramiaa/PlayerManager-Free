package dev.aloramia.playermanager.skin;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SkinServiceTest {

    @Test
    void placeholderHeadsAreDeterministicValidPngs() throws Exception {
        UUID first = UUID.fromString("11111111-2222-3333-4444-555555555555");
        UUID second = UUID.fromString("99999999-8888-7777-6666-555555555555");

        byte[] firstPng = SkinService.placeholder(first);
        byte[] again = SkinService.placeholder(first);
        byte[] otherPng = SkinService.placeholder(second);

        assertArrayEquals(firstPng, again);
        assertFalse(java.util.Arrays.equals(firstPng, otherPng));

        BufferedImage image = ImageIO.read(new ByteArrayInputStream(firstPng));
        assertNotNull(image);
        assertEquals(64, image.getWidth());
        assertEquals(64, image.getHeight());
        int topLeft = image.getRGB(0, 0);
        int bottomRight = image.getRGB(63, 63);
        assertEquals(topLeft, image.getRGB(7, 7));
        assertEquals(bottomRight, image.getRGB(56, 56));
        assertEquals(8, 64 / 8);
    }

    @Test
    void normalizesAndRestrictsSkinUrls() throws Exception {
        java.net.URL upgraded = SkinService.normalizeSkinUrl(
                new java.net.URL("http://textures.minecraft.net/texture/abc123"));
        assertNotNull(upgraded);
        assertEquals("https", upgraded.getProtocol());
        assertEquals("textures.minecraft.net", upgraded.getHost());
        assertEquals("/texture/abc123", upgraded.getPath());

        java.net.URL https = SkinService.normalizeSkinUrl(
                new java.net.URL("https://textures.minecraft.net/texture/abc123"));
        assertNotNull(https);
        assertEquals("https://textures.minecraft.net/texture/abc123", https.toString());
        assertEquals(https, upgraded);

        assertEquals(null, SkinService.normalizeSkinUrl(new java.net.URL("http://example.com/skin.png")));
        assertEquals(null, SkinService.normalizeSkinUrl(new java.net.URL("https://textures.minecraft.net.evil.test/skin.png")));
        assertEquals(null, SkinService.normalizeSkinUrl(new java.net.URL("https://textures.minecraft.net:8443/skin.png")));
        assertEquals(null, SkinService.normalizeSkinUrl(new java.net.URL("file:///etc/passwd")));
        assertEquals(null, SkinService.normalizeSkinUrl(null));
    }

    @Test
    void fallsBackToPlaceholderWhenDisabled() throws Exception {
        SkinService service = new SkinService(
                Path.of("/nonexistent/pm-skin-cache"),
                false,
                false,
                Duration.ofHours(1),
                "0.2.0",
                Logger.getAnonymousLogger(),
                null,
                null);
        UUID uuid = UUID.fromString("11111111-2222-3333-4444-555555555555");

        SkinService.HeadResult head = service.getHead(uuid);

        assertFalse(head.cacheable());
        assertEquals(0, head.lastModified());
        assertArrayEquals(SkinService.placeholder(uuid), head.png());
        assertTrue(service.getSkin(uuid).isEmpty());
    }
}
