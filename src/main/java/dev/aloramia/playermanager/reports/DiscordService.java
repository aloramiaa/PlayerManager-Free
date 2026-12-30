package dev.aloramia.playermanager.reports;

import dev.aloramia.playermanager.config.PluginConfig;
import dev.aloramia.playermanager.moderation.Punishment;
import dev.aloramia.playermanager.web.Json;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Sends Discord webhook alerts for bans and reports.
 */
public final class DiscordService {

    private final PluginConfig config;
    private final Logger logger;
    private final HttpClient client;

    public DiscordService(PluginConfig config, Logger logger) {
        this.config = config;
        this.logger = logger;
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    public void sendBanAlert(Punishment punishment) {
        if (!config.discordWebhooksEnabled() || config.discordWebhookUrl().isEmpty()) {
            return;
        }

        String type = switch (punishment.type().name()) {
            case "BAN" -> "Permanent Ban";
            case "TEMP_BAN" -> "Temporary Ban";
            case "IP_BAN" -> "IP Ban";
            default -> punishment.type().name();
        };

        String expiry = punishment.expiresAt() != null
                ? "\nExpires: <t:" + (punishment.expiresAt() / 1000) + ":F>"
                : "";

        String message = """
                **%s issued to %s**
                **Reason:** %s
                **Staff:** %s%s
                """.formatted(type, punishment.targetName(), punishment.reason(), punishment.staffName(), expiry);

        sendWebhook(message);
    }

    public void sendReportAlert(ReportService.Report report) {
        if (!config.discordWebhooksEnabled() || config.discordWebhookUrl().isEmpty()) {
            return;
        }

        String message = """
                **New report filed**
                **Reporter:** %s
                **Target:** %s
                **Reason:** %s
                """.formatted(report.reporterName(), report.targetName(), report.reason());

        sendWebhook(message);
    }

    private void sendWebhook(String message) {
        // Gson escapes backslashes, control characters and quotes correctly;
        // report reasons and names are player-controlled, so hand-rolled
        // escaping would let odd characters corrupt the whole alert.
        String payload = Json.GSON.toJson(Map.of("content", message));

        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(config.discordWebhookUrl()))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload))
                    .build();

            client.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                    .thenAccept(response -> {
                        if (response.statusCode() >= 400) {
                            logger.warning("Discord webhook returned " + response.statusCode());
                        }
                    })
                    .exceptionally(throwable -> {
                        logger.log(Level.WARNING, "Failed to send Discord webhook", throwable);
                        return null;
                    });
        } catch (Exception e) {
            logger.log(Level.WARNING, "Failed to send Discord webhook", e);
        }
    }
}