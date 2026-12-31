package dev.aloramia.playermanager.compat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PotionCompatTest {

    @Test
    void mapsModernEnumNamesToLegacyKeys() {
        assertEquals("swiftness", PotionCompat.legacyKey("SPEED"));
        assertEquals("leaping", PotionCompat.legacyKey("JUMP"));
        assertEquals("healing", PotionCompat.legacyKey("INSTANT_HEAL"));
        assertEquals("harming", PotionCompat.legacyKey("INSTANT_DAMAGE"));
        assertEquals("regeneration", PotionCompat.legacyKey("REGEN"));
        assertEquals("night_vision", PotionCompat.legacyKey("NIGHT_VISION"));
    }

    @Test
    void stripsVariantPrefixesFromModernEnumNames() {
        assertEquals("long_swiftness", PotionCompat.legacyKey("LONG_SWIFTNESS"));
        assertEquals("strong_leaping", PotionCompat.legacyKey("STRONG_LEAPING"));
        assertEquals("long_night_vision", PotionCompat.legacyKey("LONG_NIGHT_VISION"));
    }

    @Test
    void fallsBackToLowerCaseForUnknownNames() {
        assertEquals("some_custom_effect", PotionCompat.legacyKey("SOME_CUSTOM_EFFECT"));
        assertEquals("", PotionCompat.legacyKey(null));
    }
}
