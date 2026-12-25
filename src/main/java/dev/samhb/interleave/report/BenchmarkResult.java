/** Immutable result of a single benchmark run (one strategy + one store type). */
package dev.samhb.interleave.report;

import dev.samhb.interleave.core.CutoffEvidence;
import dev.samhb.interleave.core.Program;
import dev.samhb.interleave.core.StateSnapshot;
import dev.samhb.interleave.search.DfsResult;
import dev.samhb.interleave.search.Trace;
import dev.samhb.interleave.search.TraceOutcome;
import dev.samhb.interleave.search.TraceReplayer;
import java.util.List;
import java.util.Optional;

/**
 * Immutable result of a single benchmark run (one strategy + one store type).
 */
public final class BenchmarkResult {
    /** Actual frozen BYTECODE model; unavailable to arbitrary legacy row constructors. */
    private final dev.samhb.interleave.bytecode.BytecodeProgram bytecodeProgram;
    /** Owned BYTECODE run including every terminal category. */
    private final dev.samhb.interleave.TestResult bytecodeResult;

    /** Whether this row counts checked model representative visits. */
    private final boolean symmetryReduction;
    /** Strategy. */
    private final String strategy;
    /** Bug name. */
    private final String bugName;
    /** States explored. */
    private final long statesExplored;
    /** Wall time ms. */
    private final long wallTimeMs;
    /** Heap delta bytes. */
    private final long heapDeltaBytes;
    /** Verdict. */
    private final String verdict;
    /** Failing trace. */
    private final Trace failingTrace;
    /** Store type. */
    private final StoreType storeType;
    /** Estimated false positive rate. */
    private final double estimatedFalsePositiveRate;
    /** Bitstate bit count. */
    private final int bitstateBitCount;
    /** Bitstate bit density. */
    private final double bitstateBitDensity;
    /** Preemptions used. */
    private final Integer preemptionsUsed;
    /** State snapshots. */
    private final List<StateSnapshot> states;
    /** Additional incomplete evidence; empty for legacy constructor calls. */
    private final List<Trace> incompleteTraces;
    /** Source-model reporting marker. */
    private final boolean sourceModel;
    /** Snapshots for the representative incomplete prefix. */
    private final List<StateSnapshot> incompleteStates;

    /**
     * Creates a result with the exact store type (backward compatible).
     *
     * @param strategy the strategy name (e.g., "DFS", "STATIC_POR", "DPOR")
     * @param bugName the benchmark program name
     * @param statesExplored number of states explored
     * @param wallTimeMs wall-clock time in milliseconds
     * @param heapDeltaBytes heap memory delta in bytes
     * @param verdict the verdict ("PASS", "VIOLATION", "DEADLOCK")
     */
    public BenchmarkResult(
            String strategy,
            String bugName,
            long statesExplored,
            long wallTimeMs,
            long heapDeltaBytes,
            String verdict) {
        this(
                strategy,
                bugName,
                statesExplored,
                wallTimeMs,
                heapDeltaBytes,
                verdict,
                null,
                StoreType.EXACT,
                0.0,
                0,
                0.0,
                null);
    }

    /**
     * Creates a result with the exact store type and failing trace (backward compatible).
     *
     * @param strategy the strategy name
     * @param bugName the benchmark program name
     * @param statesExplored number of states explored
     * @param wallTimeMs wall-clock time in milliseconds
     * @param heapDeltaBytes heap memory delta in bytes
     * @param verdict the verdict
     * @param failingTrace the failing trace, or null if none
     */
    public BenchmarkResult(
            String strategy,
            String bugName,
            long statesExplored,
            long wallTimeMs,
            long heapDeltaBytes,
            String verdict,
            Trace failingTrace) {
        this(
                strategy,
                bugName,
                statesExplored,
                wallTimeMs,
                heapDeltaBytes,
                verdict,
                failingTrace,
                StoreType.EXACT,
                0.0,
                0,
                0.0,
                null);
    }

