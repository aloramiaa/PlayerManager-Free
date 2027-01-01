package dev.aloramia.playermanager.luckperms;

import dev.aloramia.playermanager.config.PluginConfig;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.model.group.Group;
import net.luckperms.api.model.user.User;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Detects and initialises the optional LuckPerms integration.
 *
 * <p>The integration is read-only: the panel shows a player's LuckPerms
 * groups next to their profile. Nothing here ever changes permissions. When
 * LuckPerms is missing or disabled in the config the groups card degrades to
 * an unavailable state instead of failing.</p>
 */
public final class LuckPermsHook {

    private final PluginConfig config;
    private final Logger logger;

    private LuckPerms api;
    private String pluginVersion;
    private String unavailableReason;
    private boolean checked;
    private boolean present;

    public LuckPermsHook(PluginConfig config, Logger logger) {
        this.config = config;
        this.logger = logger;
    }

    /** Checks LuckPerms availability exactly once; called from onEnable. */
    public void init() {
        if (checked) {
            return;
        }
        checked = true;

        String mode = config.luckpermsMode();
        if ("false".equals(mode)) {
            logger.info("[PlayerManager-Free] LuckPerms integration disabled in config (luckperms.enabled: false).");
            return;
        }

        try {
            Plugin plugin = Bukkit.getPluginManager().getPlugin("LuckPerms");
            if (plugin == null) {
                unavailableReason = "LuckPerms is not installed.";
                if ("true".equals(mode)) {
                    logger.warning("[PlayerManager-Free] luckperms.enabled is true but LuckPerms is not installed; the groups card will be unavailable.");
                } else {
                    logger.info("[PlayerManager-Free] LuckPerms not installed; the groups card will be unavailable.");
                }
                return;
            }
            if (plugin.getDescription() != null) {
                pluginVersion = plugin.getDescription().getVersion();
            }
            api = LuckPermsProvider.get();
            present = true;
            logger.info("[PlayerManager-Free] LuckPerms found"
                    + (pluginVersion == null ? "" : " v" + pluginVersion) + "; the groups card will be available.");
        } catch (Throwable failure) {
            unavailableReason = "The LuckPerms API is not usable: " + failure.getMessage();
            if ("true".equals(mode)) {
                logger.log(Level.WARNING, "[PlayerManager-Free] Failed to initialise the LuckPerms integration; the groups card will be unavailable.", failure);
            } else {
                logger.info("[PlayerManager-Free] LuckPerms integration not active: " + failure.getMessage());
            }
        }
    }

    /** True when the LuckPerms API is usable on this server. */
    public boolean available() {
        if (!checked) {
            init();
        }
        return present;
    }

    /** The LuckPerms user for a UUID, or null when unknown or unavailable. */
    public User user(UUID uuid) {
        if (!available()) {
            return null;
        }
        try {
            return api.getUserManager().getUser(uuid);
        } catch (Throwable failure) {
            logger.log(Level.FINE, "[PlayerManager-Free] LuckPerms user lookup failed for " + uuid, failure);
            return null;
        }
    }

    /** All groups a user resolves to (explicit plus inherited); empty on any failure. */
    public Collection<Group> groupsOf(User user) {
        if (user == null) {
            return List.of();
        }
        try {
            Collection<Group> groups = user.getInheritedGroups(user.getQueryOptions());
            return groups == null ? List.of() : groups;
        } catch (Throwable failure) {
            logger.log(Level.FINE, "[PlayerManager-Free] LuckPerms group lookup failed", failure);
            return List.of();
        }
    }

    /** Why the integration is unavailable (for the API and status card), or null. */
    public String unavailableReason() {
        if (!checked) {
            init();
        }
        return unavailableReason;
    }

    /** The installed LuckPerms version, or null. */
    public String pluginVersion() {
        return available() ? pluginVersion : null;
    }
}