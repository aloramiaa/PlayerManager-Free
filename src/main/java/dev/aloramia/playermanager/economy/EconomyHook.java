package dev.aloramia.playermanager.economy;

import dev.aloramia.playermanager.config.PluginConfig;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Detects and initialises the optional Vault economy integration.
 *
 * <p>Balances and give/take actions go through the {@link Economy} service
 * registered by Vault plus an economy provider (EssentialsX, CMI, …). When
 * Vault, the provider, or the config is missing the whole feature degrades
 * to "unavailable" instead of failing: the panel hides the economy card and
 * the API returns a clear reason. Vault has no set-balance operation, so the
 * panel offers give and take only.</p>
 */
public final class EconomyHook {

    private final PluginConfig config;
    private final Logger logger;

    private Economy economy;
    private String backendName;
    private String unavailableReason;
    private boolean checked;
    private boolean present;

    public EconomyHook(PluginConfig config, Logger logger) {
        this.config = config;
        this.logger = logger;
    }

    /** Checks Vault availability exactly once; called from onEnable. */
    public void init() {
        if (checked) {
            return;
        }
        checked = true;

        String mode = config.economyMode();
        if ("false".equals(mode)) {
            logger.info("[PlayerManager-Free] Economy integration disabled in config (economy.enabled: false).");
            return;
        }

        try {
            Plugin vault = Bukkit.getPluginManager().getPlugin("Vault");
            if (vault == null) {
                unavailableReason = "Vault is not installed.";
                if ("true".equals(mode)) {
                    logger.warning("[PlayerManager-Free] economy.enabled is true but Vault is not installed; the economy integration will be unavailable.");
                } else {
                    logger.info("[PlayerManager-Free] Vault not installed; the economy integration will be unavailable.");
                }
                return;
            }
            RegisteredServiceProvider<Economy> registration =
                    Bukkit.getServicesManager().getRegistration(Economy.class);
            Economy provider = registration == null ? null : registration.getProvider();
            if (provider == null) {
                unavailableReason = "Vault is installed but no economy provider is registered — add an economy plugin such as EssentialsX.";
                if ("true".equals(mode)) {
                    logger.warning("[PlayerManager-Free] " + unavailableReason + " The economy integration will be unavailable.");
                } else {
                    logger.info("[PlayerManager-Free] " + unavailableReason);
                }
                return;
            }
            this.economy = provider;
            this.backendName = safeBackendName(provider);
            this.present = true;
            logger.info("[PlayerManager-Free] Vault economy found (" + backendName + "); economy integration enabled.");
        } catch (Throwable failure) {
            unavailableReason = "The economy integration could not be initialised: " + failure.getMessage();
            if ("true".equals(mode)) {
                logger.log(Level.WARNING, "[PlayerManager-Free] Failed to initialise the economy integration; it will be unavailable.", failure);
            } else {
                logger.info("[PlayerManager-Free] Economy integration not active: " + failure.getMessage());
            }
        }
    }

    private static String safeBackendName(Economy economy) {
        try {
            // Vault's Economy exposes the provider's name via getName().
            String name = economy.getName();
            return name == null || name.isBlank() ? "Unknown" : name;
        } catch (Throwable failure) {
            return "Unknown";
        }
    }

    /** True when a Vault economy provider is usable on this server. */
    public boolean available() {
        if (!checked) {
            init();
        }
        return present;
    }

    /** The Vault economy provider, or null when unavailable. */
    public Economy economy() {
        return available() ? economy : null;
    }

    /** Why the integration is unavailable (for the API and status card), or null. */
    public String unavailableReason() {
        if (!checked) {
            init();
        }
        return unavailableReason;
    }

    /** The economy backend's display name (e.g. "EssentialsX"), or null. */
    public String backendName() {
        return available() ? backendName : null;
    }
}