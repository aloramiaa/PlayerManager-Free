package dev.aloramia.playermanager.server;

import dev.aloramia.playermanager.PlayerManagerPlugin;
import dev.aloramia.playermanager.compat.ServerCompat;
import dev.aloramia.playermanager.player.PlayerDirectory;
import org.bukkit.Bukkit;
import org.bukkit.scheduler.BukkitTask;

import java.time.Instant;

public final class ServerStatusService {

    public record ServerStatus(
            String serverName,
            String minecraftVersion,
            String version,
            String bukkitVersion,
            String motd,
            boolean onlineMode,
            boolean whitelist,
            int onlinePlayers,
            int maxPlayers,
            int peakPlayers,
            double tps,
            long uptimeSeconds,
            String pluginVersion,
            long timestamp
    ) {
    }

    private final PlayerManagerPlugin plugin;
    private final PlayerDirectory directory;
    private final String serverName;
    private final String minecraftVersion;
    private final String version;
    private final String bukkitVersion;
    private final String motd;
    private final boolean onlineMode;
    private final long startedAt;

    private volatile ServerStatus status;
    private BukkitTask task;

    public ServerStatusService(PlayerManagerPlugin plugin, PlayerDirectory directory) {
        this.plugin = plugin;
        this.directory = directory;
        this.startedAt = System.currentTimeMillis();
        this.serverName = Bukkit.getServer().getName();
        this.minecraftVersion = ServerCompat.minecraftVersion();
        this.version = Bukkit.getVersion();
        this.bukkitVersion = Bukkit.getBukkitVersion();
        this.motd = cleanMotd(Bukkit.getMotd());
        this.onlineMode = Bukkit.getOnlineMode();
        this.status = captureNow(20.0, Bukkit.getMaxPlayers());
    }

    public void start() {
        if (task != null) {
            return;
        }
        capture();
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::capture, 20L, 20L);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    /**
     * Captures a fresh snapshot on the main thread — the status reads server
     * state that is only safe to touch there — and hands it to the publisher.
     * Safe to call from web threads; the publisher then runs on the main
     * thread right after the capture.
     */
    public void captureAndPublish(java.util.function.Consumer<ServerStatus> publisher) {
        if (Bukkit.isPrimaryThread()) {
            capture();
            publisher.accept(status);
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            capture();
            publisher.accept(status);
        });
    }

    public void capture() {
        if (!Bukkit.isPrimaryThread()) {
            return;
        }
        double tps = 20.0;
        try {
            double[] recent = Bukkit.getTPS();
            if (recent.length > 0) {
                tps = Math.max(0.0, Math.min(20.0, recent[0]));
            }
        } catch (RuntimeException ignored) {
            // TPS is informational only.
        }
        status = captureNow(tps, Bukkit.getMaxPlayers());
    }

    private ServerStatus captureNow(double tps, int maxPlayers) {
        long now = System.currentTimeMillis();
        return new ServerStatus(
                serverName,
                minecraftVersion,
                version,
                bukkitVersion,
                motd,
                onlineMode,
                Bukkit.hasWhitelist(),
                directory.onlineCount(),
                maxPlayers,
                directory.peakPlayers(),
                Math.round(tps * 100.0) / 100.0,
                Math.max(0, (now - startedAt) / 1000),
                plugin.getDescription().getVersion(),
                now
        );
    }

    public ServerStatus status() {
        ServerStatus current = status;
        return new ServerStatus(
                current.serverName(),
                current.minecraftVersion(),
                current.version(),
                current.bukkitVersion(),
                current.motd(),
                current.onlineMode(),
                current.whitelist(),
                directory.onlineCount(),
                current.maxPlayers(),
                directory.peakPlayers(),
                current.tps(),
                Math.max(current.uptimeSeconds(), (System.currentTimeMillis() - startedAt) / 1000),
                current.pluginVersion(),
                Instant.now().toEpochMilli()
        );
    }

    private static String cleanMotd(String raw) {
        if (raw == null) {
            return "";
        }
        String stripped = raw.replaceAll("\u00a7.", "").replace('\n', ' ').replace('\r', ' ').trim();
        return stripped.length() > 160 ? stripped.substring(0, 160) : stripped;
    }
}
