package dev.aloramia.playermanager.moderation;

import com.destroystokyo.paper.profile.PlayerProfile;
import dev.aloramia.playermanager.PlayerManagerPlugin;
import dev.aloramia.playermanager.auth.Account;
import dev.aloramia.playermanager.auth.SessionContext;
import dev.aloramia.playermanager.player.PlayerDirectory;
import dev.aloramia.playermanager.web.ApiException;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.stream.Collectors;

/**
 * Every moderation mutation goes through here: validate the request, check the
 * actor's permission, run the server side effect on the Paper main thread,
 * then record the punishment or note and write an audit entry.
 */
public final class ModerationService {

    private static final String BAN_SOURCE = "PlayerManager-Free";
    private static final DateTimeFormatter EXPIRY_FORMAT = DateTimeFormatter
            .ofLocalizedDateTime(FormatStyle.MEDIUM)
            .withZone(ZoneId.systemDefault());

    private final PlayerManagerPlugin plugin;
    private final PunishmentService punishments;
    private final AuditService audit;
    private final StaffNoteService notes;
    private final PlayerIpRepository ips;
    private final PlayerDirectory players;
    private final Consumer<UUID> onRosterChange;

    public ModerationService(PlayerManagerPlugin plugin,
                             PunishmentService punishments,
                             AuditService audit,
                             StaffNoteService notes,
                             PlayerIpRepository ips,
                             PlayerDirectory players,
                             Consumer<UUID> onRosterChange) {
        this.plugin = plugin;
        this.punishments = punishments;
        this.audit = audit;
        this.notes = notes;
        this.ips = ips;
        this.players = players;
        this.onRosterChange = onRosterChange;
    }

    public void start() {
        punishments.loadMuteCache(System.currentTimeMillis());
    }

    /**
     * Formats an expiry timestamp for player facing messages.
     */
    public static String formatExpiry(long epochMillis) {
        return EXPIRY_FORMAT.format(Instant.ofEpochMilli(epochMillis));
    }

    // ---------------------------------------------------------------- actions

    public void kick(SessionContext actor, String targetUuid, String reason) {
        requirePermission(actor, Permissions.KICK);
        String cleanedReason = ModerationRules.reason(reason, true);
        PlayerDirectory.PlayerSummary target = requireTarget(targetUuid);
        if (!target.online()) {
            throw ApiException.conflict("player_not_online", target.name() + " is not online.");
        }
        UUID uuid = UUID.fromString(target.uuid());

        AtomicBoolean kicked = new AtomicBoolean();
        onMainThread("kick", () -> {
            Player online = Bukkit.getPlayer(uuid);
            if (online == null) {
                return;
            }
            online.kick(Component.text("You were kicked from this server.")
                    .append(Component.newline())
                    .append(Component.text("Reason: " + cleanedReason))
                    .color(NamedTextColor.RED));
            kicked.set(true);
        });
        if (!kicked.get()) {
            throw ApiException.conflict("player_not_online", target.name() + " left before the kick landed.");
        }

        audit.record(actor.account().id(), staffName(actor), "moderation.kick",
                target.uuid(), target.name(), detail("reason", cleanedReason));
        onRosterChange.accept(uuid);
    }

    public Punishment warn(SessionContext actor, String targetUuid, String reason) {
        requirePermission(actor, Permissions.WARN);
        String cleanedReason = ModerationRules.reason(reason, true);
        PlayerDirectory.PlayerSummary target = requireTarget(targetUuid);
        long now = System.currentTimeMillis();

        onMainThread("warn", () -> {
            Player online = Bukkit.getPlayer(UUID.fromString(target.uuid()));
            if (online != null) {
                online.sendMessage(Component.text("You were warned: " + cleanedReason)
                        .color(NamedTextColor.YELLOW));
            }
        });

        long id = punishments.create(PunishmentType.WARN, target.uuid(), target.name(), cleanedReason,
                actor.account().id(), staffName(actor), now, null);
        audit.record(actor.account().id(), staffName(actor), "moderation.warn",
                target.uuid(), target.name(), detail("reason", cleanedReason, "punishmentId", id));
        onRosterChange.accept(UUID.fromString(target.uuid()));
        return punishments.find(id).orElseThrow();
    }

