/** Runs configured model-checking searches; concurrent isolation depends on the store factory and callbacks. */
package dev.samhb.interleave;

import dev.samhb.interleave.cb.ContextBoundedExplorer;
import dev.samhb.interleave.core.Configuration;
import dev.samhb.interleave.core.CutoffEvidence;
import dev.samhb.interleave.core.Program;
import dev.samhb.interleave.core.StateSnapshot;
import dev.samhb.interleave.dpor.DporExplorer;
import dev.samhb.interleave.por.StaticPorExplorer;
import dev.samhb.interleave.search.*;
import dev.samhb.interleave.state.HashingStateStore;
import java.io.Serializable;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Reusable runner for model-checking programs with configurable per-run isolation.
 * Configure once via {@link #builder()}, then call {@link #run(Program)} multiple times.
 * Concurrent runs require a factory that returns a fresh store and callbacks safe for concurrent use.
 * The concrete-store builder option may reuse a supplied store when freshCopy is unsupported.
 */
public final class InterleaveRunner implements Serializable {
    /** Preserve the previous stream identity when adding the heap sampling overload. */
    private static final long serialVersionUID = -5660385043953092517L;
    /** Whether a caller supplied generic membership that bytecode must reject before invocation. */
    private final boolean stateStoreExplicit;
    /** Whether a symmetry backend was explicitly selected. */
    private final boolean symmetryBackendExplicit;
    /** Strategy. */
    private final Strategy strategy;
    /** Whether checked model orbit search is selected. */
    private final boolean symmetryReduction;
    /** Certified exact symmetry storage, immutable and independent of membership. */
    private final SymmetryBackend symmetryBackend;
    /** Zero for exact storage, otherwise the selected approximate membership budget. */
    private final int symmetryBits;
    /** Approximate probe count, used only when symmetryBits is positive. */
    private final int symmetryHashFunctions;
    /** Zero selects exact bytecode membership; positive selects one owned filter. */
    private final int bytecodeBits;
    /** Positive probe count used only for bytecode bitstate selection. */
    private final int bytecodeHashFunctions;
    /** Invariant. */
    private final Invariant invariant;
    /** State store factory. */
    private final Supplier<StateStore> stateStoreFactory;
    /** Max states. */
    private final long maxStates;
    /** Max time. */
    private final Duration maxTime;
    /** Max preemptions. */
    private final int maxPreemptions;
    /** Iterative deepening. */
    private final boolean iterativeDeepening;

    /**
     * Creates an isolated snapshot of interleave runner from the supplied values.
     * @param builder builder whose settings are captured
     */
    private InterleaveRunner(Builder builder) {
        this.stateStoreExplicit = builder.stateStoreExplicit;
        this.symmetryBackendExplicit = builder.symmetryBackendExplicit;
        this.strategy = builder.strategy;
        this.symmetryReduction = builder.symmetryReduction;
        this.symmetryBackend = builder.symmetryBackend;
        this.symmetryBits = builder.symmetryBits;
        this.symmetryHashFunctions = builder.symmetryHashFunctions;
        this.invariant = builder.invariant;
        this.stateStoreFactory = builder.stateStoreFactory;
        this.maxStates = builder.maxStates;
        this.maxTime = builder.maxTime;
        this.bytecodeBits = builder.bytecodeBits;
        this.bytecodeHashFunctions = builder.bytecodeHashFunctions;
        this.maxPreemptions = builder.maxPreemptions;
        this.iterativeDeepening = builder.iterativeDeepening;
    }

    /** Runs a frozen bytecode model with declared pure checks and owned DFS/CBS/DPOR storage.
     * Storage is exact by default; bytecodeBitstate selects approximate membership.
     * Each run owns fresh execution state. Generic properties/stores, symmetry and unavailable strategies
     * reject before any caller callback can run. Public bytecode execution uses reviewed local batching.
     * @param program immutable metadata-only loaded artifact
     * @return precise BYTECODE results, snapshots and replayable findings
     * @throws IllegalArgumentException for incompatible generic/symmetry/strategy settings
     * @throws NullPointerException for a null program
     * @throws ArithmeticException if the selected duration cannot be represented in milliseconds */
    public TestResult runBytecode(dev.samhb.interleave.bytecode.BytecodeProgram program) {
        if ((strategy != Strategy.DFS
                        && strategy != Strategy.CONTEXT_BOUNDED
                        && strategy != Strategy.DPOR
                        && strategy != Strategy.STATIC_POR)
                || invariant != null
                || stateStoreExplicit
                || symmetryReduction
                || symmetryBackendExplicit
                || symmetryBits > 0)
            throw new IllegalArgumentException(
                    "Bytecode requires DFS/CBS/DPOR/STATIC_POR, declared checks and owned storage; generic callbacks and symmetry are unsupported");
        return dev.samhb.interleave.bytecode.BytecodeRuntime.run(
                java.util.Objects.requireNonNull(program),
                maxStates,
                maxTime,
                strategy,
                maxPreemptions,
                iterativeDeepening,
                bytecodeBits,
                bytecodeHashFunctions);
    }

    /** Creates membership while preventing an unmarked symmetry result through a custom factory.
     * Checked mode owns a fresh certified backend; the builder rejects explicit stores/factories.
     * @param program model being checked by this run or iterative bound
     * @return selected per-run store; ordinary null-factory behavior remains delegated to explorers
     * @throws IllegalArgumentException if a custom factory supplies a symmetry store, or source/property
     *         eligibility fails (including aliased DPOR steps)
     * @throws NullPointerException for a null program in checked mode
     */
    private StateStore newRunStore(Program program) {
        if (symmetryReduction) {
            return symmetryBits > 0
                    ? BitstateSymmetryStateStore.forRun(
                            program,
                            invariant,
                            strategy,
                            symmetryBits,
                            symmetryHashFunctions,
                            strategy == Strategy.CONTEXT_BOUNDED ? maxPreemptions : 0)
                    : SymmetryStateStore.forRun(program, invariant, strategy, symmetryBackend);
        }
        StateStore store = stateStoreFactory.get();
        if (store instanceof CheckedSymmetryStore) {
            throw new IllegalArgumentException("Use symmetryReduction(true) instead of supplying a symmetry store");
        }
        return store;
    }

    /**
     * Runs verification on the given program with the configured strategy and limits.
     * Obtains and clears a configured {@link StateStore} for each search; isolation depends on
     * the store factory, since a concrete store without {@link StateStore#freshCopy()} support
     * is reused. Uses the system wall clock for time limits and elapsed milliseconds.
     * State and time limits are checked at state visits; reaching either returns captured
     * partial results with {@code limitExceeded} set rather than throwing.
     * Other exceptions from the store factory, store, invariant, or modeled operations propagate.
     *
     * @param program the program to verify
     * @return the test result including states explored, verdict, and traces
     * @throws IllegalStateException if iterative deepening receives a previously used store instance
     * @throws IllegalArgumentException if a bitstate store cannot represent the current preemption bound
     *         or requested symmetry fails trusted model/property eligibility, or a custom factory supplies a symmetry store
     * @throws ArithmeticException if the time limit overflows when converted to milliseconds
     */
    public TestResult run(Program program) {
        return run(program, System::currentTimeMillis);
    }

    /**
     * Runs with a per-call millisecond clock so deadline boundaries can be tested deterministically.
     * The clock is not retained by this reusable runner or supplied to modeled program operations.
     * Public runs retain the system wall clock and existing millisecond duration semantics.
     * Otherwise follows {@link #run(Program)}, including store reuse and propagated errors.
     * Reported elapsed time starts at method entry; the deadline starts when the limit visitor
     * is created and is shared across iterative-deepening bounds. Clock exceptions propagate
     * unless a {@link LimitExceededException} is thrown during exploration, in which case
     * captured partial results are returned with {@code limitExceeded} set.
     * @param program the program to verify
     * @param clock millisecond time source, used for elapsed-time checks and reporting
     * @return exploration result, preserving captured traces and marking resource-limit interruption
     */
    TestResult run(Program program, LongSupplier clock) {
        Runtime runtime = Runtime.getRuntime();
        return run(program, clock, runtime::gc, runtime::totalMemory, runtime::freeMemory);
    }
    /** Follows {@link #run(Program, LongSupplier)} and propagates heap callback failures.
     * @param program program to explore
     * @param clock elapsed time source in milliseconds
     * @param collect collection request before the first sample
     * @param totalMemory committed heap in bytes
     * @param freeMemory unused committed heap in bytes
     * @return result with nonnegative growth in used heap
     * @throws IllegalArgumentException before callbacks if bytecode bitstate is configured
     */
    TestResult run(
            Program program, LongSupplier clock, Runnable collect, LongSupplier totalMemory, LongSupplier freeMemory) {
        if (bytecodeBits > 0) throw new IllegalArgumentException("bytecodeBitstate applies only to runBytecode");
        long start = clock.getAsLong();
        collect.run();
        long memBefore = totalMemory.getAsLong() - freeMemory.getAsLong();

        // Lazy: DFS, STATIC_POR and DPOR each need exactly one store, but iterative deepening
        // obtains one per bound and must not trigger an extra factory call here -- that would
        // build a store nothing reads and never clears.
        LimitState limitState = new LimitState();
        StateStore[] storeSlot = new StateStore[1];
        Supplier<StateStore> runStore = () -> {
            if (storeSlot[0] == null) {
                storeSlot[0] = newRunStore(program);
                limitState.approximate |= storeSlot[0] instanceof ApproximateStateStore;
            }
            return storeSlot[0];
        };

        StateVisitor visitor = createLimitEnforcingVisitor(limitState, clock, program);

        DfsResult result;
        try {
            switch (strategy) {
                case DFS -> {
                    DfsExplorer explorer = new DfsExplorer();
                    result = explorer.explore(program, invariant, runStore.get(), visitor);
                }
                case STATIC_POR -> {
                    StaticPorExplorer explorer = new StaticPorExplorer();
                    result = explorer.explore(program, invariant, runStore.get(), visitor);
                }
                case DPOR -> {
                    DporExplorer explorer = new DporExplorer();
                    result = explorer.explore(program, invariant, runStore.get(), visitor);
                }
                case CONTEXT_BOUNDED -> {
                    result = iterativeDeepening
                            ? runIterativeDeepening(program, invariant, visitor, limitState)
                            : new ContextBoundedExplorer()
                                    .explore(program, invariant, runStore.get(), visitor, maxPreemptions);
                }
                default -> throw new IllegalArgumentException("Unknown strategy: " + strategy);
            }
        } catch (LimitExceededException e) {
            // Explorer was interrupted by limit - return partial results including traces
            long memAfter = totalMemory.getAsLong() - freeMemory.getAsLong();
            long wallTime = clock.getAsLong() - start;
            long heapDelta = Math.max(0, memAfter - memBefore);

            for (TraceRecord previous : limitState.sourceCutoffHistory.values()) {
                if (limitState.partialResult.incompleteTraces().stream()
                        .noneMatch(t -> previous.evidence()
                                .cutoff()
                                .equals(
                                        t.evidence() == null
                                                ? null
                                                : t.evidence().cutoff()))) {
                    limitState.partialResult = limitState.partialResult.withTrace(previous);
                }
            }
            TestResult partial = convertToTestResult(limitState.partialResult, wallTime, heapDelta, true)
                    .withRunMetadata(program.isSource(), limitState.resourceLimitReason, limitState.approximate);
            if (limitState.resourcePrefix != null) partial = partial.withResourcePrefix(limitState.resourcePrefix);
            return symmetryReduction ? partial.withSymmetryReduction() : partial;
        }

        long memAfter = totalMemory.getAsLong() - freeMemory.getAsLong();
        long wallTime = clock.getAsLong() - start;
        long heapDelta = Math.max(0, memAfter - memBefore);

        TestResult completed = convertToTestResult(result, program, wallTime, heapDelta, false)
                .withRunMetadata(program.isSource(), null, limitState.approximate);
        return symmetryReduction ? completed.withSymmetryReduction() : completed;
    }

    /**
     * Creates a run-local visitor that counts positions and captures traces before enforcing limits.
     * Captures the deadline's start time immediately. Limits are checked only at state visits,
     * after updating the partial count, so the visit that reaches a limit is included.
     * @param limitState run-local counters and interruption state
     * @param clock per-call millisecond clock used to enforce the configured deadline
     * @param program program whose steps are replayed for snapshot enrichment
     * @return visitor sharing the supplied run-local limit counters and captured traces
     */
    private StateVisitor createLimitEnforcingVisitor(LimitState limitState, LongSupplier clock, Program program) {
        long[] stateCount = {0};
        long startTime = clock.getAsLong();

        return new StateVisitor() {
            /**
             * {@inheritDoc}
             * Updates the partial visit count while retaining previously captured traces.
             * Checks the positive state limit first, then the non-null time limit, using elapsed
             * milliseconds since visitor creation and {@link Duration#toMillis()} precision.
             * Equality reaches either limit; with a nondecreasing clock, a zero or negative
             * time limit stops at the first visit.
             * @throws LimitExceededException if the state or time limit is reached; the runner
             *         converts this to a partial result with {@code limitExceeded} set
             * @throws ArithmeticException if the time limit overflows when converted to milliseconds
             */
            @Override
            public void onStateVisited(Configuration config) {
                stateCount[0]++;
                // Every bucket must be carried across. Dropping incompleteTraces here silently
                // discarded any INCOMPLETE trace recorded by onTraceCreated as soon as the next
                // state was visited -- which, during a search that also reports completed
                // schedules, is almost immediately.
                limitState.partialResult = new PartialResult(
                        stateCount[0],
                        limitState.partialResult.failingTraces(),
                        limitState.partialResult.deadlockedTraces(),
                        limitState.partialResult.completedTraces(),
                        limitState.partialResult.incompleteTraces());

                if (maxStates > 0 && stateCount[0] >= maxStates) {
                    limitState.resourceLimitReason = dev.samhb.interleave.core.ResourceLimitReason.MAX_STATES;
                    throw new LimitExceededException("Max states limit exceeded: " + maxStates);
                }
                if (maxTime != null && clock.getAsLong() - startTime >= maxTime.toMillis()) {
                    limitState.resourceLimitReason = dev.samhb.interleave.core.ResourceLimitReason.MAX_TIME;
                    throw new LimitExceededException("Max time limit exceeded: " + maxTime);
                }
            }

            /** {@inheritDoc} */
            @Override
            public void onInterruptedPrefix(Configuration config, Trace prefix) {
                if (limitState.resourceLimitReason != null) {
                    limitState.resourcePrefix = new ResourcePrefix(prefix, config, limitState.resourceLimitReason);
                }
            }

            /** {@inheritDoc} */
            @Override
            public void onTraceCreated(Trace trace) {
                TraceRecord record = trace.toRecord();
                if (program != null
                        && (program.isSource()
                                || record.outcome() == TraceOutcome.VIOLATION
                                || record.outcome() == TraceOutcome.DEADLOCK)) {
                    try {
                        var replayer = new TraceReplayer();
                        List<StateSnapshot> states = symmetryReduction && !program.isSource()
                                ? replayer.captureDeclarativeSnapshots(program, trace)
                                : replayer.captureSnapshots(program, trace);
                        record = record.withStates(states);
                    } catch (Exception ignored) {
                        // Diagnostic snapshot enrichment is best-effort
                    }
                }
                limitState.partialResult = limitState.partialResult.withTrace(record);
                if (program.isSource() && trace.cutoff() != null) {
                    limitState.sourceCutoffHistory.putIfAbsent(trace.cutoff(), record);
                }
            }
        };
    }

    // Helper class to capture partial results during limit enforcement
    /** Run-local exploration counters and partial traces captured before limit interruption. */
    private static class LimitState {
        /** Approximate stores cannot justify an exact absence-of-bug label. */
        boolean approximate;
        /** Source bound witnesses retained across K passes only for resource-interrupted results. */
        final LinkedHashMap<CutoffEvidence, TraceRecord> sourceCutoffHistory = new LinkedHashMap<>();
        /** Resource cause, checked in deterministic state-before-time order. */
        dev.samhb.interleave.core.ResourceLimitReason resourceLimitReason;
        /** Source path frozen before traversal unwinds from the known resource interruption. */
        ResourcePrefix resourcePrefix;
        /** Creates limit state with its default configuration. */
        private LimitState() {}

        /** Partial result. */
        PartialResult partialResult = new PartialResult(0, List.of(), List.of(), List.of(), List.of());
    }

    /** Immutable snapshot of visited-count and categorized traces during a limited run. */
    private static class PartialResult {
        /** States explored. */
        private final long statesExplored;
        /** Failing traces. */
        private final List<TraceRecord> failingTraces;
        /** Deadlocked traces. */
        private final List<TraceRecord> deadlockedTraces;
        /** Completed traces. */
        private final List<TraceRecord> completedTraces;
        /** Incomplete traces. */
        private final List<TraceRecord> incompleteTraces;

        /**
         * Creates partial result from the supplied values.
         * @param statesExplored number of explored configurations
         * @param failingTraces traces ending in a property violation
         * @param deadlockedTraces traces ending in deadlock
         * @param completedTraces traces whose threads all terminate
         * @param incompleteTraces traces stopped before a terminal verdict
         */
        PartialResult(
                long statesExplored,
                List<TraceRecord> failingTraces,
                List<TraceRecord> deadlockedTraces,
                List<TraceRecord> completedTraces,
                List<TraceRecord> incompleteTraces) {
            this.statesExplored = statesExplored;
            this.failingTraces = List.copyOf(failingTraces);
            this.deadlockedTraces = List.copyOf(deadlockedTraces);
            this.completedTraces = List.copyOf(completedTraces);
            this.incompleteTraces = List.copyOf(incompleteTraces);
        }

        /**
         * Returns partial results with the trace appended to its outcome category.
         * @param record trace record to append
         * @return new partial result with this trace appended to its outcome category
         */
        PartialResult withTrace(TraceRecord record) {
            List<TraceRecord> failing = new ArrayList<>(failingTraces);
            List<TraceRecord> deadlocked = new ArrayList<>(deadlockedTraces);
            List<TraceRecord> completed = new ArrayList<>(completedTraces);
            List<TraceRecord> incomplete = new ArrayList<>(incompleteTraces);

            switch (record.outcome()) {
                case VIOLATION -> failing.add(record);
                case DEADLOCK -> deadlocked.add(record);
                case COMPLETED -> completed.add(record);
                case INCOMPLETE -> incomplete.add(record);
            }

            return new PartialResult(statesExplored, failing, deadlocked, completed, incomplete);
        }

        /**
         * Clears the trace buckets while keeping the state count.
         *
         * <p>Used between iterative-deepening bounds. Each bound is an independent top-level
         * search over a fresh store, so it re-discovers the same completed schedules the previous
         * bound found; without clearing, the shared visitor would append each one again and the
         * partial result would carry duplicates. The state count is deliberately preserved, since
         * {@code maxStates} is a total budget across all bounds rather than a per-bound one.
         * @return snapshot retaining the state count with all trace categories empty
         */
        PartialResult withTracesCleared() {
            return new PartialResult(statesExplored, List.of(), List.of(), List.of(), List.of());
        }

        /**
         * Returns states explored for this partial result.
         * @return number of visited search positions
         */
        long statesExplored() {
            return statesExplored;
        }
        /**
         * Returns failing traces for this partial result.
         * @return immutable recorded violation traces
         */
        List<TraceRecord> failingTraces() {
            return failingTraces;
        }
        /**
         * Returns deadlocked traces for this partial result.
         * @return immutable recorded deadlock traces
         */
        List<TraceRecord> deadlockedTraces() {
            return deadlockedTraces;
        }
        /**
         * Returns completed traces for this partial result.
         * @return immutable recorded completed traces
         */
        List<TraceRecord> completedTraces() {
            return completedTraces;
        }
        /**
         * Returns incomplete traces for this partial result.
         * @return immutable recorded incomplete traces
         */
        List<TraceRecord> incompleteTraces() {
            return incompleteTraces;
        }
    }

    /**
     * Runs the search at increasing preemption bounds, stopping at the first bound that produces a
     * failure. Exact search can establish its minimum; approximate search reports an observed bound.
     *
     * <p>{@link LimitExceededException} is deliberately not caught here. It propagates to
     * {@link #run}'s handler, which returns partial results with {@code limitExceeded} set.
     * Swallowing it and continuing to a deeper bound would quietly exceed the caller's budget,
     * which is the one thing a limit must never do.
     *
     * <p>Each bound gets a genuinely fresh store. Reusing one would make deepening <em>narrow</em>
     * rather than widen: states reached at bound 0 are recorded with a count of 0, so every one of
     * them satisfies {@code min <= p} and would be pruned at bound 1.
     * @param program modeled program whose threads are explored
     * @param invariant property to check, or null when no property is supplied
     * @param visitor observer sharing the run’s limits and partial-result capture
     * @param limitState run-local counters and interruption state
     * @return first observed failure, exact exhaustion, or result at the largest allowed bound
     */
    private DfsResult runIterativeDeepening(
            Program program, Invariant invariant, StateVisitor visitor, LimitState limitState) {
        DfsResult lastResult = null;
        // Identity-based: two distinct stores that happen to compare equal must not be conflated.
        // Only external factories need identity history; owned checked stores are fresh by construction.
        Set<StateStore> seenStores = Collections.newSetFromMap(new IdentityHashMap<>());

        for (long k = 0; k <= maxPreemptions; k++) {
            // Each bound is a separate top-level search over a fresh store, so traces found by
            // the previous bound are stale. Cleared per bound; the state counter is not, because
            // maxStates is a total budget across the whole deepening run.
            limitState.partialResult = limitState.partialResult.withTracesCleared();

            StateStore freshStore = newRunStore(program);
            limitState.approximate |= freshStore instanceof ApproximateStateStore;
            if (!symmetryReduction && !seenStores.add(freshStore)) {
                throw new IllegalStateException(
                        "Iterative deepening requires a fresh StateStore per bound, but the configured "
                                + "stateStoreFactory reused an instance. Iterations would share a visited set, "
                                + "so each deeper bound would prune states the previous bound already explored. "
                                + "Use stateStoreFactory(...) with a supplier returning a new store per call.");
            }

            ContextBoundedExplorer explorer = new ContextBoundedExplorer();
            lastResult = explorer.explore(program, invariant, freshStore, visitor, (int) k);

            if (isFailure(lastResult)) {
                return lastResult; // first observed failing bound; approximate search does not prove minimality
            }
            // Only exact membership can establish exhaustion from missing cutoff evidence.
            // Approximate pruning may have hidden the very transition that would expose a cutoff.
            boolean pruned = lastResult.traces().stream()
                    .anyMatch(t -> t.cutoff() != null
                            && t.cutoff().reason() == dev.samhb.interleave.core.CutoffEvidence.Reason.PREEMPTION_BOUND);
            if (!pruned && !(freshStore instanceof ApproximateStateStore)) {
                return lastResult; // exhaustive at k; deeper bounds are redundant
            }
        }
        return lastResult;
    }

    /**
     * Reports whether exploration found a violation or deadlock.
     * @param result completed exploration result
     * @return true if a violation or deadlock was recorded
     */
    private static boolean isFailure(DfsResult result) {
        return result.traces().stream()
                .anyMatch(t -> t.outcome() == TraceOutcome.VIOLATION || t.outcome() == TraceOutcome.DEADLOCK);
    }

    /**
     * Converts exploration counts and trace categories into the public result format.
     * @param result completed exploration result
     * @param program program whose steps were explored
     * @param wallTime elapsed exploration time in milliseconds
     * @param heapDelta observed heap delta in bytes
     * @param limitExceeded whether a configured exploration limit stopped the run
     * @return public result preserving counts, categorized traces, and the interruption flag
     */
    private TestResult convertToTestResult(
            DfsResult result, Program program, long wallTime, long heapDelta, boolean limitExceeded) {
        List<TraceRecord> failingTraces = new ArrayList<>();
        List<TraceRecord> deadlockedTraces = new ArrayList<>();
        List<TraceRecord> completedTraces = new ArrayList<>();
        List<TraceRecord> incompleteTraces = new ArrayList<>();

        TraceReplayer replayer = new TraceReplayer();
        for (Trace trace : result.traces()) {
            TraceRecord record = trace.toRecord();
            if (program != null && program.isSource())
                record = record.withStates(replayer.captureSnapshots(program, trace));
            switch (trace.outcome()) {
                case VIOLATION -> {
                    if (program != null && !program.isSource()) {
                        try {
                            List<StateSnapshot> states = symmetryReduction
                                    ? replayer.captureDeclarativeSnapshots(program, trace)
                                    : replayer.captureSnapshots(program, trace);
                            record = record.withStates(states);
                        } catch (Exception ignored) {
                            // Diagnostic snapshot capture is best-effort
                        }
                    }
                    failingTraces.add(record);
                }
                case DEADLOCK -> {
                    if (program != null && !program.isSource()) {
                        try {
                            List<StateSnapshot> states = symmetryReduction
                                    ? replayer.captureDeclarativeSnapshots(program, trace)
                                    : replayer.captureSnapshots(program, trace);
                            record = record.withStates(states);
                        } catch (Exception ignored) {
                            // Diagnostic snapshot capture is best-effort
                        }
                    }
                    deadlockedTraces.add(record);
                }
                case COMPLETED -> completedTraces.add(record);
                case INCOMPLETE -> incompleteTraces.add(record);
            }
        }

        return new TestResult(
                strategy,
                result.statesExplored(),
                wallTime,
                heapDelta,
                failingTraces,
                deadlockedTraces,
                completedTraces,
                incompleteTraces,
                limitExceeded);
    }

    /**
     * Converts exploration counts and trace categories into the public result format.
     * @param partial partial results captured before a limit interrupted exploration
     * @param wallTime elapsed exploration time in milliseconds
     * @param heapDelta observed heap delta in bytes
     * @param limitExceeded whether a configured exploration limit stopped the run
     * @return public result preserving counts, categorized traces, and the interruption flag
     */
    private TestResult convertToTestResult(
            PartialResult partial, long wallTime, long heapDelta, boolean limitExceeded) {
        return new TestResult(
                strategy,
                partial.statesExplored(),
                wallTime,
                heapDelta,
                partial.failingTraces(),
                partial.deadlockedTraces(),
                partial.completedTraces(),
                partial.incompleteTraces(),
                limitExceeded);
    }

    /**
     * Creates a new {@link Builder} with default configuration:
     * {@link Strategy#DFS}, no invariant, {@link HashingStateStore}, no limits.
     *
     * @return a new builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Fluent builder for {@link InterleaveRunner}.
     */
    public static class Builder implements Serializable {
        /** Creates builder with its default configuration. */
        public Builder() {}

        /** Strategy. */
        private Strategy strategy = Strategy.DFS;
        /** Opt-in checked source/declarative symmetry; ordinary verification remains unchanged. */
        private boolean symmetryReduction;
        /** Selected certified exact backend; membership is allocated only for each run/bound. */
        private SymmetryBackend symmetryBackend = SymmetryBackend.HASHED;
        /** Whether storage selection was explicit and must not be silently ignored. */
        private boolean symmetryBackendExplicit;
        /** Zero means the default exact backend; positive means owned approximate membership. */
        private int symmetryBits;
        /** Probe count for explicitly selected approximate symmetry. */
        private int symmetryHashFunctions;
        /** Zero selects exact bytecode storage; otherwise the owned logical filter budget. */
        private int bytecodeBits;
        /** Probe count for owned bytecode bitstate storage. */
        private int bytecodeHashFunctions;
        /** Whether a caller supplied a store contract that symmetry must not silently ignore. */
        private boolean stateStoreExplicit;
        /** Invariant. */
        private Invariant invariant = null;
        /** State store factory. */
        private Supplier<StateStore> stateStoreFactory = HashingStateStore::new;
        /** Max states. */
        private long maxStates = 0;
        /** Max time. */
        private Duration maxTime = null;
        /** Max preemptions. */
        private int maxPreemptions = ContextBoundedExplorer.DEFAULT_MAX_PREEMPTIONS;
        /** Iterative deepening. */
        private boolean iterativeDeepening = false;
        // Whether the caller named these explicitly, which is what lets build() reject a
        // context-bounded option on a strategy that would silently ignore it.
        /** Max preemptions explicit. */
        private boolean maxPreemptionsExplicit = false;
        /** Iterative deepening explicit. */
        private boolean iterativeDeepeningExplicit = false;

        /**
         * Sets the exploration strategy.
         *
         * @param strategy the strategy to use
         * @return this builder for chained configuration
         */
        public Builder strategy(Strategy strategy) {
            this.strategy = strategy;
            return this;
        }

        /**
         * Selects checked trusted-model orbit search, retaining original execution and trace identities.
         * Requires a built-in strategy and owned storage, plus trusted model/property eligibility checked at run time.
         * For example, builder().symmetryReduction(true).build().run(sourceProgram) explores orbits.
         * @param enabled whether to enable conservative source/declarative symmetry
         * @return this builder
         */
        public Builder symmetryReduction(boolean enabled) {
            this.symmetryReduction = enabled;
            return this;
        }

        /** Selects certified exact storage without implicitly enabling symmetry reduction.
         * Selection is immutable; the runner allocates fresh membership per run and iterative bound.
         * For example, builder().symmetryReduction(true).symmetryBackend(SymmetryBackend.ORDERED).
         * Arbitrary StateStore instances/factories remain unsupported in checked mode.
         * @param backend HASHED for the default or ORDERED for natural-order tree collections
         * @return this builder
         * @throws NullPointerException if backend is null
         */
        public Builder symmetryBackend(SymmetryBackend backend) {
            this.symmetryBackend = java.util.Objects.requireNonNull(backend, "backend");
            this.symmetryBackendExplicit = true;
            return this;
        }

        /** Selects owned approximate membership without implicitly enabling source symmetry.
         * Positive lookups may skip unseen states. The budget covers membership, not total heap.
         * For example, {@code builder().symmetryReduction(true).symmetryBitstate(1_000_003, 4)}.
         * Supports all built-in strategies and rejects explicit exact backends or custom stores at build.
         * Repeated calls replace the previous approximate settings.
         * @param bits positive logical bit capacity
         * @param hashFunctions positive number of probes
         * @return this builder
         * @throws IllegalArgumentException if bits or hashFunctions is not positive
         */
        public Builder symmetryBitstate(int bits, int hashFunctions) {
            if (bits <= 0 || hashFunctions <= 0)
                throw new IllegalArgumentException("Positive bits and probes required");
            this.symmetryBits = bits;
            this.symmetryHashFunctions = hashFunctions;
            return this;
        }

        /** Selects one fresh owned Bloom filter for each bytecode run/iterative bound.
         * Positive membership may discard unseen states; the bit budget is not total JVM memory.
         * Generic run(Program), callbacks/stores and symmetry remain incompatible with this selection.
         * @param bits positive logical bit capacity
         * @param hashFunctions positive probe count
         * @return this builder; repeated calls replace the previous bytecode filter settings
         * @throws IllegalArgumentException for nonpositive arguments */
        public Builder bytecodeBitstate(int bits, int hashFunctions) {
            if (bits <= 0 || hashFunctions <= 0)
                throw new IllegalArgumentException("Positive bits and probes required");
            bytecodeBits = bits;
            bytecodeHashFunctions = hashFunctions;
            return this;
        }

        /**
         * Sets the invariant to check during exploration.
         *
         * @param invariant the invariant, or null for no invariant checking
         * @return this builder for chained configuration
         */
        public Builder invariant(Invariant invariant) {
            this.invariant = invariant;
            return this;
        }

        /**
         * Sets the state store by wrapping a concrete instance in a supplier.
         * Attempts to use {@link StateStore#freshCopy()} for per-run isolation;
         * falls back to the shared instance if the store doesn't support copying.
         * For full isolation, prefer {@link #stateStoreFactory(Supplier)}.
         *
         * @param stateStore a state store instance
         * @return this builder
         */
        public Builder stateStore(StateStore stateStore) {
            this.stateStoreExplicit = true;
            // Accept a concrete instance and wrap in supplier for backward compatibility
            // For true per-run isolation, prefer stateStoreFactory()
            // Uses freshCopy() if available; falls back to shared instance for unsupported types
            this.stateStoreFactory = () -> {
                try {
                    return stateStore.freshCopy();
                } catch (UnsupportedOperationException e) {
                    // Fallback for StateStore implementations without freshCopy()
                    return stateStore;
                }
            };
            return this;
        }

        /**
         * Sets the state store factory. Called once per {@link #run(Program)} to create
         * a fresh store, ensuring complete isolation between runs.
         *
         * @param factory a supplier of new {@link StateStore} instances
         * @return this builder
         */
        public Builder stateStoreFactory(Supplier<StateStore> factory) {
            this.stateStoreExplicit = true;
            this.stateStoreFactory = factory;
            return this;
        }

        /**
         * Sets the maximum number of states to explore before stopping.
         *
         * @param maxStates the limit (0 = no limit)
         * @return this builder
         * @throws IllegalArgumentException if maxStates is negative
         */
        public Builder maxStates(long maxStates) {
            if (maxStates < 0) throw new IllegalArgumentException("maxStates must be non-negative");
            this.maxStates = maxStates;
            return this;
        }

        /**
         * Sets the maximum wall-clock time before stopping.
         *
         * @param maxTime the time limit, or null for no limit
         * @return this builder
         */
        public Builder maxTime(Duration maxTime) {
            this.maxTime = maxTime;
            return this;
        }

        /**
         * Sets the preemption bound for {@link Strategy#CONTEXT_BOUNDED}.
         *
         * @param maxPreemptions the bound; must not be negative
         * @return this builder
         * @throws IllegalArgumentException if maxPreemptions is negative
         */
        public Builder maxPreemptions(int maxPreemptions) {
            if (maxPreemptions < 0) throw new IllegalArgumentException("maxPreemptions must be non-negative");
            this.maxPreemptions = maxPreemptions;
            this.maxPreemptionsExplicit = true;
            return this;
        }

        /**
         * Enables iterative deepening for {@link Strategy#CONTEXT_BOUNDED}: run the search at
         * increasing preemption bounds and stop at the first observed failure. Approximate search
         * cannot prove that the reported failure needs the fewest preemptions.
         *
         * @param iterativeDeepening whether to deepen
         * @return this builder
         */
        public Builder iterativeDeepening(boolean iterativeDeepening) {
            this.iterativeDeepening = iterativeDeepening;
            this.iterativeDeepeningExplicit = true;
            return this;
        }

        /**
         * Builds the runner.
         *
         * @return a configured {@link InterleaveRunner}
         * @throws IllegalArgumentException if a context-bounded option was explicitly set on a
         *         strategy that would ignore it, or symmetry is combined with a null strategy
         *         or an explicitly supplied store/factory, or a backend is selected without symmetry
         */
        public InterleaveRunner build() {
            if (symmetryBits > 0 && (!symmetryReduction || symmetryBackendExplicit || stateStoreExplicit)) {
                throw new IllegalArgumentException(
                        "symmetryBitstate requires symmetry and no explicit backend/store/factory");
            }
            if (symmetryBackendExplicit && !symmetryReduction) {
                throw new IllegalArgumentException("symmetryBackend requires symmetryReduction(true)");
            }
            if (symmetryReduction && (strategy == null || stateStoreExplicit)) {
                throw new IllegalArgumentException(
                        "Symmetry requires a built-in strategy and owned checked storage; explicit stores/factories are unsupported");
            }
            // Only reject an *explicit* set. A caller who never touched these options and chose
            // DFS must keep working; a caller who named a context-bounded option while on another
            // strategy has almost certainly changed strategy and left the option behind, and a
            // run that quietly ignores what was asked for is worse than an exception.
            if (strategy != Strategy.CONTEXT_BOUNDED && maxPreemptionsExplicit) {
                throw new IllegalArgumentException(
                        "maxPreemptions applies only to Strategy.CONTEXT_BOUNDED, but strategy is " + strategy);
            }
            if (strategy != Strategy.CONTEXT_BOUNDED && iterativeDeepeningExplicit) {
                throw new IllegalArgumentException(
                        "iterativeDeepening applies only to Strategy.CONTEXT_BOUNDED, but strategy is " + strategy);
            }
            return new InterleaveRunner(this);
        }
    }
}
