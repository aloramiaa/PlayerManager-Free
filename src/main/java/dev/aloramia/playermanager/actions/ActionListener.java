package dev.aloramia.playermanager.actions;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.Plugin;

/**
 * Replays queued offline actions one tick after a player joins so teleports
 * and inventory edits happen after the server finishes placing them.
 */
public final class ActionListener implements Listener {

    private final Plugin plugin;
    private final ActionService actions;

    public ActionListener(Plugin plugin, ActionService actions) {
        this.plugin = plugin;
        this.actions = actions;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        plugin.getServer().getScheduler().runTask(plugin, () -> actions.applyPending(player));
    }
}