    public Punishment mute(SessionContext actor, String targetUuid, String reason, Integer durationMinutes) {
        requirePermission(actor, Permissions.MUTE);
        String cleanedReason = ModerationRules.reason(reason, true);
        Long expiresAt = ModerationRules.expiresAt(durationMinutes, System.currentTimeMillis());
        PlayerDirectory.PlayerSummary target = requireTarget(targetUuid);
        long now = System.currentTimeMillis();

        if (hasActiveOfType(target.uuid(), PunishmentType.MUTE, now)) {
            throw ApiException.conflict("already_muted", target.name() + " is already muted.");
        }

        onMainThread("mute", () -> {
            Player online = Bukkit.getPlayer(UUID.fromString(target.uuid()));
            if (online != null) {
                online.sendMessage(muteNotice(cleanedReason, expiresAt));
            }
        });

        long id = punishments.create(PunishmentType.MUTE, target.uuid(), target.name(), cleanedReason,
                actor.account().id(), staffName(actor), now, expiresAt);
        audit.record(actor.account().id(), staffName(actor), "moderation.mute",
                target.uuid(), target.name(),
                detail("reason", cleanedReason, "durationMinutes", durationMinutes, "punishmentId", id));
        onRosterChange.accept(UUID.fromString(target.uuid()));
        return punishments.find(id).orElseThrow();
    }

    public void unmute(SessionContext actor, String targetUuid) {
        requirePermission(actor, Permissions.MUTE);
        PlayerDirectory.PlayerSummary target = requireTarget(targetUuid);
        long now = System.currentTimeMillis();

        List<Punishment> active = activeOfType(target.uuid(), PunishmentType.MUTE, now);
        if (active.isEmpty()) {
            throw ApiException.conflict("not_muted", target.name() + " is not muted.");
        }
        revokeAll(actor, active, "moderation.unmute");
    }

    public Punishment ban(SessionContext actor, String targetUuid, String reason, Integer durationMinutes) {
        requirePermission(actor, Permissions.BAN);
        String cleanedReason = ModerationRules.reason(reason, true);
        Long expiresAt = ModerationRules.expiresAt(durationMinutes, System.currentTimeMillis());
        PlayerDirectory.PlayerSummary target = requireTarget(targetUuid);
        long now = System.currentTimeMillis();
        UUID uuid = UUID.fromString(target.uuid());

        if (hasActiveOfType(target.uuid(), PunishmentType.BAN, now)
                || hasActiveOfType(target.uuid(), PunishmentType.TEMP_BAN, now)) {
            throw ApiException.conflict("already_banned", target.name() + " is already banned.");
        }

        PunishmentType type = expiresAt == null ? PunishmentType.BAN : PunishmentType.TEMP_BAN;
        onMainThread("ban", () -> {
            profileBan(uuid, target.name(), cleanedReason, expiresAt);
            Player online = Bukkit.getPlayer(uuid);
            if (online != null) {
                online.kick(banNotice(cleanedReason, expiresAt));
            }
        });

        long id = punishments.create(type, target.uuid(), target.name(), cleanedReason,
                actor.account().id(), staffName(actor), now, expiresAt);
        audit.record(actor.account().id(), staffName(actor),
                type == PunishmentType.TEMP_BAN ? "moderation.tempban" : "moderation.ban",
                target.uuid(), target.name(),
                detail("reason", cleanedReason, "durationMinutes", durationMinutes, "punishmentId", id));
        onRosterChange.accept(uuid);
        return punishments.find(id).orElseThrow();
    }

    public Punishment ipBan(SessionContext actor, String targetUuid, String reason) {
        requirePermission(actor, Permissions.IP_BAN);
        String cleanedReason = ModerationRules.reason(reason, true);
        PlayerDirectory.PlayerSummary target = requireTarget(targetUuid);
        long now = System.currentTimeMillis();
        UUID uuid = UUID.fromString(target.uuid());

        if (hasActiveOfType(target.uuid(), PunishmentType.IP_BAN, now)) {
            throw ApiException.conflict("already_ip_banned", target.name() + " is already IP banned.");
        }

        onMainThread("ip-ban", () -> {
            String ip = ips.findIp(target.uuid()).orElse(null);
            if (ip != null) {
                ipBanList().addBan(ip, cleanedReason, (Date) null, BAN_SOURCE);
            }
            Player online = Bukkit.getPlayer(uuid);
            if (online != null) {
                online.kick(Component.text("You have been banned from this server (IP ban).")
                        .append(Component.newline())
                        .append(Component.text("Reason: " + cleanedReason))
                        .color(NamedTextColor.RED));
            }
        });

        long id = punishments.create(PunishmentType.IP_BAN, target.uuid(), target.name(), cleanedReason,
                actor.account().id(), staffName(actor), now, null);
        audit.record(actor.account().id(), staffName(actor), "moderation.ipban",
                target.uuid(), target.name(),
                detail("reason", cleanedReason, "punishmentId", id,
                        "ip", ips.findIp(target.uuid()).orElse(null)));
        onRosterChange.accept(uuid);
        return punishments.find(id).orElseThrow();
    }

