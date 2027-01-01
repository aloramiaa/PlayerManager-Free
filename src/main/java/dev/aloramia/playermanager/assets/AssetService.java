package dev.aloramia.playermanager.assets;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Prepares the runtime item icons under {@code plugins/PlayerManager-Free/assets}.
 * On first start (or after a Minecraft version change) it downloads the
 * official client jar from Mojang, verifies its size and SHA-1, extracts
 * flat icons into an atomic staging directory and publishes them together
 * with an index. Offline servers can drop the client jar at
 * {@code assets/clients/client-<version>.jar} to skip the download.
 */
public final class AssetService {

    public static final String DEFAULT_MANIFEST_URL =
            "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";

    private static final String INDEX_FILE = "index.json";

    private final Path assetsDir;
    private final Path clientsDir;
    private final Path iconsDir;
    private final String minecraftVersion;
    private final String safeVersion;
    private final Map<String, Integer> potionColors;
    private final Logger logger;
    private final String manifestUrl;
    private final HttpClient httpClient;

    public AssetService(Path dataFolder, String minecraftVersion, Map<String, Integer> potionColors, Logger logger) {
        this(dataFolder, minecraftVersion, potionColors, logger, DEFAULT_MANIFEST_URL,
                HttpClient.newBuilder()
                        .followRedirects(HttpClient.Redirect.NORMAL)
                        .connectTimeout(Duration.ofSeconds(20))
                        .build());
    }

    AssetService(Path dataFolder, String minecraftVersion, Map<String, Integer> potionColors, Logger logger,
                 String manifestUrl, HttpClient httpClient) {
        this.assetsDir = dataFolder.resolve("assets");
        this.clientsDir = assetsDir.resolve("clients");
        this.iconsDir = assetsDir.resolve("icons");
        this.minecraftVersion = minecraftVersion;
        this.safeVersion = safeVersion(minecraftVersion);
        this.potionColors = potionColors == null ? Map.of() : Map.copyOf(potionColors);
        this.logger = logger;
        this.manifestUrl = manifestUrl;
        this.httpClient = httpClient;
    }

    public Path assetsDir() {
        return assetsDir;
    }

    public Path iconsDir() {
        return iconsDir;
    }

    public Path clientJarPath() {
        return clientsDir.resolve("client-" + safeVersion + ".jar");
    }

    /** Live preparation state for the setup wizard's progress UI. */
    public record AssetStatus(String phase, Long downloadedBytes, Long totalBytes,
                              Integer extractedIcons, String error, boolean done) {
    }

    private final AtomicReference<AssetStatus> statusRef =
            new AtomicReference<>(new AssetStatus("idle", null, null, null, null, false));
    private final AtomicBoolean prepareStarted = new AtomicBoolean(false);

    public AssetStatus status() {
        return statusRef.get();
    }

    /**
     * Loads any already extracted icons into the catalog immediately, then
     * prepares missing icons on a daemon thread so startup is never blocked.
     * Idempotent: a second call while preparing or after finishing is a no-op.
     */
    public void start() {
        List<String> existing = readIndexFiles(iconsDir.resolve(INDEX_FILE));
        if (!existing.isEmpty()) {
            IconCatalog.update(existing);
        }
        if (!prepareStarted.compareAndSet(false, true)) {
            return;
        }
        Thread thread = new Thread(() -> {
            try {
                prepare();
            } catch (Throwable failure) {
                statusRef.set(new AssetStatus("failed", null, null, null, failureMessage(failure), false));
                logFailure(failure);
            }
        }, "PlayerManager-AssetExtractor");
        thread.setDaemon(true);
        thread.start();
    }

    /** Retries a failed preparation (the setup wizard's retry button). */
    public void retry() {
        prepareStarted.set(false);
        start();
    }

    private static String failureMessage(Throwable failure) {
        String message = failure.getMessage();
        return message == null || message.isBlank() ? failure.getClass().getSimpleName() : message;
    }

