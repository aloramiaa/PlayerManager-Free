package dev.aloramia.playermanager.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.StringReader;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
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

    @Test
    void addressPortBindIsRejectedWithAFixableMessage() throws Exception {
        YamlConfiguration ipv4 = new YamlConfiguration();
        ipv4.load(new StringReader("web:\n  bind: \"203.0.113.10:18080\"\n  port: 18080\n"));
        IllegalArgumentException ipv4Error = assertThrows(IllegalArgumentException.class,
                () -> PluginConfig.from(ipv4));
        assertTrue(ipv4Error.getMessage().contains("web.port"),
                "error should point at web.port: " + ipv4Error.getMessage());
        assertTrue(ipv4Error.getMessage().contains("203.0.113.10"),
                "error should echo the address part: " + ipv4Error.getMessage());

        YamlConfiguration named = new YamlConfiguration();
        named.load(new StringReader("web:\n  bind: \"example.com:8080\"\n"));
        IllegalArgumentException namedError = assertThrows(IllegalArgumentException.class,
                () -> PluginConfig.from(named));
        assertTrue(namedError.getMessage().contains("web.port"));

        YamlConfiguration bracketed = new YamlConfiguration();
        bracketed.load(new StringReader("web:\n  bind: \"[::1]:8080\"\n"));
        assertThrows(IllegalArgumentException.class, () -> PluginConfig.from(bracketed));
    }

    @Test
    void unresolvableBindIsRejectedAtConfigLoad() throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.load(new StringReader("web:\n  bind: \"no-such-host.invalid\"\n"));
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> PluginConfig.from(config));
        assertTrue(error.getMessage().contains("web.bind"));
    }

    @Test
    void plainAddressesAndIpv6LiteralsAreAccepted() throws Exception {
        YamlConfiguration ipv4 = new YamlConfiguration();
        ipv4.load(new StringReader("web:\n  bind: \"203.0.113.10\"\n  port: 18080\n"));
        assertEquals("203.0.113.10", PluginConfig.from(ipv4).bindAddress());

        YamlConfiguration wildcard = new YamlConfiguration();
        wildcard.load(new StringReader("web:\n  bind: \"0.0.0.0\"\n"));
        assertEquals("0.0.0.0", PluginConfig.from(wildcard).bindAddress());

        YamlConfiguration ipv6 = new YamlConfiguration();
        ipv6.load(new StringReader("web:\n  bind: \"::1\"\n"));
        assertEquals("::1", PluginConfig.from(ipv6).bindAddress());
    }
}
