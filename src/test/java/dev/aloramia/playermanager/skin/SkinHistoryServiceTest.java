package dev.aloramia.playermanager.skin;

import dev.aloramia.playermanager.db.Database;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SkinHistoryServiceTest {

    @TempDir
    Path tempDir;

    private SkinHistoryService service(boolean enabled) throws Exception {
        Database database = new Database(tempDir.resolve("skin-history.db"));
        database.migrate();
        return new SkinHistoryService(database, enabled, Logger.getAnonymousLogger());
    }

    @Test
    void recordsChangeAndDeduplicates() throws Exception {
        SkinHistoryService service = service(true);
        String uuid = "11111111-2222-3333-4444-555555555555";

        service.record(uuid, "https://textures.minecraft.net/aaa", null, "mojang");
        service.record(uuid, "https://textures.minecraft.net/aaa", null, "mojang");
        service.record(uuid, "https://textures.minecraft.net/bbb", "slim", "skinsrestorer");

        List<SkinHistoryService.SkinHistoryEntry> entries = service.list(uuid);
        assertEquals(2, entries.size(), "same texture must not create a second row");
        assertTrue(entries.get(0).current(), "newest entry is marked current");
        assertEquals("skinsrestorer", entries.get(0).source());
        assertEquals("slim", entries.get(0).model());
        assertEquals("mojang", entries.get(1).source());
        assertFalse(entries.get(1).current());
        assertTrue(entries.get(0).firstSeenAt() <= entries.get(0).lastSeenAt());
    }

    @Test
    void disabledServiceIsInert() throws Exception {
        SkinHistoryService service = service(false);
        service.record("uuid", "https://example.test/skin.png", null, "mojang");
        assertTrue(service.list("uuid").isEmpty());
        assertEquals(0, service.pruneOlderThan(System.currentTimeMillis()));
    }

    @Test
    void pruneKeepsNewestEntryPerPlayer() throws Exception {
        SkinHistoryService service = service(true);
        String uuid = "22222222-3333-4444-5555-666666666666";
        long old = System.currentTimeMillis() - 40L * 86_400_000L;

        // One very old row and one fresh row for the same player.
        service.record(uuid, "https://textures.minecraft.net/old", null, "mojang");
        try (Database database = new Database(tempDir.resolve("skin-history.db"))) {
            // Backdate the old row directly so pruning has something to remove.
            database.with(connection -> {
                try (var statement = connection.prepareStatement(
                        "UPDATE skin_history SET last_seen_at = ?, first_seen_at = ? WHERE texture_url = ?")) {
                    statement.setLong(1, old);
                    statement.setLong(2, old);
                    statement.setString(3, "https://textures.minecraft.net/old");
                    return statement.executeUpdate();
                }
            });
        }
        service.record(uuid, "https://textures.minecraft.net/fresh", null, "mojang");

        int pruned = service.pruneOlderThan(System.currentTimeMillis() - 30L * 86_400_000L);
        assertEquals(1, pruned);
        List<SkinHistoryService.SkinHistoryEntry> entries = service.list(uuid);
        assertEquals(1, entries.size());
        assertTrue(entries.get(0).current());
    }
}