    /**
     * Prepares icons synchronously. Public so tests and tooling can call it
     * directly; the plugin always uses {@link #start()}.
     */
    public void prepare() throws IOException {
        Files.createDirectories(clientsDir);
        Files.createDirectories(iconsDir.getParent());
        cleanupTempDirectories();

        List<String> existing = currentIndexFiles();
        if (existing != null) {
            IconCatalog.update(existing);
            statusRef.set(new AssetStatus("done", null, null, existing.size(), null, true));
            return;
        }

        Path jar = clientJarPath();
        boolean ownerProvided = Files.isRegularFile(jar);
        statusRef.set(new AssetStatus(ownerProvided ? "extracting" : "downloading", 0L, null, null, null, false));
        if (ownerProvided) {
            logger.info("Using owner-provided Minecraft client jar at " + jar.toAbsolutePath() + ".");
        } else {
            logger.info("Downloading the Minecraft " + minecraftVersion + " client jar to extract item icons...");
            downloadClientJar(jar);
        }
        statusRef.set(new AssetStatus("extracting", null, null, null, null, false));

        Path staging = assetsDir.resolve("icons.tmp-" + UUID.randomUUID());
        try {
            Files.createDirectories(staging);
            long started = System.currentTimeMillis();
            IconExtractor.Result result = IconExtractor.extract(jar, staging, potionColors);
            writeIndex(staging.resolve(INDEX_FILE), result.files());
            publish(staging);
            IconCatalog.update(result.files());
            statusRef.set(new AssetStatus("done", null, null, result.icons(), null, true));
            long elapsed = System.currentTimeMillis() - started;
            logger.info("Extracted " + result.icons() + " item icons and " + result.potionVariants()
                    + " potion variants in " + elapsed + " ms from the "
                    + (ownerProvided ? "owner-provided" : "downloaded") + " Minecraft " + minecraftVersion + " client jar.");
            if (result.icons() < result.itemDefinitions()) {
                logger.warning((result.itemDefinitions() - result.icons())
                        + " item definitions could not be resolved and will use placeholder icons.");
            }
        } catch (IOException | RuntimeException e) {
            deleteRecursively(staging);
            throw e;
        }
    }

    public void logFailure(Throwable failure) {
        String message = failure.getMessage();
        if (message == null || message.isBlank()) {
            message = failure.getClass().getSimpleName();
        }
        logger.warning("Could not prepare item icons for Minecraft " + minecraftVersion + ": " + message);
        logger.warning("The panel is still running with placeholder icons. Check your internet connection and restart "
                + "the server to retry, or place the Minecraft " + minecraftVersion + " client jar at "
                + clientJarPath().toAbsolutePath() + " (assets.accept-download must still be true) and restart.");
        logger.warning("Icon downloads come from https://piston-meta.mojang.com and https://piston-data.mojang.com; "
                + "make sure those hosts are reachable if a firewall blocks outbound traffic.");
        logger.log(Level.FINE, "Item icon preparation failure detail", failure);
    }

    // ------------------------------------------------------------------
    // Download
    // ------------------------------------------------------------------

