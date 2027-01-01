package dev.aloramia.playermanager.moderation;

import dev.aloramia.playermanager.auth.Account;

import java.util.List;

/**
 * Permission keys checked by the moderation pipeline. Hiding a button in the
 * panel is never the security boundary; every endpoint checks these itself.
 */
public final class Permissions {

    public static final String VIEW = "playermanager.moderation.view";
    public static final String KICK = "playermanager.moderation.kick";
    public static final String BAN = "playermanager.moderation.ban";
    public static final String IP_BAN = "playermanager.moderation.ipban";
    public static final String PARDON = "playermanager.moderation.pardon";
    public static final String MUTE = "playermanager.moderation.mute";
    public static final String WARN = "playermanager.moderation.warn";
    public static final String OP = "playermanager.moderation.op";
    public static final String WHITELIST = "playermanager.moderation.whitelist";
    public static final String NOTES = "playermanager.moderation.notes";
    public static final String STATS_VIEW = "playermanager.stats.view";

    public static final String ACTION_MESSAGE = "playermanager.actions.message";
    public static final String ACTION_TELEPORT = "playermanager.actions.teleport";
    public static final String ACTION_GAMEMODE = "playermanager.actions.gamemode";
    public static final String ACTION_KILL = "playermanager.actions.kill";
    public static final String ACTION_HEAL = "playermanager.actions.heal";
    public static final String ACTION_FEED = "playermanager.actions.feed";
    public static final String ACTION_GIVE = "playermanager.actions.give";
    public static final String ACTION_EFFECTS = "playermanager.actions.effects";
    public static final String ACTION_VITALS = "playermanager.actions.vitals";
    public static final String ACTION_INVENTORY = "playermanager.actions.inventory";
    public static final String ACTION_WIPE = "playermanager.actions.wipe";
    public static final String ACTION_STATS_RESET = "playermanager.actions.stats.reset";
    public static final String ACTION_ADVANCEMENTS_RESET = "playermanager.actions.advancements.reset";
    public static final String ACTION_RESTORE = "playermanager.actions.restore";
    public static final String ACTION_ECONOMY = "playermanager.actions.economy";

    public static final String INVENTORY_VIEW = "playermanager.inventory.view";
    public static final String INVENTORY_EDIT = "playermanager.inventory.edit";

    public static final String STAFF_MANAGE = "playermanager.staff.manage";
    public static final String CONSOLE = "playermanager.console";
    public static final String REPORT = "playermanager.report";

    public static final String LOGS_VIEW = "playermanager.logs.view";
    public static final String LOGS_SENSITIVE = "playermanager.logs.sensitive";

    public static final String ECONOMY_VIEW = "playermanager.economy.view";
    public static final String LUCKPERMS_VIEW = "playermanager.luckperms.view";

    private Permissions() {
    }

    public static boolean can(Account account, String permission) {
        if (account == null || permission == null) {
            return false;
        }
        List<String> permissions = account.permissions();
        return permissions.contains("*") || permissions.contains(permission);
    }
}