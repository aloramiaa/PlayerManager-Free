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
        Long lastLoginAt,
        List<String> permissions
) {

    public boolean isOwner() {
        return "owner".equalsIgnoreCase(role);
    }

    public List<String> permissions() {
        return permissions == null ? (isOwner() ? List.of("*") : List.of()) : permissions;
    }

    public Account withPermissions(List<String> rolePermissions) {
        return new Account(id, username, displayName, passwordHash, role, disabled, createdAt, lastLoginAt, rolePermissions);
    }
}
