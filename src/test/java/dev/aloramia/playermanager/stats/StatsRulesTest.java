package dev.aloramia.playermanager.stats;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StatsRulesTest {

    @Test
    void exposesTheExpectedMetrics() {
        assertEquals(9, StatsRules.METRICS.size());
        assertEquals("kills", StatsRules.DEFAULT_METRIC);
        assertEquals("kills", StatsRules.metric(null).id());
        assertEquals("kills", StatsRules.metric("  ").id());
        assertEquals("mob_kills", StatsRules.metric(" MOB_KILLS ").id());
        assertEquals("kd", StatsRules.metric("kd").id());
        assertNull(StatsRules.metric("not_a_metric"));
        assertTrue(StatsRules.METRICS.stream().anyMatch(metric -> metric.id().equals("distance") && metric.kind().equals("distance")));
    }

    @Test
    void calculatesKdAndValues() {
        StatsRules.Values values = new StatsRules.Values(10, 4, 20, 12_345, 300, 40, 50, 6);
        assertEquals(2.5, values.kd());
        assertEquals(10.0, values.value("kills"));
        assertEquals(2.5, values.value("kd"));
        assertEquals(20.0, values.value("mob_kills"));
        assertEquals(4.0, values.value("deaths"));
        assertEquals(300.0, values.value("blocks_mined"));
        assertEquals(123.45, values.value("distance"));
        assertEquals(40.0, values.value("items_used"));
        assertEquals(50.0, values.value("items_picked_up"));
        assertEquals(6.0, values.value("advancements"));
        assertThrows(IllegalArgumentException.class, () -> values.value("unknown"));

        assertEquals(5.0, new StatsRules.Values(5, 0, 0, 0, 0, 0, 0, 0).kd());
        assertEquals(0.0, new StatsRules.Values(0, 0, 0, 0, 0, 0, 0, 0).kd());
        assertEquals(2.35, StatsRules.roundKd(2.3456));
        assertEquals(0.0, StatsRules.roundKd(Double.NaN));
    }

    @Test
    void ranksCandidatesWithTieBreakersAndFiltersZeroes() {
        StatsRules.Candidate alice = candidate("11111111-1111-1111-1111-111111111111", "Alice", 5, 1);
        StatsRules.Candidate bob = candidate("22222222-2222-2222-2222-222222222222", "Bob", 5, 2);
        StatsRules.Candidate carol = candidate("33333333-3333-3333-3333-333333333333", "carol", 8, 2);
        StatsRules.Candidate dave = candidate("44444444-4444-4444-4444-444444444444", "Dave", 0, 3);
        StatsRules.Candidate duplicate = candidate("11111111-1111-1111-1111-111111111111", "Alice clone", 99, 0);

        List<StatsRules.Candidate> byKills = StatsRules.rank("kills", List.of(bob, alice, carol, dave, duplicate), 10);
        assertEquals(List.of("carol", "Alice", "Bob"), byKills.stream().map(StatsRules.Candidate::name).toList());

        List<StatsRules.Candidate> byKd = StatsRules.rank("kd", List.of(alice, bob, carol, dave), 10);
        assertEquals(List.of("Alice", "carol", "Bob"), byKd.stream().map(StatsRules.Candidate::name).toList());

        List<StatsRules.Candidate> limited = StatsRules.rank("kills", List.of(bob, alice, carol), 2);
        assertEquals(List.of("carol", "Alice"), limited.stream().map(StatsRules.Candidate::name).toList());

        List<StatsRules.Candidate> zeroOnly = StatsRules.rank("kills", List.of(candidate("5", "Zero", 0, 0)), 10);
        assertTrue(zeroOnly.isEmpty());
    }

    @Test
    void ranksByDistanceAndOtherMetrics() {
        StatsRules.Candidate shortWalk = new StatsRules.Candidate("a", "Short", false,
                new StatsRules.Values(1, 1, 1, 100, 10, 1, 1, 1));
        StatsRules.Candidate longWalk = new StatsRules.Candidate("b", "Long", false,
                new StatsRules.Values(1, 1, 1, 500, 10, 1, 1, 1));
        List<StatsRules.Candidate> byDistance = StatsRules.rank("distance", List.of(shortWalk, longWalk), 5);
        assertEquals("Long", byDistance.get(0).name());
        assertEquals(5.0, byDistance.get(0).values().value("distance"));

        assertThrows(IllegalArgumentException.class, () -> StatsRules.rank("unknown", List.of(), 5));
    }

    private static StatsRules.Candidate candidate(String uuid, String name, long kills, long deaths) {
        return new StatsRules.Candidate(uuid, name, false,
                new StatsRules.Values(kills, deaths, 0, 0, 0, 0, 0, 0));
    }
}
