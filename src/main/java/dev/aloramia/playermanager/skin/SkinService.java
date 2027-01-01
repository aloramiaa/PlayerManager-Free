package dev.aloramia.playermanager.skin;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.profile.PlayerProfile;
import org.bukkit.profile.PlayerTextures;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

public final class SkinService {

    public record HeadResult(byte[] png, boolean cacheable, long lastModified) {
    }

    public record FullSkin(byte[] png, boolean cacheable, long lastModified) {
    }

    private record ModelEntry(String model, long expiresAt) {
    }

    private static final int MAX_SKIN_BYTES = 512 * 1024;
    private static final long FAILURE_BACKOFF_MS = 5 * 60_000L;

    /** A resolved skin source: the texture URL plus where it came from. */
    private record ResolvedSkin(URL url, String source) {
    }

    private final Path directory;
    private final boolean enabled;
    private final boolean lookupOnlineMode;
    private final long cacheMillis;
    private final String userAgent;
    private final Logger logger;
    private final HttpClient httpClient;
    private final SkinsRestorerHook skinsRestorerHook;
    private final SkinHistoryService skinHistory;
    private final Map<UUID, Long> nextLookupAt = new ConcurrentHashMap<>();
    private final Map<UUID, Object> locks = new ConcurrentHashMap<>();
    private final Map<UUID, ModelEntry> models = new ConcurrentHashMap<>();
    private volatile long lastCacheSweepAt;

