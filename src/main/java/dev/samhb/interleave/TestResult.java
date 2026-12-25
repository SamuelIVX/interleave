/** Public verification outcome with categorized traces, measurements, and limit status. */
package dev.samhb.interleave;

import dev.samhb.interleave.core.CutoffEvidence;
import dev.samhb.interleave.core.ResourceLimitReason;
import java.io.Serializable;
import java.util.List;

/**
 * Public verification outcome with categorized traces, measurements, and limit status.
 * <p>Native Java object streams are specific to the writer's library build, with no stable
 * cross-build serial UID. Class changes can cause {@link java.io.InvalidClassException}, even
 * for ordinary results. Read stored streams with the original build and export {@link #toJson()}
 * before upgrading; JSON compatibility is separate from Java object-stream compatibility.
 * A changed UID deliberately prevents older readers from silently dropping symmetry metadata.
 */
public final class TestResult implements Serializable {
    /** Bytecode run identity and owned storage measurements, retained even when filtering finds no witness.
     * @param identity validated artifact/profile/strategy identity
     * @param bits zero for exact, otherwise positive logical filter capacity
     * @param hashFunctions zero for exact, otherwise positive probes
     * @param occupiedBits actual occupied logical positions, never a coverage guarantee */
    public record BytecodeStorage(
            dev.samhb.interleave.core.BytecodeEvidence.Identity identity, int bits, int hashFunctions, int occupiedBits)
            implements Serializable {
        /** Rejects inconsistent storage or occupancy metadata. */
        public BytecodeStorage {
            java.util.Objects.requireNonNull(identity);
            if (bits < 0
                    || hashFunctions < 0
                    || (bits == 0) != (hashFunctions == 0)
                    || occupiedBits < 0
                    || occupiedBits > bits) throw new IllegalArgumentException("Invalid bytecode storage metadata");
        }
        /** Reports the actual logical bit density, not calibrated exploration coverage.
         * @return zero for exact, otherwise occupied bits divided by logical capacity */
        public double density() {
            return bits == 0 ? 0 : (double) occupiedBits / bits;
        }
        /** Estimates probe coincidence under an idealized independent-hash assumption.
         * @return zero for exact, otherwise density to the probe count; not a coverage guarantee */
        public double estimatedFalsePositiveRate() {
            return bits == 0 ? 0 : Math.pow(density(), hashFunctions);
        }
    }
    /** Owned bytecode selection, absent for legacy/source results. */
    private final BytecodeStorage bytecodeStorage;
    /** True only for checked model orbit search results. */
    private final boolean symmetryReduction;
    /** Strategy. */
    private final Strategy strategy;
    /** States explored. */
    private final long statesExplored;
    /** Wall time ms. */
    private final long wallTimeMs;
    /** Heap delta bytes. */
    private final long heapDeltaBytes;
    /** Failing traces. */
    private final List<TraceRecord> failingTraces;
    /** Deadlocked traces. */
    private final List<TraceRecord> deadlockedTraces;
    /** Completed traces. */
    private final List<TraceRecord> completedTraces;
    /** Incomplete traces. */
    private final List<TraceRecord> incompleteTraces;
    /** Limit exceeded. */
    private final boolean limitExceeded;
    /** Whether an approximate store participated in this known run. */
    private final Boolean approximate;
    /** Source reporting classification. */
    private final boolean sourceModel;
    /** Explicit cause of a resource interruption, if known. */
    private final ResourceLimitReason resourceLimitReason;
    /** Actual source path at a known resource interruption, absent otherwise. */
    private final ResourcePrefix resourcePrefix;

