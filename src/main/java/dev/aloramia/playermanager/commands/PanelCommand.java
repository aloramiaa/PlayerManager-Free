package dev.aloramia.playermanager.commands;

import dev.aloramia.playermanager.PlayerManagerPlugin;
import dev.aloramia.playermanager.auth.SetupService;
import dev.aloramia.playermanager.update.UpdateService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Vanilla Bukkit command bridge for {@code /playermanager}. */
public final class PanelCommand extends Command {

    private final PlayerManagerPlugin plugin;
    private final SetupService setupService;
    private final UpdateService updateService;

    public PanelCommand(PlayerManagerPlugin plugin, SetupService setupService, UpdateService updateService) {
        super("playermanager", "Show the PlayerManager-Free panel link and tools.",
                "/playermanager [code|update]", List.of());
        this.plugin = plugin;
        this.setupService = setupService;
        this.updateService = updateService;
    }

    @Override
    public boolean execute(CommandSender sender, String label, String[] args) {
        if (!sender.hasPermission("playermanager.admin")) {
            sender.sendMessage(Component.text("You do not have permission to use this command.", NamedTextColor.RED));
            return true;
        }
        if (args.length == 0) {
            sender.sendMessage(Component.text("PlayerManager-Free panel: ", NamedTextColor.GRAY)
                    .append(Component.text(plugin.panelUrl(), NamedTextColor.AQUA)));
            sender.sendMessage(Component.text("Use /playermanager code from the console to show the setup code.",
                    NamedTextColor.GRAY));
            sender.sendMessage(Component.text("Use /playermanager update to check for a new version.",
                    NamedTextColor.GRAY));
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if ("code".equals(sub)) {
            if (!(sender instanceof ConsoleCommandSender)) {
                sender.sendMessage(Component.text("Run /playermanager code from the server console.", NamedTextColor.RED));
                return true;
            }
            String code = setupService.prepareCode();
            if (code == null) {
                sender.sendMessage(Component.text("The panel is already set up. No setup code is needed.", NamedTextColor.GRAY));
                return true;
            }
            sender.sendMessage(Component.text("Panel setup code: ", NamedTextColor.GRAY)
                    .append(Component.text(code, NamedTextColor.GREEN)));
            return true;
        }
        if ("update".equals(sub)) {
            sender.sendMessage(Component.text("Checking for updates…", NamedTextColor.GRAY));
            updateService.check(message ->
                    sender.sendMessage(Component.text(message, NamedTextColor.GRAY)));
            return true;
        }
        sender.sendMessage(Component.text("Usage: " + getUsage(), NamedTextColor.GRAY));
        return true;
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String alias, String[] args) {
        if (args.length == 1 && sender.hasPermission("playermanager.admin")) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> options = new ArrayList<>();
            for (String option : List.of("code", "update")) {
                if (option.startsWith(prefix)) {
                    options.add(option);
                }
            }
            return options;
        }
        return List.of();
    }
}
