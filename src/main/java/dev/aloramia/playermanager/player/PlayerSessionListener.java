package dev.aloramia.playermanager.player;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.UUID;
import java.util.function.Consumer;

public final class PlayerSessionListener implements Listener {

    private final PlayerDirectory directory;
    private final Consumer<UUID> onChange;

    public PlayerSessionListener(PlayerDirectory directory, Consumer<UUID> onChange) {
        this.directory = directory;
        this.onChange = onChange;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        directory.handleJoin(event.getPlayer());
        onChange.accept(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        directory.handleQuit(event.getPlayer());
        onChange.accept(event.getPlayer().getUniqueId());
    }
}
