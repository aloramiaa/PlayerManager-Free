package dev.aloramia.playermanager.auth;

import java.util.List;

public record Account(
        long id,
        String username,
        String displayName,
        String passwordHash,
        String role,
        boolean disabled,
        long createdAt,
        Long lastLoginAt
) {

    public boolean isOwner() {
        return "owner".equalsIgnoreCase(role);
    }

    public List<String> permissions() {
        return isOwner() ? List.of("*") : List.of();
    }
}
