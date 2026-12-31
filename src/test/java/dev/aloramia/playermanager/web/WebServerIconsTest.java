package dev.aloramia.playermanager.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebServerIconsTest {

    @TempDir
    Path temp;

    @Test
    void servesRuntimeIconsAndRejectsMissingOrTraversalPaths() throws Exception {
        Path icons = temp.resolve("icons");
        Files.createDirectories(icons);
        byte[] png = new byte[]{(byte) 0x89, 'P', 'N', 'G', 1, 2, 3};
        Files.write(icons.resolve("minecraft__widget.png"), png);
        Files.writeString(temp.resolve("secret.txt"), "secret");

        WebServer server = new WebServer("127.0.0.1", 0, new Router(null), icons, Logger.getAnonymousLogger());
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.port();
            HttpClient client = HttpClient.newHttpClient();

            HttpResponse<byte[]> ok = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/icons/minecraft__widget.png")).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(200, ok.statusCode());
            assertArrayEquals(png, ok.body());
            assertEquals("image/png", ok.headers().firstValue("Content-Type").orElse(""));
            assertEquals("public, max-age=86400", ok.headers().firstValue("Cache-Control").orElse(""));

            HttpResponse<String> missing = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/icons/missing.png")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(404, missing.statusCode());

            HttpResponse<String> traversal = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/icons/..%2fsecret.txt")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(404, traversal.statusCode());
            assertTrue(!traversal.body().contains("secret"));
        } finally {
            server.stop();
        }
    }
}
