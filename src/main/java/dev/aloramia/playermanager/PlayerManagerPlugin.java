package dev.aloramia.playermanager;

import com.mojang.brigadier.tree.LiteralCommandNode;
import dev.aloramia.playermanager.actions.ActionListener;
import dev.aloramia.playermanager.assets.AssetService;
import dev.aloramia.playermanager.assets.IconCatalog;
import dev.aloramia.playermanager.assets.PotionColors;
import dev.aloramia.playermanager.console.ConsoleBranding;
import dev.aloramia.playermanager.actions.ActionService;
import dev.aloramia.playermanager.actions.PendingActionService;
import dev.aloramia.playermanager.actions.PlayerBackupService;
import dev.aloramia.playermanager.auth.ApiTokenService;
import dev.aloramia.playermanager.auth.AuthService;
import dev.aloramia.playermanager.auth.SetupService;
import dev.aloramia.playermanager.auth.StaffService;
import dev.aloramia.playermanager.config.PluginConfig;
import dev.aloramia.playermanager.db.Database;
import dev.aloramia.playermanager.inventory.InventoryService;
import dev.aloramia.playermanager.inventory.InventorySnapshotService;
import dev.aloramia.playermanager.live.ChatService;
import dev.aloramia.playermanager.reports.DiscordService;
import dev.aloramia.playermanager.reports.ReportService;
import dev.aloramia.playermanager.moderation.AuditService;
import dev.aloramia.playermanager.moderation.ModerationListener;
import dev.aloramia.playermanager.moderation.ModerationService;
import dev.aloramia.playermanager.moderation.PlayerIpRepository;
import dev.aloramia.playermanager.moderation.PunishmentService;
import dev.aloramia.playermanager.moderation.StaffNoteService;
import dev.aloramia.playermanager.player.PlayerDirectory;
import dev.aloramia.playermanager.player.PlayerSessionListener;
import dev.aloramia.playermanager.server.ServerStatusService;
import dev.aloramia.playermanager.skin.SkinService;
import dev.aloramia.playermanager.stats.StatsListener;
import dev.aloramia.playermanager.stats.StatsService;
import dev.aloramia.playermanager.stats.StatsSnapshotService;
import dev.aloramia.playermanager.update.UpdateService;
import dev.aloramia.playermanager.web.ActionRoutes;
import dev.aloramia.playermanager.web.ApiRoutes;
import dev.aloramia.playermanager.web.InventoryRoutes;
import dev.aloramia.playermanager.web.LiveEvents;
import dev.aloramia.playermanager.web.ModerationRoutes;
import dev.aloramia.playermanager.web.Router;
import dev.aloramia.playermanager.web.SecurityRoutes;
import dev.aloramia.playermanager.web.StaffRoutes;
import dev.aloramia.playermanager.web.StatsRoutes;
import dev.aloramia.playermanager.web.LiveRoutes;
import dev.aloramia.playermanager.web.ReportRoutes;
import dev.aloramia.playermanager.web.TokenRoutes;
import dev.aloramia.playermanager.web.WebServer;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class PlayerManagerPlugin extends JavaPlugin {

    private PluginConfig pluginConfig;
    private Database database;
    private AuthService authService;
    private SetupService setupService;
    private PlayerDirectory playerDirectory;
    private ServerStatusService statusService;
    private SkinService skinService;
    private PunishmentService punishmentService;
    private AuditService auditService;
    private StaffNoteService noteService;
    private PlayerIpRepository ipRepository;
    private ModerationService moderationService;
    private PendingActionService pendingActionService;
    private PlayerBackupService backupService;
    private InventorySnapshotService inventorySnapshotService;
    private InventoryService inventoryService;
    private StatsSnapshotService statsSnapshotService;
    private StatsService statsService;
    private ActionService actionService;
    private StaffService staffService;
    private ChatService chatService;
    private DiscordService discordService;
    private ReportService reportService;
    private LiveEvents liveEvents;
    private ApiRoutes apiRoutes;
    private ApiTokenService apiTokenService;
    private WebServer webServer;
    private AssetService assetService;
    private BukkitTask maintenanceTask;
    private UpdateService updateService;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        try {
            pluginConfig = PluginConfig.from(getConfig());
        } catch (IllegalArgumentException e) {
            getLogger().severe("Invalid configuration: " + e.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        if (!pluginConfig.assetsAcceptDownload()) {
            logAssetGateGuidance();
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        updateService = new UpdateService(this, pluginConfig,
                getFile() == null ? null : getFile().toPath(), getLogger());
        updateService.applyLeftoversOnStartup();

        try {
            database = new Database(getDataFolder().toPath().resolve("data.db"));
            database.migrate();
        } catch (Exception e) {
            getLogger().severe("Could not open the panel database: " + e.getMessage());
            if (database != null) {
                database.close();
            }
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        authService = new AuthService(database, pluginConfig.sessionDuration());
        setupService = new SetupService(database);
        liveEvents = new LiveEvents();
        playerDirectory = new PlayerDirectory(this, database, pluginConfig.playtimeCheckpointSeconds());
        statusService = new ServerStatusService(this, playerDirectory);
        skinService = new SkinService(
                getDataFolder().toPath().resolve("skins"),
                pluginConfig.skinsEnabled(),
                getServer().getOnlineMode(),
                pluginConfig.skinCacheDuration(),
                getPluginMeta().getVersion(),
                getLogger());

        punishmentService = new PunishmentService(database);
        auditService = new AuditService(database, liveEvents);
        apiTokenService = new ApiTokenService(database);
        noteService = new StaffNoteService(database);
        ipRepository = new PlayerIpRepository(database);
        moderationService = new ModerationService(this, punishmentService, auditService, noteService,
                ipRepository, playerDirectory, this::publishRosterChange);
        moderationService.start();
        pendingActionService = new PendingActionService(database);
        backupService = new PlayerBackupService(database, getDataFolder().toPath().resolve("backups"));
        if (pluginConfig.backupRetentionDays() > 0) {
            int pruned = backupService.pruneOlderThan(
                    System.currentTimeMillis() - pluginConfig.backupRetentionDays() * 86_400_000L);
            if (pruned > 0) {
                getLogger().info("Backup retention removed " + pruned + " expired backup(s).");
            }
        }
        inventorySnapshotService = new InventorySnapshotService(database);
        inventoryService = new InventoryService(this, pendingActionService, inventorySnapshotService, skinService);
        statsSnapshotService = new StatsSnapshotService(database);
        statsService = new StatsService(this, statsSnapshotService, pendingActionService, playerDirectory,
                pluginConfig.playtimeCheckpointSeconds());
        actionService = new ActionService(this, playerDirectory, auditService, pendingActionService,
                backupService, inventoryService, statsService, this::publishRosterChange);
        staffService = new StaffService(database, new dev.aloramia.playermanager.auth.PasswordHasher());
        chatService = new ChatService(database, liveEvents, pluginConfig.chatLogLimit(), getLogger());
        chatService.pruneHistory();
        discordService = new DiscordService(pluginConfig, getLogger());
        reportService = new ReportService(database, liveEvents, discordService);

        Router router = new Router(authService, apiTokenService);
        apiRoutes = new ApiRoutes(authService, setupService, playerDirectory, skinService, statusService,
                liveEvents, pluginConfig, auditService);
        apiRoutes.register(router);
        new ModerationRoutes(moderationService, punishmentService, auditService, noteService,
                ipRepository, statusService, liveEvents).register(router);
        new ActionRoutes(actionService).register(router);
        new InventoryRoutes(actionService).register(router);
        new StatsRoutes(statsService).register(router);
        new StaffRoutes(staffService).register(router);
        new TokenRoutes(apiTokenService, auditService).register(router);
        new SecurityRoutes(database, auditService).register(router);
        new ReportRoutes(reportService).register(router);
        new LiveRoutes(chatService, this, pluginConfig).register(router);

        assetService = new AssetService(getDataFolder().toPath(), getServer().getMinecraftVersion(),
                PotionColors.capture(), getLogger());
        webServer = new WebServer(pluginConfig.bindAddress(), pluginConfig.port(), router,
                assetService.iconsDir(), getLogger());
        try {
            webServer.start();
        } catch (IOException e) {
            getLogger().severe("Could not start the web panel on " + pluginConfig.bindAddress() + ":" + pluginConfig.port()
                    + " (" + e.getMessage() + "). Is another service using that port?");
            liveEvents.close();
            database.close();
            webServer = null;
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        assetService.start();

        playerDirectory.start();
        statusService.start();
        statsService.start();
        getServer().getPluginManager().registerEvents(new PlayerSessionListener(playerDirectory, this::publishRosterChange), this);
        getServer().getPluginManager().registerEvents(
                new ModerationListener(this, punishmentService, ipRepository), this);
        getServer().getPluginManager().registerEvents(new ActionListener(this, actionService, inventoryService), this);
        getServer().getPluginManager().registerEvents(new StatsListener(this, statsService), this);
        getServer().getPluginManager().registerEvents(chatService, this);
        registerCommands();
        maintenanceTask = getServer().getScheduler().runTaskTimerAsynchronously(this, apiRoutes::prune, 20L * 60, 20L * 600);
        printStartupBanner();
        // Let the banner finish before update chatter, so startup output stays tidy.
        getServer().getScheduler().runTaskLaterAsynchronously(this, updateService::start, 20L * 3);
    }

    private void logAssetGateGuidance() {
        getLogger().warning("PlayerManager-Free is disabled: item icons require accepting the Minecraft EULA.");
        getLogger().warning("The plugin no longer bundles Minecraft icon textures. Like BlueMap, it downloads the "
                + "official Minecraft client jar for this server version from Mojang and extracts item icons locally.");
        getLogger().warning("To enable it, open plugins/PlayerManager-Free/config.yml and set:");
        getLogger().warning("  assets:");
        getLogger().warning("    accept-download: true");
        getLogger().warning("Setting accept-download to true confirms that you accept the Minecraft EULA: "
                + "https://aka.ms/MinecraftEULA");
        getLogger().warning("Upgrading from 1.3.0 or earlier? Your existing config.yml has no assets: section, so it "
                + "defaults to false. Add the two lines above and restart the server.");
        getLogger().warning("The web panel did not start and no other PlayerManager-Free services are running.");
        getLogger().warning("Offline server? You can place the client jar at plugins/PlayerManager-Free/assets/clients/"
                + "client-" + getServer().getMinecraftVersion() + ".jar (accept-download: true is still required).");
    }

    @Override
    public void onDisable() {
        IconCatalog.clear();
        if (updateService != null) {
            // Final chance to install a staged update before the JVM exits.
            updateService.applyStagedOnShutdown();
            updateService.shutdown();
        }
        if (inventoryService != null) {
            for (org.bukkit.entity.Player player : getServer().getOnlinePlayers()) {
                inventoryService.capture(player);
            }
        }
        if (statsService != null) {
            statsService.stop();
        }
        if (maintenanceTask != null) {
            maintenanceTask.cancel();
            maintenanceTask = null;
        }
        if (webServer != null) {
            webServer.stop();
        }
        if (liveEvents != null) {
            liveEvents.close();
        }
        if (statusService != null) {
            statusService.stop();
        }
        if (playerDirectory != null) {
            playerDirectory.stop();
        }
        if (database != null) {
            database.close();
        }
    }

    private void publishRosterChange(UUID uuid) {
        statusService.capture();
        liveEvents.send("server.status", statusService.status());
        liveEvents.send("players.changed", Map.of("uuid", uuid.toString()));
    }

    private void registerCommands() {
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            LiteralCommandNode<CommandSourceStack> node = Commands.literal("playermanager")
                    .requires(source -> source.getSender().hasPermission("playermanager.admin"))
                    .executes(context -> {
                        CommandSender sender = context.getSource().getSender();
                        sender.sendMessage(Component.text("PlayerManager-Free panel: ", NamedTextColor.GRAY)
                                .append(Component.text(panelUrl(), NamedTextColor.AQUA)));
                        sender.sendMessage(Component.text("Use /playermanager code from the console to show the setup code.",
                                NamedTextColor.GRAY));
                        sender.sendMessage(Component.text("Use /playermanager update to check for a new version.",
                                NamedTextColor.GRAY));
                        return 1;
                    })
                    .then(Commands.literal("code").executes(context -> {
                        CommandSender sender = context.getSource().getSender();
                        if (!(sender instanceof ConsoleCommandSender)) {
                            sender.sendMessage(Component.text("Run /playermanager code from the server console.", NamedTextColor.RED));
                            return 0;
                        }
                        String code = setupService.prepareCode();
                        if (code == null) {
                            sender.sendMessage(Component.text("The panel is already set up. No setup code is needed.", NamedTextColor.GRAY));
                            return 0;
                        }
                        sender.sendMessage(Component.text("Panel setup code: ", NamedTextColor.GRAY)
                                .append(Component.text(code, NamedTextColor.GREEN)));
                        return 1;
                    }))
                    .then(Commands.literal("update").executes(context -> {
                        CommandSender sender = context.getSource().getSender();
                        sender.sendMessage(Component.text("Checking for updates…", NamedTextColor.GRAY));
                        updateService.check(message ->
                                sender.sendMessage(Component.text(message, NamedTextColor.GRAY)));
                        return 1;
                    }))
                    .build();

            LiteralCommandNode<CommandSourceStack> reportNode = Commands.literal("report")
                    .requires(source -> source.getSender().hasPermission("playermanager.report"))
                    .then(Commands.argument("player", io.papermc.paper.command.brigadier.argument.ArgumentTypes.player())
                            .then(Commands.argument("reason", com.mojang.brigadier.arguments.StringArgumentType.greedyString())
                                    .executes(context -> {
                                        CommandSender sender = context.getSource().getSender();
                                        if (!(sender instanceof org.bukkit.entity.Player player)) {
                                            sender.sendMessage(Component.text("Only players can use /report.", NamedTextColor.RED));
                                            return 0;
                                        }
                                        org.bukkit.entity.Player target = context.getArgument("player", org.bukkit.entity.Player.class);
                                        String reason = com.mojang.brigadier.arguments.StringArgumentType.getString(context, "reason");

                                        try {
                                            reportService.createReport(
                                                    player.getUniqueId().toString(),
                                                    player.getName(),
                                                    target.getUniqueId().toString(),
                                                    target.getName(),
                                                    reason
                                            );
                                            player.sendMessage(Component.text("Report filed against " + target.getName() + ". Thank you.", NamedTextColor.GREEN));
                                        } catch (IllegalArgumentException e) {
                                            player.sendMessage(Component.text(e.getMessage(), NamedTextColor.RED));
                                        }
                                        return 1;
                                    }))
                            .build())
                    .build();

            event.registrar().register(node, "PlayerManager-Free panel commands");
            event.registrar().register(reportNode, "Report a player");
        });
    }

    private void printStartupBanner() {
        String setupCode = setupService.prepareCode();
        List<String> lines = new java.util.ArrayList<>(ConsoleBranding.banner(
                getPluginMeta().getVersion(),
                panelUrl(),
                getServer().getMinecraftVersion(),
                setupCode));
        if (setupCode != null) {
            lines.add(ConsoleBranding.notice("Open the panel and enter this code to create the owner account."));
            lines.add(ConsoleBranding.notice("Run /playermanager code in the console to show it again."));
            lines.add("");
        }
        if (pluginConfig.terminalAnimation()) {
            getServer().getScheduler().runTaskAsynchronously(this, () -> {
                for (String line : lines) {
                    getLogger().info(line);
                    try {
                        Thread.sleep(70L);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            });
            return;
        }
        lines.forEach(getLogger()::info);
    }

    private String panelUrl() {
        if (!pluginConfig.publicUrl().isEmpty()) {
            return pluginConfig.publicUrl();
        }
        return pluginConfig.displayUrl(webServer == null ? pluginConfig.port() : webServer.port());
    }
}
