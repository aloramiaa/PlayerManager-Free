package dev.aloramia.playermanager.moderation;

import dev.aloramia.playermanager.db.Database;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Last IP address seen for each player, recorded on join. IP bans match a
 * connecting address against this table instead of the server ban list, so
 * they only affect the address this plugin actually observed.
 */
public final class PlayerIpRepository {

    private final Database database;

    public PlayerIpRepository(Database database) {
        this.database = database;
    }

    public void remember(String playerUuid, String ip, long now) {
        if (playerUuid == null || ip == null || ip.isBlank()) {
            return;
        }
        database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO player_ips (player_uuid, ip, updated_at) VALUES (?, ?, ?)
                    ON CONFLICT(player_uuid) DO UPDATE SET
                        ip = excluded.ip,
                        updated_at = excluded.updated_at
                    WHERE excluded.updated_at > player_ips.updated_at
                    """)) {
                statement.setString(1, playerUuid);
                statement.setString(2, ip);
                statement.setLong(3, now);
                return statement.executeUpdate();
            }
        });
    }

    public Optional<String> findIp(String playerUuid) {
        return database.with(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT ip FROM player_ips WHERE player_uuid = ?")) {
                statement.setString(1, playerUuid);
                try (ResultSet result = statement.executeQuery()) {
                    return result.next() ? Optional.ofNullable(result.getString(1)) : Optional.empty();
                }
            }
        });
    }

    public List<String> findUuidsByIp(String ip) {
        return database.with(connection -> {
            List<String> uuids = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT player_uuid FROM player_ips WHERE ip = ?")) {
                statement.setString(1, ip);
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        uuids.add(result.getString(1));
                    }
                }
            }
            return uuids;
        });
    }
}