    public void pardon(SessionContext actor, String targetUuid) {
        requirePermission(actor, Permissions.PARDON);
        PlayerDirectory.PlayerSummary target = requireTarget(targetUuid);
        long now = System.currentTimeMillis();
        UUID uuid = UUID.fromString(target.uuid());

        List<Punishment> active = activeOfType(target.uuid(), PunishmentType.BAN, now);
        active.addAll(activeOfType(target.uuid(), PunishmentType.TEMP_BAN, now));
        List<Punishment> ipBans = activeOfType(target.uuid(), PunishmentType.IP_BAN, now);
        active.addAll(ipBans);
        if (active.isEmpty()) {
            throw ApiException.conflict("nothing_to_pardon", target.name() + " has no active bans.");
        }

        onMainThread("pardon", () -> {
            profilePardon(uuid, target.name());
            for (Punishment punishment : ipBans) {
                String ip = ips.findIp(punishment.targetUuid()).orElse(null);
                if (ip != null) {
                    ipBanList().pardon(ip);
                }
            }
        });

        revokeAll(actor, active, "moderation.pardon");
    }

    public void revoke(SessionContext actor, long punishmentId) {
        Punishment punishment = punishments.find(punishmentId)
                .orElseThrow(() -> ApiException.notFound("Punishment not found."));
        requirePermissionForPunishment(actor, punishment.type());
        long now = System.currentTimeMillis();
        if (!punishment.isActive(now)) {
            throw ApiException.conflict("punishment_not_active",
                    "That punishment is already " + punishment.state(now).name().toLowerCase(Locale.ROOT) + ".");
        }

        if (punishment.type() == PunishmentType.BAN || punishment.type() == PunishmentType.TEMP_BAN) {
            UUID uuid = UUID.fromString(punishment.targetUuid());
            onMainThread("revoke", () -> profilePardon(uuid, punishment.targetName()));
        } else if (punishment.type() == PunishmentType.IP_BAN) {
            onMainThread("revoke", () -> {
                String ip = ips.findIp(punishment.targetUuid()).orElse(null);
                if (ip != null) {
                    ipBanList().pardon(ip);
                }
            });
        }

        boolean revoked = punishments.revoke(punishmentId, staffName(actor), now);
        if (!revoked) {
            throw ApiException.conflict("punishment_not_active", "That punishment was already changed.");
        }
        audit.record(actor.account().id(), staffName(actor), "moderation.revoke",
                punishment.targetUuid(), punishment.targetName(),
                detail("punishmentId", punishmentId, "type", punishment.type().name()));
        onRosterChange.accept(UUID.fromString(punishment.targetUuid()));
    }

    public void setOperator(SessionContext actor, String targetUuid, boolean operator) {
        requirePermission(actor, Permissions.OP);
        PlayerDirectory.PlayerSummary target = requireTarget(targetUuid);
        UUID uuid = UUID.fromString(target.uuid());
        if (target.op() == operator) {
            throw ApiException.conflict(operator ? "already_operator" : "not_operator",
                    operator ? target.name() + " is already an operator." : target.name() + " is not an operator.");
        }

        onMainThread("operator", () -> Bukkit.getOfflinePlayer(uuid).setOp(operator));

        audit.record(actor.account().id(), staffName(actor),
                operator ? "moderation.op" : "moderation.deop",
                target.uuid(), target.name(), null);
        onRosterChange.accept(uuid);
    }

    public void setWhitelisted(SessionContext actor, String targetUuid, boolean whitelisted) {
        requirePermission(actor, Permissions.WHITELIST);
        PlayerDirectory.PlayerSummary target = requireTarget(targetUuid);
        UUID uuid = UUID.fromString(target.uuid());
        if (target.whitelisted() == whitelisted) {
            throw ApiException.conflict(whitelisted ? "already_whitelisted" : "not_whitelisted",
                    whitelisted ? target.name() + " is already whitelisted." : target.name() + " is not whitelisted.");
        }

        onMainThread("whitelist", () -> Bukkit.getOfflinePlayer(uuid).setWhitelisted(whitelisted));

        audit.record(actor.account().id(), staffName(actor),
                whitelisted ? "moderation.whitelist.add" : "moderation.whitelist.remove",
                target.uuid(), target.name(), null);
        onRosterChange.accept(uuid);
    }

