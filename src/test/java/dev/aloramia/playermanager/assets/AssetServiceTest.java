package dev.aloramia.playermanager.assets;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AssetServiceTest {

    @TempDir
    Path temp;

    private HttpServer server;

    @AfterEach
    void stopServer() {
        IconCatalog.clear();
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    @Test
    void downloadsVerifiesExtractsAndSkipsOnRestart() throws Exception {
        byte[] jar = tinyJar();
        String sha1 = sha1(jar);
        AtomicInteger jarRequests = new AtomicInteger();
        AtomicInteger manifestRequests = new AtomicInteger();
        String base = startServer(jar, sha1, jar.length, manifestRequests, jarRequests);

        Path data = temp.resolve("data");
        AssetService service = service(data, "testver", base);
        service.prepare();

        assertEquals(2, manifestRequests.get()); // manifest + version detail
        assertEquals(1, jarRequests.get());
        Path clientJar = data.resolve("assets/clients/client-testver.jar");
        assertArrayEquals(jar, Files.readAllBytes(clientJar));
        assertTrue(Files.isRegularFile(data.resolve("assets/icons/minecraft__widget.png")));
        assertTrue(Files.isRegularFile(data.resolve("assets/icons/index.json")));
        assertTrue(IconCatalog.contains("minecraft__widget.png"));
        String index = Files.readString(data.resolve("assets/icons/index.json"));
        assertTrue(index.contains("\"version\":\"testver\""));
        assertTrue(index.contains("minecraft__widget.png"));

        // A second run reuses the existing index and client jar.
        service.prepare();
        assertEquals(2, manifestRequests.get());
        assertEquals(1, jarRequests.get());
    }

    @Test
    void ownerProvidedJarSkipsDownload() throws Exception {
        byte[] jar = tinyJar();
        Path data = temp.resolve("owner");
        Path ownerJar = data.resolve("assets/clients/client-testver.jar");
        Files.createDirectories(ownerJar.getParent());
        Files.write(ownerJar, jar);

        AssetService service = service(data, "testver", "http://127.0.0.1:1/unreachable");
        service.prepare();

        assertTrue(Files.isRegularFile(data.resolve("assets/icons/minecraft__widget.png")));
        assertTrue(IconCatalog.contains("minecraft__widget.png"));
    }

    @Test
    void checksumMismatchFailsCleanly() throws Exception {
        byte[] jar = tinyJar();
        String wrong = "0000000000000000000000000000000000000000";
        String base = startServer(jar, wrong, jar.length, new AtomicInteger(), new AtomicInteger());
        Path data = temp.resolve("bad");
        AssetService service = service(data, "testver", base);

        IOException failure = assertThrows(IOException.class, service::prepare);

        assertTrue(failure.getMessage().contains("SHA-1"));
        assertFalse(Files.exists(data.resolve("assets/clients/client-testver.jar")));
        assertFalse(Files.isRegularFile(data.resolve("assets/icons/index.json")));
        assertEquals(0, IconCatalog.size());
    }

    @Test
    void sizeMismatchFailsCleanly() throws Exception {
        byte[] jar = tinyJar();
        String base = startServer(jar, sha1(jar), jar.length + 5, new AtomicInteger(), new AtomicInteger());
        Path data = temp.resolve("short");
        AssetService service = service(data, "testver", base);

        IOException failure = assertThrows(IOException.class, service::prepare);

        assertTrue(failure.getMessage().contains("size mismatch"));
        assertFalse(Files.exists(data.resolve("assets/clients/client-testver.jar")));
    }

    private AssetService service(Path data, String version, String manifestUrl) {
        return new AssetService(data, version, Map.of(), Logger.getAnonymousLogger(), manifestUrl,
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
    }

    private String startServer(byte[] jar, String sha1, long size,
                               AtomicInteger manifestRequests, AtomicInteger jarRequests) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        server.createContext("/manifest.json", exchange -> {
            manifestRequests.incrementAndGet();
            String json = """
                    {"versions":[{"id":"other","url":"%s/detail-other.json"},{"id":"testver","url":"%s/detail.json"}]}
                    """.formatted(base, base);
            respond(exchange, 200, json.getBytes(StandardCharsets.UTF_8));
        });
        server.createContext("/detail.json", exchange -> {
            manifestRequests.incrementAndGet();
            String json = """
                    {"downloads":{"client":{"url":"%s/client.jar","sha1":"%s","size":%d}}}
                    """.formatted(base, sha1, size);
            respond(exchange, 200, json.getBytes(StandardCharsets.UTF_8));
        });
        server.createContext("/client.jar", exchange -> {
            jarRequests.incrementAndGet();
            respond(exchange, 200, jar);
        });
        server.start();
        return base + "/manifest.json";
    }

    private static void respond(HttpExchange exchange, int status, byte[] body) throws IOException {
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    private static String sha1(byte[] data) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(data));
    }

    private static byte[] tinyJar() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            putText(zip, "assets/minecraft/models/item/widget.json", """
                    {"parent":"minecraft:item/generated","textures":{"layer0":"minecraft:item/widget_tex"}}
                    """);
            putText(zip, "assets/minecraft/items/widget.json", """
                    {"model":{"type":"minecraft:model","model":"minecraft:item/widget"}}
                    """);
            BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
            Graphics2D graphics = image.createGraphics();
            graphics.setColor(new Color(200, 100, 50, 255));
            graphics.fillRect(0, 0, 16, 16);
            graphics.dispose();
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            ImageIO.write(image, "png", png);
            zip.putNextEntry(new ZipEntry("assets/minecraft/textures/item/widget_tex.png"));
            zip.write(png.toByteArray());
            zip.closeEntry();
        }
        return out.toByteArray();
    }

    private static void putText(ZipOutputStream zip, String path, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(path));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
