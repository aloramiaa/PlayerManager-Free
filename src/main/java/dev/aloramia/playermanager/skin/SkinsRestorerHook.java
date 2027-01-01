package dev.aloramia.playermanager.skin;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Optional SkinsRestorer integration, resolved reflectively.
 *
 * <p>The published SkinsRestorer API jar targets Java 25, which this
 * plugin's Java 17 build cannot compile against, so the small slice we need
 * is probed by reflection instead: {@code SkinsRestorerProvider.get()} →
 * {@code getPlayerStorage()} → {@code getSkinForPlayer(uuid, name,
 * onlineMode)} → the skin texture URL. Any mismatch with the installed
 * SkinsRestorer version degrades to "unavailable" and the panel falls back
 * to Mojang profiles; nothing here can crash the plugin.</p>
 *
 * <p>The texture URL comes from the admin-installed plugin, so it is not
 * held to the Mojang-only allowlist — but it must still be a plain http(s)
 * URL, and the download keeps the usual size and PNG validation.</p>
 */
public final class SkinsRestorerHook {

    private final dev.aloramia.playermanager.config.PluginConfig config;
    private final Logger logger;

    private Class<?> playerStorageInterface;
    private Method getSkinForPlayer;
    private Method textureUrlExtractor;
    private Object playerStorage;
    private String pluginVersion;
    private String unavailableReason;
    private boolean checked;
    private boolean present;

    public SkinsRestorerHook(dev.aloramia.playermanager.config.PluginConfig config, Logger logger) {
        this.config = config;
        this.logger = logger;
    }

    /** Probes the SkinsRestorer API exactly once; called from onEnable. */
    public void init() {
        if (checked) {
            return;
        }
        checked = true;
        String mode = config.skinsrestorerMode();
        if ("false".equals(mode)) {
            logger.info("[PlayerManager-Free] SkinsRestorer integration disabled in config (skinsrestorer.enabled: false).");
            return;
        }
        try {
            Plugin plugin = Bukkit.getPluginManager().getPlugin("SkinsRestorer");
            if (plugin == null) {
                unavailableReason = "SkinsRestorer is not installed.";
                if ("true".equals(mode)) {
                    logger.warning("[PlayerManager-Free] skinsrestorer.enabled is true but SkinsRestorer is not installed; panel skins will come from Mojang profiles only.");
                } else {
                    logger.info("[PlayerManager-Free] SkinsRestorer not installed; panel skins will come from Mojang profiles only.");
                }
                return;
            }
            if (plugin.getDescription() != null) {
                pluginVersion = plugin.getDescription().getVersion();
            }
            Class<?> providerClass = Class.forName("net.skinsrestorer.api.SkinsRestorerProvider");
            Object api = providerClass.getMethod("get").invoke(null);
            playerStorage = api.getClass().getMethod("getPlayerStorage").invoke(api);
            playerStorageInterface = Class.forName("net.skinsrestorer.api.storage.PlayerStorage");
            try {
                getSkinForPlayer = playerStorageInterface
                        .getMethod("getSkinForPlayer", UUID.class, String.class, boolean.class);
            } catch (NoSuchMethodException e) {
                getSkinForPlayer = playerStorageInterface
                        .getMethod("getSkinForPlayer", UUID.class, String.class);
            }
            textureUrlExtractor = findTextureUrlExtractor();
            present = true;
            logger.info("[PlayerManager-Free] SkinsRestorer found"
                    + (pluginVersion == null ? "" : " v" + pluginVersion)
                    + "; player profiles will show the skins players actually wear.");
        } catch (Throwable failure) {
            unavailableReason = "The SkinsRestorer API is not usable: " + failure.getMessage();
            logger.info("[PlayerManager-Free] SkinsRestorer integration not active: " + failure.getMessage());
        }
    }

