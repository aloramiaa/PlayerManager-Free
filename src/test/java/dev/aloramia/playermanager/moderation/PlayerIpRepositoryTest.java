package dev.aloramia.playermanager.moderation;

import dev.aloramia.playermanager.db.Database;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerIpRepositoryTest {

    @TempDir
    Path tempDir;

    private Database database;
    private PlayerIpRepository ips;

    @BeforeEach
    void setUp() throws Exception {
        database = new Database(tempDir.resolve("data.db"));
        database.migrate();
        ips = new PlayerIpRepository(database);
    }

    @Test
    void remembersAndFindsLastIp() {
        ips.remember("alice-uuid", "203.0.113.7", 1000);

        Optional<String> ip = ips.findIp("alice-uuid");
        assertTrue(ip.isPresent());
        assertEquals("203.0.113.7", ip.get());
        assertTrue(ips.findIp("unknown-uuid").isEmpty());
    }

    @Test
    void newerAddressReplacesOlderOne() {
        ips.remember("alice-uuid", "203.0.113.7", 1000);
        ips.remember("alice-uuid", "198.51.100.9", 2000);

        assertEquals("198.51.100.9", ips.findIp("alice-uuid").orElseThrow());
    }

    @Test
    void ignoresStaleUpdates() {
        ips.remember("alice-uuid", "198.51.100.9", 2000);
        ips.remember("alice-uuid", "203.0.113.7", 1000);

        assertEquals("198.51.100.9", ips.findIp("alice-uuid").orElseThrow());
    }

    @Test
    void findsEveryUuidOnAnAddress() {
        ips.remember("alice-uuid", "203.0.113.7", 1000);
        ips.remember("bob-uuid", "203.0.113.7", 1000);
        ips.remember("charlie-uuid", "198.51.100.4", 1000);

        List<String> uuids = ips.findUuidsByIp("203.0.113.7");
        assertEquals(2, uuids.size());
        assertTrue(uuids.contains("alice-uuid"));
        assertTrue(uuids.contains("bob-uuid"));
        assertTrue(ips.findUuidsByIp("203.0.113.99").isEmpty());
    }

    @Test
    void skipsBlankInputs() {
        ips.remember("alice-uuid", null, 1000);
        ips.remember(null, "203.0.113.7", 1000);
        ips.remember("alice-uuid", "  ", 1000);

        assertTrue(ips.findIp("alice-uuid").isEmpty());
    }
}