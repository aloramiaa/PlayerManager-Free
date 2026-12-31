package dev.aloramia.playermanager.web;

import dev.aloramia.playermanager.config.PluginConfig;
import dev.aloramia.playermanager.live.ChatService;
import dev.aloramia.playermanager.moderation.Permissions;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;

/**
 * Live chat and console endpoints.
 */
public final class LiveRoutes {

    private final ChatService chat;
    private final JavaPlugin plugin;
    private final PluginConfig config;

    public LiveRoutes(ChatService chat, JavaPlugin plugin, PluginConfig config) {
        this.chat = chat;
        this.plugin = plugin;
        this.config = config;
    }

    public void register(Router router) {
        router.get("/api/live/chat", true, this::getChatMessages);
        router.post("/api/live/console", true, this::sendConsoleCommand);
    }

    private Response getChatMessages(RequestContext context) {
        requirePermission(context);
        int afterId = context.queryInt("after", 0, 0, Integer.MAX_VALUE);
        int limit = context.queryInt("limit", 50, 1, 200);
        String query = context.query("q", "");
        if (query.length() > 64) {
            query = query.substring(0, 64);
        }

        List<ChatService.ChatMessage> messages;
        if (!query.isBlank()) {
            messages = chat.search(query, limit);
        } else if (afterId > 0) {
            messages = chat.getMessagesFromDb(afterId, limit);
        } else {
            messages = chat.getRecentMessages(limit);
        }

        return Response.json(200, Map.of("messages", messages, "query", query));
    }

    private Response sendConsoleCommand(RequestContext context) {
        requirePermission(context);
        if (!config.consoleEnabled()) {
            throw ApiException.forbidden("console_disabled", "The panel console is disabled in config.yml.");
        }
        if (!Permissions.can(context.requireSession().account(), Permissions.CONSOLE)) {
            throw ApiException.forbidden("permission_denied", "Your account cannot send console commands.");
        }

        Map<String, Object> body = context.json(Map.class);
        String command = body.get("command") == null ? "" : String.valueOf(body.get("command")).trim();
        if (command.isEmpty() || command.length() > 500) {
            throw ApiException.badRequest("Command must be 1-500 characters.");
        }

        // Remove leading slash if present
        if (command.startsWith("/")) {
            command = command.substring(1);
        }

        String normalized = command;
        boolean success = callOnMainThread("console command", () ->
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), normalized));

        return Response.json(200, Map.of(
                "ok", success,
                "command", normalized
        ));
    }

    private <T> T callOnMainThread(String label, java.util.function.Supplier<T> supplier) {
        if (Bukkit.isPrimaryThread()) {
            return supplier.get();
        }
        CompletableFuture<T> completed = new CompletableFuture<>();
        try {
            Bukkit.getScheduler().runTask(plugin, () -> {
                try {
                    completed.complete(supplier.get());
                } catch (Throwable throwable) {
                    completed.completeExceptionally(throwable);
                }
            });
        } catch (RuntimeException e) {
            throw new ApiException(503, "server_unavailable", "The server is shutting down. Try again later.");
        }
        try {
            return completed.get(10, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            throw new ApiException(503, "server_busy", "The server did not respond in time. Try again.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(503, "server_busy", "The request was interrupted.");
        } catch (ExecutionException e) {
            plugin.getLogger().log(Level.WARNING, "Console command failed (" + label + ")", e.getCause());
            throw new ApiException(500, "console_failed", "The server could not run that command.");
        }
    }

    private void requirePermission(RequestContext context) {
        if (!Permissions.can(context.requireSession().account(), Permissions.VIEW)) {
            throw ApiException.forbidden("permission_denied", "Your account cannot access live data.");
        }
    }
}