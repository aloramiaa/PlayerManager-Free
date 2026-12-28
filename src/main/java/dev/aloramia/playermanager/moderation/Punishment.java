package dev.aloramia.playermanager.moderation;

public record Punishment(
        long id,
        PunishmentType type,
        String targetUuid,
        String targetName,
        String reason,
        Long staffAccountId,
        String staffName,
        long createdAt,
        Long expiresAt,
        Long revokedAt,
        String revokedBy
) {

    public enum State {
        ACTIVE,
        EXPIRED,
        REVOKED
    }

    public State state(long now) {
        if (revokedAt != null) {
            return State.REVOKED;
        }
        if (expiresAt != null && expiresAt <= now) {
            return State.EXPIRED;
        }
        return State.ACTIVE;
    }

    public boolean isActive(long now) {
        return state(now) == State.ACTIVE;
    }

    public boolean blocksJoin(long now) {
        return type.blocksJoin() && isActive(now);
    }

    public boolean blocksChat(long now) {
        return type == PunishmentType.MUTE && isActive(now);
    }
}