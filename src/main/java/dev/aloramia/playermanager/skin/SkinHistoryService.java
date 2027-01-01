package dev.aloramia.playermanager.skin;

import dev.aloramia.playermanager.db.Database;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Tracks the skin a player has worn over time (the "real tracking skin"
 * history). A new row is inserted whenever the texture changes; otherwise
 * the newest row's {@code last_seen_at} is bumped. History is best-effort:
 * a database failure never breaks skin rendering.
 */
public final class SkinHistoryService {

    /** One recorded skin, newest first from {@link #list(String)}. */
    public record SkinHistoryEntry(long id, String model, String source,
                                   long firstSeenAt, long lastSeenAt, boolean current) {
    }

    private static final int MAX_ENTRIES = 100;

    private final Database database;
    private final boolean enabled;
    private final Logger logger;

    public SkinHistoryService(Database database, boolean enabled, Logger logger) {
        this.database = database;
        this.enabled = enabled;
        this.logger = logger;
    }

    public boolean enabled() {
        return enabled;
    }

    /** Records the skin currently in use; inserts a row only when the texture changed. */
    public void record(String uuid, String textureUrl, String model, String source) {
        if (!enabled || textureUrl == null || textureUrl.isBlank()) {
            return;
        }
        long now = System.currentTimeMillis();
        String hash = sha256(textureUrl);
        try {
            database.transaction(connection -> {
                long latestId = -1;
                String latestHash = null;
                try (var statement = connection.prepareStatement(
                        "SELECT id, texture_hash FROM skin_history WHERE uuid = ? ORDER BY last_seen_at DESC, id DESC LIMIT 1")) {
                    statement.setString(1, uuid);
                    try (var result = statement.executeQuery()) {
                        if (result.next()) {
                            latestId = result.getLong(1);
                            latestHash = result.getString(2);
                        }
                    }
                }
                if (latestId >= 0 && hash.equals(latestHash)) {
                    try (var statement = connection.prepareStatement(
                            "UPDATE skin_history SET last_seen_at = ? WHERE id = ?")) {
                        statement.setLong(1, now);
                        statement.setLong(2, latestId);
                        statement.executeUpdate();
                    }
                    return;
                }
                try (var statement = connection.prepareStatement(
                        "INSERT INTO skin_history (uuid, texture_url, texture_hash, model, source, first_seen_at, last_seen_at)"
                                + " VALUES (?, ?, ?, ?, ?, ?, ?)")) {
                    statement.setString(1, uuid);
                    statement.setString(2, textureUrl);
                    statement.setString(3, hash);
                    statement.setString(4, model);
                    statement.setString(5, source);
                    statement.setLong(6, now);
                    statement.setLong(7, now);
                    statement.executeUpdate();
                }
            });
        } catch (RuntimeException failure) {
            logger.log(Level.FINE, "[PlayerManager-Free] Could not record skin history for " + uuid, failure);
        }
    }

    /** Newest-first history for a player (at most {@value #MAX_ENTRIES} entries). */
    public List<SkinHistoryEntry> list(String uuid) {
        if (!enabled) {
            return List.of();
        }
        try {
            return database.with(connection -> {
                List<SkinHistoryEntry> entries = new ArrayList<>();
                try (var statement = connection.prepareStatement(
                        "SELECT id, model, source, first_seen_at, last_seen_at FROM skin_history"
                                + " WHERE uuid = ? ORDER BY first_seen_at DESC, id DESC LIMIT ?")) {
                    statement.setString(1, uuid);
                    statement.setInt(2, MAX_ENTRIES);
                    try (var result = statement.executeQuery()) {
                        boolean first = true;
                        while (result.next()) {
                            entries.add(new SkinHistoryEntry(result.getLong(1), result.getString(2),
                                    result.getString(3), result.getLong(4), result.getLong(5), first));
                            first = false;
                        }
                    }
                }
                return entries;
            });
        } catch (RuntimeException failure) {
            logger.log(Level.FINE, "[PlayerManager-Free] Could not load skin history for " + uuid, failure);
            return List.of();
        }
    }

    /** Deletes entries last seen before the cutoff, keeping the newest entry per player. */
    public int pruneOlderThan(long cutoffMillis) {
        if (!enabled) {
            return 0;
        }
        try {
            return database.with(connection -> {
                try (var statement = connection.prepareStatement(
                        "DELETE FROM skin_history WHERE last_seen_at < ? AND id NOT IN ("
                                + "SELECT id FROM skin_history kept WHERE kept.uuid = skin_history.uuid"
                                + " ORDER BY last_seen_at DESC, id DESC LIMIT 1)")) {
                    statement.setLong(1, cutoffMillis);
                    return statement.executeUpdate();
                }
            });
        } catch (RuntimeException failure) {
            logger.log(Level.FINE, "[PlayerManager-Free] Could not prune skin history", failure);
            return 0;
        }
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required but unavailable", e);
        }
    }
}