package dev.aloramia.playermanager.actions;

import dev.aloramia.playermanager.inventory.InventoryService;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;

/**
 * Replays queued offline actions one tick after a player joins so teleports
 * and inventory edits happen after the server finishes placing them. Also
 * refreshes the last-seen inventory snapshot on join and quit.
 */
public final class ActionListener implements Listener {

    private final Plugin plugin;
    private final ActionService actions;
    private final InventoryService inventory;

    public ActionListener(Plugin plugin, ActionService actions, InventoryService inventory) {
        this.plugin = plugin;
        this.actions = actions;
        this.inventory = inventory;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            actions.applyPending(player);
            if (player.isOnline()) {
                inventory.capture(player);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        inventory.capture(event.getPlayer());
    }
}