    /**
     * Creates a result with an explicit store type (for bitstate results).
     *
     * @param strategy the strategy name
     * @param bugName the benchmark program name
     * @param statesExplored number of states explored
     * @param wallTimeMs wall-clock time in milliseconds
     * @param heapDeltaBytes heap memory delta in bytes
     * @param verdict the verdict
     * @param storeType the store type (EXACT or BITSTATE)
     */
    public BenchmarkResult(
            String strategy,
            String bugName,
            long statesExplored,
            long wallTimeMs,
            long heapDeltaBytes,
            String verdict,
            StoreType storeType) {
        this(
                strategy,
                bugName,
                statesExplored,
                wallTimeMs,
                heapDeltaBytes,
                verdict,
                null,
                storeType,
                0.0,
                0,
                0.0,
                null);
    }

    /**
     * Creates a result with an explicit store type and failing trace (no bitstate metrics).
     *
     * @param strategy the strategy name
     * @param bugName the benchmark program name
     * @param statesExplored number of states explored
     * @param wallTimeMs wall-clock time in milliseconds
     * @param heapDeltaBytes heap memory delta in bytes
     * @param verdict the verdict
     * @param failingTrace the failing trace, or null if none
     * @param storeType the store type (EXACT or BITSTATE)
     */
    public BenchmarkResult(
            String strategy,
            String bugName,
            long statesExplored,
            long wallTimeMs,
            long heapDeltaBytes,
            String verdict,
            Trace failingTrace,
            StoreType storeType) {
        this(
                strategy,
                bugName,
                statesExplored,
                wallTimeMs,
                heapDeltaBytes,
                verdict,
                failingTrace,
                storeType,
                0.0,
                0,
                0.0,
                null);
    }

    /**
     * Full constructor with all fields including bitstate metrics.
     *
     * @param strategy the strategy name
     * @param bugName the benchmark program name
     * @param statesExplored number of states explored
     * @param wallTimeMs wall-clock time in milliseconds
     * @param heapDeltaBytes heap memory delta in bytes
     * @param verdict the verdict
     * @param failingTrace the failing trace, or null if none
     * @param storeType the store type (EXACT or BITSTATE)
     * @param estimatedFalsePositiveRate estimated false-positive rate for bitstate (0 for exact)
     * @param bitstateBitCount number of bits set in the bit vector (0 for exact)
     * @param bitstateBitDensity fraction of bits set in [0,1] (0 for exact)
     */
    public BenchmarkResult(
            String strategy,
            String bugName,
            long statesExplored,
            long wallTimeMs,
            long heapDeltaBytes,
            String verdict,
            Trace failingTrace,
            StoreType storeType,
            double estimatedFalsePositiveRate,
            int bitstateBitCount,
            double bitstateBitDensity) {
        this(
                strategy,
                bugName,
                statesExplored,
                wallTimeMs,
                heapDeltaBytes,
                verdict,
                failingTrace,
                storeType,
                estimatedFalsePositiveRate,
                bitstateBitCount,
                bitstateBitDensity,
                null);
    }

    /**
     * Full constructor including the preemption bound that produced this row.
     *
     * @param preemptionsUsed the preemption bound the search actually ran at, or null for
     *        strategies that have no bound. Boxed because {@code null} is meaningful and must stay
     *        distinct from {@code 0}, which is a legal bound.
     * @param strategy exploration strategy used for these results
     * @param bugName benchmark program name
     * @param statesExplored number of explored configurations
     * @param wallTimeMs elapsed exploration time in milliseconds
     * @param heapDeltaBytes observed heap delta in bytes
     * @param verdict reported exploration verdict
     * @param failingTrace representative failure trace, or null when absent
     * @param storeType visited-store strategy represented by this row
     * @param estimatedFalsePositiveRate estimated Bloom-filter false-positive rate; zero for an exact store
     * @param bitstateBitCount number of set bits in the Bloom filter
     * @param bitstateBitDensity fraction of Bloom-filter bits that are set
     */
    public BenchmarkResult(
            String strategy,
            String bugName,
            long statesExplored,
            long wallTimeMs,
            long heapDeltaBytes,
            String verdict,
            Trace failingTrace,
            StoreType storeType,
            double estimatedFalsePositiveRate,
            int bitstateBitCount,
            double bitstateBitDensity,
            Integer preemptionsUsed) {
        this(
                strategy,
                bugName,
                statesExplored,
                wallTimeMs,
                heapDeltaBytes,
                verdict,
                failingTrace,
                storeType,
                estimatedFalsePositiveRate,
                bitstateBitCount,
                bitstateBitDensity,
                preemptionsUsed,
                List.of());
    }

