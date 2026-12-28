package dev.aloramia.playermanager.moderation;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Optional;
import java.util.UUID;

/**
 * Enforces punishments as players connect and chat. Join bans are checked
 * before the player fully loads, IP bans match the connecting address against
 * addresses this plugin recorded on earlier joins, and mutes cancel chat.
 */
public final class ModerationListener implements Listener {

    private final Plugin plugin;
    private final PunishmentService punishments;
    private final PlayerIpRepository ips;

    public ModerationListener(Plugin plugin,
                              PunishmentService punishments,
                              PlayerIpRepository ips) {
        this.plugin = plugin;
        this.punishments = punishments;
        this.ips = ips;
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        long now = System.currentTimeMillis();
        UUID uuid = event.getUniqueId();

        Optional<Punishment> joinBan = punishments.listActiveByTarget(uuid.toString(), now).stream()
                .filter(punishment -> punishment.blocksJoin(now))
                .findFirst();
        if (joinBan.isPresent()) {
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_BANNED, joinBanMessage(joinBan.get()));
            return;
        }

        InetAddress address = event.getAddress();
        String ip = address == null ? null : address.getHostAddress();
        if (ip != null && !ip.isBlank()) {
            for (String bannedUuid : ips.findUuidsByIp(ip)) {
                Optional<Punishment> ipBan = punishments.listActiveByTarget(bannedUuid, now).stream()
                        .filter(punishment -> punishment.type() == PunishmentType.IP_BAN)
                        .findFirst();
                if (ipBan.isPresent()) {
                    event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_BANNED, joinBanMessage(ipBan.get()));
                    return;
                }
            }
        }

        // Bans applied with vanilla commands still apply; the panel records
        // its own punishments but does not hide the server ban list.
        if (Bukkit.getOfflinePlayer(uuid).isBanned()) {
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_BANNED,
                    Component.text("You are banned from this server.").color(NamedTextColor.RED));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        InetSocketAddress address = player.getAddress();
        if (address != null && address.getAddress() != null) {
            ips.remember(player.getUniqueId().toString(), address.getAddress().getHostAddress(),
                    System.currentTimeMillis());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent event) {
        if (!punishments.isMuted(event.getPlayer().getUniqueId().toString(), System.currentTimeMillis())) {
            return;
        }
        event.setCancelled(true);
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTask(plugin,
                () -> player.sendMessage(Component.text("You are muted and cannot chat right now.")
                        .color(NamedTextColor.YELLOW)));
    }

    private static Component joinBanMessage(Punishment punishment) {
        StringBuilder text = new StringBuilder("You are banned from this server");
        if (punishment.expiresAt() != null) {
            text.append(" until ").append(ModerationService.formatExpiry(punishment.expiresAt()));
        }
        if (!punishment.reason().isBlank()) {
            text.append(".").append(System.lineSeparator()).append("Reason: ").append(punishment.reason());
        }
        return Component.text(text.toString()).color(NamedTextColor.RED);
    }
}