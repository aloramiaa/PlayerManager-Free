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