    /**
     * Creates a benchmark row with full parameters and state snapshots.
     * @param strategy exploration strategy used for these results
     * @param bugName benchmark program name
     * @param statesExplored number of explored configurations
     * @param wallTimeMs elapsed exploration time in milliseconds
     * @param heapDeltaBytes observed heap delta in bytes
     * @param verdict reported exploration verdict
     * @param failingTrace representative failure trace, or null when absent
     * @param storeType visited-store strategy represented by this row
     * @param estimatedFalsePositiveRate estimated Bloom-filter false-positive rate; zero for an exact store
     * @param bitstateBitCount number of set bits in the Bloom filter
     * @param bitstateBitDensity fraction of Bloom-filter bits that are set
     * @param preemptionsUsed the preemption bound the search actually ran at, or null
     * @param states captured state snapshots along the failing trace
     */
    public BenchmarkResult(
            String strategy,
            String bugName,
            long statesExplored,
            long wallTimeMs,
            long heapDeltaBytes,
            String verdict,
            Trace failingTrace,
            StoreType storeType,
            double estimatedFalsePositiveRate,
            int bitstateBitCount,
            double bitstateBitDensity,
            Integer preemptionsUsed,
            List<StateSnapshot> states) {
        this.bytecodeProgram = null;
        this.bytecodeResult = null;
        this.symmetryReduction = false;
        this.strategy = strategy;
        this.bugName = bugName;
        this.statesExplored = statesExplored;
        this.wallTimeMs = wallTimeMs;
        this.heapDeltaBytes = heapDeltaBytes;
        this.verdict = verdict;
        this.failingTrace = failingTrace;
        this.storeType = storeType;
        this.estimatedFalsePositiveRate = estimatedFalsePositiveRate;
        this.bitstateBitCount = bitstateBitCount;
        this.bitstateBitDensity = bitstateBitDensity;
        this.preemptionsUsed = preemptionsUsed;
        this.states = states == null ? List.of() : List.copyOf(states);
        this.incompleteTraces = List.of();
        this.incompleteStates = List.of();
        this.sourceModel = false;
    }

    /** Copies a row, adjusts source/checked symmetry bitstate PASS to APPROXIMATE_PASS, and retains incomplete prefixes.
     * Snapshot capture for the first incomplete source prefix is best-effort, matching the failing
     * snapshot policy in BenchmarkHarness; replay failures leave snapshots empty and retain evidence.
     * @param row immutable benchmark row whose counts and existing failure snapshots are preserved
     * @param program executed model, or null when no source identity or replay context is available
     * @param result exploration evidence whose INCOMPLETE traces are retained in encounter order
     * @param symmetryReduction whether checked model orbit search produced this row
     */
    private BenchmarkResult(BenchmarkResult row, Program program, DfsResult result, boolean symmetryReduction) {
        if (row.bytecodeResult != null)
            throw new IllegalArgumentException("BYTECODE rows cannot be relabeled with legacy exploration");
        this.bytecodeProgram = null;
        this.bytecodeResult = null;
        this.symmetryReduction = symmetryReduction;
        this.strategy = row.strategy;
        this.bugName = row.bugName;
        this.statesExplored = row.statesExplored;
        this.wallTimeMs = row.wallTimeMs;
        this.heapDeltaBytes = row.heapDeltaBytes;
        this.sourceModel = program != null && program.isSource();
        this.verdict =
                (sourceModel || symmetryReduction) && row.verdict.equals("PASS") && row.storeType == StoreType.BITSTATE
                        ? "APPROXIMATE_PASS"
                        : row.verdict;
        this.failingTrace = row.failingTrace;
        this.storeType = row.storeType;
        this.estimatedFalsePositiveRate = row.estimatedFalsePositiveRate;
        this.bitstateBitCount = row.bitstateBitCount;
        this.bitstateBitDensity = row.bitstateBitDensity;
        this.preemptionsUsed = row.preemptionsUsed;
        this.states = row.states;
        this.incompleteTraces = result.traces().stream()
                .filter(t -> t.outcome() == TraceOutcome.INCOMPLETE)
                .toList();
        List<StateSnapshot> snapshots = List.of();
        if (sourceModel && !incompleteTraces.isEmpty()) {
            try {
                snapshots = new TraceReplayer().captureSnapshots(program, incompleteTraces.getFirst());
            } catch (RuntimeException e) {
                // Optional display snapshots must not discard the exploration row or its evidence.
                snapshots = List.of();
            }
        }
        this.incompleteStates = snapshots;
    }

