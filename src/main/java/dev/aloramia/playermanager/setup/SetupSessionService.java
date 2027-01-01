package dev.aloramia.playermanager.setup;

import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Short-lived, in-memory authorization for the first-run wizard.
 *
 * <p>Before the owner account exists there is no session to authenticate
 * with, so the wizard is unlocked with the one-time setup code printed in
 * the server console. Each unlock issues an opaque random token (plus a CSRF
 * token) kept only in memory: restarting the server invalidates them, and
 * creating the owner account revokes them all. Tokens never touch the
 * database, the config file, or any log.</p>
 */
public final class SetupSessionService {

    public static final String COOKIE = "pm_setup";
    private static final long MAX_AGE_MILLIS = 12 * 60 * 60 * 1000L;

    private record Entry(String csrfToken, long issuedAt) {
    }

    private final SecureRandom random = new SecureRandom();
    private final Map<String, Entry> tokens = new ConcurrentHashMap<>();

    /** Issues a new setup token pair; old expired tokens are pruned lazily. */
    public Issued issue() {
        long now = System.currentTimeMillis();
        tokens.entrySet().removeIf(entry -> now - entry.getValue().issuedAt() > MAX_AGE_MILLIS);
        String token = randomHex();
        String csrf = randomHex();
        tokens.put(token, new Entry(csrf, now));
        return new Issued(token, csrf);
    }

    public boolean isValid(String token) {
        if (token == null) {
            return false;
        }
        Entry entry = tokens.get(token);
        if (entry == null) {
            return false;
        }
        if (System.currentTimeMillis() - entry.issuedAt() > MAX_AGE_MILLIS) {
            tokens.remove(token);
            return false;
        }
        return true;
    }

    /** The CSRF token bound to a setup token, or null when unknown. */
    public String csrfFor(String token) {
        Entry entry = token == null ? null : tokens.get(token);
        return entry == null ? null : entry.csrfToken();
    }

    /** Revokes every outstanding setup token (called when the owner is created). */
    public void revokeAll() {
        tokens.clear();
    }

    private String randomHex() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    public record Issued(String token, String csrfToken) {
    }
}