    /**
     * Creates test result from the supplied values.
     * @param strategy exploration strategy used for these results
     * @param statesExplored number of explored configurations
     * @param wallTimeMs elapsed exploration time in milliseconds
     * @param heapDeltaBytes observed heap delta in bytes
     * @param failingTraces traces ending in a property violation
     * @param deadlockedTraces traces ending in deadlock
     * @param completedTraces traces whose threads all terminate
     * @param incompleteTraces traces stopped before a terminal verdict
     * @param limitExceeded whether a configured exploration limit stopped the run
     */
    public TestResult(
            Strategy strategy,
            long statesExplored,
            long wallTimeMs,
            long heapDeltaBytes,
            List<TraceRecord> failingTraces,
            List<TraceRecord> deadlockedTraces,
            List<TraceRecord> completedTraces,
            List<TraceRecord> incompleteTraces,
            boolean limitExceeded) {
        this.strategy = strategy;
        this.statesExplored = statesExplored;
        this.wallTimeMs = wallTimeMs;
        this.heapDeltaBytes = heapDeltaBytes;
        this.failingTraces = List.copyOf(failingTraces);
        this.deadlockedTraces = List.copyOf(deadlockedTraces);
        this.completedTraces = List.copyOf(completedTraces);
        this.incompleteTraces = List.copyOf(incompleteTraces);
        this.limitExceeded = limitExceeded;
        this.approximate = null;
        this.symmetryReduction = false;
        this.sourceModel = false;
        this.resourceLimitReason = null;
        this.resourcePrefix = null;
        this.bytecodeStorage = null;
    }

    /** Copies immutable results while attaching per-run reporting identity.
     * @param result immutable outcome buckets and measurements to retain
     * @param sourceModel whether source reporting rules apply
     * @param reason resource cause, or null
     * @param approximate true/false for a known store guarantee, null when unavailable
     * @param symmetryReduction whether this result counts checked model representative visits
     * @param resourcePrefix captured resource path, or null
     * @throws IllegalArgumentException if the supplied run metadata contradicts a captured prefix
     */
    private TestResult(
            TestResult result,
            boolean sourceModel,
            ResourceLimitReason reason,
            Boolean approximate,
            boolean symmetryReduction,
            ResourcePrefix resourcePrefix) {
        this(result, sourceModel, reason, approximate, symmetryReduction, resourcePrefix, result.bytecodeStorage);
    }

    /** Copies an immutable result and binds explicit bytecode storage without manufacturing a trace.
     * @param result original outcome buckets
     * @param sourceModel source reporting classification
     * @param reason actual external interruption
     * @param approximate known membership precision
     * @param symmetryReduction checked symmetry flag
     * @param resourcePrefix source-only captured resource path
     * @param bytecodeStorage owned bytecode identity and measurements, otherwise null */
    private TestResult(
            TestResult result,
            boolean sourceModel,
            ResourceLimitReason reason,
            Boolean approximate,
            boolean symmetryReduction,
            ResourcePrefix resourcePrefix,
            BytecodeStorage bytecodeStorage) {
        this.bytecodeStorage = bytecodeStorage;
        this.strategy = result.strategy;
        this.statesExplored = result.statesExplored;
        this.wallTimeMs = result.wallTimeMs;
        this.heapDeltaBytes = result.heapDeltaBytes;
        this.failingTraces = result.failingTraces;
        this.deadlockedTraces = result.deadlockedTraces;
        this.completedTraces = result.completedTraces;
        this.incompleteTraces = result.incompleteTraces;
        this.limitExceeded = result.limitExceeded;
        this.sourceModel = sourceModel;
        this.resourceLimitReason = reason;
        this.approximate = approximate;
        this.symmetryReduction = symmetryReduction;
        if (resourcePrefix != null && (!sourceModel || !limitExceeded || reason != resourcePrefix.reason())) {
            throw new IllegalArgumentException("Resource prefix requires matching source resource-stop metadata");
        }
        this.resourcePrefix = resourcePrefix;
        if (bytecodeStorage != null) bytecodeIdentity();
    }

    /**
     * Attaches run identity without changing the legacy constructors.
     * @param sourceModel whether the input was compiled source
     * @param reason resource stop cause, or null
     * @return immutable enriched result
     * @throws IllegalArgumentException if source/reason metadata contradicts an existing resource prefix
     */
    public TestResult withRunMetadata(boolean sourceModel, ResourceLimitReason reason) {
        return new TestResult(this, sourceModel, reason, approximate, symmetryReduction, resourcePrefix);
    }

    /**
     * Attaches source reporting guarantees from the stores actually used by the run.
     * @param sourceModel whether the input was compiled source
     * @param reason resource stop cause, or null
     * @param approximate whether an approximate store participated
     * @return immutable enriched result
     * @throws IllegalArgumentException if source/reason metadata contradicts an existing resource prefix
     */
    public TestResult withRunMetadata(boolean sourceModel, ResourceLimitReason reason, boolean approximate) {
        return new TestResult(this, sourceModel, reason, approximate, symmetryReduction, resourcePrefix);
    }