    /** Creates a BYTECODE row only from the harness's owned execution.
     * @param program frozen executed model
     * @param result actual run with bound storage precision */
    BenchmarkResult(dev.samhb.interleave.bytecode.BytecodeProgram program, dev.samhb.interleave.TestResult result) {
        this.bytecodeProgram = program;
        this.bytecodeResult = result;
        this.symmetryReduction = false;
        this.sourceModel = false;
        this.strategy = result.strategy().name();
        this.bugName = program.modelClass();
        this.statesExplored = result.statesExplored();
        this.wallTimeMs = result.wallTimeMs();
        this.heapDeltaBytes = result.heapDeltaBytes();
        var storage = result.bytecodeStorage();
        boolean approximate = storage != null && storage.bits() > 0;
        this.verdict = result.hasViolation() || !result.deadlockedTraces().isEmpty()
                ? "VIOLATION"
                : result.hasIncomplete() || result.limitExceeded()
                        ? "INCOMPLETE"
                        : approximate ? "APPROXIMATE_PASS" : "PASS";
        this.failingTrace = null;
        this.storeType = approximate ? StoreType.BITSTATE : StoreType.EXACT;
        this.estimatedFalsePositiveRate = storage == null ? 0 : storage.estimatedFalsePositiveRate();
        this.bitstateBitCount = storage == null ? 0 : storage.occupiedBits();
        this.bitstateBitDensity = storage == null ? 0 : storage.density();
        this.preemptionsUsed = result.bytecodeIdentity().maxPreemptions();
        this.states = List.of();
        this.incompleteTraces = List.of();
        this.incompleteStates = List.of();
    }

    /** Returns the actual frozen model for report-owned replay.
     * @return model, or null for legacy rows */
    dev.samhb.interleave.bytecode.BytecodeProgram bytecodeProgram() {
        return bytecodeProgram;
    }

    /** Returns owned typed evidence without projecting it into SOURCE traces.
     * @return run, or null for legacy rows */
    dev.samhb.interleave.TestResult bytecodeResult() {
        return bytecodeResult;
    }

    /**
     * Attaches run evidence without altering legacy public constructor contracts.
     * @param program executed model, or null when no replay context is available
     * @param result actual exploration evidence
     * @return a new row preserving all counts and diagnostics
     * @throws IllegalArgumentException if this BYTECODE row would be relabeled with legacy evidence
     */
    public BenchmarkResult withExploration(Program program, DfsResult result) {
        return new BenchmarkResult(this, program, result, symmetryReduction);
    }

    /** Attaches actual checked exploration mode alongside the ordinary source evidence.
     * @param program executed trusted model
     * @param result actual concrete representative evidence
     * @param symmetryReduction whether checked model orbit search was selected
     * @return immutable row with mode and evidence preserved
     */
    BenchmarkResult withExploration(Program program, DfsResult result, boolean symmetryReduction) {
        return new BenchmarkResult(this, program, result, symmetryReduction);
    }

