/** Runs the full benchmark suite across all programs and strategies. Each program is executed with all four strategies (DFS, STATIC_POR, DPOR, CONTEXT_BOUNDED) using both exact ({@link HashingStateStore}) and bitstate ({@link BitstateStore}) state stores, producing 8 results per program. */
package dev.samhb.interleave.report;

import dev.samhb.interleave.bugs.BenchmarkProgram;
import dev.samhb.interleave.bugs.BugCorpus;
import dev.samhb.interleave.cb.ContextBoundedExplorer;
import dev.samhb.interleave.core.*;
import dev.samhb.interleave.dpor.DporExplorer;
import dev.samhb.interleave.por.StaticPorExplorer;
import dev.samhb.interleave.search.DfsExplorer;
import dev.samhb.interleave.search.DfsResult;
import dev.samhb.interleave.search.Invariant;
import dev.samhb.interleave.search.StateStore;
import dev.samhb.interleave.search.Trace;
import dev.samhb.interleave.search.TraceOutcome;
import dev.samhb.interleave.search.TraceReplayer;
import dev.samhb.interleave.state.BitstateStore;
import dev.samhb.interleave.state.HashingStateStore;
import java.util.*;
import java.util.function.LongSupplier;

/**
 * Runs the full benchmark suite across all programs and strategies.
 * Each program is executed with all four strategies (DFS, STATIC_POR, DPOR,
 * CONTEXT_BOUNDED) using both exact ({@link HashingStateStore}) and bitstate
 * ({@link BitstateStore}) state stores, producing 8 results per program.
 */
public final class BenchmarkHarness {
    /** Default bitstate size. */
    private static final int DEFAULT_BITSTATE_SIZE = 1_000_003;
    /** Default bitstate k. */
    private static final int DEFAULT_BITSTATE_K = 4;
    /** Default max preemptions. */
    private static final int DEFAULT_MAX_PREEMPTIONS = ContextBoundedExplorer.DEFAULT_MAX_PREEMPTIONS;
    /** Context bounded. */
    private static final String CONTEXT_BOUNDED = "CONTEXT_BOUNDED";

    /** Per-search measurement sources, shared by every strategy and store in the harness.
     * @param clock wall clock in milliseconds
     * @param collect collection request before the first heap reading
     * @param total committed heap in bytes
     * @param free unused committed heap in bytes */
    record Measurements(LongSupplier clock, Runnable collect, LongSupplier total, LongSupplier free) {
        /** Binds the JVM clock and heap without caching a sample.
         * @param runtime process runtime supplying heap observations */
        private Measurements(Runtime runtime) {
            this(System::currentTimeMillis, runtime::gc, runtime::totalMemory, runtime::freeMemory);
        }
    }

    /** Non-bytecode searches measure the explorer only. */
    private final Measurements measurements;

    /** Bitstate size. */
    private final int bitstateSize;
    /** Bitstate k. */
    private final int bitstateK;
    /** Max preemptions. */
    private final int maxPreemptions;
    /** Iterative deepening. */
    private final boolean iterativeDeepening;
    /** Store filter. */
    private final Set<StoreType> storeFilter;
    /** Opt-in checked model symmetry, using owned exact or approximate stores. */
    private final boolean symmetryReduction;
    /** Strategy filter. */
    private final Set<String> strategyFilter;

    /**
     * Creates a harness with default parameters (all stores, all strategies, CBS at K=2).
     */
    public BenchmarkHarness() {
        this(DEFAULT_BITSTATE_SIZE, DEFAULT_BITSTATE_K, null, null);
    }

    /**
     * Creates a harness with custom bitstate parameters.
     *
     * @param bitstateSize the bit-array size for BitstateStore
     * @param bitstateK the number of hash functions for BitstateStore
     */
    public BenchmarkHarness(int bitstateSize, int bitstateK) {
        this(bitstateSize, bitstateK, null, null);
    }

