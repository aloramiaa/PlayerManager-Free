package dev.aloramia.playermanager.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Adds config keys introduced by newer plugin versions to an existing
 * {@code config.yml} (upgrade path: Bukkit only writes the default config
 * when the file is missing, so upgraders would otherwise never see the new
 * options — and the panel settings editor needs them present in the file).
 *
 * <p>Missing keys are inserted at the end of their section, or appended as a
 * new section block at the file end. Existing values, comments and ordering
 * are never touched. Runs once at startup; a failure here is logged and
 * never blocks the plugin.</p>
 */
public final class ConfigKeySync {

    /** One key to guarantee: section path (null = top level), key, default, comment. */
    private record Spec(String section, String key, Object defaultValue, String comment) {

        String fullKey() {
            return section == null ? key : section + "." + key;
        }
    }

    /**
     * Every key the panel settings editor exposes, with the shipped defaults.
     * Upgraders keep their old config.yml, so missing keys are added here —
     * existing values, comments and ordering are never touched. Keep in sync
     * with {@code SettingsRoutes.GROUPS} and the shipped config.yml.
     */
    private static final List<Spec> SPECS = List.of(
            new Spec("web", "bind", "127.0.0.1", "panel bind address — address only, never address:port"),
            new Spec("web", "port", 8080L, "panel TCP port (0 picks a free port)"),
            new Spec("web", "session-hours", 12L, "how long panel logins stay valid"),
            new Spec("web", "secure-cookies", false, "add Secure to session cookies (HTTPS only)"),
            new Spec("web", "public-url", "", "public base URL of the panel; empty = derive from bind and port"),
            new Spec("assets", "accept-download", false, "Minecraft EULA acceptance for the runtime client-jar download"),
            new Spec("skins", "enabled", true, "fetch and cache player skins"),
            new Spec("skins", "cache-hours", 24L, "how long a cached skin stays fresh"),
            new Spec("skins.history", "enabled", true, "track skin changes over time"),
            new Spec("skins.history", "retention-days", 90L, "delete skin history older than this; 0 = keep forever"),
            new Spec("skinsrestorer", "enabled", "auto", "auto|true|false — real server skins in the panel"),
            new Spec(null, "playtime-checkpoint-seconds", 60L, "how often online playtime is checkpointed"),
            new Spec("discord", "enabled", false, "push bans and reports to a Discord webhook"),
            new Spec("discord", "webhook-url", "", "Discord webhook endpoint; treated as a secret"),
            new Spec("chat", "log-limit", 200L, "how many chat messages the live log keeps"),
            new Spec("console", "enabled", true, "allow sending console commands from the panel"),
            new Spec("updates", "enabled", true, "check GitHub releases for updates at startup"),
            new Spec("updates", "auto-install", true, "download and install verified updates automatically"),
            new Spec("updates", "api-url", "https://api.github.com/repos/aloramiaa/PlayerManager-Free/releases/latest",
                    "latest-release endpoint; keep GitHub unless you mirror releases locally"),
            new Spec("terminal", "animation", true, "play the startup banner line by line"),
            new Spec("backups", "retention-days", 30L, "delete safety backups older than this; 0 = keep forever"),
            new Spec("coreprotect", "enabled", "auto", "auto|true|false — Player Logs tab"),
            new Spec("coreprotect", "default-hours", 24L, "default log lookback window in hours"),
            new Spec("coreprotect", "max-hours", 168L, "maximum log lookback window in hours"),
            new Spec("coreprotect", "page-size", 50L, "log query result page size"),
            new Spec("coreprotect", "sensitive-roles", List.of("owner", "admin"),
                    "roles allowed to view commands, chat and session logs"),
            new Spec("economy", "enabled", "auto", "auto|true|false — Vault economy integration"),
            new Spec("economy", "max-amount", 1000000000L, "hard cap per panel transaction"),
            new Spec("luckperms", "enabled", "auto", "auto|true|false — LuckPerms groups card"));

