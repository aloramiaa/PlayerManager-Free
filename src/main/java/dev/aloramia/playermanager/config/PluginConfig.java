package dev.aloramia.playermanager.config;

import org.bukkit.configuration.file.FileConfiguration;

import dev.aloramia.playermanager.compat.MathCompat;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;

public record PluginConfig(
        String bindAddress,
        int port,
        Duration sessionDuration,
        boolean secureCookies,
        String publicUrl,
        boolean assetsAcceptDownload,
        boolean skinsEnabled,
        Duration skinCacheDuration,
        int playtimeCheckpointSeconds,
        boolean discordWebhooksEnabled,
        String discordWebhookUrl,
        int chatLogLimit,
        boolean consoleEnabled,
        boolean updatesEnabled,
        boolean updatesAutoInstall,
        String updatesApiUrl,
        boolean terminalAnimation,
        int backupRetentionDays,
        String coreProtectMode,
        int logsDefaultHours,
        int logsMaxHours,
        int logsPageSize,
        java.util.List<String> logsSensitiveRoles,
        String economyMode,
        double economyMaxAmount,
        String luckpermsMode,
        String skinsrestorerMode,
        boolean skinHistoryEnabled,
        int skinHistoryDays
) {

    /**
     * Validates a {@code web.bind} value: a bare address (never
     * "address:port"), resolvable now or at least parseable. Shared by config
     * loading and the panel settings editor so both reject the same mistakes.
     */
    public static void validateBind(String bind) {
        // Catch the common "address:port" mistake with a message that says how to fix it.
        if (bind.startsWith("[")) {
            throw new IllegalArgumentException("web.bind is \"" + bind + "\" — put only the address there"
                    + " (for IPv6 use a bare literal like \"::1\"), never \"[address]:port\"."
                    + " Set the port separately in web.port.");
        }
        int colon = bind.indexOf(':');
        if (colon == bind.lastIndexOf(':') && colon >= 0) {
            // Exactly one colon: only valid as "host:port", never as a bare address.
            throw new IllegalArgumentException("web.bind is \"" + bind + "\" — put only the address there (\""
                    + bind.substring(0, colon) + "\"), never \"address:port\". Set the port separately in web.port.");
        }
        try {
            // Numeric IPs parse without DNS; hostnames are resolved here so a typo
            // fails fast with a clear message instead of "Unresolved address" later.
            InetAddress.getByName(bind);
        } catch (UnknownHostException e) {
            throw new IllegalArgumentException("web.bind address could not be resolved: \"" + bind + "\"."
                    + " Use a numeric IP (e.g. \"127.0.0.1\", \"0.0.0.0\") or a resolvable hostname.");
        }
    }

    public static PluginConfig from(FileConfiguration config) {
        String bind = config.getString("web.bind", "127.0.0.1").trim();
        if (bind.isEmpty()) {
            bind = "127.0.0.1";
        }
        validateBind(bind);

        int port = config.getInt("web.port", 8080);
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("web.port must be between 0 and 65535");
        }

        int sessionHours = Math.max(1, config.getInt("web.session-hours", 12));
        int skinHours = Math.max(1, config.getInt("skins.cache-hours", 24));
        int checkpoint = MathCompat.clamp(config.getInt("playtime-checkpoint-seconds", 60), 10, 3600);
        String publicUrl = config.getString("web.public-url", "").trim();
        while (publicUrl.endsWith("/")) {
            publicUrl = publicUrl.substring(0, publicUrl.length() - 1);
        }

        String discordWebhookUrl = config.getString("discord.webhook-url", "").trim();
        boolean discordEnabled = config.getBoolean("discord.enabled", false) && !discordWebhookUrl.isEmpty();
        int chatLimit = MathCompat.clamp(config.getInt("chat.log-limit", 200), 50, 1000);
        boolean consoleEnabled = config.getBoolean("console.enabled", true);

        String defaultApiUrl = "https://api.github.com/repos/aloramiaa/PlayerManager-Free/releases/latest";
        String updatesApiUrl = config.getString("updates.api-url", defaultApiUrl).trim();
        if (updatesApiUrl.isEmpty()) {
            updatesApiUrl = defaultApiUrl;
        }

        int backupRetention = MathCompat.clamp(config.getInt("backups.retention-days", 30), 0, 365);
        boolean assetsAcceptDownload = config.getBoolean("assets.accept-download", false);

        String coreProtectMode = config.getString("coreprotect.enabled", "auto").trim().toLowerCase(java.util.Locale.ROOT);
        if (!coreProtectMode.equals("auto") && !coreProtectMode.equals("true") && !coreProtectMode.equals("false")) {
            throw new IllegalArgumentException("coreprotect.enabled must be one of auto, true, false");
        }
        int logsMaxHours = MathCompat.clamp(config.getInt("coreprotect.max-hours", 168), 1, 24 * 30);
        int logsDefaultHours = MathCompat.clamp(config.getInt("coreprotect.default-hours", 24), 1, logsMaxHours);
        int logsPageSize = MathCompat.clamp(config.getInt("coreprotect.page-size", 50), 10, 200);
        java.util.List<String> logsSensitiveRoles = config.getStringList("coreprotect.sensitive-roles").stream()
                .map(role -> role == null ? "" : role.trim().toLowerCase(java.util.Locale.ROOT))
                .filter(role -> !role.isEmpty())
                .toList();
        if (logsSensitiveRoles.isEmpty()) {
            logsSensitiveRoles = java.util.List.of("owner", "admin");
        }

        String economyMode = config.getString("economy.enabled", "auto").trim().toLowerCase(java.util.Locale.ROOT);
        if (!economyMode.equals("auto") && !economyMode.equals("true") && !economyMode.equals("false")) {
            throw new IllegalArgumentException("economy.enabled must be one of auto, true, false");
        }
        double economyMaxAmount = config.getDouble("economy.max-amount", 1_000_000_000d);
        if (!Double.isFinite(economyMaxAmount) || economyMaxAmount <= 0) {
            economyMaxAmount = 1_000_000_000d;
        }

        String luckpermsMode = config.getString("luckperms.enabled", "auto").trim().toLowerCase(java.util.Locale.ROOT);
        if (!luckpermsMode.equals("auto") && !luckpermsMode.equals("true") && !luckpermsMode.equals("false")) {
            throw new IllegalArgumentException("luckperms.enabled must be one of auto, true, false");
        }

        String skinsrestorerMode = config.getString("skinsrestorer.enabled", "auto")
                .trim().toLowerCase(java.util.Locale.ROOT);
        if (!skinsrestorerMode.equals("auto") && !skinsrestorerMode.equals("true") && !skinsrestorerMode.equals("false")) {
            throw new IllegalArgumentException("skinsrestorer.enabled must be one of auto, true, false");
        }

        boolean skinHistoryEnabled = config.getBoolean("skins.history.enabled", true);
        int skinHistoryDays = MathCompat.clamp(config.getInt("skins.history.retention-days", 90), 0, 3650);

        return new PluginConfig(
                bind,
                port,
                Duration.ofHours(sessionHours),
                config.getBoolean("web.secure-cookies", false),
                publicUrl,
                assetsAcceptDownload,
                config.getBoolean("skins.enabled", true),
                Duration.ofHours(skinHours),
                checkpoint,
                discordEnabled,
                discordWebhookUrl,
                chatLimit,
                consoleEnabled,
                config.getBoolean("updates.enabled", true),
                config.getBoolean("updates.auto-install", true),
                updatesApiUrl,
                config.getBoolean("terminal.animation", true),
                backupRetention,
                coreProtectMode,
                logsDefaultHours,
                logsMaxHours,
                logsPageSize,
                logsSensitiveRoles,
                economyMode,
                economyMaxAmount,
                luckpermsMode,
                skinsrestorerMode,
                skinHistoryEnabled,
                skinHistoryDays
        );
    }

    public String displayUrl() {
        return displayUrl(port);
    }

    public String displayUrl(int actualPort) {
        if (!publicUrl.isEmpty()) {
            return publicUrl;
        }
        String host = switch (bindAddress) {
            case "0.0.0.0", "::", "127.0.0.1", "::1" -> "localhost";
            default -> bindAddress.contains(":") ? "[" + bindAddress + "]" : bindAddress;
        };
        return "http://" + host + ":" + actualPort;
    }
}
