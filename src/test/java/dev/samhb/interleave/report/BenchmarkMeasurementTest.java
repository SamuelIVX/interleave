/** Explorer measurements must reach both exact and approximate benchmark rows. */
package dev.samhb.interleave.report;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.bugs.BenchmarkProgram;
import dev.samhb.interleave.testsupport.TestPrograms;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BenchmarkMeasurementTest {
    /** Each store starts fresh. Heap usage grows from 300 to 650, then from 600 to 800. */
    @Test
    void independentMeasurements() {
        var clock = new ArrayDeque<>(List.of(10L, 17L, 30L, 43L));
        var total = new ArrayDeque<>(List.of(1000L, 1200L, 1400L, 900L));
        var free = new ArrayDeque<>(List.of(700L, 550L, 800L, 100L));
        var events = new ArrayList<String>();
        var measurements = new BenchmarkHarness.Measurements(
                () -> {
                    events.add("clock");
                    return clock.remove();
                },
                () -> events.add("collect"),
                () -> {
                    events.add("total");
                    return total.remove();
                },
                () -> {
                    events.add("free");
                    return free.remove();
                });
        var harness = new BenchmarkHarness(1024, 2, null, Set.of("DFS"), 0, false, false, measurements);
        // DFS checks the root between paired clock reads. A violation proves each store ran the check.
        var program = new BenchmarkProgram("flags", TestPrograms.independentFlags(), "VIOLATION", (state, config) -> {
            assertEquals(1, clock.size() % 2, "DFS must run after the start reading and before the end reading");
            return false;
        });
        var rows = assertDoesNotThrow(() -> harness.runProgram(program));
        // Only exploration belongs inside the timed interval for each store.
        assertEquals(
                List.of(
                        "collect", "total", "free", "clock", "clock", "total", "free", "collect", "total", "free",
                        "clock", "clock", "total", "free"),
                events);
        assertEquals(2, rows.size());
        assertEquals(StoreType.EXACT, rows.getFirst().storeType());
        assertEquals("VIOLATION", rows.getFirst().verdict());
        assertEquals(7, rows.getFirst().wallTimeMs());
        assertEquals(350, rows.getFirst().heapDeltaBytes());
        assertEquals(StoreType.BITSTATE, rows.getLast().storeType());
        assertEquals("VIOLATION", rows.getLast().verdict());
        assertEquals(13, rows.getLast().wallTimeMs());
        assertEquals(200, rows.getLast().heapDeltaBytes());
    }

    /** Reclaimed heap and a backward clock adjustment both yield zero deltas. */
    @Test
    void reclaimedHeap() {
        var clock = new ArrayDeque<>(List.of(20L, 15L));
        var total = new ArrayDeque<>(List.of(1400L, 900L));
        var free = new ArrayDeque<>(List.of(800L, 700L));
        var measurements = new BenchmarkHarness.Measurements(clock::remove, () -> {}, total::remove, free::remove);
        var harness =
                new BenchmarkHarness(128, 2, Set.of(StoreType.EXACT), Set.of("DFS"), 0, false, false, measurements);
        var program = new BenchmarkProgram("flags", TestPrograms.independentFlags());
        var row = harness.runProgram(program).getFirst();
        assertEquals(0, row.heapDeltaBytes());
        assertEquals(0, row.wallTimeMs());
    }
}
