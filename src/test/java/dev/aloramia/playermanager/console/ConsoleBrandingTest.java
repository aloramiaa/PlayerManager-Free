package dev.aloramia.playermanager.console;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConsoleBrandingTest {

    @Test
    void bannerContainsTheEssentials() {
        List<String> lines = ConsoleBranding.banner("1.2.0", "http://localhost:8080", "26.3", "ABCDE-FGHIJ");
        String joined = String.join("\n", lines);
        assertTrue(joined.contains("PlayerManager-Free"));
        assertTrue(joined.contains("v1.2.0"));
        assertTrue(joined.contains("aloramia"));
        assertTrue(joined.contains("http://localhost:8080"));
        assertTrue(joined.contains("ABCDE-FGHIJ"));
        assertTrue(joined.contains("26.3"));
    }

    @Test
    void setupCodeLineIsOptional() {
        List<String> withCode = ConsoleBranding.banner("1.2.0", "http://x", "26.3", "CODE");
        List<String> without = ConsoleBranding.banner("1.2.0", "http://x", "26.3", null);
        assertTrue(String.join("\n", withCode).contains("Setup code"));
        assertFalse(String.join("\n", without).contains("Setup code"));
        assertEquals(withCode.size() - 1, without.size());
    }

    @Test
    void artFitsAnEightyColumnConsole() {
        List<String> lines = ConsoleBranding.banner("1.2.0", "http://localhost:18080", "26.3", null);
        for (String line : lines) {
            // Test JVMs have no attached console, so paint() returns plain text.
            assertFalse(line.contains("\u001B"), "ANSI must not appear without a console");
            assertTrue(line.length() <= 80, "line too wide: " + line.length());
        }
    }

    @Test
    void wordmarkIsTheFigletSmallRender() {
        List<String> lines = ConsoleBranding.banner("1.0.0", "http://x", "26.3", null);
        assertEquals(" ___ _                   __  __", lines.get(0));
        assertEquals("            |__/                              |___/", lines.get(4));
    }
}