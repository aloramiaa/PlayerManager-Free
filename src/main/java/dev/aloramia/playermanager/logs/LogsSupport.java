package dev.aloramia.playermanager.logs;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure helpers shared by the Player Logs feature. Kept free of Bukkit and
 * CoreProtect types so they can be unit tested in isolation.
 */
public final class LogsSupport {

    /** Log categories exposed by the panel. */
    public enum LogType {
        BLOCKS("blocks", "Blocks", false),
        CONTAINERS("containers", "Containers", false),
        ITEMS("items", "Items", false),
        INVENTORY("inventory", "Inventory", false),
        COMMANDS("commands", "Commands", true),
        CHAT("chat", "Chat", true),
        SESSIONS("sessions", "Sessions", true);

        private final String id;
        private final String label;
        private final boolean sensitive;

        LogType(String id, String label, boolean sensitive) {
            this.id = id;
            this.label = label;
            this.sensitive = sensitive;
        }

        public String id() {
            return id;
        }

        public String label() {
            return label;
        }

        public boolean sensitive() {
            return sensitive;
        }
    }

    /** One row of log data, normalized across all CoreProtect result types. */
    public record LogEntry(
            long timeMillis,
            String player,
            String action,
            String world,
            int x,
            int y,
            int z,
            String detail,
            boolean rolledBack
    ) {
        public boolean hasCoordinates() {
            return world != null && !world.isBlank();
        }
    }

    /** A page of log data plus the totals the UI needs for pagination. */
    public record LogPage(
            boolean available,
            List<LogEntry> items,
            int page,
            int pageSize,
            boolean hasMore,
            int hours,
            String playerFilter
    ) {
        public static LogPage unavailable(int hours, String playerFilter) {
            return new LogPage(false, List.of(), 1, 0, false, hours, playerFilter);
        }
    }

    private LogsSupport() {
    }

    /** Parses the type query parameter into a LogType; null when unknown/missing. */
    public static LogType parseType(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "blocks", "block" -> LogType.BLOCKS;
            case "containers", "container", "chests" -> LogType.CONTAINERS;
            case "items", "item" -> LogType.ITEMS;
            case "inventory", "inventories" -> LogType.INVENTORY;
            case "commands", "command" -> LogType.COMMANDS;
            case "chat", "messages", "message" -> LogType.CHAT;
            case "sessions", "session", "logins" -> LogType.SESSIONS;
            default -> null;
        };
    }

    /** Clamps a requested lookback window (hours) into [1, maxHours]. */
    public static int clampHours(Integer requested, int defaultHours, int maxHours) {
        int value = requested == null ? defaultHours : requested;
        return Math.max(1, Math.min(maxHours, value));
    }

    /** CoreProtect timestamps may be seconds or millis; normalize to millis. */
    public static long toMillis(long raw) {
        if (raw < 0) {
            return 0;
        }
        return raw >= 100_000_000_000L ? raw : raw * 1000L;
    }

    /** Seconds until "since" window start for CoreProtect's time parameter. */
    public static int lookbackSeconds(int hours) {
        return Math.toIntExact(Math.min(Integer.MAX_VALUE, (long) Math.max(1, hours) * 3600L));
    }

    /** RFC-4180 escaping: quote when the value contains a comma, quote or a line break. */
    public static String csv(String value) {
        if (value == null) {
            return "";
        }
        String cleaned = value.replace('\u0000', ' ');
        boolean needsQuotes = cleaned.indexOf(',') >= 0 || cleaned.indexOf('"') >= 0
                || cleaned.indexOf('\n') >= 0 || cleaned.indexOf('\r') >= 0;
        if (!needsQuotes) {
            return cleaned;
        }
        return '"' + cleaned.replace("\"", "\"\"") + '"';
    }

    /** Renders entries as a CSV document with a stable header. */
    public static String toCsv(List<LogEntry> entries) {
        StringBuilder out = new StringBuilder(entries.size() * 96 + 64);
        out.append("time,player,action,world,x,y,z,rolled_back,detail\n");
        for (LogEntry entry : entries) {
            String time = Instant.ofEpochMilli(entry.timeMillis()).toString();
            out.append(csv(time)).append(',')
                    .append(csv(entry.player())).append(',')
                    .append(csv(entry.action())).append(',')
                    .append(csv(entry.world() == null ? "" : entry.world())).append(',')
                    .append(entry.x()).append(',')
                    .append(entry.y()).append(',')
                    .append(entry.z()).append(',')
                    .append(entry.rolledBack() ? "true" : "false").append(',')
                    .append(csv(entry.detail())).append('\n');
        }
        return out.toString();
    }

    /** All type ids the API accepts, in stable UI order. */
    public static List<String> typeIds() {
        List<String> ids = new ArrayList<>();
        for (LogType type : LogType.values()) {
            ids.add(type.id());
        }
        return ids;
    }
}