    private ConfigKeySync() {
    }

    /**
     * Ensures every spec key exists in the file. Returns the keys that were
     * added (empty when the config is already current or the file is unreadable).
     */
    public static List<String> ensureKeys(Path file, Logger logger) {
        List<String> lines;
        try {
            lines = new ArrayList<>(Files.readAllLines(file, StandardCharsets.UTF_8));
        } catch (IOException e) {
            logger.log(Level.WARNING, "[PlayerManager-Free] Could not read config.yml for key sync: " + e.getMessage());
            return List.of();
        }

        List<String> added = new ArrayList<>();
        try {
            for (Spec spec : SPECS) {
                if (ConfigFileEditor.containsKey(lines, spec.fullKey())) {
                    continue;
                }
                insert(lines, spec);
                added.add(spec.fullKey());
            }
        } catch (RuntimeException e) {
            logger.log(Level.WARNING, "[PlayerManager-Free] Config key sync failed; new settings may need a manual config.yml edit.", e);
            return List.of();
        }

        if (!added.isEmpty()) {
            try {
                Path temp = file.resolveSibling(file.getFileName() + ".tmp");
                Files.write(temp, lines, StandardCharsets.UTF_8);
                try {
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException e) {
                logger.log(Level.WARNING, "[PlayerManager-Free] Could not write synced config.yml: " + e.getMessage());
                return List.of();
            }
            logger.info("[PlayerManager-Free] Added new config key(s) to config.yml: " + String.join(", ", added)
                    + " (defaults applied; existing settings untouched).");
        }
        return added;
    }

    /** Inserts one missing key into its section, creating sections as needed. */
    private static void insert(List<String> lines, Spec spec) {
        if (spec.section() == null) {
            // Top-level key: append a bare line at the file end.
            lines.add(spec.key() + ": " + ConfigFileEditor.formatValue(spec.defaultValue())
                    + "  # " + spec.comment());
            return;
        }
        String[] sectionPath = spec.section().split("\\.");
        int[] range = ConfigFileEditor.findSection(lines, sectionPath);
        if (range != null) {
            // Section exists: append the key at the end of its body.
            String indent = " ".repeat(indentOf(lines, range[0]) + 2);
            lines.add(range[1], indent + spec.key() + ": "
                    + ConfigFileEditor.formatValue(spec.defaultValue()) + "  # " + spec.comment());
            return;
        }
        if (sectionPath.length == 1) {
            // Whole top-level section missing: append a fresh block.
            String sectionName = sectionPath[0];
            lines.add("");
            lines.add("# " + sectionName + " — added automatically by PlayerManager-Free on upgrade.");
            lines.add(sectionName + ":");
            lines.add("  " + spec.key() + ": " + ConfigFileEditor.formatValue(spec.defaultValue())
                    + "  # " + spec.comment());
            return;
        }
        // Nested section missing under an existing parent: create it there.
        String[] parentPath = new String[sectionPath.length - 1];
        System.arraycopy(sectionPath, 0, parentPath, 0, parentPath.length);
        int[] parentRange = ConfigFileEditor.findSection(lines, parentPath);
        if (parentRange == null) {
            throw new IllegalStateException("Cannot sync nested config key " + spec.fullKey()
                    + ": parent section " + String.join(".", parentPath) + " is missing");
        }
        String parentIndent = " ".repeat(indentOf(lines, parentRange[0]));
        String childIndent = parentIndent + "  ";
        lines.add(parentRange[1], childIndent + sectionPath[sectionPath.length - 1] + ":  # " + spec.comment());
        lines.add(parentRange[1] + 1, childIndent + "  " + spec.key() + ": "
                + ConfigFileEditor.formatValue(spec.defaultValue()));
    }

    private static int indentOf(List<String> lines, int index) {
        String line = lines.get(index);
        return line.length() - line.stripLeading().length();
    }
}