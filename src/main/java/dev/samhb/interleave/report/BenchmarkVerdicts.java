/** Pure verdict and failure-trace classification helpers for benchmark runs. */
package dev.samhb.interleave.report;

import dev.samhb.interleave.search.DfsResult;
import dev.samhb.interleave.search.Trace;
import dev.samhb.interleave.search.TraceOutcome;

/**
 * Stateless classification rules separating benchmark verdict semantics from {@link BenchmarkHarness}
 * execution and measurement orchestration.
 */
final class BenchmarkVerdicts {
    /** Prevents instantiation of this static helper. */
    private BenchmarkVerdicts() {}

    /**
     * Reports whether exploration found a violation or deadlock.
     *
     * @param result completed exploration result
     * @return true if a violation or deadlock was recorded
     */
    static boolean isFailure(DfsResult result) {
        return result.traces().stream()
                .anyMatch(t -> t.outcome() == TraceOutcome.VIOLATION || t.outcome() == TraceOutcome.DEADLOCK);
    }

    /**
     * Derives the verdict from a set of traces for legacy DFS, STATIC_POR, and DPOR runs.
     *
     * <p>Note: legacy bitstate DFS/STATIC_POR/DPOR runs intentionally retain {@code PASS} here
     * (see {@link #cbVerdict(DfsResult, StoreType)} for the CBS distinction).
     *
     * @param result the exploration result containing traces
     * @return {@code "VIOLATION"}, {@code "DEADLOCK"}, {@code "INCOMPLETE"}, or {@code "PASS"}
     */
    static String actualVerdict(DfsResult result) {
        boolean hasViolation = result.traces().stream().anyMatch(t -> t.outcome() == TraceOutcome.VIOLATION);
        boolean hasDeadlock = result.traces().stream().anyMatch(t -> t.outcome() == TraceOutcome.DEADLOCK);
        if (hasViolation) return "VIOLATION";
        if (hasDeadlock) return "DEADLOCK";
        if (result.traces().stream().anyMatch(t -> t.outcome() == TraceOutcome.INCOMPLETE)) return "INCOMPLETE";
        return "PASS";
    }

    /**
     * Derives the verdict for a context-bounded search.
     *
     * <p>Separate from {@link #actualVerdict(DfsResult)} so bitstate CBS runs report
     * {@code APPROXIMATE_PASS} while legacy bitstate DFS/STATIC_POR/DPOR rows retain {@code PASS}.
     *
     * @param result the exploration result
     * @param storeType the store type used
     * @return {@code "VIOLATION"}, {@code "DEADLOCK"}, {@code "INCOMPLETE"}, {@code "PASS"}, or
     *     {@code "APPROXIMATE_PASS"}
     */
    static String cbVerdict(DfsResult result, StoreType storeType) {
        if (result.traces().stream().anyMatch(t -> t.outcome() == TraceOutcome.VIOLATION)) {
            return "VIOLATION";
        }
        if (result.traces().stream().anyMatch(t -> t.outcome() == TraceOutcome.DEADLOCK)) {
            return "DEADLOCK";
        }
        if (result.traces().stream().anyMatch(t -> t.outcome() == TraceOutcome.INCOMPLETE)) {
            return "INCOMPLETE";
        }
        return storeType == StoreType.EXACT ? "PASS" : "APPROXIMATE_PASS";
    }

    /**
     * Finds the first failing or deadlocked trace in the result.
     *
     * @param result the exploration result
     * @return the first trace with {@code VIOLATION} or {@code DEADLOCK} outcome, or {@code null} if none
     */
    static Trace findFailingTrace(DfsResult result) {
        return result.traces().stream()
                .filter(t -> t.outcome() == TraceOutcome.VIOLATION || t.outcome() == TraceOutcome.DEADLOCK)
                .findFirst()
                .orElse(null);
    }
}
