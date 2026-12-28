package dev.aloramia.playermanager.moderation;

import dev.aloramia.playermanager.web.ApiException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ModerationRulesTest {

    @Test
    void collapsesWhitespaceInReasons() {
        assertEquals("griefing at spawn", ModerationRules.reason("  griefing\tat\n spawn  ", true));
        assertEquals("", ModerationRules.reason("   ", false));
        assertEquals("", ModerationRules.reason(null, false));
    }

    @Test
    void requiredReasonsCannotBeEmpty() {
        ApiException empty = assertThrows(ApiException.class, () -> ModerationRules.reason("", true));
        assertEquals(400, empty.status());
        ApiException missing = assertThrows(ApiException.class, () -> ModerationRules.reason(null, true));
        assertEquals(400, missing.status());
    }

    @Test
    void reasonsHaveALengthLimit() {
        String tooLong = "x".repeat(ModerationRules.MAX_REASON_LENGTH + 1);
        ApiException error = assertThrows(ApiException.class, () -> ModerationRules.reason(tooLong, true));
        assertEquals(400, error.status());

        String exact = "x".repeat(ModerationRules.MAX_REASON_LENGTH);
        assertEquals(exact, ModerationRules.reason(exact, true));
    }

    @Test
    void notesMustHaveContentAndALimit() {
        assertEquals("watch this player", ModerationRules.noteBody("  watch this player \n"));
        assertThrows(ApiException.class, () -> ModerationRules.noteBody("   "));
        assertThrows(ApiException.class, () -> ModerationRules.noteBody(null));
        assertThrows(ApiException.class, () -> ModerationRules.noteBody("x".repeat(ModerationRules.MAX_NOTE_LENGTH + 1)));
    }

    @Test
    void durationsBecomeExpiryTimestamps() {
        long now = 1_000_000L;
        assertNull(ModerationRules.expiresAt(null, now));
        assertEquals(now + 60_000L, ModerationRules.expiresAt(1, now));
        assertEquals(now + 60 * 60_000L, ModerationRules.expiresAt(60, now));
        assertEquals(now + 525_600 * 60_000L, ModerationRules.expiresAt(ModerationRules.MAX_DURATION_MINUTES, now));
    }

    @Test
    void durationsAreBounded() {
        assertThrows(ApiException.class, () -> ModerationRules.expiresAt(0, 1L));
        assertThrows(ApiException.class, () -> ModerationRules.expiresAt(-5, 1L));
        assertThrows(ApiException.class, () -> ModerationRules.expiresAt(ModerationRules.MAX_DURATION_MINUTES + 1, 1L));
    }
}