package dev.aloramia.playermanager.live;

import dev.aloramia.playermanager.db.Database;
import dev.aloramia.playermanager.db.DatabaseException;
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
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

/**
 * Captures player chat messages, persists them to the chat_log table and
 * streams new messages to the panel via SSE. History reads come from the
 * database so restarting the server does not wipe what staff can see.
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

    /**
     * Vanilla clients cap chat at 256 characters; modified clients can send
     * much more. Everything longer is truncated so the database, the SSE
     * frames and the panel stay bounded.
     */
    public static final int MAX_MESSAGE_LENGTH = 320;

    private final Database database;
    private final LiveEvents liveEvents;
    private final Logger logger;
    private final int retentionLimit;

    public ChatService(Database database, LiveEvents liveEvents, int retentionLimit, Logger logger) {
        this.database = database;
        this.liveEvents = liveEvents;
        this.retentionLimit = Math.max(50, retentionLimit);
        this.logger = logger;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        String message = sanitizeMessage(
                PlainTextComponentSerializer.plainText().serialize(event.message()).trim());
        if (message.isEmpty()) {
            return;
        }

        long now = System.currentTimeMillis();
        try {
            database.with(connection -> {
                try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO chat_log (player_uuid, player_name, message, created_at) VALUES (?, ?, ?, ?)",
                        Statement.RETURN_GENERATED_KEYS)) {
                    statement.setString(1, player.getUniqueId().toString());
                    statement.setString(2, player.getName());
                    statement.setString(3, message);
                    statement.setLong(4, now);
                    statement.executeUpdate();
                    try (ResultSet keys = statement.getGeneratedKeys()) {
                        if (keys.next()) {
                            long id = keys.getLong(1);
                            liveEvents.send("chat.message", Map.of(
                                    "id", id,
                                    "uuid", player.getUniqueId().toString(),
                                    "name", player.getName(),
                                    "message", message,
                                    "createdAt", now
                            ));
                        }
                    }
                    return null;
                }
            });
        } catch (DatabaseException e) {
            logger.warning("Could not persist chat message: " + e.getMessage());
        }
    }

    /**
     * Trims chat history to the most recent {@code retentionLimit} messages.
     * Runs once at startup so a long-running server cannot grow the table
     * without bound.
     */
    public void pruneHistory() {
        try {
            database.with(connection -> {
                try (PreparedStatement statement = connection.prepareStatement("""
                        DELETE FROM chat_log
                        WHERE id <= (SELECT MAX(id) - ? FROM chat_log)
                        """)) {
                    statement.setInt(1, retentionLimit);
                    return statement.executeUpdate();
                }
            });
        } catch (DatabaseException e) {
            logger.warning("Could not trim chat history: " + e.getMessage());
        }
    }

    public List<ChatMessage> getRecentMessages(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        return database.with(connection -> {
            List<ChatMessage> rows = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT id, player_uuid, player_name, message, created_at FROM chat_log ORDER BY id DESC LIMIT ?")) {
                statement.setInt(1, safeLimit);
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        rows.add(mapRow(result));
                    }
                }
            }
            Collections.reverse(rows);
            return rows;
        });
    }

    /**
     * Server-side search over persisted chat (message text or player name).
     * LIKE wildcards in the query are escaped; the result is oldest-first,
     * capped like the other reads.
     */
    public List<ChatMessage> search(String query, int limit) {
        String trimmed = query == null ? "" : query.trim();
        int safeLimit = Math.max(1, Math.min(limit, 200));
        return database.with(connection -> {
            List<ChatMessage> rows = new ArrayList<>();
            String sql;
            String like = null;
            if (trimmed.isEmpty()) {
                sql = "SELECT id, player_uuid, player_name, message, created_at FROM chat_log ORDER BY id DESC LIMIT ?";
            } else {
                like = "%" + escapeLike(trimmed) + "%";
                sql = """
                        SELECT id, player_uuid, player_name, message, created_at FROM chat_log
                        WHERE message LIKE ? ESCAPE '\\' OR player_name LIKE ? ESCAPE '\\'
                        ORDER BY id DESC LIMIT ?
                        """;
            }
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                int index = 1;
                if (!trimmed.isEmpty()) {
                    statement.setString(index++, like);
                    statement.setString(index++, like);
                }
                statement.setInt(index, safeLimit);
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        rows.add(mapRow(result));
                    }
                }
            }
            Collections.reverse(rows);
            return rows;
        });
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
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
                        messages.add(mapRow(result));
                    }
                }
            }
            return messages;
        });
    }

    /**
     * Trims and bounds a captured chat message. Exposed for tests.
     */
    static String sanitizeMessage(String raw) {
        String message = raw == null ? "" : raw.trim();
        if (message.length() <= MAX_MESSAGE_LENGTH) {
            return message;
        }
        return message.substring(0, MAX_MESSAGE_LENGTH - 1) + "…";
    }

    private static ChatMessage mapRow(ResultSet result) throws java.sql.SQLException {
        return new ChatMessage(
                result.getLong("id"),
                result.getString("player_uuid"),
                result.getString("player_name"),
                result.getString("message"),
                result.getLong("created_at")
        );
    }
}