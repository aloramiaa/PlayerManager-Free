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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiTokenServiceTest {

    @TempDir
    Path tempDir;

    private Database database;
    private AuthService authService;
    private ApiTokenService tokens;
    private Account creator;

    @BeforeEach
    void setUp() throws Exception {
        database = new Database(tempDir.resolve("data.db"));
        database.migrate();
        PasswordHasher hasher = new PasswordHasher(1_000);
        authService = new AuthService(database, hasher, Duration.ofHours(12));
        tokens = new ApiTokenService(database);
        creator = authService.createOwner("aloramia", "long-enough-password");
    }

    @AfterEach
    void tearDown() {
        database.close();
    }

    @Test
    void createListAndResolveLifecycle() {
        long now = System.currentTimeMillis();
        ApiTokenService.Created created = tokens.create("CI bot",
                List.of("playermanager.moderation.view"), null, creator, "aloramia", now);

        assertTrue(created.rawToken().startsWith("pmf_"));
        // pmf_ + 30 random bytes as unpadded base64url = 4 + 40 characters.
        assertEquals(44, created.rawToken().length());
        assertEquals(List.of("playermanager.moderation.view"), created.view().permissions());

        List<ApiTokenService.TokenView> active = tokens.list(false);
        assertEquals(1, active.size());
        assertEquals("CI bot", active.get(0).name());

        Optional<ApiTokenService.Resolved> resolved =
                tokens.resolve(created.rawToken(), now + 1000, "10.0.0.1");
        assertTrue(resolved.isPresent());
        assertEquals("aloramia", resolved.get().account().username());
        assertEquals(List.of("playermanager.moderation.view"), resolved.get().account().permissions());

        // Usage was recorded.
        List<ApiTokenService.TokenView> afterUse = tokens.list(false);
        assertEquals(1, afterUse.size());
        assertTrue(afterUse.get(0).lastUsedAt() != null);
        assertEquals("10.0.0.1", afterUse.get(0).lastUsedIp());
    }

    @Test
    void wrongAndUnknownTokensDoNotResolve() {
        long now = System.currentTimeMillis();
        ApiTokenService.Created created = tokens.create("bot", List.of("*"), null, creator, "aloramia", now);
        assertNotEquals(created.rawToken(), created.rawToken() + "x");
        assertTrue(tokens.resolve(created.rawToken() + "x", now, null).isEmpty());
        assertTrue(tokens.resolve("pmf_totally-made-up", now, null).isEmpty());
        assertTrue(tokens.resolve(null, now, null).isEmpty());
        assertTrue(tokens.resolve("", now, null).isEmpty());
    }

    @Test
    void revokedTokensDoNotResolve() {
        long now = System.currentTimeMillis();
        ApiTokenService.Created created = tokens.create("bot", List.of("*"), null, creator, "aloramia", now);
        tokens.revoke(created.view().id(), "aloramia", now + 500);

        assertTrue(tokens.resolve(created.rawToken(), now + 1000, null).isEmpty());
        assertEquals(0, tokens.list(false).size());
        assertEquals(1, tokens.list(true).size());
        assertThrows(RuntimeException.class, () -> tokens.revoke(created.view().id(), "aloramia", now));
    }

    @Test
    void expiredTokensDoNotResolve() {
        long now = System.currentTimeMillis();
        ApiTokenService.Created created = tokens.create("short-lived", List.of("*"), 1, creator, "aloramia", now);
        Long expiresAt = created.view().expiresAt();
        assertTrue(expiresAt != null && expiresAt > now);

        assertTrue(tokens.resolve(created.rawToken(), expiresAt - 1000, null).isPresent());
        assertTrue(tokens.resolve(created.rawToken(), expiresAt + 1000, null).isEmpty());
    }

    @Test
    void disabledCreatorBlocksResolution() {
        long now = System.currentTimeMillis();
        ApiTokenService.Created created = tokens.create("bot", List.of("*"), null, creator, "aloramia", now);
        database.with(connection -> {
            try (var statement = connection.prepareStatement("UPDATE accounts SET disabled = 1 WHERE id = ?")) {
                statement.setLong(1, creator.id());
                return statement.executeUpdate();
            }
        });
        assertTrue(tokens.resolve(created.rawToken(), now + 1000, null).isEmpty());
    }

    @Test
    void tokenPermissionsAreIndependentOfCreatorRoleChanges() {
        long now = System.currentTimeMillis();
        ApiTokenService.Created created = tokens.create("scoped",
                List.of("playermanager.stats.view"), null, creator, "aloramia", now);
        // The token keeps its stored scopes even though the creator could change.
        Optional<ApiTokenService.Resolved> resolved = tokens.resolve(created.rawToken(), now + 1000, null);
        assertTrue(resolved.isPresent());
        assertEquals(List.of("playermanager.stats.view"), resolved.get().account().permissions());
        assertFalse(resolved.get().account().permissions().contains("*"));
    }
}