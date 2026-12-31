package dev.aloramia.playermanager.commands;

import dev.aloramia.playermanager.reports.ReportService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Vanilla Bukkit command bridge for {@code /report <player> <reason>}. */
public final class ReportCommand extends Command {

    private final ReportService reportService;

    public ReportCommand(ReportService reportService) {
        super("report", "Report a player to the server staff.",
                "/report <player> <reason>", List.of());
        this.reportService = reportService;
    }

    @Override
    public boolean execute(CommandSender sender, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only players can use /report.", NamedTextColor.RED));
            return true;
        }
        if (!player.hasPermission("playermanager.report")) {
            player.sendMessage(Component.text("You do not have permission to use this command.", NamedTextColor.RED));
            return true;
        }
        if (args.length < 2) {
            player.sendMessage(Component.text("Usage: /report <player> <reason>", NamedTextColor.GRAY));
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) {
            player.sendMessage(Component.text("That player is not online.", NamedTextColor.RED));
            return true;
        }
        StringBuilder reasonBuilder = new StringBuilder();
        for (int i = 1; i < args.length; i++) {
            if (i > 1) {
                reasonBuilder.append(' ');
            }
            reasonBuilder.append(args[i]);
        }
        try {
            reportService.createReport(
                    player.getUniqueId().toString(),
                    player.getName(),
                    target.getUniqueId().toString(),
                    target.getName(),
                    reasonBuilder.toString());
            player.sendMessage(Component.text("Report filed against " + target.getName() + ". Thank you.",
                    NamedTextColor.GREEN));
        } catch (IllegalArgumentException e) {
            player.sendMessage(Component.text(e.getMessage(), NamedTextColor.RED));
        }
        return true;
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String alias, String[] args) {
        if (args.length == 1 && sender.hasPermission("playermanager.report")) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> names = new ArrayList<>();
            for (Player online : Bukkit.getOnlinePlayers()) {
                if (online.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) {
                    names.add(online.getName());
                }
            }
            names.sort(String.CASE_INSENSITIVE_ORDER);
            return names;
        }
        return List.of();
    }
}
