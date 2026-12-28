package dev.aloramia.playermanager.auth;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RateLimiterTest {

    @Test
    void blocksAfterLimitAndIsolatesKeys() {
        RateLimiter limiter = new RateLimiter(3, Duration.ofMinutes(5));

        assertTrue(limiter.allow("a"));
        assertTrue(limiter.allow("a"));
        assertTrue(limiter.allow("a"));
        assertFalse(limiter.allow("a"));
        assertTrue(limiter.allow("b"));
    }

    @Test
    void resetClearsAttempts() {
        RateLimiter limiter = new RateLimiter(1, Duration.ofMinutes(5));

        assertTrue(limiter.allow("a"));
        assertFalse(limiter.allow("a"));
        limiter.reset("a");
        assertTrue(limiter.allow("a"));
    }

    @Test
    void windowExpiresOldAttempts() throws Exception {
        RateLimiter limiter = new RateLimiter(1, Duration.ofMillis(40));

        assertTrue(limiter.allow("a"));
        assertFalse(limiter.allow("a"));
        Thread.sleep(60);
        assertTrue(limiter.allow("a"));
    }

    @Test
    void pruneRemovesIdleKeys() throws Exception {
        RateLimiter limiter = new RateLimiter(1, Duration.ofMillis(30));

        assertTrue(limiter.allow("a"));
        Thread.sleep(50);
        limiter.prune();

        assertTrue(limiter.allow("a"));
    }
}
