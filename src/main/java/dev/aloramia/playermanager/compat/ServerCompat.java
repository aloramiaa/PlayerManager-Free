package dev.aloramia.playermanager.compat;

import org.bukkit.Bukkit;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Server version helpers shared by the plugin and the updater. Kept free of
 * any API newer than Paper 1.20 so every supported server can load it.
 */
public final class ServerCompat {

    private static final Pattern LEADING_VERSION = Pattern.compile("^\\s*(\\d+(?:\\.\\d+)*)");

    private ServerCompat() {
    }

    /** The Minecraft version reported by the running Paper server. */
    public static String minecraftVersion() {
        String version = null;
        try {
            version = Bukkit.getMinecraftVersion();
        } catch (RuntimeException ignored) {
            // Fall through to the Bukkit version string.
        }
        if (version == null || version.isBlank()) {
            version = fromBukkitVersion(Bukkit.getBukkitVersion());
        }
        return version == null ? "unknown" : version.trim();
    }

    /** Extracts the version prefix from strings like "1.20.4-R0.1-SNAPSHOT". */
    public static String fromBukkitVersion(String bukkitVersion) {
        if (bukkitVersion == null) {
            return "unknown";
        }
        int dash = bukkitVersion.indexOf('-');
        String value = dash >= 0 ? bukkitVersion.substring(0, dash) : bukkitVersion;
        return value.trim().isEmpty() ? "unknown" : value.trim();
    }

    /**
     * Parses a dotted numeric version into components. Missing trailing
     * components compare as zero, so "1.20" equals "1.20.0".
     */
    public static List<Integer> parseVersion(String raw) {
        List<Integer> parts = new ArrayList<>();
        if (raw == null) {
            return parts;
        }
        Matcher matcher = LEADING_VERSION.matcher(raw);
        if (!matcher.find()) {
            return parts;
        }
        for (String part : matcher.group(1).split("\\.")) {
            try {
                parts.add(Integer.parseInt(part));
            } catch (NumberFormatException e) {
                parts.add(0);
            }
        }
        return parts;
    }

    /** Compares two dotted numeric versions; returns negative/zero/positive. */
    public static int compareVersions(String left, String right) {
        List<Integer> a = parseVersion(left);
        List<Integer> b = parseVersion(right);
        int length = Math.max(a.size(), b.size());
        if (length == 0) {
            return 0;
        }
        for (int i = 0; i < length; i++) {
            int l = i < a.size() ? a.get(i) : 0;
            int r = i < b.size() ? b.get(i) : 0;
            if (l != r) {
                return Integer.compare(l, r);
            }
        }
        return 0;
    }

    /** True when min &lt;= version &lt;= max. Invalid inputs are rejected. */
    public static boolean isWithin(String version, String min, String max) {
        if (parseVersion(version).isEmpty() || parseVersion(min).isEmpty() || parseVersion(max).isEmpty()) {
            return false;
        }
        return compareVersions(version, min) >= 0 && compareVersions(version, max) <= 0;
    }

    /** True when the running server version is inside the supported range. */
    public static boolean isSupportedServer(String min, String max) {
        return isWithin(minecraftVersion(), min, max);
    }

    /** True when a server version looks like a snapshot/pre-release. */
    public static boolean isSnapshot(String version) {
        if (version == null) {
            return false;
        }
        String lower = version.toLowerCase(Locale.ROOT);
        return lower.contains("snapshot") || lower.contains("pre") || lower.contains("rc")
                || lower.contains("alpha") || lower.contains("beta");
    }
}
