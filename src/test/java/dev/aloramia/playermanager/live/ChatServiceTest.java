package dev.aloramia.playermanager.live;

import dev.aloramia.playermanager.db.Database;
import dev.aloramia.playermanager.web.LiveEvents;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertFalse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatServiceTest {

    @TempDir
    Path tempDir;

    private Database database;
    private ChatService chatService;

    @BeforeEach
    void setUp() throws Exception {
        database = new Database(tempDir.resolve("data.db"));
        database.migrate();
        chatService = new ChatService(database, new LiveEvents(), 100, Logger.getLogger("ChatServiceTest"));
    }

    @AfterEach
    void tearDown() {
        database.close();
    }

    @Test
    void sanitizeMessageTrimsAndBounds() {
        assertEquals("hello", ChatService.sanitizeMessage("  hello  "));
        assertEquals("", ChatService.sanitizeMessage(null));
        assertEquals("", ChatService.sanitizeMessage("   "));

        String exact = "x".repeat(ChatService.MAX_MESSAGE_LENGTH);
        assertEquals(exact, ChatService.sanitizeMessage(exact));

        String tooLong = "y".repeat(ChatService.MAX_MESSAGE_LENGTH + 500);
        String sanitized = ChatService.sanitizeMessage(tooLong);
        assertEquals(ChatService.MAX_MESSAGE_LENGTH, sanitized.length());
        assertTrue(sanitized.endsWith("…"));
    }

    @Test
    void pruneHistoryKeepsOnlyTheMostRecentMessages() throws Exception {
        for (int i = 1; i <= 250; i++) {
            insertMessage("Player" + i, "message " + i);
        }

        chatService.pruneHistory();

        List<ChatService.ChatMessage> recent = chatService.getRecentMessages(200);
        assertEquals(100, recent.size());
        assertEquals(151, recent.get(0).id());
        assertEquals(250, recent.get(recent.size() - 1).id());

        List<ChatService.ChatMessage> after = chatService.getMessagesFromDb(150, 100);
        assertEquals(100, after.size());
        assertEquals(151, after.get(0).id());
    }

    @Test
    void pruneHistoryIsANoOpBelowTheLimit() throws Exception {
        insertMessage("Solo", "only message");
        chatService.pruneHistory();
        assertEquals(1, chatService.getRecentMessages(10).size());
    }

    @Test
    void searchFindsMessagesAndNames() throws Exception {
        insertMessage("Alice", "anyone selling diamonds?");
        insertMessage("Bob", "brb grabbing food");
        insertMessage("Carol", "diamonds are expensive today");

        List<ChatService.ChatMessage> byMessage = chatService.search("diamonds", 50);
        assertEquals(2, byMessage.size());

        List<ChatService.ChatMessage> byName = chatService.search("Bob", 50);
        assertEquals(1, byName.size());
        assertEquals("Bob", byName.get(0).playerName());

        // LIKE wildcards in the query are treated as literals, not patterns.
        assertTrue(chatService.search("%", 50).isEmpty());
        assertTrue(chatService.search("diamo_d", 50).isEmpty());

        // A blank query falls back to the recent tail.
        assertFalse(chatService.search("   ", 10).isEmpty());
    }

    private void insertMessage(String name, String message) throws Exception {
        database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO chat_log (player_uuid, player_name, message, created_at) VALUES (?, ?, ?, ?)")) {
                statement.setString(1, "uuid-" + name);
                statement.setString(2, name);
                statement.setString(3, message);
                statement.setLong(4, System.currentTimeMillis());
                return statement.executeUpdate();
            }
        });
    }
}