    /** Attaches the checked mode after the runner has validated and executed symmetry search.
     * @return immutable result preserving run metadata and representative witnesses
     */
    TestResult withSymmetryReduction() {
        return new TestResult(this, sourceModel, resourceLimitReason, approximate, true, resourcePrefix);
    }

    /** Attaches a runner-owned source prefix without changing outcome categories or accounting.
     * @param prefix immutable actual interrupted prefix
     * @return result retaining all existing run metadata
     * @throws NullPointerException if prefix is null
     * @throws IllegalArgumentException if the prefix contradicts this result's source/stop metadata
     */
    TestResult withResourcePrefix(ResourcePrefix prefix) {
        return new TestResult(
                this,
                sourceModel,
                resourceLimitReason,
                approximate,
                symmetryReduction,
                java.util.Objects.requireNonNull(prefix, "prefix"));
    }

    /** Returns the actual source prefix captured at a known resource stop, independently of cutoffs.
     * @return empty for successful, legacy or unattributed interruptions
     */
    public java.util.Optional<ResourcePrefix> resourcePrefix() {
        return java.util.Optional.ofNullable(resourcePrefix);
    }

    /** Returns whether counts refer to checked model orbit representatives.
     * @return true for explicitly selected checked model symmetry
     */
    public boolean symmetryReduction() {
        return symmetryReduction;
    }

    /** Returns resource stop cause, or null when no resource check stopped this run.
     * @return resource stop cause, or null when no resource check stopped this run
     */
    public ResourceLimitReason resourceLimitReason() {
        return resourceLimitReason;
    }
    /** Returns all recorded bound causes in stable enum order.
     * @return all recorded bound causes in stable enum order
     */
    public List<CutoffEvidence.Reason> incompletenessReasons() {
        return incompleteTraces.stream()
                .map(TraceRecord::evidence)
                .filter(java.util.Objects::nonNull)
                .map(dev.samhb.interleave.core.TraceEvidence::cutoff)
                .filter(java.util.Objects::nonNull)
                .map(CutoffEvidence::reason)
                .distinct()
                .sorted()
                .toList();
    }

    /**
     * Creates a result with no INCOMPLETE traces. Kept so the pre-context-bounded call signature
     * keeps compiling and produces exactly the output it did before.
     * @param strategy exploration strategy used for these results
     * @param statesExplored number of explored configurations
     * @param wallTimeMs elapsed exploration time in milliseconds
     * @param heapDeltaBytes observed heap delta in bytes
     * @param failingTraces traces ending in a property violation
     * @param deadlockedTraces traces ending in deadlock
     * @param completedTraces traces whose threads all terminate
     * @param limitExceeded whether a configured exploration limit stopped the run
     */
    public TestResult(
            Strategy strategy,
            long statesExplored,
            long wallTimeMs,
            long heapDeltaBytes,
            List<TraceRecord> failingTraces,
            List<TraceRecord> deadlockedTraces,
            List<TraceRecord> completedTraces,
            boolean limitExceeded) {
        this(
                strategy,
                statesExplored,
                wallTimeMs,
                heapDeltaBytes,
                failingTraces,
                deadlockedTraces,
                completedTraces,
                List.of(),
                limitExceeded);
    }

    /** Binds the owned bytecode selection, including approximate runs with no retained witness.
     * @param storage immutable validated selection and measurements
     * @return owned result retaining the actual precision and artifact identity
     * @throws IllegalArgumentException for incompatible source/symmetry/trace metadata or rebinding captured storage
     * @throws NullPointerException for null storage */
    public TestResult withBytecodeStorage(BytecodeStorage storage) {
        java.util.Objects.requireNonNull(storage);
        if (bytecodeStorage != null && !bytecodeStorage.equals(storage))
            throw new IllegalArgumentException("Bytecode storage metadata is already bound");
        return new TestResult(
                this, sourceModel, resourceLimitReason, storage.bits() > 0, symmetryReduction, resourcePrefix, storage);
    }

    /** Returns immutable bytecode storage metadata, otherwise null for ordinary results.
     * @return owned selection, including filter statistics when approximate */
    public BytecodeStorage bytecodeStorage() {
        return bytecodeStorage;
    }

