package dev.aloramia.playermanager.player;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerDirectoryTest {

    @Test
    void recognizesCanonicalUuidsOnly() {
        assertTrue(PlayerDirectory.isUuid("11111111-2222-3333-4444-555555555555"));
        assertTrue(PlayerDirectory.isUuid("11111111-2222-3333-4444-555555555555".toUpperCase()));
        assertFalse(PlayerDirectory.isUuid(null));
        assertFalse(PlayerDirectory.isUuid(""));
        assertFalse(PlayerDirectory.isUuid("11111111222233334444555555555555"));
        assertFalse(PlayerDirectory.isUuid("not-a-uuid"));
        assertFalse(PlayerDirectory.isUuid("11111111-2222-3333-4444-55555555555g"));
    }

    @Test
    void exposesTheExpectedFilters() {
        assertEquals(Set.of("all", "online", "offline", "banned", "whitelisted", "operators"), PlayerDirectory.FILTERS);
    }
}
