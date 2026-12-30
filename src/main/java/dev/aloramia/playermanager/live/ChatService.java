package dev.aloramia.playermanager.live;

import dev.aloramia.playermanager.db.Database;
import dev.aloramia.playermanager.web.LiveEvents;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Captures player chat messages and streams them to the panel via SSE.
 * Messages are stored in a ring buffer and persisted to the chat_log table.
 */
public final class ChatService implements Listener {

    public record ChatMessage(
            long id,
            String playerUuid,
            String playerName,
            String message,
            long createdAt
    ) {
    }

    private static final int MAX_BUFFER_SIZE = 200;

    private final Database database;
    private final LiveEvents liveEvents;
    private final List<ChatMessage> buffer = new ArrayList<>();

    public ChatService(Database database, LiveEvents liveEvents) {
        this.database = database;
        this.liveEvents = liveEvents;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        String message = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();
        if (message.isEmpty()) {
            return;
        }

        long now = System.currentTimeMillis();
        ChatMessage chatMessage = new ChatMessage(
                -1, // Will be assigned by database
                player.getUniqueId().toString(),
                player.getName(),
                message,
                now
        );

        // Store in buffer
        synchronized (buffer) {
            buffer.add(chatMessage);
            if (buffer.size() > MAX_BUFFER_SIZE) {
                buffer.remove(0);
            }
        }

        // Persist to database
        database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO chat_log (player_uuid, player_name, message, created_at) VALUES (?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                statement.setString(1, chatMessage.playerUuid());
                statement.setString(2, chatMessage.playerName());
                statement.setString(3, chatMessage.message());
                statement.setLong(4, chatMessage.createdAt());
                statement.executeUpdate();
                try (ResultSet keys = statement.getGeneratedKeys()) {
                    if (keys.next()) {
                        long id = keys.getLong(1);
                        ChatMessage stored = new ChatMessage(id, chatMessage.playerUuid(), chatMessage.playerName(), chatMessage.message(), chatMessage.createdAt());
                        synchronized (buffer) {
                            if (!buffer.isEmpty()) {
                                buffer.set(buffer.size() - 1, stored);
                            }
                        }
                        // Stream to panel
                        liveEvents.send("chat.message", Map.of(
                                "id", id,
                                "uuid", chatMessage.playerUuid(),
                                "name", chatMessage.playerName(),
                                "message", chatMessage.message(),
                                "createdAt", chatMessage.createdAt()
                        ));
                    }
                }
                return null;
            }
        });
    }

    public List<ChatMessage> getRecentMessages(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, MAX_BUFFER_SIZE));
        List<ChatMessage> messages = database.with(connection -> {
            List<ChatMessage> rows = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT id, player_uuid, player_name, message, created_at FROM chat_log ORDER BY id DESC LIMIT ?")) {
                statement.setInt(1, safeLimit);
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        rows.add(new ChatMessage(
                                result.getLong("id"),
                                result.getString("player_uuid"),
                                result.getString("player_name"),
                                result.getString("message"),
                                result.getLong("created_at")
                        ));
                    }
                }
            }
            java.util.Collections.reverse(rows);
            return rows;
        });
        return messages;
    }

    public List<ChatMessage> getMessagesFromDb(long afterId, int limit) {
        return database.with(connection -> {
            List<ChatMessage> messages = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT id, player_uuid, player_name, message, created_at FROM chat_log WHERE id > ? ORDER BY id ASC LIMIT ?")) {
                statement.setLong(1, afterId);
                statement.setInt(2, Math.max(1, Math.min(limit, 100)));
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        messages.add(new ChatMessage(
                                result.getLong("id"),
                                result.getString("player_uuid"),
                                result.getString("player_name"),
                                result.getString("message"),
                                result.getLong("created_at")
                        ));
                    }
                }
            }
            return messages;
        });
    }
}