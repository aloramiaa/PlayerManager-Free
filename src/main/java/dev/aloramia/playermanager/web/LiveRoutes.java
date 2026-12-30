package dev.aloramia.playermanager.web;

import dev.aloramia.playermanager.live.ChatService;
import dev.aloramia.playermanager.moderation.Permissions;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;

import java.util.List;
import java.util.Map;

/**
 * Live chat and console endpoints.
 */
public final class LiveRoutes {

    private final ChatService chat;

    public LiveRoutes(ChatService chat) {
        this.chat = chat;
    }

    public void register(Router router) {
        router.get("/api/live/chat", true, this::getChatMessages);
        router.post("/api/live/console", true, this::sendConsoleCommand);
    }

    private Response getChatMessages(RequestContext context) {
        requirePermission(context);
        int afterId = context.queryInt("after", 0, 0, Integer.MAX_VALUE);
        int limit = context.queryInt("limit", 50, 1, 200);

        List<ChatService.ChatMessage> messages;
        if (afterId > 0) {
            messages = chat.getMessagesFromDb(afterId, limit);
        } else {
            messages = chat.getRecentMessages(limit);
        }

        return Response.json(200, Map.of("messages", messages));
    }

    private Response sendConsoleCommand(RequestContext context) {
        requirePermission(context);
        if (!context.requireSession().account().permissions().contains("playermanager.console")) {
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

        CommandSender console = Bukkit.getConsoleSender();
        boolean success = Bukkit.dispatchCommand(console, command);

        return Response.json(200, Map.of(
                "ok", success,
                "command", command
        ));
    }

    private void requirePermission(RequestContext context) {
        if (!Permissions.can(context.requireSession().account(), Permissions.VIEW)) {
            throw ApiException.forbidden("permission_denied", "Your account cannot access live data.");
        }
    }
}