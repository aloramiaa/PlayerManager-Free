package dev.aloramia.playermanager.actions;

import dev.aloramia.playermanager.db.Database;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PendingActionServiceTest {

    private static final String UUID = "10920508-d5d8-3eed-93d2-92f193afe7d7";

    @TempDir
    Path tempDir;

    private Database database;
    private PendingActionService pending;

    @BeforeEach
    void setUp() throws Exception {
        database = new Database(tempDir.resolve("data.db"));
        database.migrate();
        database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO accounts (username, display_name, password_hash, role, created_at) "
                            + "VALUES ('staff', 'Staff', 'unused', 'admin', 1)")) {
                return statement.executeUpdate();
            }
        });
        pending = new PendingActionService(database);
    }

    @Test
    void queuesAndListsPendingActionsInOrder() {
        Map<String, Object> firstPayload = new LinkedHashMap<>();
        firstPayload.put("message", "hello");
        Map<String, Object> secondPayload = new LinkedHashMap<>();
        secondPayload.put("gamemode", "CREATIVE");
        secondPayload.put("_backupId", 9.0);

        PendingActionService.PendingAction first = pending.enqueue(UUID, "Alice", "message", firstPayload, 1L, "Staff", 1000L);
        PendingActionService.PendingAction second = pending.enqueue(UUID, "Alice", "gamemode", secondPayload, 1L, "Staff", 2000L);

        List<PendingActionService.PendingAction> queued = pending.listPending(UUID);
        assertEquals(2, queued.size());
        assertEquals(first.id(), queued.get(0).id());
        assertEquals("message", queued.get(0).action());
        assertEquals("hello", queued.get(0).payload().get("message"));
        assertEquals(second.id(), queued.get(1).id());
        assertEquals(9.0, queued.get(1).payload().get("_backupId"));
        assertEquals("PENDING", queued.get(0).status());
        assertTrue(queued.get(0).isPending());
    }

    @Test
    void resolvesQueuedActionsOnce() {
        PendingActionService.PendingAction applied = pending.enqueue(UUID, "Alice", "heal", Map.of(), 1L, "Staff", 1000L);
        PendingActionService.PendingAction failed = pending.enqueue(UUID, "Alice", "teleport", Map.of(), 1L, "Staff", 1001L);
        PendingActionService.PendingAction cancelled = pending.enqueue(UUID, "Alice", "give", Map.of(), 1L, "Staff", 1002L);

        assertTrue(pending.markApplied(applied.id(), 5000L));
        assertFalse(pending.markApplied(applied.id(), 5001L));
        assertTrue(pending.markFailed(failed.id(), 5002L, "World missing"));
        assertTrue(pending.markCancelled(cancelled.id(), 5003L));

        assertTrue(pending.listPending(UUID).isEmpty());
        PendingActionService.PendingAction stored = pending.find(applied.id()).orElseThrow();
        assertEquals("APPLIED", stored.status());
        assertEquals(5000L, stored.resolvedAt());
        assertFalse(stored.isPending());
        assertEquals("FAILED", pending.find(failed.id()).orElseThrow().status());
        assertEquals("World missing", pending.find(failed.id()).orElseThrow().error());
        assertEquals("CANCELLED", pending.find(cancelled.id()).orElseThrow().status());
    }

    @Test
    void keepsQueuesSeparatePerPlayer() {
        pending.enqueue(UUID, "Alice", "message", Map.of("message", "hi"), 1L, "Staff", 1000L);
        assertTrue(pending.listPending("11111111-2222-3333-4444-555555555555").isEmpty());
        assertEquals(1, pending.listPending(UUID).size());
    }
}
