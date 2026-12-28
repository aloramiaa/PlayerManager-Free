package dev.aloramia.playermanager.moderation;

import dev.aloramia.playermanager.db.Database;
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

class PunishmentServiceTest {

    private static final String UUID = "10920508-d5d8-3eed-93d2-92f193afe7d7";

    @TempDir
    Path tempDir;

    private Database database;
    private PunishmentService punishments;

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
        punishments = new PunishmentService(database);
    }

    @Test
    void createsAndFindsPunishments() {
        long now = System.currentTimeMillis();
        long id = punishments.create(PunishmentType.BAN, UUID, "Alice", "griefing", 1L, "aloramia", now, null);

        Optional<Punishment> found = punishments.find(id);
        assertTrue(found.isPresent());
        Punishment punishment = found.get();
        assertEquals(PunishmentType.BAN, punishment.type());
        assertEquals(UUID, punishment.targetUuid());
        assertEquals("Alice", punishment.targetName());
        assertEquals("griefing", punishment.reason());
        assertEquals("aloramia", punishment.staffName());
        assertEquals(1L, punishment.staffAccountId());
        assertEquals(now, punishment.createdAt());
        assertEquals(null, punishment.expiresAt());
        assertEquals(null, punishment.revokedAt());
        assertEquals(Punishment.State.ACTIVE, punishment.state(now));
    }

    @Test
    void listsPunishmentsForATargetNewestFirst() {
        long now = 1_000_000L;
        punishments.create(PunishmentType.WARN, UUID, "Alice", "first", 1L, "staff", now, null);
        punishments.create(PunishmentType.MUTE, UUID, "Alice", "second", 1L, "staff", now + 1000, null);

        List<Punishment> history = punishments.listByTarget(UUID);
        assertEquals(2, history.size());
        assertEquals("second", history.get(0).reason());
        assertEquals(PunishmentType.MUTE, history.get(0).type());
        assertEquals("first", history.get(1).reason());
    }

    @Test
    void temporaryPunishmentsExpireOnTheirOwn() {
        long now = 1_000_000L;
        long expiresAt = now + 60_000;
        long id = punishments.create(PunishmentType.TEMP_BAN, UUID, "Alice", "spam", 1L, "staff", now, expiresAt);

        Punishment punishment = punishments.find(id).orElseThrow();
        assertTrue(punishment.isActive(now));
        assertEquals(Punishment.State.EXPIRED, punishment.state(expiresAt + 1));
        assertFalse(punishments.hasActiveJoinBan(UUID, expiresAt + 1));
        assertTrue(punishments.listActive(expiresAt + 1).isEmpty());
    }

    @Test
    void revokedPunishmentsAreNoLongerActive() {
        long now = 1_000_000L;
        long id = punishments.create(PunishmentType.BAN, UUID, "Alice", "griefing", 1L, "staff", now, null);

        assertTrue(punishments.revoke(id, "aloramia", now + 10));
        assertFalse(punishments.revoke(id, "aloramia", now + 20));

        Punishment punishment = punishments.find(id).orElseThrow();
        assertEquals(Punishment.State.REVOKED, punishment.state(now + 20));
        assertEquals(now + 10, punishment.revokedAt());
        assertEquals("aloramia", punishment.revokedBy());
        assertFalse(punishments.hasActiveJoinBan(UUID, now + 20));
    }

    @Test
    void joinBansIgnoreMutesAndWarnings() {
        long now = 1_000_000L;
        punishments.create(PunishmentType.MUTE, UUID, "Alice", "spam", 1L, "staff", now, null);
        punishments.create(PunishmentType.WARN, UUID, "Alice", "spam", 1L, "staff", now, null);
        assertFalse(punishments.hasActiveJoinBan(UUID, now));

        punishments.create(PunishmentType.TEMP_BAN, UUID, "Alice", "spam", 1L, "staff", now, now + 5000);
        assertTrue(punishments.hasActiveJoinBan(UUID, now));
    }

    @Test
    void activeIpBansAreListedSeparately() {
        long now = 1_000_000L;
        punishments.create(PunishmentType.IP_BAN, UUID, "Alice", "alt abuse", 1L, "staff", now, null);
        punishments.create(PunishmentType.BAN, UUID, "Alice", "other", 1L, "staff", now, null);

        List<Punishment> ipBans = punishments.activeIpBans(now);
        assertEquals(1, ipBans.size());
        assertEquals(PunishmentType.IP_BAN, ipBans.get(0).type());
    }

    @Test
    void ipBanChecksRespectRevocationAndExpiry() {
        long now = 1_000_000L;
        assertFalse(punishments.hasActiveIpBan(UUID, now));

        long permanent = punishments.create(PunishmentType.IP_BAN, UUID, "Alice", "alt abuse", 1L, "staff", now, null);
        assertTrue(punishments.hasActiveIpBan(UUID, now));

        long temporary = punishments.create(PunishmentType.IP_BAN, "other-uuid", "Bob", "soft", 1L, "staff", now, now + 5000);
        assertTrue(punishments.hasActiveIpBan("other-uuid", now + 4999));
        assertFalse(punishments.hasActiveIpBan("other-uuid", now + 5000));

        assertTrue(punishments.revoke(permanent, "aloramia", now + 10_000));
        assertFalse(punishments.hasActiveIpBan(UUID, now + 10_001));
        assertFalse(punishments.revoke(temporary, "aloramia", now + 20_000));
    }

    @Test
    void muteCacheTracksActiveMutes() {
        long now = 1_000_000L;
        assertFalse(punishments.isMuted(UUID, now));

        long id = punishments.create(PunishmentType.MUTE, UUID, "Alice", "spam", 1L, "staff", now, now + 60_000);
        assertTrue(punishments.isMuted(UUID, now));
        assertFalse(punishments.isMuted(UUID, now + 60_001));

        long permanent = punishments.create(PunishmentType.MUTE, "other-uuid", "Bob", "spam", 1L, "staff", now, null);
        assertTrue(punishments.isMuted("other-uuid", now + 10_000_000_000L));

        assertTrue(punishments.revoke(id, "aloramia", now + 30_000));
        assertFalse(punishments.isMuted(UUID, now + 30_001));
    }

    @Test
    void muteCacheReloadsFromDatabase() {
        long now = 1_000_000L;
        punishments.create(PunishmentType.MUTE, UUID, "Alice", "spam", 1L, "staff", now, null);
        punishments.create(PunishmentType.MUTE, "expired-uuid", "Bob", "old", 1L, "staff", now - 10_000, now - 5000);

        PunishmentService fresh = new PunishmentService(database);
        fresh.loadMuteCache(now);
        assertTrue(fresh.isMuted(UUID, now));
        assertFalse(fresh.isMuted("expired-uuid", now));
    }

    @Test
    void activeListsExcludeExpiredAndRevoked() {
        long now = 1_000_000L;
        long revoked = punishments.create(PunishmentType.BAN, UUID, "Alice", "a", 1L, "staff", now, null);
        punishments.create(PunishmentType.TEMP_BAN, UUID, "Alice", "b", 1L, "staff", now, now + 1000);
        punishments.revoke(revoked, "aloramia", now + 10);

        List<Punishment> active = punishments.listActive(now + 500);
        assertEquals(1, active.size());
        assertEquals("b", active.get(0).reason());

        List<Punishment> forTarget = punishments.listActiveByTarget(UUID, now + 500);
        assertEquals(1, forTarget.size());
    }
}