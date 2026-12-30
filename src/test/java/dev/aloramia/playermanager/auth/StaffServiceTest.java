package dev.aloramia.playermanager.auth;

import dev.aloramia.playermanager.db.Database;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StaffServiceTest {

    @TempDir
    Path tempDir;

    private Database database;
    private AuthService authService;
    private StaffService staffService;

    @BeforeEach
    void setUp() throws Exception {
        database = new Database(tempDir.resolve("data.db"));
        database.migrate();
        PasswordHasher hasher = new PasswordHasher(1_000);
        authService = new AuthService(database, hasher, Duration.ofHours(12));
        staffService = new StaffService(database, hasher);
    }

    @AfterEach
    void tearDown() {
        database.close();
    }

    @Test
    void rejectsReservedOwnerRoleName() {
        assertThrows(IllegalArgumentException.class, () -> staffService.createRole("owner", List.of()));
        assertThrows(IllegalArgumentException.class, () -> staffService.createRole("Owner", List.of()));
        assertThrows(IllegalArgumentException.class, () -> staffService.createRole("OWNER", List.of()));
        assertThrows(IllegalArgumentException.class, () -> staffService.createStaff(
                "fakeowner", "long-enough-password", "Fake", "owner"));
    }

    @Test
    void ownerAccountIsProtectedFromStaffManagement() {
        Account owner = authService.createOwner("aloramia", "long-enough-password");

        assertThrows(IllegalArgumentException.class,
                () -> staffService.updateStaff(owner.id(), "Hacked", "Moderator", false));
        assertThrows(IllegalArgumentException.class,
                () -> staffService.updateStaff(owner.id(), "Hacked", "Moderator", true));
        assertThrows(IllegalArgumentException.class,
                () -> staffService.resetStaffPassword(owner.id(), "stolen-password-1"));
        assertThrows(IllegalArgumentException.class, () -> staffService.deleteStaff(owner.id()));
    }

    @Test
    void deleteRoleIsBlockedWhileAccountsUseIt() {
        staffService.createRole("Helper", List.of("playermanager.moderation.view"));
        StaffService.Role role = staffService.findRole("Helper").orElseThrow();
        staffService.createStaff("helper1", "long-enough-password", "Helper One", "Helper");

        assertThrows(IllegalArgumentException.class, () -> staffService.deleteRole(role.id()));

        staffService.createRole("Viewer", List.of());
        StaffService.Role viewer = staffService.findRole("Viewer").orElseThrow();
        StaffService.StaffAccount account = staffService.listStaff().stream()
                .filter(item -> item.username().equals("helper1"))
                .findFirst().orElseThrow();
        staffService.updateStaff(account.id(), "Helper One", "Viewer", false);

        staffService.deleteRole(role.id());
        assertTrue(staffService.findRole("Helper").isEmpty());
        assertTrue(staffService.findRole("Viewer").isPresent());
        assertEquals(viewer.id(), staffService.findRole("Viewer").orElseThrow().id());
    }

    @Test
    void renamingARoleFollowsAssignedAccounts() {
        staffService.createRole("Helper", List.of("playermanager.moderation.view"));
        StaffService.Role role = staffService.findRole("Helper").orElseThrow();
        staffService.createStaff("helper1", "long-enough-password", "Helper One", "Helper");

        StaffService.Role renamed = staffService.updateRole(role.id(), "Assist", role.permissions());

        assertEquals("Assist", renamed.name());
        StaffService.StaffAccount account = staffService.listStaff().stream()
                .filter(item -> item.username().equals("helper1"))
                .findFirst().orElseThrow();
        assertEquals("Assist", account.role());
        assertEquals(List.of("playermanager.moderation.view"),
                staffService.permissionsForRole(account.role()));
        assertTrue(staffService.findRole("Helper").isEmpty());
    }

    @Test
    void rejectsInvalidPermissions() {
        assertThrows(IllegalArgumentException.class,
                () -> staffService.createRole("Bad", List.of("not-a-permission")));
        assertThrows(IllegalArgumentException.class,
                () -> staffService.createRole("Bad", List.of("playermanager.a,b")));
        assertThrows(IllegalArgumentException.class,
                () -> staffService.createRole("Bad", List.of("playermanager.a b")));
        assertThrows(IllegalArgumentException.class,
                () -> staffService.createRole("Bad", List.of("playermanager.a\"b")));
    }

    @Test
    void permissionsRoundTripThroughStorage() {
        List<String> permissions = List.of(
                "playermanager.moderation.view",
                "playermanager.moderation.kick",
                "playermanager.actions.message",
                "playermanager.inventory.edit");
        staffService.createRole("Moderator", permissions);

        StaffService.Role role = staffService.findRole("Moderator").orElseThrow();
        assertEquals(permissions, role.permissions());
        assertEquals(permissions, staffService.permissionsForRole("moderator"));
    }

    @Test
    void wildcardPermissionIsAllowed() {
        staffService.createRole("Superuser", List.of("*"));
        StaffService.Role role = staffService.findRole("Superuser").orElseThrow();
        assertEquals(List.of("*"), role.permissions());
    }
}