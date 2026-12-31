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
import static org.junit.jupiter.api.Assertions.assertThrows;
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

    private PlayerBackupService.Backup createReadyBackup(String fileName) throws Exception {
        java.nio.file.Files.createDirectories(tempDir.resolve("backups"));
        PlayerBackupService.Backup placeholder = backups.createPlaceholder(UUID, "Alice", "wipe", "Staff", 1000L);
        database.with(connection -> {
            try (java.sql.PreparedStatement statement = connection.prepareStatement(
                    "UPDATE backups SET file_name = ?, status = 'ready' WHERE id = ?")) {
                statement.setString(1, fileName);
                statement.setLong(2, placeholder.id());
                return statement.executeUpdate();
            } catch (java.sql.SQLException e) {
                throw new RuntimeException(e);
            }
        });
        return backups.find(placeholder.id()).orElseThrow();
    }

    @Test
    void readSnapshotRoundTripsGzipSnapshots() throws Exception {
        PlayerBackupService.Backup ready = createReadyBackup(UUID + "-ready.json.gz");
        // Mirror the exact on-disk shape written by attachSnapshot().
        String json = "{\"version\":2,\"uuid\":\"" + UUID + "\",\"name\":\"Alice\",\"inventory\":[]}";
        try (java.io.OutputStream output = new java.util.zip.GZIPOutputStream(
                java.nio.file.Files.newOutputStream(backups.pathOf(ready)))) {
            output.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }

        com.google.gson.JsonElement element = backups.readSnapshot(ready);
        assertEquals(2, element.getAsJsonObject().get("version").getAsInt());
        assertEquals("Alice", element.getAsJsonObject().get("name").getAsString());
    }

    @Test
    void readSnapshotRejectsNonGzipFiles() throws Exception {
        PlayerBackupService.Backup ready = createReadyBackup(UUID + "-plain.json.gz");
        java.nio.file.Files.writeString(backups.pathOf(ready), "{\"version\":2}");

        dev.aloramia.playermanager.web.ApiException error =
                org.junit.jupiter.api.Assertions.assertThrows(
                        dev.aloramia.playermanager.web.ApiException.class,
                        () -> backups.readSnapshot(ready));
        assertEquals("backup_invalid", error.code());
    }

    @Test
    void readSnapshotRejectsPathTraversal() {
        PlayerBackupService.Backup placeholder = backups.createPlaceholder(UUID, "Alice", "wipe", "Staff", 1000L);
        PlayerBackupService.Backup traversal = new PlayerBackupService.Backup(
                placeholder.id(), UUID, "Alice", "wipe", "Staff", "../../data.db", "ready", 1000L);
        assertNull(backups.pathOf(traversal));
        assertThrows(dev.aloramia.playermanager.web.ApiException.class,
                () -> backups.readSnapshot(traversal));
    }
}
