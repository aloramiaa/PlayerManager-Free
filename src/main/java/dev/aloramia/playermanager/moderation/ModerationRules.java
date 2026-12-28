package dev.aloramia.playermanager.moderation;

import dev.aloramia.playermanager.web.ApiException;

/**
 * Input validation shared by every moderation action. Kept free of server and
 * database access so the rules can be tested directly.
 */
public final class ModerationRules {

    public static final int MAX_REASON_LENGTH = 250;
    public static final int MAX_NOTE_LENGTH = 2000;
    public static final int MIN_DURATION_MINUTES = 1;
    public static final int MAX_DURATION_MINUTES = 525_600;

    private ModerationRules() {
    }

    /**
     * Collapses whitespace and trims. Returns an empty string when the reason
     * is optional and missing, and rejects empty or oversized required reasons.
     */
    public static String reason(String raw, boolean required) {
        String cleaned = raw == null ? "" : raw.replaceAll("\\s+", " ").trim();
        if (cleaned.isEmpty()) {
            if (required) {
                throw ApiException.badRequest("A reason is required.");
            }
            return "";
        }
        if (cleaned.length() > MAX_REASON_LENGTH) {
            throw ApiException.badRequest("The reason must be " + MAX_REASON_LENGTH + " characters or fewer.");
        }
        return cleaned;
    }

    public static String noteBody(String raw) {
        String cleaned = raw == null ? "" : raw.trim();
        if (cleaned.isEmpty()) {
            throw ApiException.badRequest("A note cannot be empty.");
        }
        if (cleaned.length() > MAX_NOTE_LENGTH) {
            throw ApiException.badRequest("A note must be " + MAX_NOTE_LENGTH + " characters or fewer.");
        }
        return cleaned;
    }

    /**
     * Returns the expiry in epoch milliseconds, or null for a permanent
     * punishment when no duration was given.
     */
    public static Long expiresAt(Integer durationMinutes, long now) {
        if (durationMinutes == null) {
            return null;
        }
        if (durationMinutes < MIN_DURATION_MINUTES || durationMinutes > MAX_DURATION_MINUTES) {
            throw ApiException.badRequest("Duration must be between " + MIN_DURATION_MINUTES
                    + " minute(s) and " + MAX_DURATION_MINUTES + " minute(s) (1 year).");
        }
        return now + durationMinutes * 60_000L;
    }
}