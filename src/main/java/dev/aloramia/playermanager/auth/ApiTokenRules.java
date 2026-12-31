package dev.aloramia.playermanager.auth;

import dev.aloramia.playermanager.web.ApiException;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure validation for API tokens: names, permission scopes, expiry and the
 * subset rule (a token can never out-rank the account that created it).
 */
public final class ApiTokenRules {

    public static final int MAX_NAME_LENGTH = 64;
    public static final int MAX_EXPIRY_DAYS = 365;
    public static final String TOKEN_PREFIX = "pmf_";
    public static final int TOKEN_RANDOM_BYTES = 30;

    private ApiTokenRules() {
    }

    public static String validateName(String raw) {
        String name = raw == null ? "" : raw.trim();
        if (name.isEmpty() || name.length() > MAX_NAME_LENGTH) {
            throw ApiException.badRequest("Token name must be 1-" + MAX_NAME_LENGTH + " characters.");
        }
        return name;
    }

    /**
     * Validates the requested scope list and enforces the subset rule against
     * the creator's permissions. The owner's "*" may only be copied by the
     * owner themself.
     */
    public static List<String> validateScopes(List<String> requested, List<String> creatorPermissions) {
        if (requested == null || requested.isEmpty()) {
            throw ApiException.badRequest("Choose at least one permission for the token.");
        }
        List<String> creator = creatorPermissions == null ? List.of() : creatorPermissions;
        boolean creatorWildcard = creator.contains("*");
        List<String> safe = new ArrayList<>();
        for (String raw : requested) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String trimmed = raw.trim();
            if (!trimmed.startsWith("playermanager.") && !trimmed.equals("*")) {
                throw ApiException.badRequest("Permission '" + trimmed + "' must start with 'playermanager.' or be '*'.");
            }
            if (!trimmed.matches("[A-Za-z0-9_*.-]+")) {
                throw ApiException.badRequest("Permission '" + trimmed + "' contains invalid characters.");
            }
            if (trimmed.equals("*") && !creatorWildcard) {
                throw ApiException.badRequest("Only the owner can issue a wildcard token.");
            }
            if (!creatorWildcard && !creator.contains(trimmed)) {
                throw ApiException.badRequest("A token cannot grant more than its creator holds — '" + trimmed + "' is not in your permissions.");
            }
            safe.add(trimmed);
        }
        if (safe.isEmpty()) {
            throw ApiException.badRequest("Choose at least one permission for the token.");
        }
        return List.copyOf(safe);
    }

    /** 0 (or null) means "never expires"; anything else is 1-365 days. */
    public static Integer validateExpiryDays(Integer raw) {
        if (raw == null || raw <= 0) {
            return null;
        }
        if (raw > MAX_EXPIRY_DAYS) {
            throw ApiException.badRequest("Token expiry must be at most " + MAX_EXPIRY_DAYS + " days.");
        }
        return raw;
    }
}