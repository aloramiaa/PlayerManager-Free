package dev.aloramia.playermanager;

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
import dev.aloramia.playermanager.commands.PanelCommand;
import dev.aloramia.playermanager.commands.ReportCommand;
import dev.aloramia.playermanager.compat.ServerCompat;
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
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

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
    private dev.aloramia.playermanager.logs.CoreProtectHook coreProtectHook;
    private dev.aloramia.playermanager.logs.PlayerLogsService playerLogsService;
    private dev.aloramia.playermanager.economy.EconomyHook economyHook;
    private dev.aloramia.playermanager.economy.EconomyService economyService;
    private dev.aloramia.playermanager.luckperms.LuckPermsHook luckPermsHook;
    private dev.aloramia.playermanager.skin.SkinsRestorerHook skinsRestorerHook;
    private dev.aloramia.playermanager.skin.SkinHistoryService skinHistoryService;
    private dev.aloramia.playermanager.setup.SetupCoordinator coordinator;
    private dev.aloramia.playermanager.logs.PluginLogRecorder pluginLogRecorder;
    private BukkitTask maintenanceTask;
    private UpdateService updateService;

    @Override
    public void onEnable() {
        // Record this plugin's own log output for the Settings page before
        // anything else can log.
        pluginLogRecorder = new dev.aloramia.playermanager.logs.PluginLogRecorder();
        getLogger().addHandler(pluginLogRecorder);

        saveDefaultConfig();
        // Upgraders keep their old config.yml (Bukkit only writes the default
        // when the file is missing), so add any keys introduced by this
        // version before parsing — the settings editor needs them present.
        dev.aloramia.playermanager.config.ConfigKeySync.ensureKeys(
                getDataFolder().toPath().resolve("config.yml"), getLogger());
        try {
            pluginConfig = PluginConfig.from(getConfig());
        } catch (IllegalArgumentException e) {
            getLogger().severe("Invalid configuration: " + e.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        // First-run setup state: the EULA acceptance and the owner account
        // gate the full plugin. The panel itself always starts (restricted
        // by the router's setup gate) so the wizard can be completed in the
        // browser instead of editing config.yml by hand.
        coordinator = new dev.aloramia.playermanager.setup.SetupCoordinator();
        coordinator.markEulaAccepted(pluginConfig.assetsAcceptDownload());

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
        // Optional SkinsRestorer integration (reflection-based; the published
        // API jar targets Java 25, which this Java 17 build cannot compile
        // against). Resolved before SkinService so the skin source chain can
        // prefer the skin players actually wear on the server.
        skinsRestorerHook = new dev.aloramia.playermanager.skin.SkinsRestorerHook(pluginConfig, getLogger());
        skinsRestorerHook.init();
        skinHistoryService = new dev.aloramia.playermanager.skin.SkinHistoryService(
                database, pluginConfig.skinHistoryEnabled(), getLogger());
        if (pluginConfig.skinHistoryEnabled() && pluginConfig.skinHistoryDays() > 0) {
            int prunedSkins = skinHistoryService.pruneOlderThan(
                    System.currentTimeMillis() - pluginConfig.skinHistoryDays() * 86_400_000L);
            if (prunedSkins > 0) {
                getLogger().info("Skin history removed " + prunedSkins + " expired entry(ies).");
            }
        }
        skinService = new SkinService(
                getDataFolder().toPath().resolve("skins"),
                pluginConfig.skinsEnabled(),
                getServer().getOnlineMode(),
                pluginConfig.skinCacheDuration(),
                getDescription().getVersion(),
                getLogger(),
                skinsRestorerHook,
                skinHistoryService);

        punishmentService = new PunishmentService(database);
        auditService = new AuditService(database, liveEvents);
        // Optional Vault economy integration (balances + give/take buttons).
        economyHook = new dev.aloramia.playermanager.economy.EconomyHook(pluginConfig, getLogger());
        economyHook.init();
        economyService = new dev.aloramia.playermanager.economy.EconomyService(
                economyHook, auditService, pluginConfig.economyMaxAmount());
        // Optional LuckPerms integration (read-only groups card).
        luckPermsHook = new dev.aloramia.playermanager.luckperms.LuckPermsHook(pluginConfig, getLogger());
        luckPermsHook.init();
        apiTokenService = new ApiTokenService(database);
        noteService = new StaffNoteService(database);
        ipRepository = new PlayerIpRepository(database);
        moderationService = new ModerationService(this, punishmentService, auditService, noteService,
                ipRepository, playerDirectory, this::publishRosterChange);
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
        // Optional CoreProtect integration: only build the logs service when CoreProtect
        // is confirmed present and healthy, so servers without it never load its classes.
        coreProtectHook = new dev.aloramia.playermanager.logs.CoreProtectHook(pluginConfig, getLogger());
        coreProtectHook.init();
        if (coreProtectHook.available()) {
            try {
                playerLogsService = new dev.aloramia.playermanager.logs.PlayerLogsService(coreProtectHook, pluginConfig);
            } catch (Throwable failure) {
                getLogger().log(java.util.logging.Level.WARNING, "[PlayerManager-Free] Failed to initialise the CoreProtect integration; the Logs tab will be unavailable.", failure);
                playerLogsService = null;
            }
        }
        discordService = new DiscordService(pluginConfig, getLogger());
        reportService = new ReportService(database, liveEvents, discordService);

        Router router = new Router(authService, apiTokenService);
        // First-run gate: while setup is incomplete, only the session/setup/
        // wizard/settings endpoints answer; everything else gets 409.
        router.setSetupGate(coordinator::isSetupMode);
        apiRoutes = new ApiRoutes(authService, setupService, playerDirectory, skinService, statusService,
                liveEvents, pluginConfig, auditService, coordinator);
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
        new dev.aloramia.playermanager.web.LogsRoutes(playerLogsService).register(router);
        new dev.aloramia.playermanager.web.EconomyRoutes(economyService).register(router);
        new dev.aloramia.playermanager.web.LuckPermsRoutes(luckPermsHook).register(router);
        new dev.aloramia.playermanager.web.SkinRoutes(skinHistoryService).register(router);
        new dev.aloramia.playermanager.web.IntegrationRoutes(
                coreProtectHook, economyHook, luckPermsHook, skinsRestorerHook).register(router);
        java.nio.file.Path configFilePath = getDataFolder().toPath().resolve("config.yml");
        new dev.aloramia.playermanager.web.WizardRoutes(coordinator, setupService, authService,
                new dev.aloramia.playermanager.config.ConfigFileEditor(configFilePath),
                auditService, configFilePath, pluginConfig.secureCookies()).register(router);
        new dev.aloramia.playermanager.web.SettingsRoutes(
                new dev.aloramia.playermanager.config.ConfigFileEditor(configFilePath),
                auditService, configFilePath, coordinator, authService,
                pluginLogRecorder, getDescription().getVersion()).register(router);

        assetService = new AssetService(getDataFolder().toPath(), ServerCompat.minecraftVersion(),
                PotionColors.capture(), getLogger());
        webServer = new WebServer(pluginConfig.bindAddress(), pluginConfig.port(), router,
                assetService.iconsDir(), getLogger());
        try {
            webServer.start();
        } catch (IOException e) {
            getLogger().severe("Could not start the web panel on " + pluginConfig.bindAddress() + ":" + pluginConfig.port()
                    + " (" + e.getMessage() + "). Check that web.bind is a plain address and web.port is free.");
            liveEvents.close();
            database.close();
            webServer = null;
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        coordinator.attachAssetService(assetService);
        coordinator.setOnOwnerCreated(this::requestFullStart);
        coordinator.setOnEulaAccepted(this::maybeCompleteAfterEula);

        boolean ownerExists = !setupService.needsSetup();
        if (!coordinator.eulaAccepted() || !ownerExists) {
            enterSetupMode();
            return;
        }
        startFullPlugin();
    }

    /**
     * First-run setup mode: the panel stays reachable (restricted by the
     * router's setup gate) while the owner completes the wizard — EULA, icon
     * assets, optional settings, owner account. Player tracking, commands and
     * the update checker wait for {@link #startFullPlugin()}.
     */
    private void enterSetupMode() {
        coordinator.enterSetupMode();
        registerPanelCommand();
        String setupCode = setupService.prepareCode();
        List<String> lines = new java.util.ArrayList<>(ConsoleBranding.banner(
                getDescription().getVersion(),
                panelUrl(),
                ServerCompat.minecraftVersion(),
                setupCode));
        lines.add(ConsoleBranding.notice("First-run setup mode: the panel is reachable, player tracking and"));
        lines.add(ConsoleBranding.notice("commands stay off until the wizard completes (EULA, icons, owner account)."));
        if (setupCode != null) {
            lines.add(ConsoleBranding.notice("Open the panel, enter the setup code above, and follow the wizard."));
            lines.add(ConsoleBranding.notice("Run /playermanager code in the console to show it again."));
        } else {
            lines.add(ConsoleBranding.notice("The owner account can sign in to the panel and finish the wizard directly."));
        }
        lines.add(ConsoleBranding.notice("Prefer the file? Set assets.accept-download: true in config.yml and restart."));
        lines.add(ConsoleBranding.notice("Minecraft EULA: https://aka.ms/MinecraftEULA"));
        lines.add("");
        for (String line : lines) {
            getLogger().info(line);
        }
    }

    /** Called from the setup route after the owner account is created. */
    private void requestFullStart() {
        getServer().getScheduler().runTask(this, () -> {
            coordinator.exitSetupMode();
            startFullPlugin();
        });
    }

    /**
     * EULA re-accepted while an owner account already exists (the flag was
     * turned off and back on): no account-creation step is pending, so the
     * plugin can complete immediately.
     */
    private void maybeCompleteAfterEula() {
        if (!setupService.needsSetup()) {
            requestFullStart();
        }
    }

    private final AtomicBoolean fullStarted = new AtomicBoolean(false);

    /** Everything that runs only after first-run setup is complete. */
    private void startFullPlugin() {
        if (!fullStarted.compareAndSet(false, true)) {
            return;
        }
        // The coordinator starts in setup mode; a direct full boot (upgraders
        // with EULA accepted and an owner account) must leave it here too —
        // otherwise the router gate would 409 the whole API.
        coordinator.exitSetupMode();
        coordinator.markFullStarted();
        assetService.start();
        playerDirectory.start();
        statusService.start();
        statsService.start();
        moderationService.start();
        chatService.pruneHistory();
        getServer().getPluginManager().registerEvents(new PlayerSessionListener(playerDirectory, this::publishRosterChange), this);
        getServer().getPluginManager().registerEvents(
                new ModerationListener(this, punishmentService, ipRepository), this);
        getServer().getPluginManager().registerEvents(new ActionListener(this, actionService, inventoryService), this);
        getServer().getPluginManager().registerEvents(new StatsListener(this, statsService), this);
        getServer().getPluginManager().registerEvents(chatService, this);
        registerCommands();
        if (Boolean.getBoolean("playermanager.selftest")) {
            new SelfTest().run(this);
        }
        maintenanceTask = getServer().getScheduler().runTaskTimerAsynchronously(this, apiRoutes::prune, 20L * 60, 20L * 600);
        printStartupBanner();
        // Let the banner finish before update chatter, so startup output stays tidy.
        getServer().getScheduler().runTaskLaterAsynchronously(this, updateService::start, 20L * 3);
    }

    @Override
    public void onDisable() {
        IconCatalog.clear();
        if (pluginLogRecorder != null) {
            getLogger().removeHandler(pluginLogRecorder);
        }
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
        registerPanelCommand();
        getServer().getCommandMap().register("playermanager",
                new ReportCommand(reportService));
    }

    /**
     * The console command (panel URL, setup code, update check) is available
     * in both modes — during setup it is the recovery path for the one-time
     * code the wizard needs.
     */
    private void registerPanelCommand() {
        // Idempotent: setup mode registers it, and hot-completion must not
        // register a second copy over the live one.
        if (getServer().getCommandMap().getCommand("playermanager") instanceof PanelCommand) {
            return;
        }
        getServer().getCommandMap().register("playermanager",
                new PanelCommand(this, setupService, updateService));
    }

    private void printStartupBanner() {
        String setupCode = setupService.prepareCode();
        List<String> lines = new java.util.ArrayList<>(ConsoleBranding.banner(
                getDescription().getVersion(),
                panelUrl(),
                ServerCompat.minecraftVersion(),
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

    public String panelUrl() {
        if (!pluginConfig.publicUrl().isEmpty()) {
            return pluginConfig.publicUrl();
        }
        return pluginConfig.displayUrl(webServer == null ? pluginConfig.port() : webServer.port());
    }
}
