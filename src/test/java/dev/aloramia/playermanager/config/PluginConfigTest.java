package dev.aloramia.playermanager.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.StringReader;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PluginConfigTest {

    @Test
    void assetsDownloadIsOptInByDefault() throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.load(new StringReader("web:\n  port: 8080\n"));
        assertFalse(PluginConfig.from(config).assetsAcceptDownload());

        // Existing configs without the assets section must stay disabled.
        YamlConfiguration legacy = new YamlConfiguration();
        legacy.load(new StringReader("skins:\n  enabled: true\nupdates:\n  enabled: true\n"));
        assertFalse(PluginConfig.from(legacy).assetsAcceptDownload());

        YamlConfiguration accepted = new YamlConfiguration();
        accepted.load(new StringReader("assets:\n  accept-download: true\n"));
        assertTrue(PluginConfig.from(accepted).assetsAcceptDownload());
    }
}
