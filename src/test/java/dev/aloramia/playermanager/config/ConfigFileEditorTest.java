package dev.aloramia.playermanager.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigFileEditorTest {

    @TempDir
    Path tempDir;

    private static final String SAMPLE = """
            # Top comment stays.
            web:
              # Bind comment stays.
              bind: "127.0.0.1"
              port: 8080  # trailing comment stays
            skins:
              enabled: true
              history:
                enabled: true
                retention-days: 90
            playtime-checkpoint-seconds: 60
            """;

    private Path sample() throws IOException {
        Path file = tempDir.resolve("config.yml");
        Files.writeString(file, SAMPLE, StandardCharsets.UTF_8);
        return file;
    }

    @Test
    void replacesNestedValueAndKeepsEverythingElse() throws Exception {
        Path file = sample();
        new ConfigFileEditor(file).setValue("skins.history.retention-days", 30);
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        assertTrue(lines.contains("    retention-days: 30"));
        assertTrue(lines.contains("  # Bind comment stays."));
        assertTrue(lines.contains("  port: 8080  # trailing comment stays"));
        assertTrue(lines.contains("playtime-checkpoint-seconds: 60"));
        assertTrue(lines.contains("# Top comment stays."));
    }

    @Test
    void replacesThreeLevelKeyAndTopLevelKey() throws Exception {
        Path file = sample();
        ConfigFileEditor editor = new ConfigFileEditor(file);
        editor.setValue("skins.history.enabled", false);
        editor.setValue("playtime-checkpoint-seconds", 30);
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        assertTrue(lines.contains("    enabled: false"));
        assertTrue(lines.contains("playtime-checkpoint-seconds: 30"));
    }

    @Test
    void keepsTrailingCommentWhenReplacing() throws Exception {
        Path file = tempDir.resolve("config.yml");
        Files.writeString(file, "economy:\n  enabled: auto  # keep this\n", StandardCharsets.UTF_8);
        new ConfigFileEditor(file).setValue("economy.enabled", "true");
        String content = Files.readString(file, StandardCharsets.UTF_8);
        assertTrue(content.contains("  enabled: true"), content);
        assertTrue(content.contains("# keep this"), content);
    }

    @Test
    void quotesTextValues() throws Exception {
        Path file = tempDir.resolve("config.yml");
        Files.writeString(file, "web:\n  public-url: \"\"\n", StandardCharsets.UTF_8);
        new ConfigFileEditor(file).setValue("web.public-url", "https://panel.example.test");
        assertTrue(Files.readString(file, StandardCharsets.UTF_8).contains("  public-url: \"https://panel.example.test\""));
    }

    @Test
    void writesListsAsFlowSequences() throws Exception {
        Path file = tempDir.resolve("config.yml");
        Files.writeString(file, """
                coreprotect:
                  sensitive-roles:
                    - owner
                    - admin
                """, StandardCharsets.UTF_8);
        // The editor rewrites the first list line it finds for the key; the
        // block-style original is replaced by a one-line flow sequence only
        // when the key sits on a single line. For block lists, verify the
        // value writer directly produces valid flow syntax.
        assertEquals("[owner, admin]",
                ConfigFileEditor.formatValue(List.of("owner", "admin")));
        assertEquals("42", ConfigFileEditor.formatValue(42L));
        assertEquals("4.5", ConfigFileEditor.formatValue(4.5d));
        assertEquals("4", ConfigFileEditor.formatValue(4.0d));
        assertEquals("true", ConfigFileEditor.formatValue(true));
    }

    @Test
    void missingKeyThrows() throws Exception {
        Path file = sample();
        assertThrows(IllegalArgumentException.class, () -> new ConfigFileEditor(file).setValue("nope.missing", 1));
    }

    @Test
    void invalidKeyShapeThrows() throws Exception {
        Path file = sample();
        assertThrows(IllegalArgumentException.class, () -> new ConfigFileEditor(file).setValue("Bad Key", 1));
    }

    @Test
    void containsKeyAndFindSection() throws Exception {
        List<String> lines = Files.readAllLines(sample(), StandardCharsets.UTF_8);
        assertTrue(ConfigFileEditor.containsKey(lines, "skins.history.enabled"));
        assertTrue(ConfigFileEditor.containsKey(lines, "playtime-checkpoint-seconds"));
        assertFalse(ConfigFileEditor.containsKey(lines, "skins.history.missing"));
        assertFalse(ConfigFileEditor.containsKey(lines, "web.missing"));

        int[] skinsHistory = ConfigFileEditor.findSection(lines, new String[] {"skins", "history"});
        assertTrue(skinsHistory != null);
        int[] web = ConfigFileEditor.findSection(lines, new String[] {"web"});
        assertTrue(web != null);
        assertTrue(ConfigFileEditor.findSection(lines, new String[] {"nope"}) == null);
    }

    @Test
    void keySyncAddsMissingKeysAndIsIdempotent() throws Exception {
        Path file = tempDir.resolve("config.yml");
        Files.writeString(file, """
                # Owner comment stays.
                skins:
                  enabled: true
                  cache-hours: 24
                """, StandardCharsets.UTF_8);

        List<String> added = ConfigKeySync.ensureKeys(file, Logger.getAnonymousLogger());
        assertFalse(added.isEmpty());
        assertTrue(added.containsAll(List.of("assets.accept-download", "economy.enabled",
                "economy.max-amount", "luckperms.enabled", "skinsrestorer.enabled",
                "skins.history.enabled", "skins.history.retention-days",
                "coreprotect.sensitive-roles", "playtime-checkpoint-seconds")), added.toString());

        String content = Files.readString(file, StandardCharsets.UTF_8);
        assertTrue(content.contains("# Owner comment stays."));
        assertTrue(content.contains("  enabled: true")); // skins.enabled untouched
        assertTrue(content.contains("assets:"));
        assertTrue(content.contains("accept-download: false"));
        assertTrue(content.contains("economy:"));
        assertTrue(content.contains("luckperms:"));
        assertTrue(content.contains("skinsrestorer:"));
        assertTrue(content.contains("history:"));
        assertTrue(content.contains("retention-days: 90"));
        assertTrue(content.contains("sensitive-roles: [owner, admin]"));
        assertTrue(content.contains("playtime-checkpoint-seconds: 60"));

        // Every synced key is now present and editable.
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        assertTrue(ConfigFileEditor.containsKey(lines, "coreprotect.sensitive-roles"));
        assertTrue(ConfigFileEditor.containsKey(lines, "playtime-checkpoint-seconds"));

        // Second run adds nothing.
        assertTrue(ConfigKeySync.ensureKeys(file, Logger.getAnonymousLogger()).isEmpty());

        // The synced file is fully editable afterwards.
        new ConfigFileEditor(file).setValue("economy.max-amount", 500);
        assertTrue(Files.readString(file, StandardCharsets.UTF_8).contains("max-amount: 500"));
    }

    @Test
    void keySyncLeavesCurrentConfigAlone() throws Exception {
        // The shipped config carries every key: syncing changes nothing.
        Path file = tempDir.resolve("config.yml");
        try (java.io.InputStream in = getClass().getResourceAsStream("/config.yml")) {
            assertTrue(in != null, "shipped config.yml should be on the test classpath");
            Files.copy(in, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        assertTrue(ConfigKeySync.ensureKeys(file, Logger.getAnonymousLogger()).isEmpty());
    }

    @Test
    void replacesBlockStyleListWithFlowSequence() throws Exception {
        Path file = tempDir.resolve("config.yml");
        Files.writeString(file, """
                coreprotect:
                  enabled: auto
                  sensitive-roles:
                    - owner
                    - admin
                  page-size: 50
                """, StandardCharsets.UTF_8);

        assertTrue(ConfigFileEditor.containsKey(Files.readAllLines(file, StandardCharsets.UTF_8),
                "coreprotect.sensitive-roles"));

        new ConfigFileEditor(file).setValue("coreprotect.sensitive-roles", List.of("owner", "admin", "mod"));
        String content = Files.readString(file, StandardCharsets.UTF_8);
        assertTrue(content.contains("  sensitive-roles: [owner, admin, mod]"), content);
        assertFalse(content.contains("- owner"), content);
        assertTrue(content.contains("  enabled: auto"));
        assertTrue(content.contains("  page-size: 50"));

        // Still readable as a key afterwards.
        assertTrue(ConfigFileEditor.containsKey(Files.readAllLines(file, StandardCharsets.UTF_8),
                "coreprotect.sensitive-roles"));
    }
}