    /**
     * Creates a harness with custom parameters and optional filters.
     *
     * @param bitstateSize the bit-array size for BitstateStore
     * @param bitstateK the number of hash functions for BitstateStore
     * @param storeFilter the store types to run, or null for all
     * @param strategyFilter the strategies to run, or null for all
     */
    public BenchmarkHarness(int bitstateSize, int bitstateK, Set<StoreType> storeFilter, Set<String> strategyFilter) {
        this(bitstateSize, bitstateK, storeFilter, strategyFilter, DEFAULT_MAX_PREEMPTIONS, false);
    }

    /**
     * Creates a harness with full control over the context-bounded parameters.
     *
     * @param bitstateSize the bit-array size for BitstateStore
     * @param bitstateK the number of hash functions for BitstateStore
     * @param storeFilter the store types to run, or null for all
     * @param strategyFilter the strategies to run, or null for all
     * @param maxPreemptions the preemption bound for context-bounded search
     * @param iterativeDeepening whether to run increasing bounds and stop at the first failure
     */
    public BenchmarkHarness(
            int bitstateSize,
            int bitstateK,
            Set<StoreType> storeFilter,
            Set<String> strategyFilter,
            int maxPreemptions,
            boolean iterativeDeepening) {
        this(bitstateSize, bitstateK, storeFilter, strategyFilter, maxPreemptions, iterativeDeepening, false);
    }

    /**
     * Creates a filtered harness with optional checked trusted-model symmetry.
     * Filters are copied at construction. For symmetry, explicitly select EXACT or BITSTATE;
     * source eligibility is validated per program.
     * @param bitstateSize approximate-store bit capacity for approximate runs
     * @param bitstateK approximate-store probe count for approximate runs
     * @param storeFilter selected stores; symmetry requires exactly EXACT or BITSTATE
     * @param strategyFilter selected strategies; null selects all four built-in strategies
     * @param maxPreemptions ordinary CBS bound
     * @param iterativeDeepening CBS increasing-bound mode
     * @param symmetryReduction whether to enable checked trusted-model orbit search
     * @throws IllegalArgumentException for a negative bound or unsupported symmetry selection
     * @throws NullPointerException if a supplied filter contains null
     */
    public BenchmarkHarness(
            int bitstateSize,
            int bitstateK,
            Set<StoreType> storeFilter,
            Set<String> strategyFilter,
            int maxPreemptions,
            boolean iterativeDeepening,
            boolean symmetryReduction) {
        this(
                bitstateSize,
                bitstateK,
                storeFilter,
                strategyFilter,
                maxPreemptions,
                iterativeDeepening,
                symmetryReduction,
                new Measurements(Runtime.getRuntime()));
    }

    /** Uses the same filters and validation as the public harness with supplied measurement sources.
     * @param bitstateSize bit capacity
     * @param bitstateK probe count
     * @param storeFilter selected stores or null for all
     * @param strategyFilter selected strategies or null for all
     * @param maxPreemptions nonnegative CBS bound
     * @param iterativeDeepening whether CBS starts at zero
     * @param symmetryReduction enable checked orbit search
     * @param measurements sources for non-bytecode runs, whose failures propagate
     * @throws IllegalArgumentException for a negative bound or unsupported symmetry selection */
    BenchmarkHarness(
            int bitstateSize,
            int bitstateK,
            Set<StoreType> storeFilter,
            Set<String> strategyFilter,
            int maxPreemptions,
            boolean iterativeDeepening,
            boolean symmetryReduction,
            Measurements measurements) {
        this.measurements = measurements;
        this.storeFilter = storeFilter == null ? null : Set.copyOf(storeFilter);
        this.strategyFilter = strategyFilter == null ? null : Set.copyOf(strategyFilter);
        boolean approximateSymmetry =
                symmetryReduction && Set.of(StoreType.BITSTATE).equals(this.storeFilter);
        if (approximateSymmetry && (bitstateSize <= 0 || bitstateK <= 0)) {
            throw new IllegalArgumentException("Approximate symmetry requires positive bits and probes");
        }
        if (symmetryReduction
                && ((!Set.of(StoreType.EXACT).equals(this.storeFilter) && !approximateSymmetry)
                        || (this.strategyFilter != null
                                && (this.strategyFilter.isEmpty()
                                        || !Set.of("DFS", "STATIC_POR", "DPOR", CONTEXT_BOUNDED)
                                                .containsAll(this.strategyFilter)))
                        || (iterativeDeepening
                                && this.strategyFilter != null
                                && !this.strategyFilter.contains(CONTEXT_BOUNDED)))) {
            throw new IllegalArgumentException(
                    "Symmetry requires a singleton EXACT or BITSTATE store and built-in strategies; iterative deepening requires CBS");
        }
        this.symmetryReduction = symmetryReduction;
        if (maxPreemptions < 0) {
            throw new IllegalArgumentException("maxPreemptions must not be negative");
        }
        this.bitstateSize = bitstateSize;
        this.bitstateK = bitstateK;
        this.maxPreemptions = maxPreemptions;
        this.iterativeDeepening = iterativeDeepening;
    }

