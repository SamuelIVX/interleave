/** Direct contract tests for BenchmarkVerdicts precedence and CBS/bitstate distinction. */
package dev.samhb.interleave.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.samhb.interleave.search.DfsResult;
import dev.samhb.interleave.search.Trace;
import dev.samhb.interleave.search.TraceOutcome;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Verifies pure benchmark verdict and failure-trace classification rules. */
final class BenchmarkVerdictsTest {
    private static DfsResult resultWith(Trace... traces) {
        return new DfsResult(Map.of(), List.of(traces), 0L);
    }

    @Test
    void precedencePrefersViolationThenDeadlockThenIncompleteThenPass() {
        Trace completed = new Trace(List.of(), List.of(), TraceOutcome.COMPLETED);
        Trace incomplete = new Trace(List.of(), List.of(), TraceOutcome.INCOMPLETE);
        Trace deadlock = new Trace(List.of(), List.of(), TraceOutcome.DEADLOCK);
        Trace violation = new Trace(List.of(), List.of(), TraceOutcome.VIOLATION);

        assertEquals("PASS", BenchmarkVerdicts.actualVerdict(resultWith(completed)));
        assertEquals("INCOMPLETE", BenchmarkVerdicts.actualVerdict(resultWith(completed, incomplete)));
        assertEquals("DEADLOCK", BenchmarkVerdicts.actualVerdict(resultWith(incomplete, deadlock)));
        assertEquals("VIOLATION", BenchmarkVerdicts.actualVerdict(resultWith(deadlock, violation)));

        assertFalse(BenchmarkVerdicts.isFailure(resultWith(completed, incomplete)));
        assertTrue(BenchmarkVerdicts.isFailure(resultWith(deadlock)));
        assertTrue(BenchmarkVerdicts.isFailure(resultWith(violation)));
        assertNull(BenchmarkVerdicts.findFailingTrace(resultWith(completed, incomplete)));
        assertSame(deadlock, BenchmarkVerdicts.findFailingTrace(resultWith(completed, deadlock, violation)));
    }

    @Test
    void cbsDistinguishesExactPassFromBitstateApproximatePass() {
        Trace completed = new Trace(List.of(), List.of(), TraceOutcome.COMPLETED);
        Trace incomplete = new Trace(List.of(), List.of(), TraceOutcome.INCOMPLETE);
        Trace violation = new Trace(List.of(), List.of(), TraceOutcome.VIOLATION);
        Trace deadlock = new Trace(List.of(), List.of(), TraceOutcome.DEADLOCK);

        assertEquals("PASS", BenchmarkVerdicts.cbVerdict(resultWith(completed), StoreType.EXACT));
        assertEquals("APPROXIMATE_PASS", BenchmarkVerdicts.cbVerdict(resultWith(completed), StoreType.BITSTATE));
        assertEquals("INCOMPLETE", BenchmarkVerdicts.cbVerdict(resultWith(incomplete), StoreType.BITSTATE));
        assertEquals("DEADLOCK", BenchmarkVerdicts.cbVerdict(resultWith(deadlock), StoreType.BITSTATE));
        assertEquals("VIOLATION", BenchmarkVerdicts.cbVerdict(resultWith(violation), StoreType.BITSTATE));
    }
}
