/** Explorer measurements must reach both exact and approximate benchmark rows. */
package dev.samhb.interleave.report;

import dev.samhb.interleave.bugs.BenchmarkProgram;
import dev.samhb.interleave.testsupport.TestPrograms;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BenchmarkMeasurementTest {
    /** Each store starts fresh. Heap usage grows from 300 to 650, then from 600 to 800. */
    @Test void independentMeasurements() {
        var clock = new ArrayDeque<>(List.of(10L, 17L, 30L, 43L));
        var total = new ArrayDeque<>(List.of(1000L, 1200L, 1400L, 900L));
        var free = new ArrayDeque<>(List.of(700L, 550L, 800L, 100L));
        var events = new ArrayList<String>();
        var measurements = new BenchmarkHarness.Measurements(clock::remove, () -> events.add("collect"),
            () -> { events.add("read"); return total.remove(); },
            () -> { events.add("read"); return free.remove(); });
        var harness = new BenchmarkHarness(1024, 2, null, Set.of("DFS"), 0, false, false, measurements);
        var program = new BenchmarkProgram("flags", TestPrograms.independentFlags());
        var rows = assertDoesNotThrow(() -> harness.runProgram(program));
        // Each search requests collection before both pairs of total/free readings.
        assertEquals(List.of("collect", "read", "read", "read", "read",
            "collect", "read", "read", "read", "read"), events);
        assertEquals(2, rows.size());
        assertEquals(StoreType.EXACT, rows.getFirst().storeType());
        assertEquals(7, rows.getFirst().wallTimeMs());
        assertEquals(350, rows.getFirst().heapDeltaBytes());
        assertEquals(StoreType.BITSTATE, rows.getLast().storeType());
        assertEquals(13, rows.getLast().wallTimeMs());
        assertEquals(200, rows.getLast().heapDeltaBytes());
    }

    /** Reclaimed heap is reported as zero even when committed capacity also changes. */
    @Test void reclaimedHeap() {
        var total = new ArrayDeque<>(List.of(1400L, 900L));
        var free = new ArrayDeque<>(List.of(800L, 700L));
        var measurements = new BenchmarkHarness.Measurements(() -> 0L, () -> {}, total::remove, free::remove);
        var harness = new BenchmarkHarness(128, 2, Set.of(StoreType.EXACT), Set.of("DFS"), 0, false, false, measurements);
        var program = new BenchmarkProgram("flags", TestPrograms.independentFlags());
        assertEquals(0, harness.runProgram(program).getFirst().heapDeltaBytes());
    }
}
