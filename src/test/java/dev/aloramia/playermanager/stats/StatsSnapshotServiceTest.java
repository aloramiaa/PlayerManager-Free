package dev.aloramia.playermanager.stats;

import dev.aloramia.playermanager.db.Database;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StatsSnapshotServiceTest {

    private static final String UUID = "10920508-d5d8-3eed-93d2-92f193afe7d7";

    @TempDir
    Path tempDir;

    private Database database;
    private StatsSnapshotService service;

    @BeforeEach
    void setUp() throws Exception {
        database = new Database(tempDir.resolve("stats.db"));
        database.migrate();
        service = new StatsSnapshotService(database);
    }

    @AfterEach
    void tearDown() {
        database.close();
    }

    @Test
    void savesUpdatesAndReadsSnapshotsWithAdvancementHistory() {
        assertTrue(service.find(UUID).isEmpty());

        StatsSnapshot first = snapshot(1000L, 2, List.of(
                new StatsSnapshot.AdvancementEntry("minecraft:story/root", "Minecraft", "The heart and story", "minecraft__grass_block.png", "TASK", 0L)));
        service.save(first);

        StatsSnapshot stored = service.find(UUID).orElseThrow();
        assertEquals(1000L, stored.capturedAt());
        assertEquals("world", stored.world());
        assertEquals(10.5, stored.x());
        assertEquals(64.0, stored.y());
        assertEquals(-20.25, stored.z());
        assertEquals("world", stored.spawnWorld());
        assertEquals(3, stored.kills());
        assertEquals(1, stored.deaths());
        assertEquals(7, stored.mobKills());
        assertEquals(1234, stored.distanceCm());
        assertEquals(42, stored.blocksMined());
        assertEquals(8, stored.itemsUsed());
        assertEquals(9, stored.itemsPickedUp());
        assertEquals(2, stored.advancementsCompleted());
        assertEquals(80, stored.advancementsTotal());
        assertEquals(1, stored.advancements().size());
        assertEquals(1000L, stored.advancements().get(0).firstSeen());
        assertEquals(3.0, stored.values().kd());

        StatsSnapshot second = snapshot(2000L, 3, List.of(
                new StatsSnapshot.AdvancementEntry("minecraft:story/root", "Minecraft updated", "Updated description", "minecraft__grass_block.png", "TASK", 0L),
                new StatsSnapshot.AdvancementEntry("minecraft:story/mine_stone", "Stone Age", "Mine stone", "minecraft__cobblestone.png", "TASK", 0L)));
        service.save(second);

        StatsSnapshot updated = service.find(UUID).orElseThrow();
        assertEquals(2000L, updated.capturedAt());
        assertEquals(3, updated.kills());
        assertEquals(3, updated.advancementsCompleted());
        assertEquals(2, updated.advancements().size());
        assertEquals("minecraft:story/root", updated.advancements().get(0).key());
        assertEquals("Minecraft updated", updated.advancements().get(0).title());
        assertEquals(1000L, updated.advancements().get(0).firstSeen());
        assertEquals("minecraft:story/mine_stone", updated.advancements().get(1).key());
        assertEquals(2000L, updated.advancements().get(1).firstSeen());

        StatsSnapshot cleared = new StatsSnapshot(UUID, 3000L, "world", 0, 0, 0, 0, 0,
                "world", 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, List.of());
        service.save(cleared);
        StatsSnapshot reset = service.find(UUID).orElseThrow();
        assertEquals(0, reset.kills());
        assertEquals(0, reset.advancementsCompleted());
        assertTrue(reset.advancements().isEmpty());
    }

    @Test
    void listsCandidateValuesWithPlayerNames() {
        assertTrue(service.listCandidates().isEmpty());
        service.save(snapshot(1000L, 0, List.of()));
        insertPlayer(UUID, "Alice");

        List<StatsSnapshotService.Candidate> candidates = service.listCandidates();
        assertEquals(1, candidates.size());
        StatsSnapshotService.Candidate candidate = candidates.get(0);
        assertEquals(UUID, candidate.uuid());
        assertEquals("Alice", candidate.name());
        assertEquals(3, candidate.values().kills());
        assertEquals(1, candidate.values().deaths());
        assertEquals(7, candidate.values().mobKills());
        assertEquals(1234, candidate.values().distanceCm());
        assertEquals(42, candidate.values().blocksMined());
        assertEquals(8, candidate.values().itemsUsed());
        assertEquals(9, candidate.values().itemsPickedUp());
        assertEquals(0, candidate.values().advancements());
    }

    private void insertPlayer(String uuid, String name) {
        database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO players (uuid, name, first_seen, last_seen, created_at, updated_at) VALUES (?, ?, 0, 0, 0, 0)")) {
                statement.setString(1, uuid);
                statement.setString(2, name);
                return statement.executeUpdate();
            }
        });
    }

    private static StatsSnapshot snapshot(long capturedAt, int completed, List<StatsSnapshot.AdvancementEntry> advancements) {
        return new StatsSnapshot(
                UUID,
                capturedAt,
                "world",
                10.5,
                64.0,
                -20.25,
                90.0f,
                5.0f,
                "world",
                0.5,
                64.0,
                0.5,
                3,
                1,
                7,
                42,
                1234,
                8,
                9,
                completed,
                80,
                advancements);
    }
}
