package dev.aloramia.playermanager.skin;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.profile.PlayerProfile;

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

    private static final int MAX_SKIN_BYTES = 512 * 1024;
    private static final long FAILURE_BACKOFF_MS = 5 * 60_000L;

    private final Path directory;
    private final boolean enabled;
    private final boolean lookupOnlineMode;
    private final long cacheMillis;
    private final String userAgent;
    private final Logger logger;
    private final HttpClient httpClient;
    private final Map<UUID, Long> nextLookupAt = new ConcurrentHashMap<>();
    private final Map<UUID, Object> locks = new ConcurrentHashMap<>();

    public SkinService(Path directory, boolean enabled, boolean lookupOnlineMode, Duration cacheDuration,
                       String version, Logger logger) {
        this.directory = directory;
        this.enabled = enabled;
        this.lookupOnlineMode = lookupOnlineMode;
        this.cacheMillis = cacheDuration.toMillis();
        this.userAgent = "PlayerManager-Free/" + version + " (Paper plugin by aloramia)";
        this.logger = logger;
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

    private byte[] loadSkin(UUID uuid) {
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

            URL url = resolveSkinUrl(uuid);
            if (url == null) {
                nextLookupAt.put(uuid, now + FAILURE_BACKOFF_MS);
                return exists ? readQuietly(file) : null;
            }

            byte[] downloaded = download(url);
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
            nextLookupAt.remove(uuid);
            return downloaded;
        }
    }

    private static byte[] readQuietly(Path file) {
        try {
            return Files.readAllBytes(file);
        } catch (IOException e) {
            return null;
        }
    }

    private URL resolveSkinUrl(UUID uuid) {
        try {
            OfflinePlayer player = Bukkit.getOfflinePlayer(uuid);
            PlayerProfile profile = player.getPlayerProfile();
            URL skin = validSkinUrl(profile);
            if (skin != null) {
                return skin;
            }
            if (!lookupOnlineMode) {
                return null;
            }
            org.bukkit.profile.PlayerProfile updated = profile.update().get(3, TimeUnit.SECONDS);
            return updated == null ? null : validSkinUrl(updated);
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
