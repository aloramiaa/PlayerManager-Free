package dev.aloramia.playermanager.update;

import dev.aloramia.playermanager.PlayerManagerPlugin;
import dev.aloramia.playermanager.compat.ServerCompat;
import dev.aloramia.playermanager.compat.ThreadCompat;
import dev.aloramia.playermanager.config.PluginConfig;
import dev.aloramia.playermanager.console.ConsoleBranding;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * Startup self-update: asks the configured latest-release endpoint for a
 * newer version, downloads and verifies the jar, stages it, and swaps it in —
 * immediately when the platform allows it, otherwise on shutdown (or on the
 * next startup). Never blocks startup and never breaks the running plugin:
 * every failure path leaves a loadable jar on disk.
 */
public final class UpdateService {

    private static final long MAX_DOWNLOAD_BYTES = 32L * 1024 * 1024;
    private static final String USER_AGENT =
            "PlayerManager-Free updater (+https://github.com/aloramiaa/PlayerManager-Free)";

    private final PlayerManagerPlugin plugin;
    private final PluginConfig config;
    private final Logger logger;
    private final java.nio.file.Path currentJar;
    private final HttpClient httpClient;
    private final ExecutorService executor;

    public UpdateService(PlayerManagerPlugin plugin, PluginConfig config,
                         java.nio.file.Path currentJar, Logger logger) {
        this.plugin = plugin;
        this.config = config;
        this.logger = logger;
        this.currentJar = currentJar;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(6))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        this.executor = ThreadCompat.newSingleThreadExecutor("PlayerManager-Free-Update-");
    }

    /** Kicks off the startup check. No-op when updates are disabled. */
    public void start() {
        if (!config.updatesEnabled()) {
            return;
        }
        executor.submit(() -> runCheck(null));
    }

    /**
     * Runs a check outside startup (the {@code /playermanager update}
     * command). Results go to both the console and the reporter.
     */
    public void check(Consumer<String> reporter) {
        executor.submit(() -> runCheck(reporter));
    }

    public void shutdown() {
        executor.shutdownNow();
    }

    // ------------------------------------------------------------------ flow

    private void runCheck(Consumer<String> reporter) {
        try {
            String apiUrl = config.updatesApiUrl();
            if (!UpdateRules.isAllowedUrl(apiUrl)) {
                fail(reporter, "updates.api-url must be https (or http on localhost for a local mirror).");
                return;
            }
            announce(reporter, "Checking for updates…");
            HttpRequest request = HttpRequest.newBuilder(URI.create(apiUrl))
                    .timeout(Duration.ofSeconds(10))
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/vnd.github+json")
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                fail(reporter, "The update endpoint returned HTTP " + response.statusCode() + ".");
                return;
            }
            Optional<UpdateRules.Release> found = UpdateRules.parseRelease(response.body());
            if (found.isEmpty()) {
                announce(reporter, "No usable release asset found — staying on the current version.");
                return;
            }
            UpdateRules.Release release = found.get();
            String current = plugin.getDescription().getVersion();
            if (!UpdateRules.isNewer(release.version(), current)) {
                announce(reporter, "Up to date — v" + current + " is the latest release.");
                return;
            }
            announce(reporter, "Update available: v" + release.version() + " (running v" + current + ")");
            if (!config.updatesAutoInstall()) {
                announce(reporter, "auto-install is off — download it from the release page.");
                return;
            }
            downloadAndInstall(release, reporter);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            logger.log(Level.FINE, "Update check failed", e);
            fail(reporter, "Update check failed: " + e.getMessage());
        }
    }

    private void downloadAndInstall(UpdateRules.Release release, Consumer<String> reporter) {
        Path updatesDir = stagingDir();
        Path temp = null;
        try {
            Files.createDirectories(updatesDir);
            UpdateInstaller.cleanTempFiles(updatesDir);

            HttpRequest request = HttpRequest.newBuilder(URI.create(release.assetUrl()))
                    .timeout(Duration.ofSeconds(60))
                    .header("User-Agent", USER_AGENT)
                    .GET()
                    .build();
            HttpResponse<byte[]> response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                fail(reporter, "Download returned HTTP " + response.statusCode() + ".");
                return;
            }
            byte[] body = response.body();
            if (body == null || body.length == 0) {
                fail(reporter, "Downloaded an empty file.");
                return;
            }
            if (body.length > MAX_DOWNLOAD_BYTES) {
                fail(reporter, "Update jar is larger than the 32 MB safety limit.");
                return;
            }

            temp = updatesDir.resolve("incoming-" + release.version() + ".tmp");
            Files.write(temp, body);
            UpdateInstaller.Verification verification = UpdateInstaller.verifyPluginJar(
                    temp, release.version(), ServerCompat.minecraftVersion());
            if (!verification.ok()) {
                Files.deleteIfExists(temp);
                if (verification.status() == UpdateInstaller.VerificationStatus.INCOMPATIBLE_SERVER) {
                    fail(reporter, "Release v" + release.version()
                            + " is not compatible with this server (" + verification.detail()
                            + ") — keeping the current jar.");
                } else {
                    fail(reporter, "The downloaded jar failed verification (" + verification.detail() + ").");
                }
                return;
            }
            Path staged = updatesDir.resolve("staged-" + release.version() + ".jar");
            Files.move(temp, staged, StandardCopyOption.REPLACE_EXISTING);
            temp = null;

            install(staged, release.version(), reporter);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            logger.log(Level.WARNING, "Update download failed", e);
            fail(reporter, "Update download failed: " + e.getMessage());
        } finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // Leftover temp files are cleaned on the next startup.
                }
            }
        }
    }

    /**
     * Swaps the staged jar in. When the platform refuses the swap (a locked
     * jar on Windows), the file stays staged for the shutdown or
     * next-startup attempt.
     */
    private void install(Path staged, String version, Consumer<String> reporter) {
        if (currentJar == null || !Files.isRegularFile(currentJar)) {
            fail(reporter, "Cannot locate the running plugin jar to update.");
            return;
        }
        UpdateInstaller.InstallResult result = UpdateInstaller.install(currentJar, staged, version);
        if (result.installed()) {
            announce(reporter, "v" + version + " installed on disk — restart the server to run it.");
        } else {
            announce(reporter, "Live swap failed (" + result.detail() + ") — the update stays staged and "
                    + "will be applied on shutdown or next startup.");
        }
    }

    /**
     * Startup hook: cleans staging leftovers and applies an update that a
     * previous session staged but could not install (only when it is still
     * newer than the running version).
     */
    public void applyLeftoversOnStartup() {
        try {
            Path updatesDir = stagingDir();
            UpdateInstaller.cleanTempFiles(updatesDir);
            Optional<Path> staged = findNewestStaged(updatesDir);
            if (staged.isEmpty()) {
                return;
            }
            String version = versionFromStagedName(staged.get());
            if (version == null || !UpdateRules.isNewer(version, plugin.getDescription().getVersion())) {
                return;
            }
            UpdateInstaller.Verification verification = UpdateInstaller.verifyPluginJar(
                    staged.get(), version, ServerCompat.minecraftVersion());
            if (!verification.ok()) {
                logger.warning(ConsoleBranding.warning("Skipped staged update v" + version + ": "
                        + verification.detail() + "."));
                return;
            }
            if (currentJar == null) {
                return;
            }
            UpdateInstaller.InstallResult result = UpdateInstaller.install(currentJar, staged.get(), version);
            if (result.installed()) {
                logger.info(ConsoleBranding.success("Applied the staged update v" + version
                        + " — restart once more to run it."));
            } else {
                logger.warning(ConsoleBranding.warning("Staged update v" + version + " could not be applied ("
                        + result.detail() + "). Install it manually from the release page if this persists."));
            }
        } catch (Exception e) {
            logger.log(Level.FINE, "Could not apply leftover staged update", e);
        }
    }

    /**
     * Shutdown hook: final attempt to install a staged update before the JVM
     * exits. On platforms that lock the running jar this can still fail — the
     * log then carries the manual instructions.
     */
    public void applyStagedOnShutdown() {
        try {
            Path updatesDir = stagingDir();
            Optional<Path> staged = findNewestStaged(updatesDir);
            if (staged.isEmpty()) {
                return;
            }
            String version = versionFromStagedName(staged.get());
            if (version == null || !UpdateRules.isNewer(version, plugin.getDescription().getVersion())) {
                return;
            }
            UpdateInstaller.Verification verification = UpdateInstaller.verifyPluginJar(
                    staged.get(), version, ServerCompat.minecraftVersion());
            if (!verification.ok()) {
                logger.warning("PlayerManager-Free: staged update v" + version + " was skipped ("
                        + verification.detail() + ").");
                return;
            }
            if (currentJar == null) {
                return;
            }
            UpdateInstaller.InstallResult result = UpdateInstaller.install(currentJar, staged.get(), version);
            if (result.installed()) {
                logger.info(ConsoleBranding.success("Installed the staged update v" + version
                        + " on shutdown — start the server to run it."));
            } else {
                logger.warning("PlayerManager-Free: update v" + version + " is staged at " + staged.get()
                        + " but the running jar could not be replaced (" + result.detail() + ")."
                        + " Restart the server; if it persists, download the release jar manually.");
            }
        } catch (Exception e) {
            logger.log(Level.FINE, "Could not apply staged update on shutdown", e);
        }
    }

    // -------------------------------------------------------------- internals

    private Path stagingDir() {
        return plugin.getDataFolder().toPath().resolve("updates");
    }

    private Optional<Path> findNewestStaged(Path updatesDir) {
        if (!Files.isDirectory(updatesDir)) {
            return Optional.empty();
        }
        try (Stream<Path> stream = Files.list(updatesDir)) {
            return stream.filter(path -> path.getFileName().toString().startsWith("staged-"))
                    .filter(path -> path.getFileName().toString().endsWith(".jar"))
                    .max((a, b) -> UpdateRules.isNewer(versionFromStagedName(a), versionFromStagedName(b)) ? 1 : -1);
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    private static String versionFromStagedName(Path path) {
        String name = path.getFileName().toString();
        if (!name.startsWith("staged-") || !name.endsWith(".jar")) {
            return null;
        }
        return name.substring("staged-".length(), name.length() - ".jar".length());
    }

    private void announce(Consumer<String> reporter, String message) {
        logger.info(ConsoleBranding.notice(message));
        if (reporter != null) {
            reporter.accept(message);
        }
    }

    private void fail(Consumer<String> reporter, String message) {
        logger.warning(ConsoleBranding.warning(message));
        if (reporter != null) {
            reporter.accept(message);
        }
    }
}