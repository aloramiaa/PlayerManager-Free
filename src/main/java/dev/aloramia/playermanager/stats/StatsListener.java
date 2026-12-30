package dev.aloramia.playermanager.stats;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;

/**
 * Refreshes the cached statistics snapshot when players join or leave. The
 * join capture waits two ticks so queued offline actions have already run.
 */
public final class StatsListener implements Listener {

    private final Plugin plugin;
    private final StatsService stats;

    public StatsListener(Plugin plugin, StatsService stats) {
        this.plugin = plugin;
        this.stats = stats;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                stats.capture(player);
            }
        }, 2L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        stats.capture(event.getPlayer());
    }
}
