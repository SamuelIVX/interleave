package dev.samhb.interleave.cli;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.bugs.BugCorpus;
import dev.samhb.interleave.report.BenchmarkHarness;
import dev.samhb.interleave.report.BenchmarkResult;
import dev.samhb.interleave.report.StoreType;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Covers context-bounded harness semantics and the CLI soundness predicate independently of parsing.
 */
class MainCBFlagsTest {

    private static List<BenchmarkResult> run(int bound, boolean deepening, StoreType store) {
        return new BenchmarkHarness(1_000_003, 4, Set.of(store), Set.of("CONTEXT_BOUNDED"), bound, deepening)
                .runProgram(BugCorpus.all().get(0));
    }

    @Test
    void defaultBound_isTwo() {
        // The default must match ContextBoundedExplorer.DEFAULT_MAX_PREEMPTIONS, not drift from it.
        assertEquals(2, dev.samhb.interleave.cb.ContextBoundedExplorer.DEFAULT_MAX_PREEMPTIONS);
        BenchmarkResult row = new BenchmarkHarness()
                .runProgram(BugCorpus.all().get(0)).stream()
                        .filter(r -> "CONTEXT_BOUNDED".equals(r.strategy()))
                        .findFirst()
                        .orElseThrow();
        assertEquals(2, row.preemptionsUsed());
    }

    @Test
    void explicitBound_isHonoured() {
        for (int bound : new int[] {0, 1, 2, 3}) {
            BenchmarkResult row = run(bound, false, StoreType.EXACT).get(0);
            assertEquals(bound, row.preemptionsUsed());
        }
    }

    @Test
    void iterativeDeepening_reportsMinimalFailingBound() {
        BenchmarkResult row = new BenchmarkHarness(
                        1_000_003, 4, Set.of(StoreType.EXACT), Set.of("CONTEXT_BOUNDED"), 4, true)
                .runProgram(BugCorpus.all().stream()
                        .filter(p -> p.name().equals("lost-update"))
                        .findFirst()
                        .orElseThrow())
                .get(0);

        assertEquals("VIOLATION", row.verdict());
        assertTrue(row.preemptionsUsed() < 4, "deepening should stop below the ceiling, got " + row.preemptionsUsed());
    }

    @Test
    void guard_refusesBitstateAboveSafeBound() {
        // The pairing whose output cannot be interpreted: Bloom collisions can prune a real
        // state, so a bounded run under bitstate cannot prove absence of a bug.
        assertTrue(Main.isUnsoundBitstateBound(null, "CONTEXT_BOUNDED", 3), "bitstate + CBS at K=3 must be refused");
    }

    @Test
    void guard_allowsBitstateAtSafeBound() {
        assertFalse(Main.isUnsoundBitstateBound(null, "CONTEXT_BOUNDED", 2), "bitstate + CBS at K=2 is permitted");
        assertFalse(Main.isUnsoundBitstateBound("BITSTATE", "CONTEXT_BOUNDED", 2));
    }

    @Test
    void guard_allowsExactStoreAtAnyBound() {
        // An exact store has no false positives, so the bound is not a soundness concern.
        assertFalse(
                Main.isUnsoundBitstateBound("EXACT", "CONTEXT_BOUNDED", 5),
                "exact store is never subject to the bound guard");
        assertFalse(Main.isUnsoundBitstateBound("EXACT", "CONTEXT_BOUNDED", 99));
    }

    @Test
    void guard_ignoresNonCbsStrategies() {
        // DFS/POR/DPOR have no preemption bound, so a large one is inert rather than unsound.
        for (String strategy : new String[] {"DFS", "STATIC_POR", "DPOR"}) {
            assertFalse(
                    Main.isUnsoundBitstateBound(null, strategy, 9),
                    strategy + " has no bound and must not trip the guard");
        }
    }

    @Test
    void guard_appliesWhenNoStrategyFilterGiven() {
        // A null strategy filter means "all strategies", which includes CBS.
        assertTrue(Main.isUnsoundBitstateBound(null, null, 3));
        assertFalse(Main.isUnsoundBitstateBound(null, null, 1));
    }

    @Test
    void guard_doesNotOverRejectLowBounds() {
        for (int bound = 0; bound <= 2; bound++) {
            assertFalse(
                    Main.isUnsoundBitstateBound(null, "CONTEXT_BOUNDED", bound),
                    "bound " + bound + " should be allowed with bitstate");
        }
    }

    @Test
    void bitstateAtLowBound_stillRuns() {
        // The guard must not over-reject: bound <= 2 with bitstate is allowed through.
        List<BenchmarkResult> rows = run(2, false, StoreType.BITSTATE);
        assertEquals(1, rows.size());
        assertNotEquals("PASS", rows.get(0).verdict(), "a bitstate bounded run must not be reported as an exact PASS");
    }

    @Test
    void exactStore_isNeverSubjectToTheBoundGuard() {
        List<BenchmarkResult> rows = run(5, false, StoreType.EXACT);
        assertEquals(1, rows.size());
        assertEquals(5, rows.get(0).preemptionsUsed());
    }

    @Test
    void nonCbsStrategy_ignoresContextBoundedOptions() {
        // Running DFS with a high bound must behave exactly as before: the bound is not a store
        // capacity request for the other strategies.
        List<BenchmarkResult> results = new BenchmarkHarness(
                        1_000_003, 4, Set.of(StoreType.EXACT), Set.of("DFS"), 5, false)
                .runProgram(BugCorpus.all().stream()
                        .filter(p -> p.name().equals("lost-update"))
                        .findFirst()
                        .orElseThrow());
        assertEquals(1, results.size());
        assertEquals("VIOLATION", results.get(0).verdict());
        assertNull(results.get(0).preemptionsUsed());
    }

    @Test
    void strategyFilter_acceptsContextBoundedName() {
        List<BenchmarkResult> results = new BenchmarkHarness(1_000_003, 4, null, Set.of("CONTEXT_BOUNDED"))
                .runProgram(BugCorpus.all().get(0));
        assertEquals(2, results.size());
        assertTrue(results.stream().allMatch(r -> "CONTEXT_BOUNDED".equals(r.strategy())));
    }

    @Test
    void everyStrategy_producesExactlyOneRowPerStoreType() {
        List<BenchmarkResult> results =
                new BenchmarkHarness().runProgram(BugCorpus.all().get(0));
        assertEquals(8, results.size());
        assertEquals(
                4,
                results.stream()
                        .map(BenchmarkResult::strategy)
                        .collect(Collectors.toSet())
                        .size());
        assertEquals(
                2,
                results.stream()
                        .map(BenchmarkResult::storeType)
                        .collect(Collectors.toSet())
                        .size());
    }
}