    private void downloadClientJar(Path target) throws IOException {
        JsonObject manifest = fetchJson(manifestUrl);
        String versionUrl = null;
        JsonElement versions = manifest.get("versions");
        if (versions != null && versions.isJsonArray()) {
            for (JsonElement entry : versions.getAsJsonArray()) {
                if (!entry.isJsonObject()) {
                    continue;
                }
                JsonObject version = entry.getAsJsonObject();
                if (minecraftVersion.equals(string(version, "id"))) {
                    versionUrl = string(version, "url");
                    break;
                }
            }
        }
        if (versionUrl == null || versionUrl.isBlank()) {
            throw new IOException("Minecraft version " + minecraftVersion
                    + " was not found in Mojang's version manifest.");
        }

        JsonObject detail = fetchJson(versionUrl);
        JsonObject downloads = object(detail, "downloads");
        JsonObject client = object(downloads, "client");
        String url = string(client, "url");
        if (url == null || url.isBlank()) {
            throw new IOException("Mojang's version metadata has no client download.");
        }
        String expectedSha1 = string(client, "sha1");
        long expectedSize = longValue(client, "size", -1L);

        Files.createDirectories(target.getParent());
        Path temp = target.resolveSibling(target.getFileName() + ".tmp-" + UUID.randomUUID());
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMinutes(5))
                    .header("User-Agent", "PlayerManager-Free asset extractor")
                    .GET()
                    .build();
            HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != 200) {
                try (InputStream ignored = response.body()) {
                    // Drain/close so the connection can be reused.
                }
                throw new IOException("Mojang returned HTTP " + response.statusCode() + " for the client jar.");
            }

            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            long total = 0L;
            try (InputStream input = response.body();
                 OutputStream output = Files.newOutputStream(temp,
                         StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = input.read(buffer)) >= 0) {
                    if (read == 0) {
                        continue;
                    }
                    output.write(buffer, 0, read);
                    digest.update(buffer, 0, read);
                    total += read;
                    statusRef.set(new AssetStatus("downloading", total,
                            expectedSize > 0 ? expectedSize : null, null, null, false));
                }
            }
            if (expectedSize > 0 && total != expectedSize) {
                throw new IOException("Downloaded client jar size mismatch (expected " + expectedSize
                        + " bytes, got " + total + ").");
            }
            String actualSha1 = HexFormat.of().formatHex(digest.digest());
            if (expectedSha1 != null && !expectedSha1.isBlank()
                    && !actualSha1.equalsIgnoreCase(expectedSha1)) {
                throw new IOException("Downloaded client jar failed SHA-1 verification (expected "
                        + expectedSha1 + ", got " + actualSha1 + ").");
            }
            moveFile(temp, target);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while downloading the Minecraft client jar.", e);
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-1 is not available in this JVM.", e);
        } finally {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException ignored) {
                // Best effort cleanup.
            }
        }
    }

    private JsonObject fetchJson(String url) throws IOException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(45))
                .header("User-Agent", "PlayerManager-Free asset extractor")
                .GET()
                .build();
        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                throw new IOException("Mojang returned HTTP " + response.statusCode() + " for " + url);
            }
            JsonElement parsed = JsonParser.parseString(response.body());
            if (!parsed.isJsonObject()) {
                throw new IOException("Unexpected response from " + url);
            }
            return parsed.getAsJsonObject();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while contacting Mojang.", e);
        } catch (RuntimeException e) {
            throw new IOException("Could not parse Mojang metadata from " + url + ": " + e.getMessage(), e);
        }
    }

    // ------------------------------------------------------------------
    // Index / publish
    // ------------------------------------------------------------------

    private List<String> currentIndexFiles() {
        Path index = iconsDir.resolve(INDEX_FILE);
        if (!Files.isRegularFile(index)) {
            return null;
        }
        try {
            JsonElement parsed = JsonParser.parseString(Files.readString(index, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) {
                return null;
            }
            JsonObject root = parsed.getAsJsonObject();
            if (!minecraftVersion.equals(string(root, "version"))) {
                return null;
            }
            List<String> files = filesFromIndex(root);
            if (files.isEmpty()) {
                return null;
            }
            for (String file : files) {
                if (file.contains("/") || file.contains("\\") || file.contains("..")) {
                    return null;
                }
                if (!Files.isRegularFile(iconsDir.resolve(file))) {
                    return null;
                }
            }
            return files;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private List<String> readIndexFiles(Path index) {
        if (!Files.isRegularFile(index)) {
            return List.of();
        }
        try {
            JsonElement parsed = JsonParser.parseString(Files.readString(index, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) {
                return List.of();
            }
            return filesFromIndex(parsed.getAsJsonObject());
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
    }

    private static List<String> filesFromIndex(JsonObject root) {
        JsonElement files = root.get("files");
        if (files == null || !files.isJsonArray()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (JsonElement entry : files.getAsJsonArray()) {
            if (entry.isJsonPrimitive()) {
                String name = entry.getAsString();
                if (!name.isBlank()) {
                    out.add(name);
                }
            }
        }
        return out;
    }

    private void writeIndex(Path target, List<String> files) throws IOException {
        JsonObject root = new JsonObject();
        root.addProperty("version", minecraftVersion);
        root.addProperty("count", files.size());
        JsonArray array = new JsonArray();
        for (String file : files) {
            array.add(file);
        }
        root.add("files", array);
        Files.writeString(target, new Gson().toJson(root), StandardCharsets.UTF_8);
    }

    private void publish(Path staging) throws IOException {
        Path previous = null;
        if (Files.exists(iconsDir)) {
            previous = assetsDir.resolve("icons.old-" + UUID.randomUUID());
            moveDirectory(iconsDir, previous);
        }
        try {
            moveDirectory(staging, iconsDir);
        } catch (IOException e) {
            if (previous != null && Files.exists(previous)) {
                try {
                    moveDirectory(previous, iconsDir);
                } catch (IOException ignored) {
                    // Keep the original failure; the old icons remain under the backup name.
                }
            }
            throw e;
        }
        if (previous != null) {
            deleteRecursively(previous);
        }
    }

    private void cleanupTempDirectories() {
        cleanupTempEntries(assetsDir, "icons.tmp-");
        cleanupTempEntries(assetsDir, "icons.old-");
        cleanupTempEntries(clientsDir, ".tmp-");
    }

    private void cleanupTempEntries(Path dir, String marker) {
        if (!Files.isDirectory(dir)) {
            return;
        }
        try (var stream = Files.list(dir)) {
            stream.forEach(path -> {
                String name = path.getFileName().toString();
                if (marker.startsWith(".") ? name.contains(marker) : name.startsWith(marker)) {
                    deleteRecursively(path);
                }
            });
        } catch (IOException ignored) {
            // Best effort cleanup.
        }
    }

    private static void moveFile(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void moveDirectory(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target);
        }
    }

    private static void deleteRecursively(Path path) {
        if (path == null || !Files.exists(path)) {
            return;
        }
        try {
            Files.walkFileTree(path, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Files.deleteIfExists(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                    Files.deleteIfExists(dir);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException ignored) {
            // Best effort cleanup.
        }
    }

    private static String safeVersion(String version) {
        return version == null || version.isBlank()
                ? "unknown"
                : version.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    private static String string(JsonObject object, String key) {
        JsonElement value = object == null ? null : object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : null;
    }

    private static long longValue(JsonObject object, String key, long fallback) {
        JsonElement value = object == null ? null : object.get(key);
        if (value == null || !value.isJsonPrimitive()) {
            return fallback;
        }
        try {
            return value.getAsLong();
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static JsonObject object(JsonObject object, String key) {
        JsonElement value = object == null ? null : object.get(key);
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : null;
    }
}