    public void setWhitelistEnabled(SessionContext actor, boolean enabled) {
        requirePermission(actor, Permissions.WHITELIST);

        onMainThread("whitelist-toggle", () -> Bukkit.setWhitelist(enabled));

        audit.record(actor.account().id(), staffName(actor),
                enabled ? "moderation.whitelist.enabled" : "moderation.whitelist.disabled",
                null, null, detail("enabled", enabled));
    }

    // ------------------------------------------------------------------ notes

    public StaffNoteService.StaffNote addNote(SessionContext actor, String targetUuid, String body) {
        requirePermission(actor, Permissions.NOTES);
        String cleanedBody = ModerationRules.noteBody(body);
        PlayerDirectory.PlayerSummary target = requireTarget(targetUuid);

        StaffNoteService.StaffNote note = notes.add(target.uuid(), actor.account().id(),
                staffName(actor), cleanedBody, System.currentTimeMillis());
        audit.record(actor.account().id(), staffName(actor), "moderation.note.add",
                target.uuid(), target.name(), detail("noteId", note.id()));
        return note;
    }

    public void deleteNote(SessionContext actor, long noteId) {
        requirePermission(actor, Permissions.NOTES);
        StaffNoteService.StaffNote note = notes.find(noteId)
                .orElseThrow(() -> ApiException.notFound("Note not found."));
        notes.delete(noteId);
        audit.record(actor.account().id(), staffName(actor), "moderation.note.remove",
                note.targetUuid(), null, detail("noteId", noteId));
    }

    // ------------------------------------------------------------- internals

    private void revokeAll(SessionContext actor, List<Punishment> active, String action) {
        long now = System.currentTimeMillis();
        for (Punishment punishment : active) {
            punishments.revoke(punishment.id(), staffName(actor), now);
        }
        audit.record(actor.account().id(), staffName(actor), action,
                active.get(0).targetUuid(), active.get(0).targetName(),
                detail("punishmentIds", active.stream().map(Punishment::id).toList()));
        onRosterChange.accept(UUID.fromString(active.get(0).targetUuid()));
    }

    private List<Punishment> activeOfType(String targetUuid, PunishmentType type, long now) {
        return punishments.listActiveByTarget(targetUuid, now).stream()
                .filter(punishment -> punishment.type() == type)
                .collect(Collectors.toList());
    }

    private boolean hasActiveOfType(String targetUuid, PunishmentType type, long now) {
        return !activeOfType(targetUuid, type, now).isEmpty();
    }

    private PlayerDirectory.PlayerSummary requireTarget(String rawUuid) {
        if (!PlayerDirectory.isUuid(rawUuid)) {
            throw ApiException.notFound("Player not found.");
        }
        return players.findByUuid(rawUuid)
                .orElseThrow(() -> ApiException.notFound("Player not found."));
    }

    private static void requirePermission(SessionContext actor, String permission) {
        if (!Permissions.can(actor.account(), permission)) {
            throw ApiException.forbidden("permission_denied", "Your account cannot do that.");
        }
    }

    private static void requirePermissionForPunishment(SessionContext actor, PunishmentType type) {
        String permission = switch (type) {
            case BAN, TEMP_BAN, IP_BAN -> Permissions.PARDON;
            case MUTE -> Permissions.MUTE;
            case WARN -> Permissions.WARN;
        };
        requirePermission(actor, permission);
    }

    private static String staffName(SessionContext actor) {
        Account account = actor.account();
        String displayName = account.displayName();
        return displayName == null || displayName.isBlank() ? account.username() : displayName;
    }

    /**
     * Adds a profile ban keyed by UUID so renames cannot dodge it. The
     * profile name is only cosmetic; enforcement matches on the UUID.
     * Servers older than 1.20.4 have no profile ban list, so they fall back
     * to the vanilla name ban list while the plugin's own UUID punishment
     * database remains authoritative everywhere.
     */
    private static void profileBan(UUID uuid, String fallbackName, String reason, Long expiresAt) {
        String name = Bukkit.getOfflinePlayer(uuid).getName();
        String banName = name == null || name.isBlank() ? fallbackName : name;
        Date expiry = expiresAt == null ? null : new Date(expiresAt);
        BanList profileList = profileBanList();
        if (profileList != null) {
            try {
                PlayerProfile profile = Bukkit.createProfile(uuid, banName);
                invokeBanListAdd(profileList, profile, reason, expiry);
                return;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Fall back to the name ban list below.
            }
        }
        Bukkit.getBanList(BanList.Type.NAME).addBan(banName, reason, expiry, BAN_SOURCE);
    }