    public SkinService(Path directory, boolean enabled, boolean lookupOnlineMode, Duration cacheDuration,
                       String version, Logger logger, SkinsRestorerHook skinsRestorerHook,
                       SkinHistoryService skinHistory) {
        this.directory = directory;
        this.enabled = enabled;
        this.lookupOnlineMode = lookupOnlineMode;
        this.cacheMillis = cacheDuration.toMillis();
        this.userAgent = "PlayerManager-Free/" + version + " (Paper plugin by aloramia)";
        this.logger = logger;
        this.skinsRestorerHook = skinsRestorerHook;
        this.skinHistory = skinHistory;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(4))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        if (enabled) {
            try {
                Files.createDirectories(directory);
            } catch (IOException e) {
                logger.warning("Could not create the skin cache directory: " + e.getMessage());
            }
        }
    }

    public HeadResult getHead(UUID uuid) {
        if (enabled) {
            byte[] skin = loadSkin(uuid);
            if (skin != null) {
                byte[] head = cropHead(skin);
                if (head != null) {
                    Path file = skinFile(uuid);
                    long modified = 0;
                    try {
                        modified = Files.getLastModifiedTime(file).toMillis();
                    } catch (IOException ignored) {
                        // The header is only a cache hint.
                    }
                    return new HeadResult(head, true, modified);
                }
            }
        }
        return new HeadResult(placeholder(uuid), false, 0);
    }

    public Optional<byte[]> getSkin(UUID uuid) {
        if (!enabled) {
            return Optional.empty();
        }
        return Optional.ofNullable(loadSkin(uuid));
    }

    /**
     * Returns the full skin texture for the 3D viewer, or a generated
     * full-body placeholder with the same palette as the placeholder head.
     */
    public FullSkin getFullSkin(UUID uuid) {
        if (enabled) {
            byte[] skin = loadSkin(uuid);
            if (skin != null) {
                Path file = skinFile(uuid);
                long modified = 0;
                try {
                    modified = Files.getLastModifiedTime(file).toMillis();
                } catch (IOException ignored) {
                    // The header is only a cache hint.
                }
                return new FullSkin(skin, true, modified);
            }
        }
        return new FullSkin(placeholderSkin(uuid), false, 0);
    }

    public String skinModel(UUID uuid) {
        long now = System.currentTimeMillis();
        ModelEntry cached = models.get(uuid);
        if (cached != null && cached.expiresAt() > now) {
            return cached.model();
        }
        String model = resolveSkinModel(uuid);
        long ttl = Math.min(Math.max(cacheMillis, 60_000L), 3_600_000L);
        models.put(uuid, new ModelEntry(model, now + ttl));
        return model;
    }

    private String resolveSkinModel(UUID uuid) {
        try {
            PlayerProfile profile = Bukkit.getOfflinePlayer(uuid).getPlayerProfile();
            if (profile.getTextures().getSkin() == null && lookupOnlineMode) {
                PlayerProfile updated = profile.update().get(3, TimeUnit.SECONDS);
                if (updated != null) {
                    profile = updated;
                }
            }
            return profile.getTextures().getSkinModel() == PlayerTextures.SkinModel.SLIM ? "slim" : "classic";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "classic";
        } catch (Exception e) {
            return "classic";
        }
    }

    private byte[] loadSkin(UUID uuid) {
        sweepCachesIfNeeded();
        Object lock = locks.computeIfAbsent(uuid, ignored -> new Object());
        synchronized (lock) {
            Path file = skinFile(uuid);
            boolean exists = Files.isRegularFile(file);
            long now = System.currentTimeMillis();

            try {
                if (exists && now - Files.getLastModifiedTime(file).toMillis() < cacheMillis) {
                    byte[] cached = Files.readAllBytes(file);
                    return ImageIO.read(new ByteArrayInputStream(cached)) == null ? null : cached;
                }
            } catch (IOException e) {
                exists = false;
            }

            if (now < nextLookupAt.getOrDefault(uuid, 0L)) {
                return exists ? readQuietly(file) : null;
            }

            ResolvedSkin resolved = resolveSkin(uuid);
            if (resolved == null) {
                nextLookupAt.put(uuid, now + FAILURE_BACKOFF_MS);
                return exists ? readQuietly(file) : null;
            }

            byte[] downloaded = download(resolved.url());
            if (downloaded == null) {
                nextLookupAt.put(uuid, now + FAILURE_BACKOFF_MS);
                return exists ? readQuietly(file) : null;
            }

            try {
                Files.createDirectories(directory);
                writeAtomically(file, downloaded);
            } catch (IOException e) {
                logger.warning("Could not cache skin for " + uuid + ": " + e.getMessage());
            }
            if (skinHistory != null) {
                skinHistory.record(uuid.toString(), resolved.url().toString(), null, resolved.source());
            }
            nextLookupAt.remove(uuid);
            return downloaded;
        }
    }

    /**
     * Keeps the per-player caches from growing without bound on long-running
     * servers: expired skin-model lookups and elapsed failure backoffs are
     * swept at most once every five minutes, and only once the maps get
     * large. {@code locks} is intentionally never swept — a lock another
     * thread is synchronized on must stay stable — and stays tiny (one
     * object per distinct player ever viewed).
     */
    private void sweepCachesIfNeeded() {
        long now = System.currentTimeMillis();
        if (now - lastCacheSweepAt < 300_000L) {
            return;
        }
        lastCacheSweepAt = now;
        if (models.size() < 1024 && nextLookupAt.size() < 2048) {
            return;
        }
        models.entrySet().removeIf(entry -> entry.getValue().expiresAt() <= now);
        nextLookupAt.entrySet().removeIf(entry -> entry.getValue() <= now);
    }

    private static byte[] readQuietly(Path file) {
        try {
            return Files.readAllBytes(file);
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Resolves the skin a player actually wears: SkinsRestorer first (the
     * server-side skin, which matters on offline-mode servers), then the
     * Mojang profile, then nothing (placeholder).
     */
    private ResolvedSkin resolveSkin(UUID uuid) {
        if (skinsRestorerHook != null && skinsRestorerHook.available()) {
            String name = Bukkit.getOfflinePlayer(uuid).getName();
            URL hookUrl = skinsRestorerHook.textureUrl(uuid, name, lookupOnlineMode);
            if (hookUrl != null) {
                return new ResolvedSkin(hookUrl, "skinsrestorer");
            }
        }
        try {
            OfflinePlayer player = Bukkit.getOfflinePlayer(uuid);
            PlayerProfile profile = player.getPlayerProfile();
            URL skin = validSkinUrl(profile);
            if (skin == null && lookupOnlineMode) {
                org.bukkit.profile.PlayerProfile updated = profile.update().get(3, TimeUnit.SECONDS);
                skin = updated == null ? null : validSkinUrl(updated);
            }
            return skin == null ? null : new ResolvedSkin(skin, "mojang");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    static URL validSkinUrl(org.bukkit.profile.PlayerProfile profile) {
        return normalizeSkinUrl(profile.getTextures().getSkin());
    }

    static URL normalizeSkinUrl(URL url) {
        if (url == null) {
            return null;
        }
        String protocol = url.getProtocol() == null ? "" : url.getProtocol().toLowerCase(Locale.ROOT);
        if (!protocol.equals("https") && !protocol.equals("http")) {
            return null;
        }
        String host = url.getHost() == null ? "" : url.getHost().toLowerCase(Locale.ROOT);
        if (!host.equals("textures.minecraft.net") && !host.endsWith(".minecraft.net")) {
            return null;
        }
        if (url.getPort() != -1 && url.getPort() != 443) {
            return null;
        }
        // Mojang's profile API still advertises plain http texture URLs; fetch them over https.
        // Rebuilding the URL also drops any userinfo or explicit port.
        try {
            return new URL("https", host, url.getFile());
        } catch (java.net.MalformedURLException e) {
            return null;
        }
    }

    private byte[] download(URL url) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url.toString()))
                    .timeout(Duration.ofSeconds(6))
                    .header("User-Agent", userAgent)
                    .GET()
                    .build();
            HttpResponse<byte[]> response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                return null;
            }
            byte[] body = response.body();
            if (body == null || body.length == 0 || body.length > MAX_SKIN_BYTES) {
                return null;
            }
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(body));
            if (!validSkinImage(image)) {
                return null;
            }
            return body;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean validSkinImage(BufferedImage image) {
        if (image == null) {
            return false;
        }
        return image.getWidth() >= 64
                && image.getWidth() % 64 == 0
                && image.getHeight() >= 32 * (image.getWidth() / 64);
    }

    private static byte[] cropHead(byte[] skinBytes) {
        try {
            BufferedImage skin = ImageIO.read(new ByteArrayInputStream(skinBytes));
            if (!validSkinImage(skin)) {
                return null;
            }
            int scale = skin.getWidth() / 64;
            boolean hasOverlay = skin.getHeight() >= 64 * scale;
            int[] cells = new int[64];

            for (int y = 0; y < 8; y++) {
                for (int x = 0; x < 8; x++) {
                    int baseX = 8 * scale + x * scale + scale / 2;
                    int baseY = 8 * scale + y * scale + scale / 2;
                    int color = skin.getRGB(baseX, baseY);
                    if (hasOverlay) {
                        int overlayX = 40 * scale + x * scale + scale / 2;
                        int overlayY = 8 * scale + y * scale + scale / 2;
                        int overlay = skin.getRGB(overlayX, overlayY);
                        if (((overlay >>> 24) & 0xFF) != 0) {
                            color = overlay;
                        }
                    }
                    cells[y * 8 + x] = color;
                }
            }

            BufferedImage head = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < 64; y++) {
                for (int x = 0; x < 64; x++) {
                    head.setRGB(x, y, cells[(y / 8) * 8 + (x / 8)]);
                }
            }
            return pngBytes(head);
        } catch (IOException e) {
            return null;
        }
    }

    static byte[] placeholder(UUID uuid) {
        int[] cells = placeholderCells(uuid);
        BufferedImage head = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 64; y++) {
            for (int x = 0; x < 64; x++) {
                head.setRGB(x, y, cells[(y / 8) * 8 + (x / 8)]);
            }
        }
        try {
            return pngBytes(head);
        } catch (IOException e) {
            throw new IllegalStateException("Could not create placeholder head", e);
        }
    }

    static byte[] placeholderSkin(UUID uuid) {
        float hue = Math.floorMod(uuid.hashCode(), 360) / 360.0f;
        int skin = 0xFF000000 | java.awt.Color.HSBtoRGB(hue, 0.28f, 0.86f);
        int skinShade = 0xFF000000 | java.awt.Color.HSBtoRGB(hue, 0.34f, 0.70f);
        int hair = 0xFF000000 | java.awt.Color.HSBtoRGB(hue, 0.42f, 0.42f);
        float shirtHue = (hue + 0.52f) % 1.0f;
        int shirt = 0xFF000000 | java.awt.Color.HSBtoRGB(shirtHue, 0.46f, 0.62f);
        int shirtLight = 0xFF000000 | java.awt.Color.HSBtoRGB(shirtHue, 0.40f, 0.74f);
        int pants = 0xFF000000 | java.awt.Color.HSBtoRGB(shirtHue, 0.32f, 0.36f);
        int shoes = 0xFF000000 | java.awt.Color.HSBtoRGB(shirtHue, 0.30f, 0.22f);
        int[] cells = placeholderCells(uuid);

        BufferedImage skinImage = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        fill(skinImage, 0, 0, 32, 16, skin);
        fill(skinImage, 8, 0, 8, 8, hair);
        fill(skinImage, 24, 8, 8, 8, hair);
        fill(skinImage, 0, 8, 8, 8, skinShade);
        fill(skinImage, 16, 8, 8, 8, skin);
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                skinImage.setRGB(8 + x, 8 + y, cells[y * 8 + x]);
            }
        }
        fill(skinImage, 16, 16, 24, 16, shirt);
        fill(skinImage, 20, 20, 8, 10, shirtLight);
        fill(skinImage, 40, 16, 16, 16, shirt);
        fill(skinImage, 40, 26, 16, 6, skin);
        fill(skinImage, 32, 48, 16, 16, shirt);
        fill(skinImage, 32, 58, 16, 6, skin);
        fill(skinImage, 0, 16, 16, 16, pants);
        fill(skinImage, 16, 48, 16, 16, pants);
        fill(skinImage, 0, 26, 16, 6, shoes);
        fill(skinImage, 16, 58, 16, 6, shoes);
        try {
            return pngBytes(skinImage);
        } catch (IOException e) {
            throw new IllegalStateException("Could not create placeholder skin", e);
        }
    }

    private static void fill(BufferedImage image, int x, int y, int width, int height, int color) {
        for (int row = y; row < y + height; row++) {
            for (int column = x; column < x + width; column++) {
                image.setRGB(column, row, color);
            }
        }
    }

    private static int[] placeholderCells(UUID uuid) {
        float hue = Math.floorMod(uuid.hashCode(), 360) / 360.0f;
        int face = 0xFF000000 | java.awt.Color.HSBtoRGB(hue, 0.32f, 0.80f);
        int faceShade = 0xFF000000 | java.awt.Color.HSBtoRGB(hue, 0.38f, 0.68f);
        int hair = 0xFF000000 | java.awt.Color.HSBtoRGB(hue, 0.42f, 0.42f);
        int hairLight = 0xFF000000 | java.awt.Color.HSBtoRGB(hue, 0.38f, 0.52f);
        int feature = 0xFF000000 | java.awt.Color.HSBtoRGB(hue, 0.45f, 0.22f);
        int[] cells = new int[64];

        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                int color = face;
                if (y < 2) {
                    color = (x == 2 || x == 3) ? hairLight : hair;
                } else if ((x == 0 || x == 7) && y < 5) {
                    color = hair;
                } else if (y == 5 || y == 6) {
                    color = faceShade;
                }
                if (y == 3 && (x == 1 || x == 2 || x == 5 || x == 6)) {
                    color = feature;
                }
                if (y == 5 && (x == 3 || x == 4)) {
                    color = feature;
                }
                cells[y * 8 + x] = color;
            }
        }
        return cells;
    }

    private static byte[] pngBytes(BufferedImage image) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }

    private Path skinFile(UUID uuid) {
        return directory.resolve(uuid + ".png");
    }

    private static void writeAtomically(Path target, byte[] data) throws IOException {
        Path parent = target.getParent();
        Path temp = Files.createTempFile(parent, target.getFileName().toString(), ".tmp");
        try {
            Files.write(temp, data);
            Files.setLastModifiedTime(temp, FileTime.fromMillis(System.currentTimeMillis()));
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
