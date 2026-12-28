package dev.aloramia.playermanager.auth;

import dev.aloramia.playermanager.db.Database;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SetupServiceTest {

    @TempDir
    Path tempDir;

    private Database database;
    private SetupService setupService;

    @BeforeEach
    void setUp() throws Exception {
        database = new Database(tempDir.resolve("data.db"));
        database.migrate();
        setupService = new SetupService(database);
    }

    @AfterEach
    void tearDown() {
        database.close();
    }

    @Test
    void issuesOneStableCodeUntilSetupCompletes() {
        assertTrue(setupService.needsSetup());
        assertFalse(setupService.verifyCode("AAAAA-AAAAA"));

        String code = setupService.prepareCode();

        assertNotNull(code);
        assertTrue(code.matches("[A-Z2-9]{5}-[A-Z2-9]{5}"), "unexpected code shape: " + code);
        assertEquals(code, setupService.prepareCode());
        assertTrue(setupService.verifyCode(code));
        assertTrue(setupService.verifyCode(code.toLowerCase().replace("-", "")));
        assertTrue(setupService.verifyCode(" " + code + " "));
        assertFalse(setupService.verifyCode("WRONG-CODE"));
        assertFalse(setupService.verifyCode(""));
        assertFalse(setupService.verifyCode(null));
    }

    @Test
    void stopsIssuingCodesAfterOwnerExists() {
        AuthService authService = new AuthService(database, new PasswordHasher(1_000), Duration.ofHours(12));
        authService.createOwner("aloramia", "long-enough-password");

        assertFalse(setupService.needsSetup());
        assertNull(setupService.prepareCode());
        assertFalse(setupService.verifyCode("AAAAA-AAAAA"));
    }

    @Test
    void invalidatingCodePreventsReuse() {
        String code = setupService.prepareCode();
        setupService.invalidate();

        assertFalse(setupService.verifyCode(code));
        String fresh = setupService.prepareCode();
        assertNotNull(fresh);
        assertTrue(setupService.verifyCode(fresh));
    }
}
