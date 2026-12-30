package dev.aloramia.playermanager.inventory;

import dev.aloramia.playermanager.db.Database;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InventorySnapshotServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void savesUpdatesAndReadsSnapshots() throws Exception {
        try (Database database = new Database(tempDir.resolve("inventory.db"))) {
            database.migrate();
            InventorySnapshotService snapshots = new InventorySnapshotService(database);

            String uuid = "10920508-d5d8-3eed-93d2-92f193afe7d7";
            assertTrue(snapshots.find(uuid).isEmpty());

            snapshots.save(uuid, "{\"version\":1}", 1000L);
            InventorySnapshotService.StoredSnapshot first = snapshots.find(uuid).orElseThrow();
            assertEquals("{\"version\":1}", first.data());
            assertEquals(1000L, first.capturedAt());

            snapshots.save(uuid, "{\"version\":1,\"inventory\":[]}", 2000L);
            Optional<InventorySnapshotService.StoredSnapshot> updated = snapshots.find(uuid);
            assertTrue(updated.isPresent());
            assertEquals("{\"version\":1,\"inventory\":[]}", updated.get().data());
            assertEquals(2000L, updated.get().capturedAt());

            snapshots.delete(uuid);
            assertTrue(snapshots.find(uuid).isEmpty());
        }
    }
}
