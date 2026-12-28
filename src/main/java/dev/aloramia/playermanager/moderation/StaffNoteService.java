package dev.aloramia.playermanager.moderation;

import dev.aloramia.playermanager.db.Database;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Private staff notes attached to a player profile.
 */
public final class StaffNoteService {

    public record StaffNote(
            long id,
            String targetUuid,
            String authorName,
            String body,
            long createdAt
    ) {
    }

    private final Database database;

    public StaffNoteService(Database database) {
        this.database = database;
    }

    public StaffNote add(String targetUuid, long authorAccountId, String authorName, String body, long now) {
        long id = database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO staff_notes (target_uuid, author_account_id, author_name, body, created_at)
                    VALUES (?, ?, ?, ?, ?)
                    """, PreparedStatement.RETURN_GENERATED_KEYS)) {
                statement.setString(1, targetUuid);
                statement.setLong(2, authorAccountId);
                statement.setString(3, authorName);
                statement.setString(4, body);
                statement.setLong(5, now);
                statement.executeUpdate();
                try (ResultSet keys = statement.getGeneratedKeys()) {
                    return keys.next() ? keys.getLong(1) : -1L;
                }
            }
        });
        return new StaffNote(id, targetUuid, authorName, body, now);
    }

    public List<StaffNote> listByTarget(String targetUuid) {
        return database.with(connection -> {
            List<StaffNote> notes = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT * FROM staff_notes WHERE target_uuid = ? ORDER BY created_at DESC, id DESC")) {
                statement.setString(1, targetUuid);
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        notes.add(mapRow(result));
                    }
                }
            }
            return notes;
        });
    }

    public Optional<StaffNote> find(long id) {
        return database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT * FROM staff_notes WHERE id = ?")) {
                statement.setLong(1, id);
                try (ResultSet result = statement.executeQuery()) {
                    return result.next() ? Optional.of(mapRow(result)) : Optional.empty();
                }
            }
        });
    }

    public boolean delete(long id) {
        return database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "DELETE FROM staff_notes WHERE id = ?")) {
                statement.setLong(1, id);
                return statement.executeUpdate() == 1;
            }
        });
    }

    private static StaffNote mapRow(ResultSet result) throws SQLException {
        return new StaffNote(
                result.getLong("id"),
                result.getString("target_uuid"),
                result.getString("author_name"),
                result.getString("body"),
                result.getLong("created_at")
        );
    }
}