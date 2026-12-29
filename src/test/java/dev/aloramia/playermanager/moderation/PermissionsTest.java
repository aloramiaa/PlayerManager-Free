package dev.aloramia.playermanager.moderation;

import dev.aloramia.playermanager.auth.Account;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PermissionsTest {

    private static Account owner() {
        return new Account(1L, "aloramia", "aloramia", "unused", "owner", false, 1L, null);
    }

    private static Account staff() {
        return new Account(2L, "mod", "Mod", "unused", "moderator", false, 1L, null);
    }

    @Test
    void ownersHaveEveryPermission() {
        assertTrue(Permissions.can(owner(), Permissions.BAN));
        assertTrue(Permissions.can(owner(), Permissions.WHITELIST));
        assertTrue(Permissions.can(owner(), "playermanager.something.future"));
        assertTrue(Permissions.can(owner(), Permissions.ACTION_WIPE));
        assertTrue(Permissions.can(owner(), Permissions.ACTION_GIVE));
    }

    @Test
    void accountsWithoutPermissionsCannotAct() {
        assertFalse(Permissions.can(staff(), Permissions.BAN));
        assertFalse(Permissions.can(staff(), Permissions.VIEW));
        assertFalse(Permissions.can(staff(), Permissions.ACTION_MESSAGE));
        assertFalse(Permissions.can(staff(), Permissions.ACTION_WIPE));
    }

    @Test
    void nullsAreDenied() {
        assertFalse(Permissions.can(null, Permissions.BAN));
        assertFalse(Permissions.can(owner(), null));
    }
}