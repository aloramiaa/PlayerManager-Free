package dev.aloramia.playermanager.update;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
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

    private UpdateInstaller() {
    }

    /**
     * A downloaded update must be a readable zip that carries a
     * {@code paper-plugin.yml} declaring exactly the expected version. That
     * catches truncated downloads, HTML error pages and wrong artifacts
     * before anything on disk is touched.
     */
    public static boolean isVerifiedPluginJar(Path jar, String expectedVersion) {
        if (jar == null || !Files.isRegularFile(jar)) {
            return false;
        }
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry entry = zip.getEntry("paper-plugin.yml");
            if (entry == null) {
                return false;
            }
            String content;
            try (InputStream input = zip.getInputStream(entry)) {
                content = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            }
            String needle = "version: '" + expectedVersion + "'";
            return content.contains(needle) || content.contains("version: \"" + expectedVersion + "\"");
        } catch (IOException e) {
            return false;
        }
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