    private static void profilePardon(UUID uuid, String fallbackName) {
        String name = Bukkit.getOfflinePlayer(uuid).getName();
        String banName = name == null || name.isBlank() ? fallbackName : name;
        BanList profileList = profileBanList();
        if (profileList != null) {
            try {
                PlayerProfile profile = Bukkit.createProfile(uuid, banName);
                invokeBanListPardon(profileList, profile);
                return;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Fall back to the name ban list below.
            }
        }
        Bukkit.getBanList(BanList.Type.NAME).pardon(banName);
    }

    private static void invokeBanListAdd(BanList list, PlayerProfile profile, String reason, Date expiry)
            throws ReflectiveOperationException {
        for (Method method : BanList.class.getMethods()) {
            if (!method.getName().equals("addBan") || method.getParameterCount() != 4) {
                continue;
            }
            Class<?>[] types = method.getParameterTypes();
            if (types[0].isInstance(profile) && types[1] == String.class
                    && types[2] == Date.class && types[3] == String.class) {
                method.invoke(list, profile, reason, expiry, BAN_SOURCE);
                return;
            }
        }
        throw new NoSuchMethodException("BanList.addBan(profile)");
    }

    private static void invokeBanListPardon(BanList list, PlayerProfile profile) throws ReflectiveOperationException {
        for (Method method : BanList.class.getMethods()) {
            if (!method.getName().equals("pardon") || method.getParameterCount() != 1) {
                continue;
            }
            if (method.getParameterTypes()[0].isInstance(profile)) {
                method.invoke(list, profile);
                return;
            }
        }
        throw new NoSuchMethodException("BanList.pardon(profile)");
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static BanList profileBanList() {
        try {
            BanList.Type type = BanList.Type.valueOf("PROFILE");
            return Bukkit.getBanList(type);
        } catch (IllegalArgumentException | LinkageError ignored) {
            return null;
        }
    }

    /**
     * Raw on purpose: BanList&lt;String&gt; makes the String and T overloads of
     * addBan/pardon ambiguous, and erasure resolves them to the String form.
     */
    @SuppressWarnings("rawtypes")
    private static BanList ipBanList() {
        return Bukkit.getBanList(BanList.Type.IP);
    }

    private static Component banNotice(String reason, Long expiresAt) {
        StringBuilder text = new StringBuilder("You have been banned from this server");
        if (expiresAt != null) {
            text.append(" until ").append(EXPIRY_FORMAT.format(Instant.ofEpochMilli(expiresAt)));
        }
        text.append(".").append(System.lineSeparator()).append("Reason: ").append(reason);
        return Component.text(text.toString()).color(NamedTextColor.RED);
    }

    private static Component muteNotice(String reason, Long expiresAt) {
        StringBuilder text = new StringBuilder("You have been muted");
        if (expiresAt != null) {
            text.append(" until ").append(EXPIRY_FORMAT.format(Instant.ofEpochMilli(expiresAt)));
        }
        text.append(".").append(System.lineSeparator()).append("Reason: ").append(reason);
        return Component.text(text.toString()).color(NamedTextColor.YELLOW);
    }

    private static Map<String, Object> detail(Object... keyValues) {
        Map<String, Object> detail = new LinkedHashMap<>();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            detail.put(String.valueOf(keyValues[i]), keyValues[i + 1]);
        }
        return detail;
    }

    /**
     * Runs a server mutation on the Paper main thread and waits for it, so the
     * API response reflects whether the action actually landed.
     */
    private void onMainThread(String action, Runnable runnable) {
        if (Bukkit.isPrimaryThread()) {
            runnable.run();
            return;
        }
        CompletableFuture<Void> completed = new CompletableFuture<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        try {
            Bukkit.getScheduler().runTask(plugin, () -> {
                try {
                    runnable.run();
                } catch (Throwable throwable) {
                    failure.set(throwable);
                } finally {
                    completed.complete(null);
                }
            });
        } catch (RuntimeException e) {
            throw new ApiException(503, "server_unavailable", "The server is shutting down. Try again later.");
        }
        try {
            completed.get(10, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            throw new ApiException(503, "server_busy", "The server did not respond in time. Try again.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(503, "server_busy", "The request was interrupted.");
        } catch (ExecutionException e) {
            plugin.getLogger().log(Level.WARNING, "Moderation action failed (" + action + ")", e.getCause());
            throw new ApiException(500, "action_failed", "The server could not complete that action.");
        }
        Throwable throwable = failure.get();
        if (throwable instanceof ApiException apiException) {
            throw apiException;
        }
        if (throwable != null) {
            plugin.getLogger().log(Level.WARNING, "Moderation action failed (" + action + ")", throwable);
            throw new ApiException(500, "action_failed", "The server could not complete that action.");
        }
    }
}