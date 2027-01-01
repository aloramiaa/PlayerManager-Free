package dev.aloramia.playermanager.web;

import dev.aloramia.playermanager.auth.Account;
import dev.aloramia.playermanager.auth.AuthService;
import dev.aloramia.playermanager.auth.SessionContext;
import dev.aloramia.playermanager.compat.ServerCompat;
import dev.aloramia.playermanager.config.ConfigFileEditor;
import dev.aloramia.playermanager.config.PluginConfig;
import dev.aloramia.playermanager.logs.PluginLogRecorder;
import dev.aloramia.playermanager.moderation.AuditService;
import dev.aloramia.playermanager.setup.SetupCoordinator;
import dev.aloramia.playermanager.setup.SetupSessionService;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Owner-only settings editor plus plugin info: reads and writes the
 * plugin's config.yml from the panel, and serves the About / changelog /
 * plugin-log cards.
 *
 * <p>Every configurable option is exposed, but only through a fixed,
 * validated schema ({@link #GROUPS}); writes go through
 * {@link ConfigFileEditor}, which changes the value token in place and keeps
 * the file's comments intact. The plugin reads config.yml at startup, so
 * saved changes apply on the next restart — the response says so. The EULA
 * toggle keeps its own explicit acceptance ceremony
 * ({@code acceptEula} in the request body).</p>
 */
public final class SettingsRoutes {

    public record SettingsUpdateRequest(Map<String, Object> values, Boolean acceptEula) {
    }

    /** One editable setting: key, label, help text, control type and bounds. */
    private record SettingItem(String key, String label, String help, String type,
                               List<String> choices, Double min, Double max) {

        static SettingItem bool(String key, String label, String help) {
            return new SettingItem(key, label, help, "bool", null, null, null);
        }

        static SettingItem mode(String key, String label, String help) {
            return new SettingItem(key, label, help, "choice", List.of("auto", "true", "false"), null, null);
        }

        static SettingItem number(String key, String label, String help, double min, double max) {
            return new SettingItem(key, label, help, "number", null, min, max);
        }

        static SettingItem text(String key, String label, String help) {
            return new SettingItem(key, label, help, "text", null, null, null);
        }
    }

    private record SettingGroup(String id, String label, String subtitle, List<SettingItem> items) {
    }

    private static final Pattern URL_LOOSE = Pattern.compile("^https?://\\S+$", Pattern.CASE_INSENSITIVE);
    private static final Pattern ROLE_NAME = Pattern.compile("[A-Za-z0-9._-]{1,64}");
    private static final String EULA_URL = "https://aka.ms/MinecraftEULA";

    private static final List<SettingGroup> GROUPS = List.of(
            new SettingGroup("web", "Panel & web", "Where the panel listens and how logins behave.", List.of(
                    new SettingItem("web.bind", "Bind address",
                            "The address only — never \"address:port\". Changes apply on restart; a wrong value can lock you out of the panel.",
                            "bind", null, null, null),
                    new SettingItem("web.port", "Port",
                            "TCP port (0 picks a free port). Changes apply on restart.",
                            "number", null, 0.0, 65535.0),
                    SettingItem.text("web.public-url", "Public URL",
                            "Public base URL of the panel used in links (e.g. behind a reverse proxy). Empty = derive from bind and port."),
                    SettingItem.number("web.session-hours", "Session length (hours)",
                            "How long a panel login stays valid. Sessions are sliding.", 1, 720),
                    SettingItem.bool("web.secure-cookies", "Secure cookies",
                            "Add Secure to session cookies — only when the panel is served over HTTPS."),
                    SettingItem.bool("terminal.animation", "Console animations",
                            "Play the startup banner line by line instead of all at once."))),
            new SettingGroup("integrations", "Plugin integrations", "Optional hooks. auto = use when the plugin is installed.", List.of(
                    SettingItem.mode("economy.enabled", "Economy (Vault)",
                            "Balance display and give/take buttons on player profiles. Requires Vault plus an economy provider."),
                    SettingItem.number("economy.max-amount", "Economy: max amount per transaction",
                            "Hard cap for panel give/take transactions.", 1, 1e15),
                    SettingItem.mode("luckperms.enabled", "LuckPerms",
                            "Read-only groups card on player profiles."),
                    SettingItem.mode("skinsrestorer.enabled", "SkinsRestorer",
                            "Show the skin players actually wear on the server (heads and 3D model)."),
                    SettingItem.mode("coreprotect.enabled", "CoreProtect (Player Logs)",
                            "The Logs tab: blocks, containers, items, commands, chat, sessions."))),
            new SettingGroup("skins", "Skins & icons", null, List.of(
                    SettingItem.bool("skins.enabled", "Skins",
                            "Fetch and cache player skins for heads and the 3D model."),
                    SettingItem.number("skins.cache-hours", "Skin cache hours",
                            "How long a cached skin stays fresh before it is looked up again.", 1, 168),
                    SettingItem.bool("skins.history.enabled", "Skin history",
                            "Track skin changes over time and show them on player profiles."),
                    SettingItem.number("skins.history.retention-days", "Skin history retention (days)",
                            "Delete skin history older than this. 0 = keep forever.", 0, 3650),
                    new SettingItem("assets.accept-download", "Mojang asset download (EULA)",
                            "Required for runtime item-icon extraction from the official client jar. "
                                    + "Enabling this is an explicit acceptance of the Minecraft EULA (" + EULA_URL + ").",
                            "eula", null, null, null))),
            new SettingGroup("features", "Features & alerts", null, List.of(
                    SettingItem.bool("console.enabled", "Console sender",
                            "Allow the panel to send console commands (kill switch)."),
                    SettingItem.bool("updates.enabled", "Update checker",
                            "Ask the release endpoint for a newer version at startup."),
                    SettingItem.bool("updates.auto-install", "Auto-install updates",
                            "Download and install verified updates automatically."),
                    SettingItem.text("updates.api-url", "Update API URL",
                            "Latest-release endpoint. Keep GitHub unless you mirror releases locally."),
                    SettingItem.bool("discord.enabled", "Discord webhook alerts",
                            "Push bans and reports to a Discord webhook."),
                    SettingItem.text("discord.webhook-url", "Discord webhook URL",
                            "The webhook endpoint. Treated as a secret — it grants posting access to that channel."))),
            new SettingGroup("data", "Data & limits", null, List.of(
                    SettingItem.number("chat.log-limit", "Chat log limit",
                            "How many chat messages the searchable live log keeps.", 50, 1000),
                    SettingItem.number("backups.retention-days", "Backup retention (days)",
                            "Delete safety backups older than this. 0 = keep forever.", 0, 365),
                    SettingItem.number("playtime-checkpoint-seconds", "Playtime checkpoint (seconds)",
                            "How often online playtime is checkpointed.", 10, 3600))),
            new SettingGroup("logs", "CoreProtect logs", "Tuning for the optional Logs tab.", List.of(
                    SettingItem.number("coreprotect.default-hours", "Default lookback (hours)",
                            "Default time window for log queries.", 1, 720),
                    SettingItem.number("coreprotect.max-hours", "Maximum lookback (hours)",
                            "Largest time window a query may request.", 1, 720),
                    SettingItem.number("coreprotect.page-size", "Rows per page",
                            "Result page size for log queries.", 10, 200),
                    new SettingItem("coreprotect.sensitive-roles", "Sensitive-log roles",
                            "Role names allowed to view commands, chat and session logs. Comma-separated.",
                            "list", null, null, null))));

    private final ConfigFileEditor editor;
    private final AuditService audit;
    private final Path configFile;
    private final SetupCoordinator coordinator;
    private final AuthService authService;
    private final PluginLogRecorder logRecorder;
    private final String pluginVersion;

    public SettingsRoutes(ConfigFileEditor editor, AuditService audit, Path configFile,
                          SetupCoordinator coordinator, AuthService authService,
                          PluginLogRecorder logRecorder, String pluginVersion) {
        this.editor = editor;
        this.audit = audit;
        this.configFile = configFile;
        this.coordinator = coordinator;
        this.authService = authService;
        this.logRecorder = logRecorder;
        this.pluginVersion = pluginVersion;
    }

    public void register(Router router) {
        // Auth is handled inside (owner session, or the wizard's setup session
        // during first-run setup), so these routes are not Router-authenticated.
        router.get("/api/settings", false, this::read);
        router.put("/api/settings", false, this::update);
        router.get("/api/settings/about", false, this::about);
        router.get("/api/settings/changelog", false, this::changelog);
        router.get("/api/settings/plugin-logs", false, this::pluginLogs);
    }

    private YamlConfiguration currentConfig() {
        return YamlConfiguration.loadConfiguration(configFile.toFile());
    }

    private Response read(RequestContext context) {
        requireAuthorized(context, false);
        YamlConfiguration config = currentConfig();

        List<Map<String, Object>> groups = new ArrayList<>();
        for (SettingGroup group : GROUPS) {
            List<Map<String, Object>> items = new ArrayList<>();
            for (SettingItem item : group.items()) {
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("key", item.key());
                entry.put("label", item.label());
                entry.put("help", item.help());
                entry.put("type", item.type());
                if (item.choices() != null) {
                    entry.put("choices", item.choices());
                }
                if (item.min() != null) {
                    entry.put("min", item.min());
                }
                if (item.max() != null) {
                    entry.put("max", item.max());
                }
                Object value = config.get(item.key());
                // Bare true/false in YAML reads back as Boolean; choice and
                // text controls expect the string form ("true"/"false").
                if (value instanceof Boolean bool && !"bool".equals(item.type()) && !"eula".equals(item.type())) {
                    value = String.valueOf(bool);
                }
                entry.put("value", value);
                items.add(entry);
            }
            Map<String, Object> groupEntry = new LinkedHashMap<>();
            groupEntry.put("id", group.id());
            groupEntry.put("label", group.label());
            if (group.subtitle() != null) {
                groupEntry.put("subtitle", group.subtitle());
            }
            groupEntry.put("items", items);
            groups.add(groupEntry);
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("groups", groups);
        body.put("eulaUrl", EULA_URL);
        return Response.json(200, body);
    }

    private Response update(RequestContext context) {
        Account owner = requireAuthorized(context, true);
        SettingsUpdateRequest request = context.json(SettingsUpdateRequest.class);
        Map<String, Object> submitted = request.values() == null ? Map.of() : request.values();
        if (submitted.isEmpty()) {
            throw ApiException.badRequest("Nothing to save.");
        }

        YamlConfiguration config = currentConfig();
        Map<String, Object> changes = new LinkedHashMap<>();
        // Validate everything first; only write when the whole batch is good.
        for (Map.Entry<String, Object> entry : submitted.entrySet()) {
            SettingItem item = findItem(entry.getKey());
            if (item == null) {
                throw ApiException.badRequest("Unknown setting: " + entry.getKey());
            }
            Object current = config.get(item.key());
            Object validated = validate(item, entry.getValue(), request.acceptEula());
            Map<String, Object> change = new LinkedHashMap<>();
            change.put("from", current);
            change.put("to", validated);
            changes.put(item.key(), change);
        }

        Object eulaChange = changes.get("assets.accept-download");
        boolean eulaEnabled = eulaChange instanceof Map<?, ?> eulaMap
                && Boolean.TRUE.equals(eulaMap.get("to"));

        // Every key must exist in the file before anything is written, so a
        // settings save can never half-apply.
        for (String key : changes.keySet()) {
            if (!editor.hasKey(key)) {
                throw ApiException.conflict("setting_missing",
                        "Key not found in config.yml: " + key + " — nothing was changed.");
            }
        }

        for (Map.Entry<String, Object> entry : changes.entrySet()) {
            Object value = ((Map<?, ?>) entry.getValue()).get("to");
            try {
                editor.setValue(entry.getKey(), value);
            } catch (IllegalArgumentException e) {
                throw ApiException.conflict("setting_missing", e.getMessage());
            }
        }

        if (eulaEnabled) {
            coordinator.markEulaAccepted(true);
            audit.record(owner == null ? null : owner.id(), actorName(owner), "security.eula_accept",
                    null, null, Map.of("accepted", true, "source", "settings"));
        }

        String actor = actorName(owner);
        audit.record(owner == null ? null : owner.id(), actor, "settings.update", null, null,
                Map.of("changed", changes));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("updated", new ArrayList<>(changes.keySet()));
        body.put("eulaAccepted", coordinator.eulaAccepted());
        body.put("note", "Saved to config.yml — most settings apply on the next restart.");
        return Response.json(200, body);
    }

    // ------------------------------------------------------------------ info

    private Response about(RequestContext context) {
        requireAuthorized(context, false);
        Map<String, Object> server = new LinkedHashMap<>();
        server.put("serverVersion", safe(() -> Bukkit.getServer().getVersion()));
        server.put("minecraftVersion", ServerCompat.minecraftVersion());
        server.put("javaVersion", System.getProperty("java.version"));
        server.put("onlineMode", safe(() -> String.valueOf(Bukkit.getOnlineMode())));

        Map<String, Object> plugin = new LinkedHashMap<>();
        plugin.put("name", "PlayerManager-Free");
        plugin.put("version", pluginVersion);
        plugin.put("author", "aloramia");
        plugin.put("license", "MIT");
        plugin.put("repository", "https://github.com/aloramiaa/PlayerManager-Free");
        plugin.put("issues", "https://github.com/aloramiaa/PlayerManager-Free/issues");

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("plugin", plugin);
        body.put("server", server);
        body.put("eulaUrl", EULA_URL);
        return Response.json(200, body);
    }

    private Response changelog(RequestContext context) {
        requireAuthorized(context, false);
        String text;
        try (InputStream stream = SettingsRoutes.class.getClassLoader().getResourceAsStream("changelog.md")) {
            text = stream == null ? "" : new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            text = "";
        }
        return Response.json(200, Map.of("text", text));
    }

    private Response pluginLogs(RequestContext context) {
        requireAuthorized(context, false);
        List<Map<String, Object>> entries = new ArrayList<>();
        List<PluginLogRecorder.Entry> source = logRecorder == null ? List.of() : logRecorder.entries();
        for (PluginLogRecorder.Entry entry : source) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("timeMillis", entry.timeMillis());
            item.put("level", entry.level());
            item.put("message", entry.message());
            entries.add(item);
        }
        return Response.json(200, Map.of("entries", entries));
    }

    private static String safe(java.util.function.Supplier<String> supplier) {
        try {
            return supplier.get();
        } catch (Throwable failure) {
            return null;
        }
    }

    // -------------------------------------------------------------- internals

    private static SettingItem findItem(String key) {
        for (SettingGroup group : GROUPS) {
            for (SettingItem item : group.items()) {
                if (item.key().equals(key)) {
                    return item;
                }
            }
        }
        return null;
    }

    private static Object validate(SettingItem item, Object raw, Boolean acceptEula) {
        switch (item.type()) {
            case "bool": {
                if (raw instanceof Boolean bool) {
                    return bool;
                }
                throw ApiException.badRequest(item.label() + " must be true or false.");
            }
            case "choice": {
                String value = raw instanceof String text ? ConfigFileEditor.normalizeMode(text) : "";
                if (!item.choices().contains(value)) {
                    throw ApiException.badRequest(item.label() + " must be one of "
                            + String.join(", ", item.choices()) + ".");
                }
                return value;
            }
            case "number": {
                if (!(raw instanceof Number number)) {
                    throw ApiException.badRequest(item.label() + " must be a number.");
                }
                double value = number.doubleValue();
                if (!Double.isFinite(value)) {
                    throw ApiException.badRequest(item.label() + " must be a finite number.");
                }
                if (item.min() != null && value < item.min()) {
                    throw ApiException.badRequest(item.label() + " must be at least " + trim(item.min()) + ".");
                }
                if (item.max() != null && value > item.max()) {
                    throw ApiException.badRequest(item.label() + " must be at most " + trim(item.max()) + ".");
                }
                if (item.key().equals("web.port") && value != Math.floor(value)) {
                    throw ApiException.badRequest("The port must be a whole number.");
                }
                return value;
            }
            case "bind": {
                if (!(raw instanceof String text)) {
                    throw ApiException.badRequest("The bind address must be text.");
                }
                String value = text.trim();
                try {
                    PluginConfig.validateBind(value);
                } catch (IllegalArgumentException e) {
                    throw ApiException.badRequest(e.getMessage());
                }
                return value;
            }
            case "list": {
                if (!(raw instanceof String text)) {
                    throw ApiException.badRequest(item.label() + " must be a comma-separated list.");
                }
                List<String> values = new ArrayList<>();
                for (String part : text.split(",")) {
                    String value = part.trim().toLowerCase(Locale.ROOT);
                    if (value.isEmpty()) {
                        continue;
                    }
                    if (!ROLE_NAME.matcher(value).matches()) {
                        throw ApiException.badRequest(item.label() + " contains an invalid name: \"" + part.trim() + "\".");
                    }
                    values.add(value);
                }
                if (values.isEmpty() || values.size() > 32) {
                    throw ApiException.badRequest(item.label() + " needs 1 to 32 names.");
                }
                return values;
            }
            case "eula": {
                if (!(raw instanceof Boolean bool)) {
                    throw ApiException.badRequest(item.label() + " must be true or false.");
                }
                if (bool && !Boolean.TRUE.equals(acceptEula)) {
                    throw ApiException.badRequest("Enabling the Mojang asset download requires explicitly "
                            + "accepting the Minecraft EULA (" + EULA_URL + ").");
                }
                return bool;
            }
            default: {
                if (!(raw instanceof String text)) {
                    throw ApiException.badRequest(item.label() + " must be text.");
                }
                String value = text.trim();
                if (value.length() > 500 || value.chars().anyMatch(Character::isISOControl)) {
                    throw ApiException.badRequest(item.label() + " contains unsupported characters.");
                }
                if (!value.isEmpty() && (item.key().equals("updates.api-url")
                        || item.key().equals("discord.webhook-url") || item.key().equals("web.public-url"))
                        && !URL_LOOSE.matcher(value).matches()) {
                    throw ApiException.badRequest(item.label() + " must be an http(s) URL or empty.");
                }
                return value;
            }
        }
    }

    private static String trim(Double value) {
        return value == Math.floor(value) && !value.isInfinite()
                ? String.valueOf(value.longValue()) : String.valueOf(value);
    }

    private static String actorName(Account owner) {
        if (owner == null) {
            return "setup-wizard";
        }
        return owner.displayName() == null || owner.displayName().isBlank()
                ? owner.username() : owner.displayName();
    }

    /**
     * Authorizes the settings surface: the wizard's setup session while the
     * plugin is in first-run setup (no account exists yet), otherwise the
     * owner account's panel session (CSRF-checked on mutations).
     *
     * @return the owner account, or null for the setup wizard
     */
    private Account requireAuthorized(RequestContext context, boolean mutation) {
        if (coordinator.isSetupMode() && coordinator.sessions()
                .isValid(Router.cookie(context.exchange(), SetupSessionService.COOKIE))) {
            if (mutation) {
                requireWizardCsrf(context);
            }
            return null;
        }
        String token = Router.cookie(context.exchange(), Router.SESSION_COOKIE);
        Optional<SessionContext> session = authService.resolveSession(token);
        Account account = session.map(SessionContext::account).orElse(null);
        if (account == null || !account.isOwner()) {
            throw ApiException.forbidden("permission_denied", "Only the owner account can edit plugin settings.");
        }
        if (mutation) {
            String supplied = context.header(Router.CSRF_HEADER);
            String expected = session.get().csrfToken();
            if (supplied == null || expected == null || !MessageDigest.isEqual(
                    supplied.getBytes(StandardCharsets.UTF_8), expected.getBytes(StandardCharsets.UTF_8))) {
                throw ApiException.forbidden("csrf_invalid",
                        "Security token is missing or invalid. Refresh and try again.");
            }
        }
        return account;
    }

    private void requireWizardCsrf(RequestContext context) {
        String token = Router.cookie(context.exchange(), SetupSessionService.COOKIE);
        String supplied = context.header(Router.CSRF_HEADER);
        String expected = coordinator.sessions().csrfFor(token);
        if (supplied == null || expected == null || !MessageDigest.isEqual(
                supplied.getBytes(StandardCharsets.UTF_8), expected.getBytes(StandardCharsets.UTF_8))) {
            throw ApiException.forbidden("csrf_invalid",
                    "Security token is missing or invalid. Refresh and try again.");
        }
    }
}