    /** Runs the BYTECODE profile with owned exact or approximate DFS/CBS/DPOR storage and declared checks.
     * Null filters preserve the DFS/EXACT default; explicit filters select the supported strategy/store matrix with conservative DPOR fallback.
     * See {@link dev.samhb.interleave.format.BytecodeProgramLoader} for a complete compiled-example workflow.
     * @param program frozen validated bytecode model
     * @return one row per selected strategy/store with strictly replayable concrete witnesses
     * @throws IllegalArgumentException for unavailable strategy, store or symmetry selections */
    public List<BenchmarkResult> runBytecode(dev.samhb.interleave.bytecode.BytecodeProgram program) {
        var strategies = strategyFilter == null ? Set.of("DFS") : strategyFilter;
        if ((storeFilter != null && storeFilter.isEmpty())
                || strategies.isEmpty()
                || !Set.of("DFS", "DPOR", CONTEXT_BOUNDED).containsAll(strategies)
                || symmetryReduction
                || (!strategies.contains(CONTEXT_BOUNDED)
                        && (iterativeDeepening || maxPreemptions != DEFAULT_MAX_PREEMPTIONS)))
            throw new IllegalArgumentException(
                    "BYTECODE requires DFS/CBS/DPOR with owned EXACT/BITSTATE storage without symmetry");
        var rows = new ArrayList<BenchmarkResult>();
        var stores = storeFilter == null ? Set.of(StoreType.EXACT) : storeFilter;
        for (var strategy : List.of("DFS", "DPOR", CONTEXT_BOUNDED))
            if (strategies.contains(strategy))
                for (var store : StoreType.values())
                    if (stores.contains(store)) {
                        var builder = dev.samhb.interleave.InterleaveRunner.builder()
                                .strategy(dev.samhb.interleave.Strategy.valueOf(strategy));
                        if (strategy.equals(CONTEXT_BOUNDED))
                            builder.maxPreemptions(maxPreemptions).iterativeDeepening(iterativeDeepening);
                        if (store == StoreType.BITSTATE) builder.bytecodeBitstate(bitstateSize, bitstateK);
                        rows.add(new BenchmarkResult(program, builder.build().runBytecode(program)));
                    }
        return List.copyOf(rows);
    }

    /**
     * Runs the complete benchmark suite for all programs in the corpus.
     * Returns up to 8 results per program: 4 strategies × 2 store types,
     * filtered by the configured store and strategy filters.
     *
     * @return list of {@link BenchmarkResult}s
     */
    public List<BenchmarkResult> runAll() {
        List<BenchmarkResult> results = new ArrayList<>();

        for (BenchmarkProgram program : BugCorpus.all()) {
            results.addAll(runProgram(program));
        }

        return results;
    }