    /**
     * The texture URL SkinsRestorer would apply for this player, or null
     * when unknown or unusable.
     */
    public URL textureUrl(UUID uuid, String playerName, boolean onlineMode) {
        if (!available() || uuid == null || playerName == null || playerName.isBlank()) {
            return null;
        }
        try {
            Object result = getSkinForPlayer.getParameterCount() >= 3
                    ? getSkinForPlayer.invoke(playerStorage, uuid, playerName, onlineMode)
                    : getSkinForPlayer.invoke(playerStorage, uuid, playerName);
            if (!(result instanceof Optional<?> optional) || optional.isEmpty()) {
                return null;
            }
            Object property = optional.get();
            String url = null;
            if (textureUrlExtractor != null) {
                Object extracted = textureUrlExtractor.invoke(null, property);
                url = extracted == null ? null : String.valueOf(extracted);
            }
            if (url == null || url.isBlank()) {
                url = urlFromPropertyValue(property);
            }
            return url == null ? null : validate(url);
        } catch (Throwable failure) {
            logger.fine("[PlayerManager-Free] SkinsRestorer lookup failed for " + uuid + ": " + failure.getMessage());
            return null;
        }
    }

    /** True when the SkinsRestorer API is usable on this server. */
    public boolean available() {
        if (!checked) {
            init();
        }
        return present;
    }

    /** Why the integration is unavailable (for the status card), or null. */
    public String unavailableReason() {
        if (!checked) {
            init();
        }
        return unavailableReason;
    }

    /** The installed SkinsRestorer version, or null. */
    public String pluginVersion() {
        return available() ? pluginVersion : null;
    }

    /** Finds a static {@code getSkinTextureUrl(Object)} helper, if the API exposes one. */
    private static Method findTextureUrlExtractor() {
        for (String className : new String[] {
                "net.skinsrestorer.api.property.PropertyUtils",
                "net.skinsrestorer.api.util.PropertyUtils",
                "net.skinsrestorer.api.PropertyUtils"}) {
            try {
                Class<?> clazz = Class.forName(className);
                for (Method method : clazz.getMethods()) {
                    if (method.getName().equals("getSkinTextureUrl")
                            && Modifier.isStatic(method.getModifiers())
                            && method.getParameterCount() == 1) {
                        return method;
                    }
                }
            } catch (ClassNotFoundException ignored) {
                // Try the next candidate class name.
            }
        }
        return null;
    }

    /**
     * Fallback when no URL helper exists: the property's base64 value is a
     * Mojang-style texture payload ({@code {"textures":{"SKIN":{"url":…}}}}).
     */
    private String urlFromPropertyValue(Object property) {
        try {
            Method getValue = property.getClass().getMethod("getValue");
            Object value = getValue.invoke(property);
            if (!(value instanceof String encoded) || encoded.isBlank()) {
                return null;
            }
            String json = new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8);
            JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonObject()) {
                return null;
            }
            JsonElement textures = root.getAsJsonObject().get("textures");
            if (textures == null || !textures.isJsonObject()) {
                return null;
            }
            JsonElement skin = textures.getAsJsonObject().get("SKIN");
            if (skin == null || !skin.isJsonObject()) {
                return null;
            }
            JsonElement url = skin.getAsJsonObject().get("url");
            return url == null || url.isJsonNull() ? null : url.getAsString();
        } catch (Throwable failure) {
            return null;
        }
    }

    private static URL validate(String rawUrl) {
        try {
            URL url = new URL(rawUrl);
            String protocol = url.getProtocol() == null ? "" : url.getProtocol().toLowerCase(Locale.ROOT);
            if (!protocol.equals("https") && !protocol.equals("http")) {
                return null;
            }
            if (url.getHost() == null || url.getHost().isBlank()) {
                return null;
            }
            if (url.getPort() != -1 && url.getPort() != 80 && url.getPort() != 443) {
                return null;
            }
            return url;
        } catch (java.net.MalformedURLException e) {
            return null;
        }
    }
}