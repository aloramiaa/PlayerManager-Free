package dev.aloramia.playermanager.auth;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PasswordHasherTest {

    private final PasswordHasher hasher = new PasswordHasher(1_000);

    @Test
    void hashesAndVerifiesPasswords() {
        String hash = hasher.hash("correct horse battery staple");

        assertTrue(hash.startsWith("pbkdf2_sha256$1000$"));
        assertTrue(hasher.verify("correct horse battery staple", hash));
        assertFalse(hasher.verify("wrong password", hash));
        assertFalse(hasher.verify("", hash));
    }

    @Test
    void usesUniqueSaltsForTheSamePassword() {
        String first = hasher.hash("same password");
        String second = hasher.hash("same password");

        assertNotEquals(first, second);
        assertTrue(hasher.verify("same password", first));
        assertTrue(hasher.verify("same password", second));
    }

    @Test
    void rejectsMalformedHashes() {
        assertFalse(hasher.verify("password", null));
        assertFalse(hasher.verify("password", ""));
        assertFalse(hasher.verify("password", "plain-text"));
        assertFalse(hasher.verify("password", "pbkdf2_sha256$abc$c2FsdA==$a2V5"));
        assertFalse(hasher.verify("password", "pbkdf2_sha256$1000$not-base64$not-base64"));
        assertFalse(hasher.verify(null, hasher.hash("password")));
        assertThrows(IllegalArgumentException.class, () -> hasher.hash(null));
    }

    @Test
    void verifiesHashesWithADifferentIterationCount() {
        String legacy = new PasswordHasher(500).hash("legacy password");

        assertTrue(hasher.verify("legacy password", legacy));
        assertFalse(hasher.verify("legacy password!", legacy));
    }
}