    /**
     * Returns strategy for this test result.
     * @return strategy used to produce this result
     */
    public Strategy strategy() {
        return strategy;
    }

    /**
     * Returns states explored for this test result.
     * @return number of visited search positions
     */
    public long statesExplored() {
        return statesExplored;
    }

    /**
     * Returns wall time ms for this test result.
     * @return elapsed wall-clock time in milliseconds
     */
    public long wallTimeMs() {
        return wallTimeMs;
    }

    /**
     * Returns heap delta bytes for this test result.
     * @return observed heap-usage difference in bytes; may be negative after garbage collection
     */
    public long heapDeltaBytes() {
        return heapDeltaBytes;
    }

    /**
     * Returns failing traces for this test result.
     * @return immutable recorded violation traces
     */
    public List<TraceRecord> failingTraces() {
        return failingTraces;
    }

    /**
     * Returns deadlocked traces for this test result.
     * @return immutable recorded deadlock traces
     */
    public List<TraceRecord> deadlockedTraces() {
        return deadlockedTraces;
    }

    /**
     * Returns completed traces for this test result.
     * @return immutable recorded completed traces
     */
    public List<TraceRecord> completedTraces() {
        return completedTraces;
    }

    /**
     * Returns omitted-work witnesses, including source LOOP_LIMIT and scheduling PREEMPTION_BOUND.
     * Source witnesses can coexist with real failures and survive a later resource interruption.
     *
     * @return immutable recorded incomplete traces
     */
    public List<TraceRecord> incompleteTraces() {
        return incompleteTraces;
    }

    /**
     * Returns whether this run retained any loop-limit or scheduling-bound witness.
     *
     * <p>Independent of {@link #limitExceeded()}: a source run can retain bound evidence discovered
     * before a resource stop, so both flags can be true. Real failures can coexist with witnesses.
     *
     * @return true if omitted-work evidence was recorded
     */
    public boolean hasIncomplete() {
        return !incompleteTraces.isEmpty();
    }

    /**
     * Returns whether this run was stopped by a resource limit rather than by exhausting the
     * state space.
     *
     * <p>Distinct from {@link #hasIncomplete()}: a resource limit aborts exploration, but previously
     * recorded source loop/scheduling witnesses remain available. Both flags can therefore be true.
     * A resource-limited run makes no absence-of-bug claim.
     *
     * @return true if the run was truncated by a resource limit
     */
    public boolean limitExceeded() {
        return limitExceeded;
    }

    /**
     * Reports whether at least one trace violates the checked property.
     * @return true if at least one recorded trace ends in VIOLATION
     */
    public boolean hasViolation() {
        return !failingTraces.isEmpty();
    }

    /** Returns the common frozen BYTECODE identity, or null for legacy/source results.
     * This validates all buckets rather than trusting a single selected display trace.
     * @return consistent bytecode identity when present, independently of membership precision
     * @throws IllegalArgumentException for mixed artifacts/profiles or incompatible run metadata */
    public dev.samhb.interleave.core.BytecodeEvidence.Identity bytecodeIdentity() {
        dev.samhb.interleave.core.BytecodeEvidence.Identity identity =
                bytecodeStorage == null ? null : bytecodeStorage.identity();
        boolean legacy = false;
        for (var bucket : List.of(failingTraces, deadlockedTraces, completedTraces, incompleteTraces))
            for (var trace : bucket) {
                var data = trace.bytecodeEvidence();
                if (data == null) {
                    legacy = true;
                    continue;
                }
                if (identity == null) identity = data.identity();
                else if (!identity.equals(data.identity()))
                    throw new IllegalArgumentException("Mixed bytecode identities");
            }
        if (identity != null
                && (strategy == null || !identity.requestedStrategy().equals(strategy.name())))
            throw new IllegalArgumentException("Conflicting bytecode requested strategy");
        if (identity != null
                && (legacy
                        || sourceModel
                        || symmetryReduction
                        || (approximate == null
                                || Boolean.TRUE.equals(approximate) && bytecodeStorage == null
                                || bytecodeStorage != null && (bytecodeStorage.bits() > 0) != approximate)))
            throw new IllegalArgumentException("Conflicting bytecode run metadata");
        return identity;
    }