    /** Returns whether this row counts checked model representative visits.
     * @return true for explicitly selected checked model symmetry
     */
    public boolean symmetryReduction() {
        return symmetryReduction;
    }

    /** Returns immutable bounded prefixes.
     * @return immutable bounded prefixes
     */
    public List<Trace> incompleteTraces() {
        return incompleteTraces;
    }
    /** Returns representative incomplete prefix snapshots.
     * @return representative incomplete prefix snapshots
     */
    public List<StateSnapshot> incompleteStates() {
        return incompleteStates;
    }
    /** Returns whether source-specific guarantees apply.
     * @return whether source-specific guarantees apply
     */
    public boolean sourceModel() {
        return sourceModel;
    }
    /** Returns distinct cutoff reasons in stable enum order.
     * @return distinct cutoff reasons in stable enum order
     */
    public List<CutoffEvidence.Reason> incompletenessReasons() {
        return incompleteTraces.stream()
                .map(Trace::cutoff)
                .filter(java.util.Objects::nonNull)
                .map(CutoffEvidence::reason)
                .distinct()
                .sorted()
                .toList();
    }

    /**
     * Returns the strategy name.
     *
     * @return strategy used to produce this result
     */
    public String strategy() {
        return strategy;
    }

    /**
     * Returns the benchmark program name.
     *
     * @return the bug/program name
     */
    public String bugName() {
        return bugName;
    }

    /**
     * Returns the number of states explored.
     *
     * @return number of visited search positions
     */
    public long statesExplored() {
        return statesExplored;
    }

    /**
     * Returns the wall-clock time in milliseconds.
     *
     * @return elapsed wall-clock time in milliseconds
     */
    public long wallTimeMs() {
        return wallTimeMs;
    }

    /**
     * Returns the heap memory delta in bytes.
     *
     * @return observed heap-usage difference in bytes; may be negative after garbage collection
     */
    public long heapDeltaBytes() {
        return heapDeltaBytes;
    }

    /**
     * Returns the reported verdict, including source-model qualification.
     *
     * @return stored verdict; source rows may include {@code APPROXIMATE_PASS} or {@code INCOMPLETE}
     */
    public String verdict() {
        return verdict;
    }

    /**
     * Returns the failing trace if a violation was found.
     *
     * @return optional failing trace
     */
    public Optional<Trace> failingTrace() {
        return Optional.ofNullable(failingTrace);
    }

    /**
     * Returns the store type used for this run.
     *
     * @return EXACT for HashingStateStore, BITSTATE for BitstateStore
     */
    public StoreType storeType() {
        return storeType;
    }

    /**
     * Returns the estimated false-positive rate for bitstate runs.
     * Zero for exact runs.
     *
     * @return estimated FPR in [0, 1]
     */
    public double estimatedFalsePositiveRate() {
        return estimatedFalsePositiveRate;
    }

    /**
     * Returns the number of bits set in the bit vector for bitstate runs.
     * Zero for exact runs.
     *
     * @return bit cardinality
     */
    public int bitstateBitCount() {
        return bitstateBitCount;
    }

    /**
     * Returns the fraction of bits set for bitstate runs.
     * Zero for exact runs.
     *
     * @return bit density in [0, 1]
     */
    public double bitstateBitDensity() {
        return bitstateBitDensity;
    }

    /**
     * Returns the preemption bound that produced this row, or null for strategies that have no
     * bound.
     *
     * <p>This is the bound the search actually ran at, which under iterative deepening is the
     * first observed producing bound -- not necessarily a proven minimum with approximate membership. Reporting the ceiling
     * after the search stopped early would misstate how much was explored.
     *
     * @return the preemption bound, or null if not applicable
     */
    public Integer preemptionsUsed() {
        return preemptionsUsed;
    }

    /**
     * Returns captured state snapshots for the failing trace, if available.
     * @return immutable ordered state snapshots
     */
    public List<StateSnapshot> states() {
        return states;
    }
}
