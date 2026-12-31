package dev.aloramia.playermanager.update;

import dev.aloramia.playermanager.compat.ServerCompat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Filesystem side of self-update: verifying a downloaded jar and swapping it
 * into place. Deliberately free of Bukkit so it can be tested with plain
 * temp directories.
 */
public final class UpdateInstaller {

    public record InstallResult(boolean installed, String detail) {
    }

    /** Outcome of inspecting a candidate plugin jar before installing it. */
    public enum VerificationStatus {
        OK,
        MISSING_FILE,
        INVALID_ZIP,
        MISSING_DESCRIPTOR,
        VERSION_MISMATCH,
        INVALID_COMPATIBILITY,
        INCOMPATIBLE_SERVER
    }

    public record Verification(VerificationStatus status, String detail) {
        public boolean ok() {
            return status == VerificationStatus.OK;
        }
    }

    private UpdateInstaller() {
    }

    /**
     * Backwards-compatible boolean check without a server version. Prefer
     * {@link #verifyPluginJar(Path, String, String)} so releases can be
     * rejected for the running Minecraft version too.
     */
    public static boolean isVerifiedPluginJar(Path jar, String expectedVersion) {
        return verifyPluginJar(jar, expectedVersion, null).ok();
    }

    public static boolean isVerifiedPluginJar(Path jar, String expectedVersion, String serverVersion) {
        return verifyPluginJar(jar, expectedVersion, serverVersion).ok();
    }

    /**
     * A downloaded update must be a readable zip carrying a Paper plugin
     * descriptor declaring exactly the expected version. When the jar also
     * embeds {@code compatibility.yml}, its Minecraft version range must
     * contain the running server version.
     */
    public static Verification verifyPluginJar(Path jar, String expectedVersion, String serverVersion) {
        if (jar == null || !Files.isRegularFile(jar)) {
            return new Verification(VerificationStatus.MISSING_FILE, "the plugin jar does not exist");
        }
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            String descriptor = readEntry(zip, "paper-plugin.yml");
            if (descriptor == null) {
                descriptor = readEntry(zip, "plugin.yml");
            }
            if (descriptor == null) {
                return new Verification(VerificationStatus.MISSING_DESCRIPTOR,
                        "missing paper-plugin.yml/plugin.yml");
            }
            String declaredVersion = yamlValue(descriptor, "version");
            if (declaredVersion == null || !declaredVersion.equals(expectedVersion)) {
                return new Verification(VerificationStatus.VERSION_MISMATCH,
                        "jar declares version " + (declaredVersion == null ? "unknown" : declaredVersion)
                                + " but " + expectedVersion + " was expected");
            }

            String compatibility = readEntry(zip, "compatibility.yml");
            if (compatibility == null) {
                // Older releases did not embed compatibility metadata.
                return new Verification(VerificationStatus.OK, "verified");
            }
            Map<String, String> metadata = parseCompatibility(compatibility);
            String minServer = metadata.get("min-server");
            String maxServer = metadata.get("max-server");
            if (minServer == null || maxServer == null
                    || ServerCompat.parseVersion(minServer).isEmpty()
                    || ServerCompat.parseVersion(maxServer).isEmpty()
                    || ServerCompat.compareVersions(minServer, maxServer) > 0) {
                return new Verification(VerificationStatus.INVALID_COMPATIBILITY,
                        "compatibility.yml has an invalid server range");
            }
            if (serverVersion != null && ServerCompat.parseVersion(serverVersion).size() > 0
                    && !ServerCompat.isWithin(serverVersion, minServer, maxServer)) {
                return new Verification(VerificationStatus.INCOMPATIBLE_SERVER,
                        "release supports Minecraft " + minServer + "–" + maxServer
                                + " but this server is " + serverVersion);
            }
            return new Verification(VerificationStatus.OK, "verified");
        } catch (IOException e) {
            return new Verification(VerificationStatus.INVALID_ZIP,
                    "not a readable plugin jar (" + (e.getMessage() == null
                            ? e.getClass().getSimpleName() : e.getMessage()) + ")");
        }
    }

    private static String readEntry(ZipFile zip, String name) throws IOException {
        ZipEntry entry = zip.getEntry(name);
        if (entry == null) {
            return null;
        }
        try (InputStream input = zip.getInputStream(entry)) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String yamlValue(String yaml, String key) {
        if (yaml == null) {
            return null;
        }
        String prefix = key + ":";
        for (String rawLine : yaml.split("\\R")) {
            String line = rawLine.trim();
            if (!line.startsWith(prefix)) {
                continue;
            }
            String value = line.substring(prefix.length()).trim();
            if (value.isEmpty()) {
                return null;
            }
            char first = value.charAt(0);
            if ((first == '\'' || first == '"') && value.length() >= 2 && value.charAt(value.length() - 1) == first) {
                value = value.substring(1, value.length() - 1);
            } else {
                int comment = value.indexOf(" #");
                if (comment >= 0) {
                    value = value.substring(0, comment).trim();
                }
            }
            return value;
        }
        return null;
    }

    private static Map<String, String> parseCompatibility(String content) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String key : new String[]{"min-server", "max-server", "min-java"}) {
            String value = yamlValue(content, key);
            if (value != null) {
                out.put(key, value);
            }
        }
        return out;
    }

    /**
     * Replaces the running jar with the staged update:
     * old jar is kept as {@code <name>.bak}, the staged file moves to
     * {@code PlayerManager-Free-<newVersion>.jar}. Any failure restores the
     * original jar and removes partial targets, so the server always keeps a
     * loadable plugin.
     */
    public static InstallResult install(Path currentJar, Path stagedJar, String newVersion) {
        if (currentJar == null || stagedJar == null || newVersion == null || newVersion.isBlank()) {
            return new InstallResult(false, "missing arguments");
        }
        Path pluginsDir = currentJar.toAbsolutePath().getParent();
        Path target = pluginsDir.resolve("PlayerManager-Free-" + newVersion + ".jar");
        Path backup = currentJar.toAbsolutePath().resolveSibling(currentJar.getFileName().toString() + ".bak");
        try {
            Files.deleteIfExists(target);
            Files.deleteIfExists(backup);
            Files.move(currentJar, backup);
            Files.move(stagedJar, target, StandardCopyOption.ATOMIC_MOVE);
            return new InstallResult(true, target.getFileName().toString());
        } catch (IOException e) {
            restore(backup, currentJar, target);
            return new InstallResult(false, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    private static void restore(Path backup, Path currentJar, Path target) {
        try {
            if (Files.exists(backup) && !Files.exists(currentJar)) {
                Files.move(backup, currentJar, StandardCopyOption.ATOMIC_MOVE);
                return;
            }
        } catch (IOException ignored) {
            // Best effort — report the original failure either way.
        }
        try {
            Files.deleteIfExists(target);
        } catch (IOException ignored) {
            // Nothing else to clean up.
        }
    }

    /** Removes staging leftovers from failed or interrupted updates. */
    public static void cleanTempFiles(Path stagingDir) {
        if (stagingDir == null || !Files.isDirectory(stagingDir)) {
            return;
        }
        try (var stream = Files.list(stagingDir)) {
            stream.filter(path -> path.getFileName().toString().startsWith("incoming-"))
                    .forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (IOException ignored) {
                            // Leftover temp files are harmless.
                        }
                    });
        } catch (IOException ignored) {
            // Nothing useful to do.
        }
    }
}
