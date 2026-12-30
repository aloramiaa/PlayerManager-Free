package dev.aloramia.playermanager.stats;

import dev.aloramia.playermanager.db.Database;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Caches the last statistics snapshot captured from Paper for each player and
 * keeps the list of discovered advancements. Offline reads use this cache only.
 */
public final class StatsSnapshotService {

    public record Candidate(String uuid, String name, StatsRules.Values values) {
    }

    private final Database database;

    public StatsSnapshotService(Database database) {
        this.database = database;
    }

    public void save(StatsSnapshot snapshot) {
        database.transaction(connection -> {
            try (PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO player_stats (
                        player_uuid, captured_at, world, x, y, z, yaw, pitch,
                        spawn_world, spawn_x, spawn_y, spawn_z,
                        kills, deaths, mob_kills, blocks_mined, distance_cm,
                        items_used, items_picked_up, advancements_completed, advancements_total
                    )
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT(player_uuid) DO UPDATE SET
                        captured_at = excluded.captured_at,
                        world = excluded.world,
                        x = excluded.x,
                        y = excluded.y,
                        z = excluded.z,
                        yaw = excluded.yaw,
                        pitch = excluded.pitch,
                        spawn_world = excluded.spawn_world,
                        spawn_x = excluded.spawn_x,
                        spawn_y = excluded.spawn_y,
                        spawn_z = excluded.spawn_z,
                        kills = excluded.kills,
                        deaths = excluded.deaths,
                        mob_kills = excluded.mob_kills,
                        blocks_mined = excluded.blocks_mined,
                        distance_cm = excluded.distance_cm,
                        items_used = excluded.items_used,
                        items_picked_up = excluded.items_picked_up,
                        advancements_completed = excluded.advancements_completed,
                        advancements_total = excluded.advancements_total
                    """)) {
                statement.setString(1, snapshot.uuid());
                statement.setLong(2, snapshot.capturedAt());
                statement.setString(3, snapshot.world());
                statement.setDouble(4, snapshot.x());
                statement.setDouble(5, snapshot.y());
                statement.setDouble(6, snapshot.z());
                statement.setDouble(7, snapshot.yaw());
                statement.setDouble(8, snapshot.pitch());
                statement.setString(9, snapshot.spawnWorld());
                statement.setDouble(10, snapshot.spawnX());
                statement.setDouble(11, snapshot.spawnY());
                statement.setDouble(12, snapshot.spawnZ());
                statement.setLong(13, snapshot.kills());
                statement.setLong(14, snapshot.deaths());
                statement.setLong(15, snapshot.mobKills());
                statement.setLong(16, snapshot.blocksMined());
                statement.setLong(17, snapshot.distanceCm());
                statement.setLong(18, snapshot.itemsUsed());
                statement.setLong(19, snapshot.itemsPickedUp());
                statement.setLong(20, snapshot.advancementsCompleted());
                statement.setLong(21, snapshot.advancementsTotal());
                statement.executeUpdate();
            }

            Map<String, Long> existingFirstSeen = new HashMap<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT advancement_key, first_seen FROM player_advancements WHERE player_uuid = ?")) {
                statement.setString(1, snapshot.uuid());
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        existingFirstSeen.put(result.getString(1), result.getLong(2));
                    }
                }
            }
            try (PreparedStatement statement = connection.prepareStatement(
                    "DELETE FROM player_advancements WHERE player_uuid = ?")) {
                statement.setString(1, snapshot.uuid());
                statement.executeUpdate();
            }
            if (!snapshot.advancements().isEmpty()) {
                Map<String, StatsSnapshot.AdvancementEntry> unique = new LinkedHashMap<>();
                for (StatsSnapshot.AdvancementEntry entry : snapshot.advancements()) {
                    if (entry != null && entry.key() != null && !entry.key().isBlank()) {
                        unique.putIfAbsent(entry.key(), entry);
                    }
                }
                long fallbackFirstSeen = snapshot.capturedAt() > 0
                        ? snapshot.capturedAt() : System.currentTimeMillis();
                try (PreparedStatement statement = connection.prepareStatement("""
                        INSERT INTO player_advancements (
                            player_uuid, advancement_key, title, description, icon, frame, first_seen
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        """)) {
                    for (StatsSnapshot.AdvancementEntry entry : unique.values()) {
                        statement.setString(1, snapshot.uuid());
                        statement.setString(2, entry.key());
                        statement.setString(3, entry.title() == null ? entry.key() : entry.title());
                        statement.setString(4, entry.description() == null ? "" : entry.description());
                        statement.setString(5, entry.icon() == null ? "" : entry.icon());
                        statement.setString(6, entry.frame() == null ? "TASK" : entry.frame());
                        statement.setLong(7, existingFirstSeen.getOrDefault(entry.key(), fallbackFirstSeen));
                        statement.addBatch();
                    }
                    statement.executeBatch();
                }
            }
        });
    }

    public Optional<StatsSnapshot> find(String uuid) {
        return database.with(connection -> {
            StatsSnapshot snapshot;
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT * FROM player_stats WHERE player_uuid = ?")) {
                statement.setString(1, uuid);
                try (ResultSet result = statement.executeQuery()) {
                    if (!result.next()) {
                        return Optional.empty();
                    }
                    snapshot = mapSnapshot(result);
                }
            }
            List<StatsSnapshot.AdvancementEntry> advancements = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement("""
                    SELECT advancement_key, title, description, icon, frame, first_seen
                    FROM player_advancements
                    WHERE player_uuid = ?
                    ORDER BY first_seen ASC, title COLLATE NOCASE ASC
                    """)) {
                statement.setString(1, uuid);
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        advancements.add(new StatsSnapshot.AdvancementEntry(
                                result.getString("advancement_key"),
                                result.getString("title"),
                                result.getString("description"),
                                result.getString("icon"),
                                result.getString("frame"),
                                result.getLong("first_seen")));
                    }
                }
            }
            return Optional.of(snapshot.withAdvancements(advancements));
        });
    }

    public List<Candidate> listCandidates() {
        return database.with(connection -> {
            List<Candidate> candidates = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement("""
                    SELECT s.player_uuid, s.kills, s.deaths, s.mob_kills, s.distance_cm,
                           s.blocks_mined, s.items_used, s.items_picked_up, s.advancements_completed,
                           COALESCE(p.name, 'Unknown') AS name
                    FROM player_stats s
                    LEFT JOIN players p ON p.uuid = s.player_uuid
                    """)) {
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        candidates.add(new Candidate(
                                result.getString("player_uuid"),
                                result.getString("name"),
                                new StatsRules.Values(
                                        result.getLong("kills"),
                                        result.getLong("deaths"),
                                        result.getLong("mob_kills"),
                                        result.getLong("distance_cm"),
                                        result.getLong("blocks_mined"),
                                        result.getLong("items_used"),
                                        result.getLong("items_picked_up"),
                                        result.getLong("advancements_completed"))));
                    }
                }
            }
            return candidates;
        });
    }

    private static StatsSnapshot mapSnapshot(ResultSet result) throws SQLException {
        return new StatsSnapshot(
                result.getString("player_uuid"),
                result.getLong("captured_at"),
                result.getString("world"),
                result.getDouble("x"),
                result.getDouble("y"),
                result.getDouble("z"),
                result.getFloat("yaw"),
                result.getFloat("pitch"),
                result.getString("spawn_world"),
                result.getDouble("spawn_x"),
                result.getDouble("spawn_y"),
                result.getDouble("spawn_z"),
                result.getLong("kills"),
                result.getLong("deaths"),
                result.getLong("mob_kills"),
                result.getLong("blocks_mined"),
                result.getLong("distance_cm"),
                result.getLong("items_used"),
                result.getLong("items_picked_up"),
                result.getInt("advancements_completed"),
                result.getInt("advancements_total"),
                List.of());
    }
}
