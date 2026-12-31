package dev.aloramia.playermanager.player;

import dev.aloramia.playermanager.PlayerManagerPlugin;
import dev.aloramia.playermanager.db.Database;
import dev.aloramia.playermanager.db.DatabaseException;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class PlayerDirectory {

    public static final Set<String> FILTERS = Set.of("all", "online", "offline", "banned", "whitelisted", "operators");

    public record PlayerSummary(
            String uuid,
            String name,
            boolean online,
            boolean op,
            boolean whitelisted,
            boolean banned,
            Integer ping,
            long firstSeen,
            long lastSeen,
            long playtimeSeconds
    ) {
    }

    public record Counts(int all, int online, int offline, int banned, int whitelisted, int operators) {
    }

    public record PlayerPage(List<PlayerSummary> items, int page, int pageSize, int total, int totalPages, Counts counts) {
    }

    private record OnlinePlayer(String uuid, String name, int ping) {
    }

    private record Snapshot(
            Map<String, OnlinePlayer> online,
            Map<String, String> banned,
            Map<String, String> whitelisted,
            Map<String, String> operators
    ) {
        static Snapshot empty() {
            return new Snapshot(Map.of(), Map.of(), Map.of(), Map.of());
        }
    }

    private record PlayerRow(String uuid, String name, long firstSeen, long lastSeen, long playtimeSeconds) {
    }

    private final PlayerManagerPlugin plugin;
    private final Database database;
    private final Logger logger;
    private final int checkpointSeconds;
    private final ExecutorService executor;
    private final ConcurrentHashMap<String, Long> lastAccountedAt = new ConcurrentHashMap<>();

    private volatile Snapshot snapshot = Snapshot.empty();
    private volatile int peakPlayers;
    private BukkitTask onlineTask;
    private BukkitTask heartbeatTask;
    private volatile boolean running;

    public PlayerDirectory(PlayerManagerPlugin plugin, Database database, int checkpointSeconds) {
        this.plugin = plugin;
        this.database = database;
        this.logger = plugin.getLogger();
        this.checkpointSeconds = checkpointSeconds;
        this.executor = Executors.newSingleThreadExecutor(
                Thread.ofVirtual().name("PlayerManager-Free-Players-", 0).factory());
    }

    public void start() {
        if (running) {
            return;
        }
        running = true;

        refreshOnlineSnapshot();
        long now = System.currentTimeMillis();
        Snapshot current = snapshot;
        current.online().keySet().forEach(uuid -> lastAccountedAt.put(uuid, now));
        List<OnlinePlayer> onlineAtStart = List.copyOf(current.online().values());
        int online = onlineAtStart.size();

        loadStoredPeak();
        enqueue("startup cleanup", () -> {
            closeStaleSessions();
            for (OnlinePlayer player : onlineAtStart) {
                upsertPlayer(player.uuid(), player.name(), now, now, now);
                insertSession(player.uuid(), now);
            }
            recordPeak(online);
        });
        executor.submit(this::syncFromServer);

        long refreshTicks = 100L;
        long heartbeatTicks = checkpointSeconds * 20L;
        onlineTask = Bukkit.getScheduler().runTaskTimer(plugin, this::refreshOnlineSnapshot, refreshTicks, refreshTicks);
        heartbeatTask = Bukkit.getScheduler().runTaskTimer(plugin, this::heartbeat, heartbeatTicks, heartbeatTicks);
    }

    public void stop() {
        if (!running) {
            return;
        }
        running = false;
        heartbeat();
        if (onlineTask != null) {
            onlineTask.cancel();
        }
        if (heartbeatTask != null) {
            heartbeatTask.cancel();
        }
        executor.shutdown();
        try {
            if (!executor.awaitTermination(3, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            executor.shutdownNow();
        }
    }

    public void refreshOnlineSnapshot() {
        if (!Bukkit.isPrimaryThread()) {
            return;
        }
        snapshot = captureSnapshot();
    }

    private Snapshot captureSnapshot() {
        Map<String, OnlinePlayer> online = new LinkedHashMap<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            String id = player.getUniqueId().toString();
            online.put(id, new OnlinePlayer(id, player.getName(), player.getPing()));
        }
        return new Snapshot(
                Map.copyOf(online),
                namesOf(Bukkit.getBannedPlayers()),
                namesOf(Bukkit.getWhitelistedPlayers()),
                namesOf(Bukkit.getOperators())
        );
    }

    private static Map<String, String> namesOf(Collection<? extends OfflinePlayer> players) {
        Map<String, String> names = new HashMap<>();
        for (OfflinePlayer player : players) {
            if (player == null) {
                continue;
            }
            String name = player.getName();
            names.put(player.getUniqueId().toString(), name == null || name.isBlank() ? "Unknown" : name);
        }
        return Map.copyOf(names);
    }

    public void handleJoin(Player player) {
        if (!Bukkit.isPrimaryThread()) {
            return;
        }
        String uuid = player.getUniqueId().toString();
        String name = player.getName();
        long now = System.currentTimeMillis();
        long firstPlayed = player.getFirstPlayed();
        if (firstPlayed <= 0) {
            firstPlayed = now;
        }
        long firstSeen = firstPlayed;

        lastAccountedAt.put(uuid, now);
        refreshOnlineSnapshot();
        int online = snapshot.online().size();

        enqueue("player join", () -> {
            closeOpenSessions(uuid, now);
            upsertPlayer(uuid, name, firstSeen, now, now);
            insertSession(uuid, now);
            recordPeak(online);
        });
    }

    public void handleQuit(Player player) {
        if (!Bukkit.isPrimaryThread()) {
            return;
        }
        String uuid = player.getUniqueId().toString();
        long now = System.currentTimeMillis();
        Long since = lastAccountedAt.remove(uuid);
        long delta = since == null ? 0 : Math.max(0, (now - since) / 1000);

        removeFromOnlineSnapshot(uuid);

        enqueue("player quit", () -> {
            if (delta > 0) {
                addPlaytime(uuid, delta, now);
            } else {
                touchLastSeen(uuid, now);
            }
            closeOpenSessions(uuid, now);
        });
    }

    private void removeFromOnlineSnapshot(String uuid) {
        Snapshot current = snapshot;
        if (!current.online().containsKey(uuid)) {
            return;
        }
        Map<String, OnlinePlayer> online = new LinkedHashMap<>(current.online());
        online.remove(uuid);
        snapshot = new Snapshot(Map.copyOf(online), current.banned(), current.whitelisted(), current.operators());
    }

    private void heartbeat() {
        if (!Bukkit.isPrimaryThread()) {
            return;
        }
        long now = System.currentTimeMillis();
        Map<String, Long> current = new HashMap<>(lastAccountedAt);
        for (Map.Entry<String, Long> entry : current.entrySet()) {
            String uuid = entry.getKey();
            if (!snapshot.online().containsKey(uuid)) {
                lastAccountedAt.remove(uuid);
                continue;
            }
            long deltaMillis = now - entry.getValue();
            long seconds = deltaMillis / 1000;
            if (seconds <= 0) {
                continue;
            }
            lastAccountedAt.put(uuid, entry.getValue() + seconds * 1000);
            enqueue("playtime checkpoint", () -> {
                addPlaytime(uuid, seconds, now);
                updateSessionHeartbeat(uuid, now);
            });
        }
    }

    private void syncFromServer() {
        long started = System.currentTimeMillis();
        int synced = 0;
        try {
            long now = System.currentTimeMillis();
            for (OfflinePlayer player : Bukkit.getOfflinePlayers()) {
                if (player == null || !player.hasPlayedBefore()) {
                    continue;
                }
                String name = player.getName();
                if (name == null || name.isBlank()) {
                    continue;
                }
                String uuid = player.getUniqueId().toString();
                long first = player.getFirstPlayed();
                if (first <= 0) {
                    first = now;
                }
                long last = player.getLastSeen();
                if (last < first) {
                    last = first;
                }
                upsertPlayer(uuid, name, first, last, now);
                synced++;
            }
            logger.info("Player directory synced (" + synced + " players, "
                    + Math.max(0, System.currentTimeMillis() - started) + " ms).");
        } catch (RuntimeException e) {
            logger.log(Level.WARNING, "Player directory sync failed", e);
        }
    }

    private void upsertPlayer(String uuid, String name, long firstSeen, long lastSeen, long now) {
        try {
            database.with(connection -> {
                try (PreparedStatement statement = connection.prepareStatement("""
                        INSERT INTO players (uuid, name, first_seen, last_seen, created_at, updated_at)
                        VALUES (?, ?, ?, ?, ?, ?)
                        ON CONFLICT(uuid) DO UPDATE SET
                            name = excluded.name,
                            first_seen = CASE
                                WHEN players.first_seen <= 0 THEN excluded.first_seen
                                WHEN excluded.first_seen > 0 AND excluded.first_seen < players.first_seen THEN excluded.first_seen
                                ELSE players.first_seen
                            END,
                            last_seen = CASE
                                WHEN excluded.last_seen > players.last_seen THEN excluded.last_seen
                                ELSE players.last_seen
                            END,
                            updated_at = excluded.updated_at
                        """)) {
                    statement.setString(1, uuid);
                    statement.setString(2, name);
                    statement.setLong(3, Math.max(0, firstSeen));
                    statement.setLong(4, Math.max(0, lastSeen));
                    statement.setLong(5, now);
                    statement.setLong(6, now);
                    return statement.executeUpdate();
                }
            });
        } catch (DatabaseException e) {
            logger.log(Level.WARNING, "Could not save player " + uuid, e);
        }
    }

    private void insertSession(String uuid, long now) {
        try {
            database.with(connection -> {
                try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO player_sessions (player_uuid, joined_at, last_heartbeat) VALUES (?, ?, ?)")) {
                    statement.setString(1, uuid);
                    statement.setLong(2, now);
                    statement.setLong(3, now);
                    return statement.executeUpdate();
                }
            });
        } catch (DatabaseException e) {
            logger.log(Level.WARNING, "Could not open session for " + uuid, e);
        }
    }

    private void closeStaleSessions() {
        try {
            database.with(connection -> {
                try (PreparedStatement statement = connection.prepareStatement(
                        "UPDATE player_sessions SET left_at = MAX(last_heartbeat, joined_at) WHERE left_at IS NULL")) {
                    return statement.executeUpdate();
                }
            });
        } catch (DatabaseException e) {
            logger.log(Level.WARNING, "Could not close stale sessions", e);
        }
    }

    private void closeOpenSessions(String uuid, long now) {
        try {
            database.with(connection -> {
                try (PreparedStatement statement = connection.prepareStatement(
                        "UPDATE player_sessions SET left_at = ?, last_heartbeat = ? WHERE player_uuid = ? AND left_at IS NULL")) {
                    statement.setLong(1, now);
                    statement.setLong(2, now);
                    statement.setString(3, uuid);
                    return statement.executeUpdate();
                }
            });
        } catch (DatabaseException e) {
            logger.log(Level.WARNING, "Could not close session for " + uuid, e);
        }
    }

    private void updateSessionHeartbeat(String uuid, long now) {
        try {
            database.with(connection -> {
                try (PreparedStatement statement = connection.prepareStatement(
                        "UPDATE player_sessions SET last_heartbeat = ? WHERE player_uuid = ? AND left_at IS NULL")) {
                    statement.setLong(1, now);
                    statement.setString(2, uuid);
                    return statement.executeUpdate();
                }
            });
        } catch (DatabaseException e) {
            logger.log(Level.WARNING, "Could not update session for " + uuid, e);
        }
    }

    private void addPlaytime(String uuid, long seconds, long now) {
        try {
            database.with(connection -> {
                try (PreparedStatement statement = connection.prepareStatement(
                        "UPDATE players SET playtime_seconds = playtime_seconds + ?, last_seen = ?, updated_at = ? WHERE uuid = ?")) {
                    statement.setLong(1, seconds);
                    statement.setLong(2, now);
                    statement.setLong(3, now);
                    statement.setString(4, uuid);
                    return statement.executeUpdate();
                }
            });
        } catch (DatabaseException e) {
            logger.log(Level.WARNING, "Could not save playtime for " + uuid, e);
        }
    }

    private void touchLastSeen(String uuid, long now) {
        try {
            database.with(connection -> {
                try (PreparedStatement statement = connection.prepareStatement(
                        "UPDATE players SET last_seen = ?, updated_at = ? WHERE uuid = ?")) {
                    statement.setLong(1, now);
                    statement.setLong(2, now);
                    statement.setString(3, uuid);
                    return statement.executeUpdate();
                }
            });
        } catch (DatabaseException e) {
            logger.log(Level.WARNING, "Could not update last seen for " + uuid, e);
        }
    }

    private void loadStoredPeak() {
        try {
            int stored = database.with(connection -> {
                try (PreparedStatement statement = connection.prepareStatement(
                        "SELECT value FROM meta WHERE key = 'peak_players'");
                     ResultSet result = statement.executeQuery()) {
                    if (result.next()) {
                        try {
                            return Integer.parseInt(result.getString(1));
                        } catch (NumberFormatException ignored) {
                            return 0;
                        }
                    }
                    return 0;
                }
            });
            peakPlayers = Math.max(peakPlayers, stored);
        } catch (DatabaseException e) {
            logger.log(Level.WARNING, "Could not read peak player count", e);
        }
    }

    private void recordPeak(int online) {
        int value = Math.max(0, online);
        if (value <= peakPlayers) {
            return;
        }
        try {
            database.with(connection -> {
                try (PreparedStatement statement = connection.prepareStatement("""
                        INSERT INTO meta (key, value) VALUES ('peak_players', ?)
                        ON CONFLICT(key) DO UPDATE SET value = CASE
                            WHEN CAST(excluded.value AS INTEGER) > CAST(meta.value AS INTEGER) THEN excluded.value
                            ELSE meta.value
                        END
                        """)) {
                    statement.setString(1, Integer.toString(value));
                    return statement.executeUpdate();
                }
            });
            peakPlayers = Math.max(peakPlayers, value);
        } catch (DatabaseException e) {
            logger.log(Level.WARNING, "Could not update peak player count", e);
        }
    }

    public int onlineCount() {
        return snapshot.online().size();
    }

    public boolean isOnline(String rawUuid) {
        if (rawUuid == null) {
            return false;
        }
        return snapshot.online().containsKey(rawUuid.toLowerCase(Locale.ROOT));
    }

    public int peakPlayers() {
        return Math.max(peakPlayers, onlineCount());
    }

    public Optional<PlayerSummary> findByUuid(String rawUuid) {
        if (!isUuid(rawUuid)) {
            return Optional.empty();
        }
        String uuid = rawUuid.toLowerCase(Locale.ROOT);
        Snapshot current = snapshot;
        PlayerRow row = findRow(uuid);
        OnlinePlayer online = current.online().get(uuid);
        if (row == null) {
            String knownName = knownName(uuid, current);
            if (knownName == null) {
                return Optional.empty();
            }
            row = new PlayerRow(uuid, knownName, 0, 0, 0);
        }
        return Optional.of(toSummary(row, current));
    }

    public PlayerPage list(String filter, String rawQuery, int page, int pageSize) {
        Snapshot current = snapshot;
        List<PlayerRow> rows = loadAllRows();
        List<PlayerSummary> all = new ArrayList<>(rows.size());
        Set<String> known = new LinkedHashSet<>();

        for (PlayerRow row : rows) {
            known.add(row.uuid());
            all.add(toSummary(row, current));
        }
        for (OnlinePlayer online : current.online().values()) {
            if (known.add(online.uuid())) {
                all.add(toSummary(new PlayerRow(online.uuid(), online.name(), 0, 0, 0), current));
            }
        }
        addKnownMissing(all, known, current.banned(), current);
        addKnownMissing(all, known, current.whitelisted(), current);
        addKnownMissing(all, known, current.operators(), current);

        int onlineCount = 0;
        int bannedCount = 0;
        int whitelistedCount = 0;
        int operatorCount = 0;
        for (PlayerSummary summary : all) {
            if (summary.online()) onlineCount++;
            if (summary.banned()) bannedCount++;
            if (summary.whitelisted()) whitelistedCount++;
            if (summary.op()) operatorCount++;
        }
        Counts counts = new Counts(all.size(), onlineCount, all.size() - onlineCount, bannedCount, whitelistedCount, operatorCount);

        String query = rawQuery == null ? "" : rawQuery.trim().toLowerCase(Locale.ROOT);
        List<PlayerSummary> filtered = all.stream()
                .filter(summary -> matchesFilter(summary, filter))
                .filter(summary -> query.isEmpty()
                        || summary.name().toLowerCase(Locale.ROOT).contains(query)
                        || summary.uuid().toLowerCase(Locale.ROOT).contains(query))
                .sorted(Comparator
                        .comparing(PlayerSummary::online).reversed()
                        .thenComparing(PlayerSummary::name, String.CASE_INSENSITIVE_ORDER))
                .toList();

        int total = filtered.size();
        int totalPages = Math.max(1, (int) Math.ceil(total / (double) pageSize));
        int safePage = Math.min(Math.max(1, page), totalPages);
        int from = Math.min((safePage - 1) * pageSize, total);
        int to = Math.min(from + pageSize, total);
        List<PlayerSummary> items = filtered.subList(from, to);

        return new PlayerPage(List.copyOf(items), safePage, pageSize, total, totalPages, counts);
    }

    private void addKnownMissing(List<PlayerSummary> all, Set<String> known, Map<String, String> names, Snapshot current) {
        for (Map.Entry<String, String> entry : names.entrySet()) {
            if (known.add(entry.getKey())) {
                all.add(toSummary(new PlayerRow(entry.getKey(), entry.getValue(), 0, 0, 0), current));
            }
        }
    }

    private static String knownName(String uuid, Snapshot current) {
        OnlinePlayer online = current.online().get(uuid);
        if (online != null) {
            return online.name();
        }
        String name = current.banned().get(uuid);
        if (name == null) {
            name = current.whitelisted().get(uuid);
        }
        if (name == null) {
            name = current.operators().get(uuid);
        }
        return name;
    }

    private static boolean matchesFilter(PlayerSummary summary, String filter) {
        return switch (filter) {
            case "online" -> summary.online();
            case "offline" -> !summary.online();
            case "banned" -> summary.banned();
            case "whitelisted" -> summary.whitelisted();
            case "operators" -> summary.op();
            default -> true;
        };
    }

    private PlayerSummary toSummary(PlayerRow row, Snapshot current) {
        OnlinePlayer online = current.online().get(row.uuid());
        boolean isOnline = online != null;
        long playtime = row.playtimeSeconds() + (isOnline ? pendingSeconds(row.uuid()) : 0);
        String name = row.name();
        if ((name == null || name.isBlank() || "Unknown".equals(name)) && online != null) {
            name = online.name();
        }
        return new PlayerSummary(
                row.uuid(),
                name,
                isOnline,
                current.operators().containsKey(row.uuid()),
                current.whitelisted().containsKey(row.uuid()),
                current.banned().containsKey(row.uuid()),
                isOnline ? online.ping() : null,
                row.firstSeen(),
                row.lastSeen(),
                Math.max(0, playtime)
        );
    }

    private long pendingSeconds(String uuid) {
        Long since = lastAccountedAt.get(uuid);
        if (since == null) {
            return 0;
        }
        return Math.max(0, (System.currentTimeMillis() - since) / 1000);
    }

    private List<PlayerRow> loadAllRows() {
        return database.with(connection -> {
            List<PlayerRow> rows = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT uuid, name, first_seen, last_seen, playtime_seconds FROM players ORDER BY name COLLATE NOCASE");
                 ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    rows.add(mapRow(result));
                }
            }
            return rows;
        });
    }

    private PlayerRow findRow(String uuid) {
        return database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT uuid, name, first_seen, last_seen, playtime_seconds FROM players WHERE uuid = ?")) {
                statement.setString(1, uuid);
                try (ResultSet result = statement.executeQuery()) {
                    return result.next() ? mapRow(result) : null;
                }
            }
        });
    }

    private static PlayerRow mapRow(ResultSet result) throws java.sql.SQLException {
        return new PlayerRow(
                result.getString("uuid"),
                result.getString("name"),
                result.getLong("first_seen"),
                result.getLong("last_seen"),
                result.getLong("playtime_seconds")
        );
    }

    private void enqueue(String label, Runnable task) {
        try {
            executor.submit(() -> {
                try {
                    task.run();
                } catch (RuntimeException e) {
                    logger.log(Level.WARNING, "Player directory task failed (" + label + ")", e);
                }
            });
        } catch (RejectedExecutionException ignored) {
            // Plugin is shutting down.
        }
    }

    public record PlaytimeDay(String day, long seconds) {
    }

    /**
     * Daily playtime for the last {@code days} days (clamped 1-365), derived
     * from recorded join/leave sessions. A session is attributed to the day
     * it started and its duration is clipped to "now" for open sessions —
     * an approximation good enough for trends, documented as such.
     */
    public List<PlaytimeDay> playtimeHistory(String rawUuid, int days) {
        int safeDays = Math.max(1, Math.min(days, 365));
        java.time.LocalDate today = java.time.LocalDate.now();
        java.time.LocalDate start = today.minusDays(safeDays - 1L);
        long startMillis = start.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        long now = System.currentTimeMillis();

        java.util.Map<java.time.LocalDate, Long> perDay = new java.util.TreeMap<>();
        if (isUuid(rawUuid)) {
            String uuid = rawUuid.toLowerCase(Locale.ROOT);
            database.with(connection -> {
                try (PreparedStatement statement = connection.prepareStatement("""
                        SELECT joined_at, COALESCE(left_at, last_heartbeat) AS end_at
                        FROM player_sessions
                        WHERE player_uuid = ? AND joined_at >= ?
                        ORDER BY joined_at ASC
                        """)) {
                    statement.setString(1, uuid);
                    statement.setLong(2, startMillis);
                    try (ResultSet result = statement.executeQuery()) {
                        while (result.next()) {
                            long joined = result.getLong("joined_at");
                            long end = Math.min(result.getLong("end_at"), now);
                            long seconds = Math.max(0, (end - joined) / 1000);
                            if (seconds == 0) {
                                continue;
                            }
                            java.time.LocalDate day = java.time.Instant.ofEpochMilli(joined)
                                    .atZone(ZoneId.systemDefault()).toLocalDate();
                            if (day.isBefore(start)) {
                                continue;
                            }
                            perDay.merge(day, seconds, Long::sum);
                        }
                    }
                }
                return null;
            });
        }

        List<PlaytimeDay> history = new ArrayList<>(safeDays);
        for (int offset = 0; offset < safeDays; offset++) {
            java.time.LocalDate day = start.plusDays(offset);
            history.add(new PlaytimeDay(day.toString(), perDay.getOrDefault(day, 0L)));
        }
        return history;
    }

    public static boolean isUuid(String value) {
        if (value == null || value.length() != 36) {
            return false;
        }
        try {
            return UUID.fromString(value).toString().equalsIgnoreCase(value);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
