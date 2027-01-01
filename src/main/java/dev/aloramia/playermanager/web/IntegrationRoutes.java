package dev.aloramia.playermanager.web;

import dev.aloramia.playermanager.economy.EconomyHook;
import dev.aloramia.playermanager.luckperms.LuckPermsHook;
import dev.aloramia.playermanager.logs.CoreProtectHook;
import dev.aloramia.playermanager.skin.SkinsRestorerHook;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One glance at every optional integration: installed, active, version.
 * Rendered on the Security page so a missing or broken host plugin is a
 * glance, not a debugging session.
 */
public final class IntegrationRoutes {

    private final CoreProtectHook coreProtect;
    private final EconomyHook economy;
    private final LuckPermsHook luckPerms;
    private final SkinsRestorerHook skinsRestorer;

    public IntegrationRoutes(CoreProtectHook coreProtect, EconomyHook economy,
                             LuckPermsHook luckPerms, SkinsRestorerHook skinsRestorer) {
        this.coreProtect = coreProtect;
        this.economy = economy;
        this.luckPerms = luckPerms;
        this.skinsRestorer = skinsRestorer;
    }

    public void register(Router router) {
        router.get("/api/integrations", true, this::status);
    }

    private Response status(RequestContext context) {
        context.requireSession();
        List<Map<String, Object>> integrations = new ArrayList<>();
        integrations.add(integration("coreprotect", "CoreProtect", "Player Logs tab",
                coreProtect.available(), version("CoreProtect"), null));
        integrations.add(integration("vault", "Vault", "Economy balances and give/take",
                economy.available(), version("Vault"), economy.unavailableReason()));
        integrations.add(integration("luckperms", "LuckPerms", "Groups on player profiles",
                luckPerms.available(), version("LuckPerms"), luckPerms.unavailableReason()));
        integrations.add(integration("skinsrestorer", "SkinsRestorer", "Real server skins in the panel",
                skinsRestorer.available(), version("SkinsRestorer"), skinsRestorer.unavailableReason()));
        return Response.json(200, Map.of("integrations", integrations));
    }

    private static Map<String, Object> integration(String id, String name, String feature,
                                                   boolean available, String version, String reason) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("id", id);
        entry.put("name", name);
        entry.put("feature", feature);
        entry.put("available", available);
        if (version != null && !version.isBlank()) {
            entry.put("version", version);
        }
        if (reason != null && !reason.isBlank()) {
            entry.put("reason", reason);
        }
        return entry;
    }

    private static String version(String pluginName) {
        try {
            Plugin plugin = Bukkit.getPluginManager().getPlugin(pluginName);
            if (plugin == null || plugin.getDescription() == null) {
                return null;
            }
            return plugin.getDescription().getVersion();
        } catch (Throwable failure) {
            return null;
        }
    }
}