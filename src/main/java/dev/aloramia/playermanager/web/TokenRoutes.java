package dev.aloramia.playermanager.web;

import dev.aloramia.playermanager.auth.Account;
import dev.aloramia.playermanager.auth.ApiTokenRules;
import dev.aloramia.playermanager.auth.ApiTokenService;
import dev.aloramia.playermanager.moderation.AuditService;
import dev.aloramia.playermanager.moderation.Permissions;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * API token management (staff.manage) and the permission catalog that feeds
 * the role and token scope pickers. Raw token values are returned exactly
 * once, at creation; everything else works with hashes and views.
 */
public final class TokenRoutes {

    public record TokenRequest(String name, List<String> permissions, Integer expiresDays) {
    }

    private static final String STAFF_MANAGE = Permissions.STAFF_MANAGE;

    private final ApiTokenService tokens;
    private final AuditService audit;

    public TokenRoutes(ApiTokenService tokens, AuditService audit) {
        this.tokens = tokens;
        this.audit = audit;
    }

    public void register(Router router) {
        router.get("/api/tokens", true, this::list);
        router.post("/api/tokens", true, this::create);
        router.delete("/api/tokens/{id}", true, this::revoke);
        router.get("/api/staff/permission-catalog", true, this::catalog);
    }

    private Response list(RequestContext context) {
        requireStaffManage(context);
        boolean includeRevoked = "1".equals(context.query("revoked", ""))
                || "true".equalsIgnoreCase(context.query("revoked", ""));
        return Response.json(200, Map.of("tokens", tokens.list(includeRevoked)));
    }

    private Response create(RequestContext context) {
        Account creator = requireStaffManage(context);
        TokenRequest request = context.json(TokenRequest.class);
        ApiTokenService.Created created = tokens.create(
                request.name(), request.permissions(), request.expiresDays(),
                creator, staffName(creator), System.currentTimeMillis());

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("tokenId", created.view().id());
        detail.put("name", created.view().name());
        detail.put("permissions", created.view().permissions());
        detail.put("expiresAt", created.view().expiresAt());
        audit.record(creator.id(), staffName(creator), "security.token_create", null, null, detail);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("token", created.view());
        // Shown once, now. Only the hash is stored — it cannot be recovered.
        body.put("rawToken", created.rawToken());
        return Response.json(201, body);
    }

    private Response revoke(RequestContext context) {
        Account actor = requireStaffManage(context);
        long id;
        try {
            id = Long.parseLong(context.pathParam("id"));
        } catch (NumberFormatException e) {
            throw ApiException.badRequest("The token id must be a number.");
        }
        ApiTokenService.TokenView revoked = tokens.revoke(id, staffName(actor), System.currentTimeMillis());
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("tokenId", revoked.id());
        detail.put("name", revoked.name());
        audit.record(actor.id(), staffName(actor), "security.token_revoke", null, null, detail);
        return Response.noContent();
    }

    private Response catalog(RequestContext context) {
        requireStaffManage(context);
        return Response.json(200, Map.of("groups", permissionCatalog()));
    }

    private static Account requireStaffManage(RequestContext context) {
        Account account = context.requireSession().account();
        if (!Permissions.can(account, STAFF_MANAGE)) {
            throw ApiException.forbidden("permission_denied", "Your account cannot manage staff or tokens.");
        }
        return account;
    }

    private static String staffName(Account account) {
        String displayName = account.displayName();
        return displayName == null || displayName.isBlank() ? account.username() : displayName;
    }

    /** The full permission surface, grouped for the pickers. */
    private static List<Map<String, Object>> permissionCatalog() {
        return List.of(
                group("Moderation",
                        perm("playermanager.moderation.view", "View moderation data, chat, reports, audit, punishments, notes and IPs"),
                        perm("playermanager.moderation.kick", "Kick players"),
                        perm("playermanager.moderation.warn", "Issue and revoke warnings"),
                        perm("playermanager.moderation.mute", "Mute, unmute and revoke mutes"),
                        perm("playermanager.moderation.ban", "Permanent and temporary bans"),
                        perm("playermanager.moderation.ipban", "IP bans"),
                        perm("playermanager.moderation.pardon", "Pardons and revoking bans"),
                        perm("playermanager.moderation.op", "Grant and remove operator"),
                        perm("playermanager.moderation.whitelist", "Whitelist members and the server switch"),
                        perm("playermanager.moderation.notes", "Add and delete staff notes")),
                group("Player actions",
                        perm("playermanager.actions.message", "Send messages to players"),
                        perm("playermanager.actions.teleport", "Teleport players"),
                        perm("playermanager.actions.gamemode", "Change game mode"),
                        perm("playermanager.actions.kill", "Kill online players"),
                        perm("playermanager.actions.heal", "Heal players"),
                        perm("playermanager.actions.feed", "Feed players"),
                        perm("playermanager.actions.give", "Give items"),
                        perm("playermanager.actions.effects", "Add and clear potion effects"),
                        perm("playermanager.actions.vitals", "Edit health, hunger and XP"),
                        perm("playermanager.actions.inventory", "Clear inventories"),
                        perm("playermanager.actions.wipe", "Wipe player data"),
                        perm("playermanager.actions.stats.reset", "Reset statistics"),
                        perm("playermanager.actions.advancements.reset", "Reset advancements"),
                        perm("playermanager.actions.restore", "Restore players from backups")),
                group("Economy & integrations",
                        perm("playermanager.economy.view", "View player balances (Vault economy)"),
                        perm("playermanager.actions.economy", "Give and take player money (Vault economy)"),
                        perm("playermanager.luckperms.view", "View LuckPerms groups on player profiles")),
                group("Inventory",
                        perm("playermanager.inventory.view", "View inventories and the 3D model"),
                        perm("playermanager.inventory.edit", "Edit inventory slots, enchantments and trims")),
                group("Statistics",
                        perm("playermanager.stats.view", "View statistics, playtime history and leaderboards")),
                group("Logs",
                        perm("playermanager.logs.view", "View player logs via CoreProtect: blocks, containers, items, inventory, kills"),
                        perm("playermanager.logs.sensitive", "View sensitive logs: commands, chat and sessions")),
                group("Panel",
                        perm("playermanager.staff.manage", "Manage staff accounts, roles and API tokens"),
                        perm("playermanager.console", "Send console commands (when enabled)"),
                        perm("playermanager.report", "Use /report in game"))
        );
    }

    @SafeVarargs
    private static Map<String, Object> group(String name, Map<String, Object>... permissions) {
        Map<String, Object> group = new LinkedHashMap<>();
        group.put("name", name);
        group.put("permissions", List.of(permissions));
        return group;
    }

    private static Map<String, Object> perm(String key, String label) {
        Map<String, Object> permission = new LinkedHashMap<>();
        permission.put("key", key);
        permission.put("label", label);
        return permission;
    }
}