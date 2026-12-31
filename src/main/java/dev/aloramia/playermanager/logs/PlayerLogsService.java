package dev.aloramia.playermanager.logs;

import dev.aloramia.playermanager.auth.Account;
import dev.aloramia.playermanager.config.PluginConfig;
import dev.aloramia.playermanager.moderation.Permissions;
import net.coreprotect.CoreProtectAPI;
import net.coreprotect.api.LookupOptions;
import net.coreprotect.api.result.ContainerResult;
import net.coreprotect.api.result.CoreProtectResult;
import net.coreprotect.api.result.InventoryResult;
import net.coreprotect.api.result.ItemResult;
import net.coreprotect.api.result.MessageResult;
import net.coreprotect.api.result.ParseResult;
import net.coreprotect.api.result.SessionResult;
import net.coreprotect.api.CoreProtectAction;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Queries CoreProtect and normalises the results into {@link LogsSupport.LogEntry}.
 * All lookups are time-bounded (config coreprotect.default-hours / max-hours) and paged.
 * Sensitive types (commands, chat, sessions) additionally require the logs-sensitive
 * permission or a configured sensitive role — enforced here, never only in the UI.
 */
public final class PlayerLogsService {

    private final CoreProtectHook hook;
    private final PluginConfig config;

    public PlayerLogsService(CoreProtectHook hook, PluginConfig config) {
        this.hook = hook;
        this.config = config;
    }

    public boolean available() {
        return hook.available();
    }

    public int defaultHours() {
        return config.logsDefaultHours();
    }

    public int maxHours() {
        return config.logsMaxHours();
    }

    public int pageSize() {
        return config.logsPageSize();
    }

    /** Base permission check: visible to staff with logs.view (owner gets "*"). */
    public boolean canView(Account account) {
        return Permissions.can(account, Permissions.LOGS_VIEW);
    }

    /** Sensitive check: owner wildcard, explicit permission, or a configured sensitive role. */
    public boolean canSeeSensitive(Account account) {
        if (account == null) {
            return false;
        }
        if (Permissions.can(account, Permissions.LOGS_SENSITIVE)) {
            return true;
        }
        String role = account.role() == null ? "" : account.role().trim().toLowerCase(Locale.ROOT);
        return !role.isEmpty() && config.logsSensitiveRoles().contains(role);
    }

    /**
     * Runs one query. Throws {@link IllegalArgumentException} on an unknown type —
     * mapped to HTTP 400 by the route. Throws {@link SecurityException} for sensitive
     * types the actor may not see — mapped to HTTP 403.
     */
    public LogsSupport.LogPage query(Account actor, String rawType, String playerFilter,
                                     Integer hoursParam, int pageParam, int exportLimit) {
        LogsSupport.LogType type = LogsSupport.parseType(rawType);
        if (type == null) {
            throw new IllegalArgumentException("Unknown log type. Use one of: " + LogsSupport.typeIds());
        }
        boolean sensitive = type.sensitive();
        if (sensitive && !canSeeSensitive(actor)) {
            throw new SecurityException("You do not have permission to view " + type.id() + " logs.");
        }
        if (!canView(actor) && !sensitive) {
            throw new SecurityException("You do not have permission to view player logs.");
        }

        String player = sanitizePlayer(playerFilter);
        int hours = LogsSupport.clampHours(hoursParam, defaultHours(), maxHours());
        int pageSize = pageSize();
        int limitPerPage = pageSize;
        int page = Math.max(1, pageParam);

        if (!available()) {
            return LogsSupport.LogPage.unavailable(hours, player);
        }

        // Fetch limit+1 so the UI can render "has more" without a count query.
        boolean export = exportLimit > 0;
        int limit = export ? Math.min(exportLimit, 5000) : limitPerPage + 1;
        int offset = export ? 0 : (page - 1) * limitPerPage;
        // NOTE: limit/offset are used only by the typed lookups; legacy blocks paginate in memory.

        CoreProtectAPI api = hook.api();
        LookupOptions.Builder builder = LookupOptions.builder()
                .time(LogsSupport.lookbackSeconds(hours))
                .limit(offset, limit);
        if (player != null) {
            builder.user(player);
        }
        List<LogsSupport.LogEntry> entries;
        if (type == LogsSupport.LogType.BLOCKS) {
            // Stable cross-version path: legacy performLookup filtered to block actions,
            // parsed back into typed rows. Capped and sliced for pagination since the
            // legacy call has no offset support.
            List<Integer> blockActions = List.of(
                    CoreProtectAction.BLOCK_BREAK.id(),
                    CoreProtectAction.BLOCK_PLACE.id());
            List<String[]> rows = api.performLookup(LogsSupport.lookbackSeconds(hours),
                    player == null ? null : List.of(player), null, null, null, blockActions, 0, null);
            List<LogsSupport.LogEntry> parsed = new ArrayList<>();
            if (rows != null) {
                int cap = export ? 5000 : limit * 20 + page * limit + limit; // safety cap on scan size
                for (String[] row : rows) {
                    try {
                        ParseResult r = api.parseResult(row);
                        parsed.add(fromLegacyBlock(r));
                    } catch (Throwable ignored) {
                        // A single malformed row must never break the whole page.
                    }
                    if (parsed.size() >= cap) {
                        break;
                    }
                }
            }
            entries = paginateLegacy(parsed, export, page, limitPerPage);
            boolean hasMoreLegacy = !export && parsed.size() > (long) page * limitPerPage;
            return new LogsSupport.LogPage(true, entries, page, export ? entries.size() : limitPerPage, hasMoreLegacy, hours, player);
        }

        switch (type) {
            case CONTAINERS -> entries = map(api.containerLookup(builder.build()), this::fromContainer);
            case ITEMS -> entries = map(api.itemLookup(builder.build()), this::fromItem);
            case INVENTORY -> entries = map(api.inventoryLookup(builder.build()), this::fromInventory);
            case COMMANDS -> entries = map(api.commandLookup(builder.build()), this::fromMessage);
            case CHAT -> entries = map(api.chatLookup(builder.build()), this::fromMessage);
            case SESSIONS -> entries = map(api.sessionLookup(builder.build()), this::fromSession);
            default -> throw new IllegalArgumentException("Unsupported log type: " + type.id());
        }

        boolean hasMore = false;
        if (!export && entries.size() > limitPerPage) {
            hasMore = true;
            entries = new ArrayList<>(entries.subList(0, limitPerPage));
        }
        return new LogsSupport.LogPage(true, entries, page, export ? entries.size() : limitPerPage, hasMore, hours, player);
    }