    /**
     * Returns JSON containing the recorded outcomes, execution metrics and optional raw resource prefix.
     * Serialization exports captured values only; it never replays the model or evaluates a property.
     * @return JSON containing this result’s recorded values
     */
    public String toJson() {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        var bytecode = bytecodeIdentity();
        if (bytecode != null) {
            sb.append("  \"programKind\": \"BYTECODE\",\n  \"storeType\": \"")
                    .append(Boolean.TRUE.equals(approximate) ? "BITSTATE" : "EXACT")
                    .append("\",\n");
            if (bytecodeStorage != null)
                sb.append("  \"bytecodeStorage\": ")
                        .append(ResultJson.GSON.toJson(bytecodeStorage))
                        .append(",\n");
            sb.append("  \"bytecodeIdentity\": ")
                    .append(ResultJson.GSON.toJson(bytecode))
                    .append(",\n");
            sb.append("  \"requestedStrategy\": ")
                    .append(ResultJson.GSON.toJson(bytecode.requestedStrategy()))
                    .append(",\n  \"effectiveStrategy\": ")
                    .append(ResultJson.GSON.toJson(bytecode.effectiveStrategy()))
                    .append(",\n  \"fallbackReason\": ")
                    .append(ResultJson.GSON.toJson(bytecode.fallbackReason()))
                    .append(",\n");
            String verdict = hasViolation() || !deadlockedTraces.isEmpty()
                    ? "VIOLATION"
                    : limitExceeded || hasIncomplete()
                            ? "INCOMPLETE"
                            : Boolean.TRUE.equals(approximate) ? "APPROXIMATE_PASS" : "PASS";
            sb.append("  \"verdict\": ").append(ResultJson.GSON.toJson(verdict)).append(",\n");
        }
        if (symmetryReduction) sb.append("  \"symmetryReduction\": true,\n");
        sb.append("  \"strategy\": \"").append(strategy).append("\",\n");
        sb.append("  \"statesExplored\": ").append(statesExplored).append(",\n");
        sb.append("  \"wallTimeMs\": ").append(wallTimeMs).append(",\n");
        sb.append("  \"heapDeltaBytes\": ").append(heapDeltaBytes).append(",\n");
        sb.append("  \"hasViolation\": ").append(hasViolation()).append(",\n");
        sb.append("  \"limitExceeded\": ").append(limitExceeded).append(",\n");
        if (sourceModel) sb.append("  \"programKind\": \"SOURCE\",\n");
        if (sourceModel || symmetryReduction) {
            if (approximate != null)
                sb.append("  \"storeType\": \"")
                        .append(approximate ? "BITSTATE" : "EXACT")
                        .append("\",\n");
        }
        if (resourceLimitReason != null)
            sb.append("  \"resourceLimitReason\": \"")
                    .append(resourceLimitReason)
                    .append("\",\n");
        if (!incompletenessReasons().isEmpty())
            sb.append("  \"incompletenessReasons\": ")
                    .append(ResultJson.GSON.toJson(incompletenessReasons()))
                    .append(",\n");
        if (resourcePrefix != null)
            sb.append("  \"resourcePrefix\": ").append(resourcePrefix.toJson()).append(",\n");
        sb.append("  \"failingTraces\": ").append(jsonTraces(failingTraces)).append(",\n");
        sb.append("  \"deadlockedTraces\": ")
                .append(jsonTraces(deadlockedTraces))
                .append(",\n");
        sb.append("  \"completedTraces\": ").append(jsonTraces(completedTraces)).append(",\n");
        // Emitted unconditionally, including as [] when empty, so the JSON shape does not depend
        // on the result's content. Consumers can then branch on the key without checking presence.
        sb.append("  \"incompleteTraces\": ")
                .append(jsonTraces(incompleteTraces))
                .append("\n");
        sb.append("}\n");
        return bytecode == null ? sb.toString() : ResultJson.bytecodeText(sb.toString());
    }

    /**
     * Serializes trace records for inclusion in the result JSON.
     * @param traces recorded executions
     * @return JSON array of trace records
     */
    private String jsonTraces(List<TraceRecord> traces) {
        if (traces.isEmpty()) {
            return "[]";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("[\n");
        for (int i = 0; i < traces.size(); i++) {
            sb.append("  ").append(traces.get(i).toJson());
            if (i < traces.size() - 1) sb.append(",");
            sb.append("\n");
        }
        sb.append("]");
        return sb.toString();
    }
}
