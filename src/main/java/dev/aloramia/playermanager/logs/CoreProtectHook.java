package dev.aloramia.playermanager.logs;

import dev.aloramia.playermanager.config.PluginConfig;
import net.coreprotect.CoreProtect;
import net.coreprotect.CoreProtectAPI;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Detects and initialises the optional CoreProtect integration.
 *
 * <p>Player Logs reads CoreProtect's database through its public API;
 * nothing is stored or logged a second time by this plugin. When
 * CoreProtect is missing or disabled in the config the whole feature
 * degrades to an empty state instead of failing.
 */
public final class CoreProtectHook {

    private final PluginConfig config;
    private final Logger logger;

    private CoreProtectAPI api;
    private boolean checked;
    private boolean present;

    public CoreProtectHook(PluginConfig config, Logger logger) {
        this.config = config;
        this.logger = logger;
    }

    /** Checks CoreProtect availability exactly once; called from onEnable. */
    public void init() {
        if (checked) {
            return;
        }
        checked = true;

        String mode = config.coreProtectMode();
        if ("false".equals(mode)) {
            logger.info("[PlayerManager-Free] CoreProtect integration disabled in config (coreprotect.enabled: false).");
            return;
        }

        try {
            Plugin plugin = Bukkit.getPluginManager().getPlugin("CoreProtect");
            if (!(plugin instanceof CoreProtect coreProtect)) {
                if ("true".equals(mode)) {
                    logger.warning("[PlayerManager-Free] coreprotect.enabled is true but CoreProtect is not installed; the Logs tab will be unavailable.");
                } else {
                    logger.info("[PlayerManager-Free] CoreProtect not installed; the Logs tab will be unavailable.");
                }
                return;
            }
            CoreProtectAPI api = coreProtect.getAPI();
            if (api == null || !api.isEnabled()) {
                logger.warning("[PlayerManager-Free] CoreProtect API is disabled; the Logs tab will be unavailable.");
                return;
            }
            if (api.APIVersion() < 12) {
                logger.warning("[PlayerManager-Free] CoreProtect v24+ (API v12+) is required for the Logs tab; found API version " + api.APIVersion() + ".");
                return;
            }
            this.api = api;
            this.present = true;
            logger.info("[PlayerManager-Free] CoreProtect found; Player Logs enabled.");
        } catch (Throwable failure) {
            if ("true".equals(mode)) {
                logger.log(Level.WARNING, "[PlayerManager-Free] Failed to initialise the CoreProtect integration; the Logs tab will be unavailable.", failure);
            } else {
                logger.info("[PlayerManager-Free] CoreProtect integration not active: " + failure.getMessage());
            }
        }
    }

    /** True when CoreProtect is usable for queries on this server. */
    public boolean available() {
        if (!checked) {
            init();
        }
        return present;
    }

    /** The CoreProtect API, or null when unavailable. */
    public CoreProtectAPI api() {
        return available() ? api : null;
    }
}
