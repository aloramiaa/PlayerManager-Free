package dev.aloramia.playermanager.auth;

import dev.aloramia.playermanager.db.Database;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

public final class SetupService {

    private static final char[] ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();
    private static final int CODE_LENGTH = 10;

    private final Database database;
    private final SecureRandom random = new SecureRandom();
    private volatile String activeCode;

    public SetupService(Database database) {
        this.database = database;
    }

    public boolean needsSetup() {
        return database.with(connection -> {
            try (var statement = connection.createStatement();
                 var result = statement.executeQuery("SELECT COUNT(*) FROM accounts")) {
                return result.next() && result.getLong(1) == 0;
            }
        });
    }

    public synchronized String prepareCode() {
        if (!needsSetup()) {
            activeCode = null;
            return null;
        }
        if (activeCode == null) {
            StringBuilder code = new StringBuilder(CODE_LENGTH + 1);
            for (int i = 0; i < CODE_LENGTH; i++) {
                if (i == 5) {
                    code.append('-');
                }
                code.append(ALPHABET[random.nextInt(ALPHABET.length)]);
            }
            activeCode = code.toString();
        }
        return activeCode;
    }

    public synchronized boolean verifyCode(String input) {
        if (activeCode == null || input == null) {
            return false;
        }
        String normalizedInput = normalize(input);
        String normalizedActive = normalize(activeCode);
        return !normalizedInput.isEmpty() && MessageDigest.isEqual(
                normalizedInput.getBytes(StandardCharsets.UTF_8),
                normalizedActive.getBytes(StandardCharsets.UTF_8));
    }

    public synchronized void invalidate() {
        activeCode = null;
    }

    private static String normalize(String value) {
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = Character.toUpperCase(value.charAt(i));
            if ((c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')) {
                out.append(c);
            }
        }
        return out.toString();
    }
}