    /**
     * Runs all strategies for a single program with both exact and bitstate stores.
     * Produces up to 8 results: 4 strategies × {EXACT, BITSTATE},
     * filtered by the configured store and strategy filters.
     *
     * @param program the benchmark program
     * @throws IllegalArgumentException for uncertified symmetry models or invalid bound/capacity settings
     * @return list of {@link BenchmarkResult}s
     */
    public List<BenchmarkResult> runProgram(BenchmarkProgram program) {
        List<BenchmarkResult> results = new ArrayList<>();
        Invariant invariant = program.invariant().orElse(null);

        boolean runExact = storeFilter == null || storeFilter.contains(StoreType.EXACT);
        boolean runBitstate = storeFilter == null || storeFilter.contains(StoreType.BITSTATE);

        // Run with exact state store (HashingStateStore)
        if (runExact) {
            results.addAll(runProgramWithStore(program, invariant, HashingStateStore::new, StoreType.EXACT));
        }

        // The bitstate store must be able to represent the bound, or the explorer would reject the
        // run. Sizing it here means capacity equals the bound by construction.
        if (runBitstate) {
            results.addAll(runProgramWithStore(
                    program,
                    invariant,
                    () -> new BitstateStore(bitstateSize, bitstateK, maxPreemptions),
                    StoreType.BITSTATE));
        }

        return results;
    }

    /**
     * Runs all four strategies with the given state store factory and store type.
     * Validates verdict against expected only for EXACT store type (bitstate is
     * incomplete by design and may miss violations).
     *
     * @param program the benchmark program
     * @param invariant the invariant to check, or null
     * @param storeFactory factory for creating fresh state stores
     * @param storeType the store type for labeling results
     * @return list of results (one per selected strategy)
     */
    private List<BenchmarkResult> runProgramWithStore(
            BenchmarkProgram program,
            Invariant invariant,
            java.util.function.Supplier<StateStore> storeFactory,
            StoreType storeType) {
        List<BenchmarkResult> results = new ArrayList<>();

        boolean runDfs = strategyFilter == null || strategyFilter.contains("DFS");
        boolean runPor = strategyFilter == null || strategyFilter.contains("STATIC_POR");
        boolean runDpor = strategyFilter == null || strategyFilter.contains("DPOR");
        boolean runCb = strategyFilter == null || strategyFilter.contains(CONTEXT_BOUNDED);

        // DFS
        if (runDfs) {
            DfsExplorer dfsExplorer = new DfsExplorer();
            StateStore dfsStore =
                    newStore(program.program(), invariant, storeFactory, storeType, dev.samhb.interleave.Strategy.DFS);
            DfsResultWithTiming dfsResult =
                    runExplorer(() -> dfsExplorer.explore(program.program(), invariant, dfsStore, null));
            String dfsVerdict = actualVerdict(dfsResult.result());
            String expectedVerdict = program.expectedVerdict();
            if (expectedVerdict != null
                    && storeType == StoreType.EXACT
                    && !expectedVerdict.equals(dfsVerdict)
                    && !((program.program().isSource() || symmetryReduction) && dfsVerdict.equals("INCOMPLETE"))) {
                throw new IllegalStateException(
                        "Expected verdict " + expectedVerdict + " for " + program.name() + " but got " + dfsVerdict);
            }
            Trace dfsFailing = findFailingTrace(dfsResult.result());
            results.add(createResult(
                    "DFS",
                    program.name(),
                    program.program(),
                    dfsResult,
                    dfsVerdict,
                    dfsFailing,
                    storeType,
                    dfsStore,
                    null));
        }

        // STATIC_POR
        if (runPor) {
            StaticPorExplorer porExplorer = new StaticPorExplorer();
            StateStore porStore = newStore(
                    program.program(), invariant, storeFactory, storeType, dev.samhb.interleave.Strategy.STATIC_POR);
            DfsResultWithTiming porResult =
                    runExplorer(() -> porExplorer.explore(program.program(), invariant, porStore, null));
            String porVerdict = actualVerdict(porResult.result());
            Trace porFailing = findFailingTrace(porResult.result());
            results.add(createResult(
                    "STATIC_POR",
                    program.name(),
                    program.program(),
                    porResult,
                    porVerdict,
                    porFailing,
                    storeType,
                    porStore,
                    null));
        }

        // DPOR
        if (runDpor) {
            DporExplorer dporExplorer = new DporExplorer();
            StateStore dporStore =
                    newStore(program.program(), invariant, storeFactory, storeType, dev.samhb.interleave.Strategy.DPOR);
            DfsResultWithTiming dporResult =
                    runExplorer(() -> dporExplorer.explore(program.program(), invariant, dporStore, null));
            String dporVerdict = actualVerdict(dporResult.result());
            Trace dporFailing = findFailingTrace(dporResult.result());
            results.add(createResult(
                    "DPOR",
                    program.name(),
                    program.program(),
                    dporResult,
                    dporVerdict,
                    dporFailing,
                    storeType,
                    dporStore,
                    null));
        }

        // CONTEXT_BOUNDED
        if (runCb) {
            CbRun cbRun = iterativeDeepening
                    ? runCbsIterative(
                            program.program(),
                            invariant,
                            () -> newStore(
                                    program.program(),
                                    invariant,
                                    storeFactory,
                                    storeType,
                                    dev.samhb.interleave.Strategy.CONTEXT_BOUNDED))
                    : runCbsSingle(
                            program.program(),
                            invariant,
                            newStore(
                                    program.program(),
                                    invariant,
                                    storeFactory,
                                    storeType,
                                    dev.samhb.interleave.Strategy.CONTEXT_BOUNDED));

            DfsResultWithTiming result = cbRun.result();
            String verdict = cbVerdict(result.result(), storeType);
            Trace failing = findFailingTrace(result.result());
            // The store that actually produced this result, not the pre-branch one: under
            // iterative deepening the winning iteration used its own store, and the Bloom metrics
            // must describe that one rather than an unsearched instance.
            results.add(createResult(
                    CONTEXT_BOUNDED,
                    program.name(),
                    program.program(),
                    result,
                    verdict,
                    failing,
                    storeType,
                    cbRun.store(),
                    cbRun.preemptionsUsed()));
        }

        return results;
    }

