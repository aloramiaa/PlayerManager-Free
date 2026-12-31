package dev.aloramia.playermanager.actions;

import com.google.gson.GsonBuilder;
import dev.aloramia.playermanager.db.Database;
import dev.aloramia.playermanager.stats.StatsReader;
import dev.aloramia.playermanager.stats.StatsSnapshot;
import dev.aloramia.playermanager.web.ApiException;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.GZIPOutputStream;

/**
 * Captures a player's state into a compressed JSON snapshot before a wipe.
 * Snapshots are written to the plugin's backups/ directory and indexed in
 * SQLite so later stages can offer one-click undo.
 */
public final class PlayerBackupService {

    private static final GsonBuilder GSON = new GsonBuilder().serializeNulls();

    public record Backup(
            long id,
            String targetUuid,
            String targetName,
            String kind,
            String actorName,
            String fileName,
            String status,
            long createdAt
    ) {
    }

    private final Database database;
    private final Path directory;

    public PlayerBackupService(Database database, Path directory) {
        this.database = database;
        this.directory = directory;
    }

    public Backup createPlaceholder(String targetUuid, String targetName, String kind,
                                    String actorName, long now) {
        long id = database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO backups (target_uuid, target_name, kind, actor_name, status, created_at)
                    VALUES (?, ?, ?, ?, 'queued', ?)
                    """, PreparedStatement.RETURN_GENERATED_KEYS)) {
                statement.setString(1, targetUuid);
                statement.setString(2, targetName);
                statement.setString(3, kind);
                statement.setString(4, actorName);
                statement.setLong(5, now);
                statement.executeUpdate();
                try (ResultSet keys = statement.getGeneratedKeys()) {
                    return keys.next() ? keys.getLong(1) : -1L;
                }
            }
        });
        return new Backup(id, targetUuid, targetName, kind, actorName, null, "queued", now);
    }

    /**
     * Captures the player and attaches the snapshot to an existing queued
     * backup row. Must run on the Paper main thread.
     */
    public void attachSnapshot(long backupId, Player player) {
        Optional<Backup> found = find(backupId);
        if (found.isEmpty()) {
            throw ApiException.conflict("backup_missing", "The backup record for this action no longer exists.");
        }
        Backup backup = found.get();
        if (!"queued".equals(backup.status())) {
            throw ApiException.conflict("backup_not_queued", "That backup has already been written or cancelled.");
        }
        Map<String, Object> snapshot = capture(player);
        String fileName = backup.targetUuid() + "-" + backup.id() + ".json.gz";
        try {
            Files.createDirectories(directory);
            Path target = directory.resolve(fileName);
            try (OutputStream output = new GZIPOutputStream(Files.newOutputStream(target))) {
                output.write(GSON.create().toJson(snapshot).getBytes(StandardCharsets.UTF_8));
            }
            boolean updated = database.with(connection -> {
                try (PreparedStatement statement = connection.prepareStatement("""
                        UPDATE backups SET file_name = ?, status = 'ready'
                        WHERE id = ? AND status = 'queued'
                        """)) {
                    statement.setString(1, fileName);
                    statement.setLong(2, backupId);
                    return statement.executeUpdate() == 1;
                }
            });
            if (!updated) {
                throw ApiException.conflict("backup_not_queued", "That backup was cancelled before it could be written.");
            }
        } catch (IOException e) {
            markFailed(backupId);
            throw new ApiException(500, "backup_failed", "Could not write the player backup. Nothing was changed.");
        }
    }

    public long captureNow(Player player, String kind, String actorName, long now) {
        Backup placeholder = createPlaceholder(player.getUniqueId().toString(), player.getName(),
                kind, actorName, now);
        attachSnapshot(placeholder.id(), player);
        return placeholder.id();
    }

    public boolean cancel(long id) {
        return database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "UPDATE backups SET status = 'cancelled' WHERE id = ? AND status = 'queued'")) {
                statement.setLong(1, id);
                return statement.executeUpdate() == 1;
            }
        });
    }

    public void markFailed(long id) {
        database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "UPDATE backups SET status = 'failed' WHERE id = ? AND status = 'queued'")) {
                statement.setLong(1, id);
                return statement.executeUpdate();
            }
        });
    }

    public Optional<Backup> find(long id) {
        return database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement("SELECT * FROM backups WHERE id = ?")) {
                statement.setLong(1, id);
                try (ResultSet result = statement.executeQuery()) {
                    return result.next() ? Optional.of(mapRow(result)) : Optional.empty();
                }
            }
        });
    }

    public List<Backup> listByTarget(String targetUuid) {
        return database.with(connection -> {
            List<Backup> backups = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT * FROM backups WHERE target_uuid = ? ORDER BY created_at DESC, id DESC")) {
                statement.setString(1, targetUuid);
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        backups.add(mapRow(result));
                    }
                }
            }
            return backups;
        });
    }

    public Path pathOf(Backup backup) {
        if (backup.fileName() == null) {
            return null;
        }
        // Never let a stored filename escape the backups directory.
        Path root = directory.toAbsolutePath().normalize();
        Path resolved = root.resolve(backup.fileName()).normalize();
        return resolved.startsWith(root) ? resolved : null;
    }

    /**
     * Reads and parses a backup snapshot. Throws a clean API error when the
     * row has no file, the file is gone or the JSON is unreadable — callers
     * never have to deal with raw IO here.
     */
    public com.google.gson.JsonElement readSnapshot(Backup backup) {
        Path file = pathOf(backup);
        if (file == null || !Files.isRegularFile(file)) {
            throw ApiException.notFound("The backup file is no longer on disk.");
        }
        try (java.io.Reader reader = new java.io.BufferedReader(
                new java.io.InputStreamReader(
                        new java.util.zip.GZIPInputStream(Files.newInputStream(file)), StandardCharsets.UTF_8))) {
            com.google.gson.JsonElement root = com.google.gson.JsonParser.parseReader(reader);
            if (!root.isJsonObject()) {
                throw ApiException.conflict("backup_invalid", "That backup file is not a valid snapshot.");
            }
            return root;
        } catch (java.util.zip.ZipException e) {
            throw ApiException.conflict("backup_invalid", "That backup file is not a valid snapshot archive.");
        } catch (IOException | com.google.gson.JsonParseException e) {
            throw ApiException.conflict("backup_invalid", "That backup file could not be read.");
        }
    }

    /**
     * Deletes backup rows (and their files) created before the cutoff.
     * Returns how many were removed. Used by the retention setting.
     */
    public int pruneOlderThan(long cutoffMillis) {
        List<Backup> old = database.with(connection -> {
            List<Backup> rows = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT * FROM backups WHERE created_at < ? ORDER BY id")) {
                statement.setLong(1, cutoffMillis);
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        rows.add(mapRow(result));
                    }
                }
            }
            return rows;
        });
        for (Backup backup : old) {
            Path file = pathOf(backup);
            if (file != null) {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException ignored) {
                    // The row is removed either way; a stale file is harmless.
                }
            }
        }
        if (old.isEmpty()) {
            return 0;
        }
        database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "DELETE FROM backups WHERE created_at < ?")) {
                statement.setLong(1, cutoffMillis);
                return statement.executeUpdate();
            }
        });
        return old.size();
    }

    private static Map<String, Object> capture(Player player) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("version", 2);
        snapshot.put("capturedAt", System.currentTimeMillis());
        snapshot.put("uuid", player.getUniqueId().toString());
        snapshot.put("name", player.getName());
        snapshot.put("gameMode", player.getGameMode().name());

        Location location = player.getLocation();
        Map<String, Object> position = new LinkedHashMap<>();
        position.put("world", location.getWorld() == null ? null : location.getWorld().getName());
        position.put("x", location.getX());
        position.put("y", location.getY());
        position.put("z", location.getZ());
        position.put("yaw", location.getYaw());
        position.put("pitch", location.getPitch());
        snapshot.put("location", position);

        AttributeInstance maxHealthAttribute = player.getAttribute(Attribute.MAX_HEALTH);
        Map<String, Object> vitals = new LinkedHashMap<>();
        vitals.put("health", player.getHealth());
        vitals.put("maxHealth", maxHealthAttribute == null ? 20.0 : maxHealthAttribute.getValue());
        vitals.put("food", player.getFoodLevel());
        vitals.put("saturation", player.getSaturation());
        vitals.put("exhaustion", player.getExhaustion());
        vitals.put("xpLevel", player.getLevel());
        vitals.put("xpProgress", player.getExp());
        vitals.put("xpTotal", player.getTotalExperience());
        vitals.put("fireTicks", player.getFireTicks());
        snapshot.put("vitals", vitals);

        snapshot.put("inventory", encodeItems(player.getInventory().getContents()));
        snapshot.put("enderChest", encodeItems(player.getEnderChest().getContents()));

        List<Map<String, Object>> effects = new ArrayList<>();
        for (PotionEffect effect : player.getActivePotionEffects()) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("effect", effect.getType().getKey().toString());
            entry.put("duration", effect.getDuration());
            entry.put("amplifier", effect.getAmplifier());
            entry.put("ambient", effect.isAmbient());
            entry.put("particles", effect.hasParticles());
            entry.put("icon", effect.hasIcon());
            effects.add(entry);
        }
        snapshot.put("effects", effects);

        StatsSnapshot stats = StatsReader.read(player, System.currentTimeMillis());
        Map<String, Object> statsMap = new LinkedHashMap<>();
        statsMap.put("world", stats.world());
        statsMap.put("x", stats.x());
        statsMap.put("y", stats.y());
        statsMap.put("z", stats.z());
        statsMap.put("yaw", stats.yaw());
        statsMap.put("pitch", stats.pitch());
        statsMap.put("spawnWorld", stats.spawnWorld());
        statsMap.put("spawnX", stats.spawnX());
        statsMap.put("spawnY", stats.spawnY());
        statsMap.put("spawnZ", stats.spawnZ());
        statsMap.put("kills", stats.kills());
        statsMap.put("deaths", stats.deaths());
        statsMap.put("mobKills", stats.mobKills());
        statsMap.put("blocksMined", stats.blocksMined());
        statsMap.put("distanceCm", stats.distanceCm());
        statsMap.put("itemsUsed", stats.itemsUsed());
        statsMap.put("itemsPickedUp", stats.itemsPickedUp());
        statsMap.put("advancementsCompleted", stats.advancementsCompleted());
        statsMap.put("advancementsTotal", stats.advancementsTotal());
        snapshot.put("stats", statsMap);

        List<Map<String, Object>> advancements = new ArrayList<>();
        for (StatsSnapshot.AdvancementEntry entry : stats.advancements()) {
            Map<String, Object> advancement = new LinkedHashMap<>();
            advancement.put("key", entry.key());
            advancement.put("title", entry.title());
            advancement.put("description", entry.description());
            advancement.put("icon", entry.icon());
            advancement.put("frame", entry.frame());
            advancements.add(advancement);
        }
        snapshot.put("advancements", advancements);
        return snapshot;
    }

    private static List<String> encodeItems(ItemStack[] contents) {
        List<String> encoded = new ArrayList<>(contents.length);
        for (ItemStack item : contents) {
            if (item == null || item.getType().isAir()) {
                encoded.add("");
            } else {
                encoded.add(Base64.getEncoder().encodeToString(item.serializeAsBytes()));
            }
        }
        return encoded;
    }

    private static Backup mapRow(ResultSet result) throws SQLException {
        return new Backup(
                result.getLong("id"),
                result.getString("target_uuid"),
                result.getString("target_name"),
                result.getString("kind"),
                result.getString("actor_name"),
                result.getString("file_name"),
                result.getString("status"),
                result.getLong("created_at")
        );
    }
}
