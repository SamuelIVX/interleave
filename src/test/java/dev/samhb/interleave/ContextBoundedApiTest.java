/** Context-bounded API dispatch, supplied stores, limits and iterative deepening. */
package dev.samhb.interleave;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.bugs.BenchmarkProgram;
import dev.samhb.interleave.bugs.BugCorpus;
import dev.samhb.interleave.cb.ContextBoundedExplorer;
import dev.samhb.interleave.core.ModelThread;
import dev.samhb.interleave.core.PetersonState;
import dev.samhb.interleave.core.Program;
import dev.samhb.interleave.core.WriteFlagStep;
import dev.samhb.interleave.search.DfsResult;
import dev.samhb.interleave.search.Invariant;
import dev.samhb.interleave.search.StateStore;
import dev.samhb.interleave.state.BitstateStore;
import dev.samhb.interleave.state.HashingStateStore;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ContextBoundedApiTest {

    private static BenchmarkProgram named(String name) {
        for (BenchmarkProgram p : BugCorpus.all()) {
            if (p.name().equals(name)) {
                return p;
            }
        }
        throw new IllegalArgumentException("no such program: " + name);
    }

    // --- Interleave.verify ---------------------------------------------------------

    @Test
    void verify_contextBounded_defaultOverload_usesK2() {
        Program program = named("lost-update").program();
        VerificationResult viaVerify = Interleave.verify(program, Strategy.CONTEXT_BOUNDED);
        VerificationResult viaExplicit = Interleave.verify(program, Strategy.CONTEXT_BOUNDED, null, 2);

        assertEquals(
                viaExplicit.statesExplored(),
                viaVerify.statesExplored(),
                "the no-bound overload should dispatch at the default K=2");
    }

    @Test
    void verify_contextBounded_explicitBound_matchesExplorer() {
        Program program = named("lost-update").program();
        VerificationResult result = Interleave.verify(program, Strategy.CONTEXT_BOUNDED, null, 3);
        DfsResult direct = new ContextBoundedExplorer().explore(program, null, null, null, 3);

        assertEquals(direct.statesExplored(), result.statesExplored());
    }

    /** Requires visits in the supplied approximate store, not just a nonempty exploration. */
    @Test
    void verify_contextBounded_customStore_isUsed() {
        Program program = named("lost-update").program();
        BitstateStore store = new BitstateStore(1_000_003, 4, 3);
        VerificationResult result = Interleave.verify(program, Strategy.CONTEXT_BOUNDED, null, () -> store, 3);
        assertTrue(result.statesExplored() > 0);
        assertEquals(result.statesExplored(), store.preemptionStatesMarked());
        assertTrue(store.bitCount() > 0);
    }

    @Test
    void verify_contextBounded_storeCapacityTooLow_throws() {
        Program program = named("lost-update").program();
        assertThrows(
                IllegalArgumentException.class,
                () -> Interleave.verify(
                        program, Strategy.CONTEXT_BOUNDED, null, () -> new BitstateStore(1_000_003, 4, 2), 5));
    }

    @Test
    void verify_contextBounded_storeFactory_invokedExactlyOnce() {
        // Resolved before dispatch, so a factory with setup side effects sees the same call count
        // regardless of which strategy arm runs.
        Program program = named("lost-update").program();
        AtomicInteger calls = new AtomicInteger();

        Interleave.verify(program, Strategy.CONTEXT_BOUNDED, null, () -> {
            calls.incrementAndGet();
            return new HashingStateStore();
        });

        assertEquals(1, calls.get(), "store factory should be resolved exactly once");
    }

    @Test
    void verify_contextBounded_nullStoreArgument_isUnambiguous() {
        // int and Supplier<StateStore> are disjoint, so this must resolve to the Supplier overload
        // and fall back to a default store rather than throwing or NPE-ing.
        Program program = named("lost-update").program();
        VerificationResult result = Interleave.verify(program, Strategy.CONTEXT_BOUNDED, null, null);
        assertTrue(result.statesExplored() > 0);
    }

    @Test
    void verify_contextBounded_negativeBound_throws() {
        Program program = named("lost-update").program();
        assertThrows(
                IllegalArgumentException.class, () -> Interleave.verify(program, Strategy.CONTEXT_BOUNDED, null, -1));
        assertThrows(
                IllegalArgumentException.class,
                () -> Interleave.verify(program, Strategy.CONTEXT_BOUNDED, null, HashingStateStore::new, -1));
    }

    @Test
    void verify_otherStrategies_unaffectedByBoundOverload() {
        BenchmarkProgram program = named("lost-update");
        Invariant invariant = program.invariant().orElseThrow();
        assertTrue(Interleave.verify(program.program(), Strategy.DFS, invariant).hasViolation());
        assertTrue(Interleave.verify(program.program(), Strategy.STATIC_POR, invariant)
                .hasViolation());
        assertTrue(
                Interleave.verify(program.program(), Strategy.DPOR, invariant).hasViolation());
    }

    // --- Builder -------------------------------------------------------------------

    @Test
    void builder_contextBounded_withBound_runs() {
        BenchmarkProgram program = named("lost-update");
        TestResult result = InterleaveRunner.builder()
                .strategy(Strategy.CONTEXT_BOUNDED)
                .invariant(program.invariant().orElse(null))
                .maxPreemptions(3)
                .build()
                .run(program.program());

        assertTrue(result.hasViolation(), "lost-update should be caught at K=3");
    }

    @Test
    void builder_contextBounded_iterativeDeepening_findsViolation() {
        BenchmarkProgram program = named("lost-update");
        TestResult result = InterleaveRunner.builder()
                .strategy(Strategy.CONTEXT_BOUNDED)
                .invariant(program.invariant().orElse(null))
                .maxPreemptions(3)
                .iterativeDeepening(true)
                .build()
                .run(program.program());

        assertTrue(result.hasViolation());
        assertFalse(result.limitExceeded());
    }

    /**
     * Two threads writing disjoint locations. Every schedule completes, so the search is
     * exhaustive at K=0 and no bound can ever prune anything.
     */
    private static Program disjointWrites() {
        return new Program(
                PetersonState.of(false, false, 0),
                List.of(
                        new ModelThread(0, List.of(new WriteFlagStep(0, true))),
                        new ModelThread(1, List.of(new WriteFlagStep(1, true)))));
    }

    /**
     * Once a bound returns without an INCOMPLETE trace, that bound proved the search exhaustive,
     * so every deeper bound re-explores the same space and returns the same verdict. The state
     * counter is a single total budget across the whole deepening run and is deliberately not reset
     * per bound, so running the redundant bounds can spend a finite maxStates and downgrade a
     * proven pass to limitExceeded.
     *
     * <p>The program explores 5 states at any bound. maxStates of 10 therefore clears one bound
     * with room to spare but not the 13 that K=12 would otherwise run.
     */
    @Test
    void iterativeDeepening_stopsOnceABoundIsExhaustive() {
        Program program = disjointWrites();

        TestResult single = InterleaveRunner.builder()
                .strategy(Strategy.CONTEXT_BOUNDED)
                .maxPreemptions(0)
                .maxStates(10)
                .build()
                .run(program);

        TestResult deepened = InterleaveRunner.builder()
                .strategy(Strategy.CONTEXT_BOUNDED)
                .maxPreemptions(12)
                .iterativeDeepening(true)
                .maxStates(10)
                .build()
                .run(program);

        assertFalse(single.limitExceeded(), "one exhaustive bound must fit inside the budget");
        assertFalse(
                deepened.limitExceeded(),
                "redundant bounds after an exhaustive one must not consume the shared maxStates budget");
        assertFalse(deepened.hasViolation());
        assertEquals(5, single.statesExplored(), "calibration: this program explores 5 states");
    }

    @Test
    void builder_defaultSettings_ignoreContextBoundedOptions() {
        // Every existing caller must keep working: never naming these options on a non-CBS
        // strategy is not an error.
        Program program = named("peterson").program();
        TestResult result = InterleaveRunner.builder().build().run(program);
        assertFalse(result.hasViolation());
    }

    @Test
    void builder_rejectsExplicitMaxPreemptionsOnNonContextBoundedStrategy() {
        assertThrows(
                IllegalArgumentException.class,
                () -> InterleaveRunner.builder()
                        .strategy(Strategy.DFS)
                        .maxPreemptions(3)
                        .build());
    }

    @Test
    void builder_rejectsExplicitIterativeDeepeningOnNonContextBoundedStrategy() {
        // Even iterativeDeepening(false): naming a context-bounded option on another strategy is
        // almost certainly a refactor slip, and silently ignoring it is worse than failing.
        assertThrows(
                IllegalArgumentException.class,
                () -> InterleaveRunner.builder()
                        .strategy(Strategy.DFS)
                        .iterativeDeepening(false)
                        .build());
    }

    @Test
    void builder_negativeMaxPreemptions_throws() {
        assertThrows(
                IllegalArgumentException.class,
                () -> InterleaveRunner.builder()
                        .strategy(Strategy.CONTEXT_BOUNDED)
                        .maxPreemptions(-1));
    }

    // --- Iterative deepening store isolation ---------------------------------------

    @Test
    void iterativeDeepening_sharedStoreFactory_throws() {
        // A shared visited set makes deepening narrow instead of widen: states recorded at bound 0
        // satisfy min <= p and get pruned at bound 1. That would report a K=3 result covering less
        // than K=0, so it must be rejected rather than tolerated.
        BenchmarkProgram program = named("lost-update");
        StateStore shared = new HashingStateStore();

        IllegalStateException e = assertThrows(
                IllegalStateException.class,
                () -> InterleaveRunner.builder()
                        .strategy(Strategy.CONTEXT_BOUNDED)
                        .invariant(program.invariant().orElse(null))
                        .stateStoreFactory(() -> shared)
                        .maxPreemptions(3)
                        .iterativeDeepening(true)
                        .build()
                        .run(program.program()));

        assertTrue(e.getMessage().contains("fresh StateStore"), e.getMessage());
    }

    @Test
    void iterativeDeepening_alternatingStoreFactory_throws() {
        // Membership is tested over every store used, not just the last one, so A,B,A,B is caught
        // too -- otherwise bound 2 would inherit bound 0's visited set. Uses a program with no
        // violation so deepening actually runs every bound; a failing program would stop early
        // and never reach the repeat.
        Program program = named("peterson").program();
        StateStore a = new HashingStateStore();
        StateStore b = new HashingStateStore();
        AtomicInteger index = new AtomicInteger();

        assertThrows(
                IllegalStateException.class,
                () -> InterleaveRunner.builder()
                        .strategy(Strategy.CONTEXT_BOUNDED)
                        .stateStoreFactory(() -> (index.getAndIncrement() % 2 == 0) ? a : b)
                        .maxPreemptions(3)
                        .iterativeDeepening(true)
                        .build()
                        .run(program));
    }

    @Test
    void iterativeDeepening_freshStorePerBound_exploresWiderAtHigherBound() {
        // The positive counterpart proving the check guards a real property.
        BenchmarkProgram program = named("peterson");

        long atK0 = InterleaveRunner.builder()
                .strategy(Strategy.CONTEXT_BOUNDED)
                .maxPreemptions(0)
                .build()
                .run(program.program())
                .statesExplored();
        long atK2 = InterleaveRunner.builder()
                .strategy(Strategy.CONTEXT_BOUNDED)
                .maxPreemptions(2)
                .build()
                .run(program.program())
                .statesExplored();

        assertTrue(atK2 > atK0, "K=2 (" + atK2 + ") should explore more than K=0 (" + atK0 + ")");
    }

    @Test
    void iterativeDeepening_stopsAtMinimalFailingBound() {
        BenchmarkProgram program = named("lost-update");
        AtomicInteger storeCalls = new AtomicInteger();

        TestResult result = InterleaveRunner.builder()
                .strategy(Strategy.CONTEXT_BOUNDED)
                .invariant(program.invariant().orElse(null))
                .stateStoreFactory(() -> {
                    storeCalls.incrementAndGet();
                    return new HashingStateStore();
                })
                .maxPreemptions(3)
                .iterativeDeepening(true)
                .build()
                .run(program.program());

        assertTrue(result.hasViolation());
        // If it had to run all four bounds, the factory would have been called four times.
        assertTrue(
                storeCalls.get() < 4,
                "should stop before the final bound, but factory was called " + storeCalls.get() + " times");
    }

    @Test
    void iterativeDeepening_doesNotDeepenPastMaxStates() {
        // maxStates is a total budget across bounds, because every iteration shares one visitor
        // whose state counter is never reset.
        BenchmarkProgram program = named("lost-update");

        TestResult result = InterleaveRunner.builder()
                .strategy(Strategy.CONTEXT_BOUNDED)
                .invariant(program.invariant().orElse(null))
                .maxPreemptions(3)
                .iterativeDeepening(true)
                .maxStates(5)
                .build()
                .run(program.program());

        assertTrue(result.limitExceeded(), "a tripped maxStates must surface as limitExceeded");
    }

    @Test
    void limitAndIncomplete_areIndependentFlags() {
        // INCOMPLETE means the preemption bound stopped the search; limitExceeded means a resource
        // limit did. They are independent and neither may be inferred from the other -- but a
        // single run cannot currently carry both, because the INCOMPLETE trace is emitted only
        // after dfs() returns while a tripped maxStates throws out of it. See
        // partialResult_limitedRun_reportsLimitAndNoIncomplete, which pins that ordering.
        BenchmarkProgram program = named("peterson");

        TestResult incompleteOnly = InterleaveRunner.builder()
                .strategy(Strategy.CONTEXT_BOUNDED)
                .maxPreemptions(0)
                .build()
                .run(program.program());
        assertTrue(incompleteOnly.hasIncomplete());
        assertFalse(incompleteOnly.limitExceeded());

        TestResult limitedOnly = InterleaveRunner.builder()
                .strategy(Strategy.DFS)
                .maxStates(1)
                .build()
                .run(program.program());
        assertTrue(limitedOnly.limitExceeded());
    }

    @Test
    void partialResult_limitedRun_reportsLimitAndNoIncomplete() {
        // Characterises the current emit ordering, which is worth pinning because it is subtle.
        // ContextBoundedExplorer emits its single INCOMPLETE trace only after dfs() returns, but
        // a tripped limit throws out of dfs(). So a limited bounded run reports limitExceeded and
        // nothing else: the run was inconclusive, but for the resource limit rather than the
        // preemption bound, and the two are not merged.
        //
        // This is also why the dropped-incomplete-bucket fix is not observable through the public
        // API today -- the bucket is always empty on the path where the rebuild runs. The fix is
        // still correct and still needed: it removes a trap for anyone who later moves the emit
        // earlier, and it was the only thing separating the bucket from being silently lost.
        BenchmarkProgram program = named("peterson");
        TestResult result = InterleaveRunner.builder()
                .strategy(Strategy.CONTEXT_BOUNDED)
                .maxPreemptions(0)
                .maxStates(3)
                .build()
                .run(program.program());

        assertTrue(result.limitExceeded(), "expected the state limit to trip");
        assertFalse(result.hasIncomplete(), "the search aborted before it could emit an INCOMPLETE trace");
        assertFalse(result.hasViolation());
    }

    @Test
    void partialResult_unlimitedRun_doesReportIncomplete() {
        // The positive counterpart: with the limit out of the way, the same search does emit one.
        BenchmarkProgram program = named("peterson");
        TestResult result = InterleaveRunner.builder()
                .strategy(Strategy.CONTEXT_BOUNDED)
                .maxPreemptions(0)
                .build()
                .run(program.program());

        assertTrue(result.hasIncomplete());
        assertFalse(result.limitExceeded());
    }

    @Test
    void partialResult_iterativeDeepening_doesNotDuplicateTraces() {
        // The visitor is shared across bounds, and each bound re-discovers the same completed
        // schedules over its fresh store. Without clearing per bound, the partial result would
        // carry each one twice.
        BenchmarkProgram program = named("peterson");
        TestResult result = InterleaveRunner.builder()
                .strategy(Strategy.CONTEXT_BOUNDED)
                .maxPreemptions(3)
                .iterativeDeepening(true)
                .maxStates(4)
                .build()
                .run(program.program());

        assertTrue(result.limitExceeded());
        List<String> signatures = new ArrayList<>();
        for (TraceRecord record : result.completedTraces()) {
            signatures.add(record.threadIds() + "|" + record.outcomes());
        }
        assertEquals(
                signatures.size(),
                signatures.stream().distinct().count(),
                "completed schedules were duplicated across deepening bounds: " + signatures);
    }
}
