package dev.aloramia.playermanager.compat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MathCompatTest {

    @Test
    void clampsIntraBounds() {
        assertEquals(5, MathCompat.clamp(5, 0, 10));
        assertEquals(0, MathCompat.clamp(-3, 0, 10));
        assertEquals(10, MathCompat.clamp(99, 0, 10));
    }

    @Test
    void clampsDoubles() {
        assertEquals(0.5, MathCompat.clamp(0.5, 0.0, 1.0), 1e-9);
        assertEquals(0.0, MathCompat.clamp(-1.0, 0.0, 1.0), 1e-9);
        assertEquals(1.0, MathCompat.clamp(2.0, 0.0, 1.0), 1e-9);
    }
}
