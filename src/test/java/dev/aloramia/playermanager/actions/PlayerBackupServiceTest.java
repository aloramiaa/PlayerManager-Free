package dev.aloramia.playermanager.actions;

import dev.aloramia.playermanager.db.Database;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerBackupServiceTest {

    private static final String UUID = "10920508-d5d8-3eed-93d2-92f193afe7d7";

    @TempDir
    Path tempDir;

    private Database database;
    private PlayerBackupService backups;

    @BeforeEach
    void setUp() throws Exception {
        database = new Database(tempDir.resolve("data.db"));
        database.migrate();
        backups = new PlayerBackupService(database, tempDir.resolve("backups"));
    }

    @Test
    void createsQueuedBackupPlaceholdersAndCancelsThem() {
        PlayerBackupService.Backup placeholder = backups.createPlaceholder(UUID, "Alice", "wipe", "Staff", 1000L);
        assertNotNull(placeholder);
        assertEquals("queued", placeholder.status());
        assertNull(placeholder.fileName());
        assertNull(backups.pathOf(placeholder));

        PlayerBackupService.Backup found = backups.find(placeholder.id()).orElseThrow();
        assertEquals("Alice", found.targetName());
        assertEquals("wipe", found.kind());

        assertTrue(backups.cancel(placeholder.id()));
        assertFalse(backups.cancel(placeholder.id()));
        assertEquals("cancelled", backups.find(placeholder.id()).orElseThrow().status());
    }

    @Test
    void marksQueuedBackupsFailedWhenWritingDoesNotComplete() {
        PlayerBackupService.Backup placeholder = backups.createPlaceholder(UUID, "Alice", "wipe", "Staff", 1000L);
        backups.markFailed(placeholder.id());
        PlayerBackupService.Backup found = backups.find(placeholder.id()).orElseThrow();
        assertEquals("failed", found.status());
        assertFalse(backups.cancel(placeholder.id()));
    }

    @Test
    void listsBackupsNewestFirst() {
        backups.createPlaceholder(UUID, "Alice", "wipe", "Staff", 1000L);
        backups.createPlaceholder(UUID, "Alice", "wipe", "Staff", 2000L);
        List<PlayerBackupService.Backup> list = backups.listByTarget(UUID);
        assertEquals(2, list.size());
        assertEquals(2000L, list.get(0).createdAt());
        assertTrue(backups.listByTarget("11111111-2222-3333-4444-555555555555").isEmpty());
    }
}
