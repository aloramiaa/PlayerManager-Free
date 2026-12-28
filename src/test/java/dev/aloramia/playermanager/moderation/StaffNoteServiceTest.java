package dev.aloramia.playermanager.moderation;

import dev.aloramia.playermanager.db.Database;
import dev.aloramia.playermanager.moderation.StaffNoteService.StaffNote;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StaffNoteServiceTest {

    private static final String UUID = "10920508-d5d8-3eed-93d2-92f193afe7d7";

    @TempDir
    Path tempDir;

    private Database database;
    private StaffNoteService notes;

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
        notes = new StaffNoteService(database);
    }

    @Test
    void addsNotesAndListsThemNewestFirst() {
        StaffNote first = notes.add(UUID, 1L, "aloramia", "known alt of an earlier ban", 1000);
        StaffNote second = notes.add(UUID, 1L, "aloramia", "watch for block abuse", 2000);

        assertTrue(first.id() > 0);
        assertEquals(UUID, second.targetUuid());
        assertEquals("aloramia", second.authorName());

        List<StaffNote> list = notes.listByTarget(UUID);
        assertEquals(2, list.size());
        assertEquals("watch for block abuse", list.get(0).body());
        assertEquals("known alt of an earlier ban", list.get(1).body());
    }

    @Test
    void findsAndDeletesNotes() {
        StaffNote note = notes.add(UUID, 1L, "aloramia", "temporary note", 1000);

        Optional<StaffNote> found = notes.find(note.id());
        assertTrue(found.isPresent());
        assertEquals("temporary note", found.get().body());

        assertTrue(notes.delete(note.id()));
        assertFalse(notes.delete(note.id()));
        assertTrue(notes.find(note.id()).isEmpty());
        assertTrue(notes.listByTarget(UUID).isEmpty());
    }

    @Test
    void notesAreScopedToTheirTarget() {
        notes.add(UUID, 1L, "aloramia", "alice note", 1000);
        notes.add("other-uuid", 1L, "aloramia", "bob note", 1000);

        assertEquals(1, notes.listByTarget(UUID).size());
        assertEquals(1, notes.listByTarget("other-uuid").size());
    }
}