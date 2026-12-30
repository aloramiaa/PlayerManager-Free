package dev.aloramia.playermanager.update;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Optional;

/**
 * Pure update logic: release JSON parsing, version comparison and download URL
 * validation. No server, network or file access — everything here is unit
 * testable.
 */
public final class UpdateRules {

    public record Release(String version, String assetUrl, String assetName, long assetSize) {
    }

    private UpdateRules() {
    }

    /** "v1.2.0" / "V1.2.0" / "1.2.0" -> "1.2.0". */
    public static String versionFromTag(String tag) {
        if (tag == null) {
            return "";
        }
        String trimmed = tag.trim();
        if (trimmed.startsWith("v") || trimmed.startsWith("V")) {
            trimmed = trimmed.substring(1);
        }
        return trimmed;
    }

    /**
     * Semantic-ish comparison of dotted numeric versions: "1.2.0" &gt; "1.1.11"
     * component-wise, missing components count as 0. A pre-release suffix
     * (e.g. "-beta") orders below the plain release. Unknown or blank
     * versions are never "newer" — a broken current version must not trigger
     * a swap, and garbage inputs compare as older than anything real.
     */
    public static boolean isNewer(String remote, String current) {
        if (remote == null || remote.isBlank() || current == null || current.isBlank()) {
            return false;
        }
        int[] left = parseVersion(remote);
        int[] right = parseVersion(current);
        int length = Math.max(left.length, right.length);
        for (int i = 0; i < length; i++) {
            int a = i < left.length ? left[i] : 0;
            int b = i < right.length ? right[i] : 0;
            if (a != b) {
                return a > b;
            }
        }
        boolean leftPreRelease = hasSuffix(remote);
        boolean rightPreRelease = hasSuffix(current);
        if (leftPreRelease != rightPreRelease) {
            return !leftPreRelease;
        }
        return false;
    }

    private static boolean hasSuffix(String raw) {
        String core = versionFromTag(raw);
        return core.indexOf('-') >= 0;
    }

    private static int[] parseVersion(String raw) {
        if (raw == null || raw.isBlank()) {
            return new int[0];
        }
        String core = versionFromTag(raw);
        int dash = core.indexOf('-');
        if (dash >= 0) {
            core = core.substring(0, dash);
        }
        String[] parts = core.split("\\.");
        int[] values = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                values[i] = Integer.parseInt(parts[i].trim());
            } catch (NumberFormatException e) {
                values[i] = 0;
            }
        }
        return values;
    }

    /**
     * Parses a GitHub "latest release" payload. Draft and prerelease entries
     * are rejected, and the asset matching the release version is preferred
     * with any {@code .jar} asset as fallback.
     */
    public static Optional<Release> parseRelease(String json) {
        if (json == null || json.isBlank()) {
            return Optional.empty();
        }
        JsonObject root;
        try {
            JsonElement parsed = JsonParser.parseString(json);
            if (!parsed.isJsonObject()) {
                return Optional.empty();
            }
            root = parsed.getAsJsonObject();
        } catch (RuntimeException e) {
            return Optional.empty();
        }

        if (root.has("draft") && root.get("draft").isJsonPrimitive() && root.get("draft").getAsBoolean()) {
            return Optional.empty();
        }
        if (root.has("prerelease") && root.get("prerelease").isJsonPrimitive() && root.get("prerelease").getAsBoolean()) {
            return Optional.empty();
        }
        String version = versionFromTag(stringOr(root, "tag_name", null));
        if (version.isBlank()) {
            return Optional.empty();
        }
        if (!root.has("assets") || !root.get("assets").isJsonArray()) {
            return Optional.empty();
        }

        String preferredName = "PlayerManager-Free-" + version + ".jar";
        JsonObject fallback = null;
        for (JsonElement element : root.getAsJsonArray("assets")) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject asset = element.getAsJsonObject();
            String name = stringOr(asset, "name", "");
            String url = stringOr(asset, "browser_download_url", "");
            if (url.isBlank()) {
                continue;
            }
            if (preferredName.equals(name)) {
                return Optional.of(new Release(version, url, name, longOr(asset, "size")));
            }
            if (fallback == null && name.toLowerCase(Locale.ROOT).endsWith(".jar")) {
                fallback = asset;
            }
        }
        if (fallback != null) {
            return Optional.of(new Release(version,
                    stringOr(fallback, "browser_download_url", ""),
                    stringOr(fallback, "name", ""),
                    longOr(fallback, "size")));
        }
        return Optional.empty();
    }

    /**
     * Downloads must stay encrypted — with one deliberate exception: plain
     * HTTP is allowed for loopback hosts so a local release mirror (or the
     * test suite) can serve updates without TLS.
     */
    public static boolean isAllowedUrl(String raw) {
        if (raw == null || raw.isBlank()) {
            return false;
        }
        URI uri;
        try {
            uri = new URI(raw.trim());
        } catch (URISyntaxException e) {
            return false;
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        if ("https".equals(scheme)) {
            return !host.isBlank();
        }
        if ("http".equals(scheme)) {
            return host.equals("127.0.0.1") || host.equals("localhost") || host.equals("[::1]") || host.equals("::1");
        }
        return false;
    }

    private static String stringOr(JsonObject object, String key, String fallback) {
        JsonElement element = object.get(key);
        return element != null && element.isJsonPrimitive() ? element.getAsString() : fallback;
    }

    private static long longOr(JsonObject object, String key) {
        JsonElement element = object.get(key);
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()
                ? element.getAsLong() : 0L;
    }
}