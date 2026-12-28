package dev.aloramia.playermanager.auth;

public record Session(
        String tokenHash,
        String csrfToken,
        long accountId,
        long createdAt,
        long expiresAt,
        long lastSeenAt
) {
}