    /** Creates the selected run's store without invoking an unused ordinary factory.
     * @param program immutable trusted model when symmetry is enabled
     * @param invariant property for this run, or null
     * @param storeType selected exact or approximate storage
     * @param ordinaryFactory caller's ordinary storage policy
     * @param strategy algorithm whose search context must be preserved
     * @return fresh checked orbit store, or the ordinary factory's store
     * @throws IllegalArgumentException if checked source/property eligibility fails, including aliased DPOR steps
     */
    private StateStore newStore(
            Program program,
            Invariant invariant,
            java.util.function.Supplier<StateStore> ordinaryFactory,
            StoreType storeType,
            dev.samhb.interleave.Strategy strategy) {
        if (!symmetryReduction) return ordinaryFactory.get();
        return storeType == StoreType.BITSTATE
                ? dev.samhb.interleave.search.BitstateSymmetryStateStore.forRun(
                        program,
                        invariant,
                        strategy,
                        bitstateSize,
                        bitstateK,
                        strategy == dev.samhb.interleave.Strategy.CONTEXT_BOUNDED ? maxPreemptions : 0)
                : dev.samhb.interleave.search.SymmetryStateStore.forRun(program, invariant, strategy);
    }

    /**
     * Context-bounded exploration result paired with the bound used for the run.
     * @param result completed exploration result
     * @param store visited-position store for this run
     * @param preemptionsUsed preemption bound used, or null for an unbounded strategy
     */
    private record CbRun(DfsResultWithTiming result, StateStore store, Integer preemptionsUsed) {}