    /** CSV rendering of a full (bounded) export window. */
    public String exportCsv(Account actor, String rawType, String playerFilter, Integer hoursParam) {
        LogsSupport.LogPage page = query(actor, rawType, playerFilter, hoursParam, 1, 5000);
        if (!page.available()) {
            return "time,player,action,world,x,y,z,rolled_back,detail\n";
        }
        return LogsSupport.toCsv(page.items());
    }

    private static String sanitizePlayer(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        // CoreProtect matches exact usernames; cap length to avoid nonsense filters.
        return trimmed.length() <= 32 ? trimmed : trimmed.substring(0, 32);
    }

    private static <T extends CoreProtectResult> List<LogsSupport.LogEntry> map(List<T> results,
                                                                               java.util.function.Function<T, LogsSupport.LogEntry> mapper) {
        List<LogsSupport.LogEntry> out = new ArrayList<>(results == null ? 0 : results.size());
        if (results == null) {
            return out;
        }
        for (T result : results) {
            try {
                out.add(mapper.apply(result));
            } catch (Throwable ignored) {
                // A single malformed row must never break the whole page.
            }
        }
        return out;
    }

    private static String materialName(org.bukkit.Material material) {
        return material == null ? "unknown" : material.name().toLowerCase(Locale.ROOT);
    }

    private static String coordsWorld(CoreProtectResult result) {
        String world = result.worldName();
        return world == null ? "" : world;
    }

    private static LogsSupport.LogEntry base(CoreProtectResult result, String action, String detail, boolean rolledBack) {
        return new LogsSupport.LogEntry(
                LogsSupport.toMillis(result.getTimestamp()),
                result.getPlayer(),
                action,
                coordsWorld(result),
                result.getX(),
                result.getY(),
                result.getZ(),
                detail,
                rolledBack
        );
    }

    private LogsSupport.LogEntry fromLegacyBlock(ParseResult result) {
        String action = switch (result.getActionId()) {
            case 0 -> "BREAK";
            case 1 -> "PLACE";
            case 2 -> "INTERACTION";
            default -> result.getActionString().toUpperCase(Locale.ROOT);
        };
        String detail = materialName(result.getType());
        return base(result, action, detail, result.isRolledBack());
    }

    /** Slices a fully-fetched legacy list into the requested page. */
    private static List<LogsSupport.LogEntry> paginateLegacy(List<LogsSupport.LogEntry> entries,
                                                             boolean export, int page, int pageSize) {
        if (export) {
            return entries.size() > 5000 ? new ArrayList<>(entries.subList(0, 5000)) : entries;
        }
        int from = Math.min((page - 1) * pageSize, entries.size());
        int to = Math.min(from + pageSize, entries.size());
        return new ArrayList<>(entries.subList(from, to));
    }

    private LogsSupport.LogEntry fromContainer(ContainerResult result) {
        String action = result.getActionString().toUpperCase(Locale.ROOT);
        String detail = result.getAmount() + " × " + materialName(result.getType());
        return base(result, action, detail, result.isRolledBack());
    }

    private LogsSupport.LogEntry fromItem(ItemResult result) {
        String action = result.getActionString().toUpperCase(Locale.ROOT);
        String detail = result.getAmount() + " × " + materialName(result.getType());
        return base(result, action, detail, result.isRolledBack());
    }

    private LogsSupport.LogEntry fromInventory(InventoryResult result) {
        String action = result.getActionString().toUpperCase(Locale.ROOT);
        String source = result.getSource();
        String detail = result.getAmount() + " × " + materialName(result.getType())
                + (source == null ? "" : " (" + source.toLowerCase(Locale.ROOT) + ")");
        return base(result, action, detail, result.isRolledBack());
    }

    private LogsSupport.LogEntry fromMessage(MessageResult result) {
        String action = result.getActionString().toUpperCase(Locale.ROOT);
        String message = result.getMessage();
        return base(result, action, message == null ? "" : message, false);
    }

    private LogsSupport.LogEntry fromSession(SessionResult result) {
        String action = result.getActionString().toUpperCase(Locale.ROOT);
        return base(result, action, "", false);
    }

}
