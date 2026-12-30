package dev.aloramia.playermanager.inventory;

import dev.aloramia.playermanager.db.Database;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Optional;

/**
 * Persists the last inventory state captured by the plugin while a player was
 * online. Offline reads only use this cache; the plugin never reads .dat files.
 */
public final class InventorySnapshotService {

    public record StoredSnapshot(String targetUuid, String data, long capturedAt) {
    }

    private final Database database;

    public InventorySnapshotService(Database database) {
        this.database = database;
    }

    public void save(String targetUuid, String data, long capturedAt) {
        database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO inventory_snapshots (target_uuid, data, captured_at)
                    VALUES (?, ?, ?)
                    ON CONFLICT(target_uuid) DO UPDATE SET
                        data = excluded.data,
                        captured_at = excluded.captured_at
                    """)) {
                statement.setString(1, targetUuid);
                statement.setString(2, data);
                statement.setLong(3, capturedAt);
                return statement.executeUpdate();
            }
        });
    }

    public Optional<StoredSnapshot> find(String targetUuid) {
        return database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT target_uuid, data, captured_at FROM inventory_snapshots WHERE target_uuid = ?")) {
                statement.setString(1, targetUuid);
                try (ResultSet result = statement.executeQuery()) {
                    return result.next()
                            ? Optional.of(new StoredSnapshot(
                                    result.getString("target_uuid"),
                                    result.getString("data"),
                                    result.getLong("captured_at")))
                            : Optional.empty();
                }
            }
        });
    }

    public void delete(String targetUuid) {
        database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "DELETE FROM inventory_snapshots WHERE target_uuid = ?")) {
                statement.setString(1, targetUuid);
                return statement.executeUpdate();
            }
        });
    }
}