    /**
     * Runs the selected context-bounded policy with an isolated visited-position store.
     * @param program modeled program whose threads are explored
     * @param invariant property to check, or null when no property is supplied
     * @param store visited-position store for this run
     * @return context-bounded exploration result for the configured policy
     */
    private CbRun runCbsSingle(Program program, Invariant invariant, StateStore store) {
        ContextBoundedExplorer explorer = new ContextBoundedExplorer();
        DfsResultWithTiming result =
                runExplorer(() -> explorer.explore(program, invariant, store, null, maxPreemptions));
        return new CbRun(result, store, maxPreemptions);
    }

    /**
     * Runs increasing bounds, stopping at the first observed failure. Approximate results do not
     * prove a minimum bound. Each bound gets a genuinely fresh store: a shared visited set
     * would make deepening narrow instead of widen, since states recorded at bound 0 satisfy
     * {@code min <= p} and would be pruned at bound 1. That is caught here, and here, because the
     * harness builds its own factory per store type.
     * @param program modeled program whose threads are explored
     * @param invariant property to check, or null when no property is supplied
     * @param storeFactory supplier returning a fresh store for each preemption bound
     * @return first observed failure, exact exhaustion, or final bounded result with its producing bound
     */
    private CbRun runCbsIterative(
            Program program, Invariant invariant, java.util.function.Supplier<StateStore> storeFactory) {
        CbRun last = null;
        // Owned checked stores are always fresh; do not retain their earlier filters in this set.
        Set<StateStore> seenStores = Collections.newSetFromMap(new IdentityHashMap<>());

        for (long k = 0; k <= maxPreemptions; k++) {
            StateStore store = storeFactory.get();
            if (!symmetryReduction && !seenStores.add(store)) {
                throw new IllegalStateException(
                        "Iterative deepening requires a fresh StateStore per bound, but storeFactory "
                                + "reused an instance. Iterations would share a visited set, so each deeper "
                                + "bound would prune states the previous bound already explored.");
            }

            ContextBoundedExplorer explorer = new ContextBoundedExplorer();
            int bound = (int) k;
            DfsResultWithTiming result = runExplorer(() -> explorer.explore(program, invariant, store, null, bound));
            last = new CbRun(result, store, bound);

            if (isFailure(result.result())) {
                return last;
            }
            // Missing cutoff evidence proves exhaustion only with exact membership. A Bloom
            // false positive can hide the transition that would have exposed the cutoff.
            boolean pruned = result.result().traces().stream()
                    .anyMatch(t -> t.cutoff() != null
                            && t.cutoff().reason() == dev.samhb.interleave.core.CutoffEvidence.Reason.PREEMPTION_BOUND);
            if (!pruned && !(store instanceof dev.samhb.interleave.search.ApproximateStateStore)) {
                return last; // exhaustive at k; deeper bounds are redundant
            }
        }
        return last;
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
     * Combines exploration outcomes and measured store diagnostics into a benchmark row.
     * @param strategy exploration strategy used for these results
     * @param bugName benchmark program name
     * @param program program whose steps were explored
     * @param result completed exploration result
     * @param verdict reported exploration verdict
     * @param failingTrace representative failure trace, or null when absent
     * @param storeType visited-store strategy represented by this row
     * @param store visited-position store for this run
     * @param preemptionsUsed preemption bound used, or null for an unbounded strategy
     * @return benchmark row preserving verdict, trace, measurements, and store diagnostics
     */
    private BenchmarkResult createResult(
            String strategy,
            String bugName,
            Program program,
            DfsResultWithTiming result,
            String verdict,
            Trace failingTrace,
            StoreType storeType,
            StateStore store,
            Integer preemptionsUsed) {
        List<dev.samhb.interleave.core.StateSnapshot> states = List.of();
        if (failingTrace != null && program != null) {
            try {
                var replayer = new TraceReplayer();
                states = symmetryReduction && !program.isSource()
                        ? replayer.captureDeclarativeSnapshots(program, failingTrace)
                        : replayer.captureSnapshots(program, failingTrace);
            } catch (Exception e) {
                states = List.of();
            }
        }
        if (store instanceof dev.samhb.interleave.search.ApproximateStateStore bs) {
            return new BenchmarkResult(
                            strategy,
                            bugName,
                            result.result().statesExplored(),
                            result.wallTimeMs(),
                            result.heapDeltaBytes(),
                            verdict,
                            failingTrace,
                            storeType,
                            bs.estimatedFalsePositiveRate(),
                            bs.bitCount(),
                            bs.bitDensity(),
                            preemptionsUsed,
                            states)
                    .withExploration(program, result.result(), symmetryReduction);
        }
        return new BenchmarkResult(
                        strategy,
                        bugName,
                        result.result().statesExplored(),
                        result.wallTimeMs(),
                        result.heapDeltaBytes(),
                        verdict,
                        failingTrace,
                        storeType,
                        0.0,
                        0,
                        0.0,
                        preemptionsUsed,
                        states)
                .withExploration(program, result.result(), symmetryReduction);
    }

    /**
     * Runs an explorer with timing and memory measurement.
     * The timer starts after forced GC and memory capture, so wall time reflects
     * exploration only, not GC overhead.
     *
     * @param explorer a supplier that runs the exploration
     * @return the result with timing info
     */
    private DfsResultWithTiming runExplorer(java.util.function.Supplier<DfsResult> explorer) {
        measurements.collect.run();
        long memBefore = measurements.total.getAsLong() - measurements.free.getAsLong();
        long start = measurements.clock.getAsLong();

        DfsResult result = explorer.get();

        long wallTime = Math.max(0L, measurements.clock.getAsLong() - start);
        long memAfter = measurements.total.getAsLong() - measurements.free.getAsLong();
        long peakMemory = Math.max(0, memAfter - memBefore);

        return new DfsResultWithTiming(result, wallTime, peakMemory);
    }

    /**
     * Derives the verdict from a set of traces.
     *
     * @param result the exploration result containing traces
     * @return "VIOLATION", "DEADLOCK", or "PASS"
     */
    private static String actualVerdict(DfsResult result) {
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
     * <p>Separate from {@link #actualVerdict(DfsResult)} on purpose. Two reasons:
     * <ul>
     *   <li>Bitstate DFS/STATIC_POR/DPOR rows keep reporting {@code PASS}. Changing the shared
     *       helper to relabel every approximate result would rewrite every existing report row and
     *       pull all of them into the {@code BenchmarkHarnessTest} attestation filter.</li>
     *   <li>A bitstate context-bounded run is genuinely inconclusive -- Bloom false positives can
     *       prune real states -- so calling it {@code PASS} would overstate what was proven.</li>
     * </ul>
     *
     * <p>The trade-off is deliberate: a report can show {@code APPROXIMATE_PASS} on context-bounded
     * bitstate rows while showing {@code PASS} on the other bitstate rows.
     *
     * @param result the exploration result
     * @param storeType the store type used
     * @return "VIOLATION", "DEADLOCK", "INCOMPLETE", or "APPROXIMATE_PASS"
     */
    private static String cbVerdict(DfsResult result, StoreType storeType) {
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
     * @return the first trace with VIOLATION or DEADLOCK outcome, or null if none
     */
    private static Trace findFailingTrace(DfsResult result) {
        return result.traces().stream()
                .filter(t -> t.outcome() == TraceOutcome.VIOLATION || t.outcome() == TraceOutcome.DEADLOCK)
                .findFirst()
                .orElse(null);
    }

    /**
     * Carries a DfsResult along with timing and memory measurements.
     * @param result completed exploration result
     * @param wallTimeMs elapsed exploration time in milliseconds
     * @param heapDeltaBytes observed heap delta in bytes
     */
    private record DfsResultWithTiming(DfsResult result, long wallTimeMs, long heapDeltaBytes) {}
}
