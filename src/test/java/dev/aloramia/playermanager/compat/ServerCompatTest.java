package dev.aloramia.playermanager.compat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerCompatTest {

    @Test
    void stripsMetadataFromBukkitVersion() {
        assertEquals("1.20.4", ServerCompat.fromBukkitVersion("1.20.4-R0.1-SNAPSHOT"));
        assertEquals("26.3", ServerCompat.fromBukkitVersion("26.3"));
        assertEquals("unknown", ServerCompat.fromBukkitVersion(null));
        assertEquals("unknown", ServerCompat.fromBukkitVersion(""));
    }

    @Test
    void comparesDottedVersions() {
        assertEquals(0, ServerCompat.compareVersions("1.20", "1.20.0"));
        assertTrue(ServerCompat.compareVersions("1.21", "1.20") > 0);
        assertTrue(ServerCompat.compareVersions("26.4.1", "26.3") > 0);
        assertTrue(ServerCompat.compareVersions("1.20", "1.20.4") < 0);
        assertTrue(ServerCompat.compareVersions("2.0.0", "1.99.99") > 0);
        assertEquals(0, ServerCompat.compareVersions("garbage!!", "0.0.0"));
    }

    @Test
    void checksRangeInclusive() {
        assertTrue(ServerCompat.isWithin("1.20", "1.20", "26.4.1"));
        assertTrue(ServerCompat.isWithin("26.4.1", "1.20", "26.4.1"));
        assertTrue(ServerCompat.isWithin("1.21.11", "1.20", "26.4.1"));
        assertFalse(ServerCompat.isWithin("1.19.4", "1.20", "26.4.1"));
        assertFalse(ServerCompat.isWithin("26.5", "1.20", "26.4.1"));
        assertFalse(ServerCompat.isWithin("not-a-version", "1.20", "26.4.1"));
        assertFalse(ServerCompat.isWithin("1.20", "garbage", "26.4.1"));
    }

    @Test
    void parseVersionsAreSafe() {
        assertEquals(java.util.List.of(1, 20, 4), ServerCompat.parseVersion("1.20.4"));
        assertEquals(java.util.List.of(), ServerCompat.parseVersion(null));
        assertEquals(java.util.List.of(), ServerCompat.parseVersion(""));
        assertEquals(java.util.List.of(26, 4, 1), ServerCompat.parseVersion("26.4.1 beta"));
    }

    @Test
    void detectsSnapshots() {
        assertTrue(ServerCompat.isSnapshot("1.21-pre1"));
        assertTrue(ServerCompat.isSnapshot("26.3-SNAPSHOT"));
        assertFalse(ServerCompat.isSnapshot("26.4.1"));
    }
}
