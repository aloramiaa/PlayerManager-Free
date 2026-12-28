package dev.aloramia.playermanager.auth;

import dev.aloramia.playermanager.db.Database;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthServiceTest {

    @TempDir
    Path tempDir;

    private Database database;
    private AuthService authService;

    @BeforeEach
    void setUp() throws Exception {
        database = new Database(tempDir.resolve("data.db"));
        database.migrate();
        authService = new AuthService(database, new PasswordHasher(1_000), Duration.ofHours(12));
    }

    @AfterEach
    void tearDown() {
        database.close();
    }

    @Test
    void createsOwnerOnlyOnce() {
        assertTrue(authService.countAccounts() == 0);

        Account owner = authService.createOwner("aloramia", "long-enough-password");

        assertEquals("aloramia", owner.username());
        assertEquals("owner", owner.role());
        assertTrue(owner.isOwner());
        assertEquals(List.of("*"), owner.permissions());
        assertEquals(1, authService.countAccounts());
        assertThrows(IllegalStateException.class,
                () -> authService.createOwner("second", "another-long-password"));
    }

    @Test
    void validatesUsernamesAndPasswords() {
        assertThrows(IllegalArgumentException.class, () -> AuthService.validateUsername("ab"));
        assertThrows(IllegalArgumentException.class, () -> AuthService.validateUsername("bad name"));
        assertThrows(IllegalArgumentException.class, () -> AuthService.validateUsername("-start"));
        assertThrows(IllegalArgumentException.class, () -> AuthService.validateUsername("x".repeat(33)));
        assertEquals("Player_1", AuthService.validateUsername(" Player_1 "));

        assertThrows(IllegalArgumentException.class, () -> AuthService.validatePassword(null));
        assertThrows(IllegalArgumentException.class, () -> AuthService.validatePassword("short"));
        assertThrows(IllegalArgumentException.class, () -> AuthService.validatePassword("          "));
        assertThrows(IllegalArgumentException.class, () -> AuthService.validatePassword("x".repeat(201)));
        AuthService.validatePassword("0123456789");
    }

    @Test
    void authenticatesCaseInsensitivelyAndRejectsWrongSecrets() {
        authService.createOwner("Aloramia", "long-enough-password");

        Optional<Account> account = authService.authenticate(" aloramia ", "long-enough-password", "127.0.0.1");

        assertTrue(account.isPresent());
        assertEquals("Aloramia", account.get().username());
        assertNotNull(account.get().lastLoginAt());
        assertTrue(authService.authenticate("aloramia", "wrong-password", "127.0.0.1").isEmpty());
        assertTrue(authService.authenticate("missing", "long-enough-password", "127.0.0.1").isEmpty());
        assertTrue(authService.authenticate(null, null, "127.0.0.1").isEmpty());
    }

    @Test
    void storesOnlyHashedSessionTokens() {
        Account owner = authService.createOwner("aloramia", "long-enough-password");
        AuthService.CreatedSession created = authService.createSession(owner, "127.0.0.1");

        assertNotNull(created.token());
        assertNotNull(created.context().csrfToken());
        assertNotEquals(created.token(), created.context().csrfToken());
        assertFalse(created.token().equals(created.context().tokenHash()));

        Optional<SessionContext> resolved = authService.resolveSession(created.token());
        assertTrue(resolved.isPresent());
        assertEquals(owner.id(), resolved.get().account().id());
        assertEquals(created.context().tokenHash(), resolved.get().tokenHash());
        assertEquals(created.context().csrfToken(), resolved.get().csrfToken());
        assertTrue(authService.resolveSession("not-a-real-token").isEmpty());
        assertTrue(authService.resolveSession(null).isEmpty());
        assertTrue(authService.resolveSession("").isEmpty());
    }

    @Test
    void expiresAndDeletesSessions() throws Exception {
        AuthService shortLived = new AuthService(database, new PasswordHasher(1_000), Duration.ofMillis(40));
        Account owner = shortLived.createOwner("aloramia", "long-enough-password");
        AuthService.CreatedSession expiring = shortLived.createSession(owner, "127.0.0.1");
        AuthService.CreatedSession active = shortLived.createSession(owner, "127.0.0.1");

        Thread.sleep(80);
        assertTrue(shortLived.resolveSession(expiring.token()).isEmpty());

        shortLived.deleteSession(active.token());
        assertTrue(shortLived.resolveSession(active.token()).isEmpty());

        shortLived.cleanupExpiredSessions();
        long remaining = database.with(connection -> {
            try (var statement = connection.createStatement();
                 var result = statement.executeQuery("SELECT COUNT(*) FROM web_sessions")) {
                return result.next() ? result.getLong(1) : -1L;
            }
        });
        assertEquals(0L, remaining);
    }

    @Test
    void changingPasswordRevokesOtherSessions() {
        Account owner = authService.createOwner("aloramia", "long-enough-password");
        AuthService.CreatedSession current = authService.createSession(owner, "127.0.0.1");
        AuthService.CreatedSession other = authService.createSession(owner, "127.0.0.2");

        assertThrows(IllegalArgumentException.class, () -> authService.changePassword(
                owner.id(), "wrong-password", "another-long-password", current.context().tokenHash()));
        assertThrows(IllegalArgumentException.class, () -> authService.changePassword(
                owner.id(), "long-enough-password", "long-enough-password", current.context().tokenHash()));
        assertThrows(IllegalArgumentException.class, () -> authService.changePassword(
                owner.id(), "long-enough-password", "short", current.context().tokenHash()));

        authService.changePassword(owner.id(), "long-enough-password", "another-long-password",
                current.context().tokenHash());

        assertTrue(authService.resolveSession(current.token()).isPresent());
        assertTrue(authService.resolveSession(other.token()).isEmpty());
        assertTrue(authService.authenticate("aloramia", "long-enough-password", "127.0.0.1").isEmpty());
        assertTrue(authService.authenticate("aloramia", "another-long-password", "127.0.0.1").isPresent());
    }
}
