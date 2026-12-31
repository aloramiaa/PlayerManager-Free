package dev.aloramia.playermanager.moderation;

import dev.aloramia.playermanager.db.Database;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuditServiceTest {

    private static final String UUID = "10920508-d5d8-3eed-93d2-92f193afe7d7";

    @TempDir
    Path tempDir;

    private Database database;
    private AuditService audit;

    @BeforeEach
    void setUp() throws Exception {
        database = new Database(tempDir.resolve("data.db"));
        database.migrate();
        audit = new AuditService(database);
    }

    @Test
    void recordsAndListsEntriesNewestFirst() {
        audit.record(1L, "aloramia", "moderation.ban", UUID, "Alice", Map.of("reason", "griefing"));
        audit.record(1L, "aloramia", "moderation.warn", UUID, "Alice", null);

        AuditService.AuditPage page = audit.list(null, null, 1, 20);
        assertEquals(2, page.total());
        assertEquals(1, page.page());
        assertEquals(1, page.totalPages());
        assertEquals("moderation.warn", page.items().get(0).action());
        assertEquals("moderation.ban", page.items().get(1).action());
    }

    @Test
    void keepsDetailAndNullableFields() {
        audit.record(1L, "aloramia", "moderation.ban", UUID, "Alice", Map.of("reason", "griefing", "durationMinutes", 60));

        AuditService.AuditEntry entry = audit.list(null, null, 1, 20).items().get(0);
        assertEquals(UUID, entry.targetUuid());
        assertEquals("Alice", entry.targetName());
        assertEquals("griefing", entry.detail().get("reason"));
        assertEquals(60.0, ((Number) entry.detail().get("durationMinutes")).doubleValue());

        audit.record(null, "console", "server.start", null, null, null);
        AuditService.AuditEntry consoleEntry = audit.list(null, "server.start", 1, 20).items().get(0);
        assertNull(consoleEntry.targetUuid());
        assertNull(consoleEntry.targetName());
        assertNull(consoleEntry.detail());
    }

    @Test
    void filtersByTargetAndAction() {
        audit.record(1L, "a", "moderation.ban", UUID, "Alice", null);
        audit.record(1L, "a", "moderation.ban", "other-uuid", "Bob", null);
        audit.record(1L, "a", "moderation.kick", UUID, "Alice", null);

        assertEquals(2, audit.list(UUID, null, 1, 20).total());
        assertEquals(2, audit.list(null, "moderation.ban", 1, 20).total());
        assertEquals(1, audit.list(UUID, "moderation.kick", 1, 20).total());
        assertTrue(audit.list("missing-uuid", null, 1, 20).items().isEmpty());
    }

    @Test
    void paginatesResults() {
        for (int i = 0; i < 5; i++) {
            audit.record(1L, "a", "moderation.warn", UUID, "Alice", null);
        }

        AuditService.AuditPage first = audit.list(null, null, 1, 2);
        assertEquals(5, first.total());
        assertEquals(3, first.totalPages());
        assertEquals(2, first.items().size());

        AuditService.AuditPage last = audit.list(null, null, 3, 2);
        assertEquals(3, last.page());
        assertEquals(1, last.items().size());

        AuditService.AuditPage beyond = audit.list(null, null, 99, 2);
        assertEquals(3, beyond.page());
    }

    @Test
    void exportsCsvAndJson() {
        audit.record(1L, "aloramia", "moderation.ban", UUID, "Alice",
                Map.of("reason", "griefing \"spawn\""));
        audit.record(1L, "aloramia", "moderation.warn", UUID, "Alice", null);

        String csv = audit.exportCsv(null, null, 100);
        assertTrue(csv.startsWith("id,created_at,actor,action,target_uuid,target_name,detail\n"));
        // The detail JSON contains quotes; CSV escaping doubles them.
        assertTrue(csv.contains("\"\"reason\"\""), "quotes must be doubled in CSV cells");
        assertTrue(csv.contains("griefing"));
        assertTrue(csv.contains("moderation.ban"));
        assertEquals(3, csv.lines().count(), "header plus two entries");

        String json = audit.exportJson(null, null, 100);
        assertTrue(json.contains("\"action\":\"moderation.ban\""));
        assertTrue(json.contains(UUID));
    }

    @Test
    void exportRespectsFiltersAndLimit() {
        audit.record(1L, "a", "moderation.ban", UUID, "Alice", null);
        audit.record(1L, "a", "moderation.warn", "other-uuid", "Bob", null);

        String csv = audit.exportCsv(null, "moderation.warn", 100);
        assertEquals(2, csv.lines().count());
        assertTrue(csv.contains("moderation.warn"));
        assertFalse(csv.contains("moderation.ban"));

        String limited = audit.exportCsv(null, null, 1);
        assertEquals(2, limited.lines().count(), "header plus the single allowed entry");
    }
}