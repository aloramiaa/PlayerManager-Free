package dev.aloramia.playermanager.db;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DatabaseTest {

    @TempDir
    Path tempDir;

    @Test
    void splitsSqlScriptsAndIgnoresComments() {
        String script = """
                -- leading comment; with a semicolon
                CREATE TABLE first (id INTEGER, note TEXT DEFAULT 'a;b');
                INSERT INTO first VALUES (1, 'it''s fine; really');
                /* not a block comment marker but harmless */
                CREATE TABLE second (id INTEGER);
                """;

        List<String> statements = SqlScript.split(script);

        assertEquals(3, statements.size());
        assertTrue(statements.get(0).startsWith("CREATE TABLE first"));
        assertTrue(statements.get(0).contains("'a;b'"));
        assertTrue(statements.get(1).contains("it''s fine; really"));
        assertEquals("CREATE TABLE second (id INTEGER)", statements.get(2));
        assertEquals(List.of(), SqlScript.split("  -- nothing here\n\n"));
    }

    @Test
    void migratesOnceAndKeepsData() throws Exception {
        Path file = tempDir.resolve("nested/data.db");
        try (Database database = new Database(file)) {
            database.migrate();
            database.migrate();

            int version = database.with(connection -> {
                try (Statement statement = connection.createStatement();
                     ResultSet result = statement.executeQuery("PRAGMA user_version")) {
                    return result.next() ? result.getInt(1) : 0;
                }
            });
            assertEquals(8, version);

            List<String> tables = database.with(connection -> {
                List<String> names = new ArrayList<>();
                try (Statement statement = connection.createStatement();
                     ResultSet result = statement.executeQuery(
                             "SELECT name FROM sqlite_master WHERE type = 'table' ORDER BY name")) {
                    while (result.next()) {
                        names.add(result.getString(1));
                    }
                }
                return names;
            });
            assertTrue(tables.containsAll(List.of(
                    "accounts", "web_sessions", "meta", "players", "player_sessions",
                    "punishments", "staff_notes", "audit_log", "player_ips",
                    "pending_actions", "backups", "inventory_snapshots",
                    "player_stats", "player_advancements",
                    "staff_roles", "reports", "chat_log", "api_tokens", "skin_history")));
        }
    }

    @Test
    void transactionRollsBackOnFailure() throws Exception {
        try (Database database = new Database(tempDir.resolve("tx.db"))) {
            database.migrate();

            assertThrows(IllegalStateException.class, () -> database.transaction(connection -> {
                try (Statement statement = connection.createStatement()) {
                    statement.executeUpdate("INSERT INTO meta (key, value) VALUES ('a', '1')");
                }
                throw new IllegalStateException("boom");
            }));

            int rows = database.with(connection -> {
                try (Statement statement = connection.createStatement();
                     ResultSet result = statement.executeQuery("SELECT COUNT(*) FROM meta")) {
                    return result.next() ? result.getInt(1) : -1;
                }
            });
            assertEquals(0, rows);
        }
    }
}
