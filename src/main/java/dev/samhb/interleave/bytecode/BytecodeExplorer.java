/** Internal exact DFS/CBS and admitted DPOR over complete bytecode states; source Configuration and its forward PCs stay unchanged. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.bytecode.BytecodeState.*;

import dev.samhb.interleave.core.BytecodeEvidence;
import java.util.*;

/** Exact full-payload enumeration with bounded checker storage and concrete internal witnesses. */
final class BytecodeExplorer {
    /** Internal terminal classifications; public verdict/evidence adapters belong to94C. */
    enum Kind {
        /** Every actor returned normally. */
        COMPLETED,
        /** All remaining actors wait on owned monitors, with no pending event. */
        DEADLOCK,
        /** A selected uncaught actor fault ended the prefix. */
        UNCAUGHT_EXCEPTION,
        /** A modeled resource cutoff ended the prefix. */
        CUTOFF,
        /** A declared pure check returned false. */
        CHECK_FALSE,
        /** A pure observer fault prevents an absence claim. */
        OBSERVER_ERROR,
        /** A pure observer exhausted its independent allowance. */
        OBSERVER_LIMIT,
        /** An external checker budget or cancellation stopped traversal. */
        INTERRUPTED
    }

    /** Explicit checker budgets, separate from modeled instruction/allocation limits.
     * @param maxStates maximum admitted exact states
     * @param maxKeyBytes maximum retained canonical payload bytes, excluding JVM overhead
     */
    record Budget(long maxStates, long maxKeyBytes) {
        /** Rejects negative budgets; zero requests an immediate honest interruption. */
        Budget {
            if (maxStates < 0 || maxKeyBytes < 0) throw new IllegalArgumentException("Negative search budget");
        }
    }

    /** A typed model field cell; NULL as container identifies a static slot.
     * @param object owning object or static-table sentinel
     * @param field declared field identity
     */
    record Cell(Ref object, BytecodeProgram.FieldId field) implements Comparable<Cell> {
        /** Orders field identities without relying on diagnostic text.
         * @param other another shared cell
         * @return deterministic order */
        @Override
        public int compareTo(Cell other) {
            int order = object.compareTo(other.object);
            return order == 0 ? field.compareTo(other.field) : order;
        }
    }

    /** Concrete monitor wait relationship at a deadlock.
     * @param actor waiting actor
     * @param owner current owning actor
     * @param monitor permanent monitor identity
     * @param depth owning reentrant depth
     */
    record Wait(int actor, int owner, Ref monitor, int depth) {}

    /** Normalized relevant outcome, excluding schedules and intermediate local snapshots.
     * @param kind terminal classification
     * @param actor failing/cutoff actor, or -1
     * @param fault original interpreted failure, if present
     * @param cutoff omitted modeled operation, if present
     * @param interruption external checker reason, otherwise null
     * @param waits concrete deadlock relationships
     * @param shared relevant shared field observations
     * @param observer failed pure check, otherwise null
     */
    record Outcome(
            Kind kind,
            int actor,
            Fault fault,
            Cutoff cutoff,
            String interruption,
            List<Wait> waits,
            Map<Cell, Value> shared,
            BytecodeChecks.Failure observer) {
        /** Freezes observable payload containers. */
        Outcome {
            waits = List.copyOf(waits);
            shared = Collections.unmodifiableMap(new TreeMap<>(shared));
        }
    }

    /** A selected scheduling transition with actual opcode/event positions.
     * @param actor original actor identity
     * @param executed committed opcode/event locations
     */
    record Selection(int actor, List<BytecodeScheduler.Executed> executed) {
        /** Freezes transition metadata. */
        Selection {
            executed = List.copyOf(executed);
        }
    }

    /** A concrete internal witness retained once per normalized outcome.
     * @param outcome normalized terminal observation
     * @param state isolated final/prefix state
     * @param schedule concrete selected transition sequence
     * @param snapshots owned public views, empty for internal measurement-only execution
     */
    record Witness(
            Outcome outcome, BytecodeState state, List<Selection> schedule, List<BytecodeEvidence.Snapshot> snapshots) {
        /** Owns state and freezes the schedule, independently of the search stack. */
        Witness {
            state = state.copy();
            schedule = List.copyOf(schedule);
            snapshots = List.copyOf(snapshots);
        }
    }

    /** Actual search and canonical-encoding work; retained payload bytes are not JVM retained memory.
     * @param states admitted unique states
     * @param transitions selected scheduling transitions
     * @param opcodes executed opcodes
     * @param instructions charged instruction/intrinsic work
     * @param encodingCalls canonical encoding invocations
     * @param encodingBytes generated canonical bytes, including duplicates
     * @param encodingNanos measured time in canonical encoding
     * @param retainedKeyBytes stored exact-key bytes or approximate filter backing bytes; excludes JVM overhead
     * @param checkInvocations attempted pure checks
     * @param checkInstructions separate observer instruction work
     * @param sharing actual root/publication traversal work
     */
    record Metrics(
            long states,
            long transitions,
            long opcodes,
            long instructions,
            long encodingCalls,
            long encodingBytes,
            long encodingNanos,
            long retainedKeyBytes,
            long checkInvocations,
            long checkInstructions,
            BytecodeSharing.Work sharing) {}

    /** Run result with original incompleteness preserved alongside positive witnesses.
     * @param witnesses one concrete schedule per normalized outcome
     * @param traversalComplete whether the selected membership traversal finished without external stops
     * @param metrics actual run counters
     * @param approximate whether membership can omit unseen strategy products
     */
    record Result(List<Witness> witnesses, boolean traversalComplete, Metrics metrics, boolean approximate) {
        /** Freezes the result list. */
        Result {
            witnesses = List.copyOf(witnesses);
        }
        /** Distinguishes bounded model/observer limits from exhaustive absence within the profile.
         * @return whether traversal finished without any incomplete prefix */
        boolean exhaustive() {
            return !approximate
                    && traversalComplete
                    && witnesses.stream()
                            .noneMatch(w -> w.outcome.kind == Kind.CUTOFF
                                    || w.outcome.kind == Kind.INTERRUPTED
                                    || w.outcome.kind == Kind.OBSERVER_ERROR
                                    || w.outcome.kind == Kind.OBSERVER_LIMIT);
        }
    }

    /** Persistent path node avoids copying complete schedules at every search state.
     * @param previous selected prefix
     * @param selection last selected transition
     * @param snapshot immutable committed state view when public capture is enabled
     */
    private record Path(Path previous, Selection selection, BytecodeEvidence.Snapshot snapshot) {}

    /** An iterative DFS stack frame; its target snapshot is never mutated by successors. */
    private static final class Frame {
        /** Owned committed state. */
        final BytecodeState state;
        /** Concrete path to this state. */
        final Path path;
        /** Pure enabled original actor identities. */
        final List<Integer> choices;
        /** Last selected actor, or -1 at the root. */
        final int lastActor;
        /** Exact preemption cost reaching this frame. */
        final int cost;
        /** Dynamic sleep context, extended only while this frame enumerates siblings. */
        final Set<BytecodeDporAnalysis.Action> sleep;
        /** Next untried actor choice. */
        int next;
        /** Creates one stack frame.
         * @param state committed state
         * @param path concrete prefix
         * @param choices enabled choices
         * @param lastActor prior selected actor
         * @param cost accumulated preemptions
         * @param sleep complete incoming dynamic sleep context */
        Frame(
                BytecodeState state,
                Path path,
                List<Integer> choices,
                int lastActor,
                int cost,
                Set<BytecodeDporAnalysis.Action> sleep) {
            this.state = state;
            this.path = path;
            this.choices = choices;
            this.lastActor = lastActor;
            this.cost = cost;
            this.sleep = sleep == null ? null : new HashSet<>(sleep);
        }
    }

    /** Optional proved bytecode reduction, never a source future-list adapter. */
    private final BytecodeDporAnalysis.Decision dpor;
    /** When true, uses persistent-set pruning from {@link #dpor} without dynamic sleep sets. */
    private final boolean staticPor;
    /** Optional exact context bound; null preserves ordinary DFS membership. */
    private final Integer maxPreemptions;
    /** Immutable validated artifact. */
    private final BytecodeProgram program;
    /** Public evidence capture is opt-in; internal measurements retain their existing work. */
    private final boolean captureEvidence;
    /** Millisecond boundary deadline, null when absent. */
    private final Long maxTimeMillis;
    /** Per-run wall-clock origin, never visible to model checks. */
    private long startedMillis;
    /** Immutable initial public view for the current run. */
    private BytecodeEvidence.Snapshot initialSnapshot;
    /** Mode-aware selected transitions. */
    private final BytecodeScheduler scheduler;
    /** Owned exact buckets or one approximate filter, never simultaneous shadows. */
    private final BytecodeMembership membership;
    /** Concrete outcomes found by this run. */
    private final Map<Outcome, Witness> witnesses = new LinkedHashMap<>();
    /** Current admitted state count. */
    private long states;
    /** Selected transitions. */
    private long transitions;
    /** Executed opcodes. */
    private long opcodes;
    /** Executed instruction/intrinsic work. */
    private long instructions;
    /** Encoding calls. */
    private long encodingCalls;
    /** Encoded bytes. */
    private long encodingBytes;
    /** Time spent in encoding. */
    private long encodingNanos;
    /** Retained canonical payload bytes. */
    private long keyBytes;
    /** False only for an external checker stop. */
    private boolean traversalComplete;
    /** Pure observer invocations. */
    private long checkInvocations;
    /** Separate observer work. */
    private long checkInstructions;
    /** Actual sharing traversals, never part of modeled fuel. */
    private BytecodeSharing.Work sharing;

    /** Creates an internal search owner; independent instances may share the immutable program.
     * @param program validated model
     * @param mode scheduling granularity
     */
    BytecodeExplorer(BytecodeProgram program, BytecodeScheduler.Mode mode) {
        this(program, mode, null, false);
    }

    /** Creates the owned public execution route with the same boundary-based deadline semantics as the runner.
     * @param program validated model
     * @param mode selected scheduling granularity
     * @param maxTime optional duration, converted with the runner's millisecond semantics
     * @param captureEvidence whether to retain immutable boundary diagnostics
     */
    BytecodeExplorer(
            BytecodeProgram program, BytecodeScheduler.Mode mode, java.time.Duration maxTime, boolean captureEvidence) {
        this(program, mode, maxTime, captureEvidence, null);
    }

    /** Creates exact DFS or the full last-actor/cost product for CBS.
     * @param program validated model
     * @param mode fixed scheduling granularity
     * @param maxTime optional external deadline
     * @param captureEvidence retain public snapshots
     * @param maxPreemptions nonnegative bound, or null for DFS */
    BytecodeExplorer(
            BytecodeProgram program,
            BytecodeScheduler.Mode mode,
            java.time.Duration maxTime,
            boolean captureEvidence,
            Integer maxPreemptions) {
        this(program, mode, maxTime, captureEvidence, maxPreemptions, null);
    }

    /** Binds optional reduction to the exact immutable artifact and excludes CBS composition.
     * @param program immutable model
     * @param mode fixed granularity
     * @param maxTime external deadline
     * @param captureEvidence retain public views
     * @param maxPreemptions optional CBS bound
     * @param dpor admitted program-bound reduction, otherwise null */
    BytecodeExplorer(
            BytecodeProgram program,
            BytecodeScheduler.Mode mode,
            java.time.Duration maxTime,
            boolean captureEvidence,
            Integer maxPreemptions,
            BytecodeDporAnalysis.Decision dpor) {
        this(program, mode, maxTime, captureEvidence, maxPreemptions, dpor, 0, 0);
    }

    /** Selects an owned exact/approximate store without accepting arbitrary caller callbacks.
     * @param program frozen artifact
     * @param mode scheduling granularity
     * @param maxTime external deadline
     * @param captureEvidence retain concrete snapshots
     * @param maxPreemptions optional CBS bound
     * @param dpor admitted reduction certificate
     * @param bits zero for exact, otherwise filter capacity
     * @param hashes zero for exact, otherwise positive probes */
    BytecodeExplorer(
            BytecodeProgram program,
            BytecodeScheduler.Mode mode,
            java.time.Duration maxTime,
            boolean captureEvidence,
            Integer maxPreemptions,
            BytecodeDporAnalysis.Decision dpor,
            int bits,
            int hashes) {
        this(program, mode, maxTime, captureEvidence, maxPreemptions, dpor, bits, hashes, false);
    }

    /** Selects an owned exact/approximate store with optional static persistent-set POR.
     * @param program frozen artifact
     * @param mode scheduling granularity
     * @param maxTime external deadline
     * @param captureEvidence retain concrete snapshots
     * @param maxPreemptions optional CBS bound
     * @param dpor admitted reduction certificate
     * @param bits zero for exact, otherwise filter capacity
     * @param hashes zero for exact, otherwise positive probes
     * @param staticPor skip dynamic sleep sets while keeping persistent-set pruning */
    BytecodeExplorer(
            BytecodeProgram program,
            BytecodeScheduler.Mode mode,
            java.time.Duration maxTime,
            boolean captureEvidence,
            Integer maxPreemptions,
            BytecodeDporAnalysis.Decision dpor,
            int bits,
            int hashes,
            boolean staticPor) {
        membership = new BytecodeMembership(bits, hashes);
        if (dpor != null && (!dpor.admitted() || dpor.program() != program || maxPreemptions != null))
            throw new IllegalArgumentException("Invalid DPOR certificate binding");
        this.dpor = dpor;
        this.staticPor = staticPor && dpor != null;
        if (maxPreemptions != null && maxPreemptions < 0)
            throw new IllegalArgumentException("Negative preemption bound");
        this.maxPreemptions = maxPreemptions;
        this.program = Objects.requireNonNull(program);
        scheduler = new BytecodeScheduler(program, mode);
        this.captureEvidence = captureEvidence;
        this.maxTimeMillis = maxTime == null ? null : maxTime.toMillis();
    }

    /** Reads the sole filter's actual occupancy after this run.
     * @return occupied bits, or zero for exact */
    int occupiedBits() {
        return membership.occupiedBits();
    }

    /** Runs exact traversal with a64MiB canonical-payload safety budget.
     * @param maxStates admitted state budget
     * @return complete or honestly interrupted run */
    Result explore(long maxStates) {
        return explore(new Budget(maxStates, 64L * 1024 * 1024));
    }

    /** Enumerates bounded executions without using the host call stack for DFS.
     * Sequential reuse resets search storage; concurrent runs use independent explorer instances.
     * @param budget checker budgets, distinct from modeled limits
     * @return normalized outcomes and real witnesses */
    Result explore(Budget budget) {
        Objects.requireNonNull(budget);
        membership.discardFilter();
        witnesses.clear();
        states = transitions = opcodes = instructions = 0;
        encodingCalls = encodingBytes = encodingNanos = keyBytes = checkInvocations = checkInstructions = 0;
        traversalComplete = true;
        startedMillis = System.currentTimeMillis();
        initialSnapshot = null;
        var initial = program.initialState();
        sharing = BytecodeSharing.refresh(initial);
        var stack = new ArrayDeque<Frame>();
        Frame root = null;
        if (membership.requiredBytes() > budget.maxKeyBytes())
            interrupt(initial, withSnapshot(initial, null, initial.canonicalBytes()), "KEY_BYTES");
        else {
            membership.clear();
            keyBytes = membership.filterBytes();
            root = visit(initial, null, budget, -1, 0, dpor == null ? null : Set.of());
        }
        if (root != null) stack.push(root);
        while (traversalComplete && !stack.isEmpty()) {
            var frame = stack.peek();
            if (frame.next == frame.choices.size()) {
                stack.pop();
                continue;
            }
            String stop = stopReason();
            if (stop != null) {
                interrupt(frame.state, frame.path, stop);
                break;
            }
            int actor = frame.choices.get(frame.next++);
            BytecodeScheduler.Transition transition;
            Set<BytecodeDporAnalysis.Action> nextSleep = null;
            if (dpor != null && !staticPor) {
                nextSleep = new HashSet<>();
                var action = BytecodeDporAnalysis.action(frame.state, actor);
                if (frame.sleep.contains(action)) continue;
                for (var sleeping : frame.sleep)
                    if (BytecodeDporAnalysis.independent(dpor, frame.state, actor, sleeping.actor()))
                        nextSleep.add(sleeping);
                frame.sleep.add(action);
            }
            int cost = frame.cost;
            if (maxPreemptions != null && actor != frame.lastActor && frame.choices.contains(frame.lastActor)) {
                if (cost == maxPreemptions) {
                    recordOutcome(
                            frame.state, frame.path, preemptionCutoff(program, frame.state, actor, maxPreemptions));
                    continue;
                }
                cost++;
            }
            try {
                transition = scheduler.advance(frame.state, actor);
            } catch (java.util.concurrent.CancellationException cancelled) {
                interrupt(frame.state, frame.path, "CANCELLED");
                break;
            }
            if (transition.kind() == OpcodeExecutor.Kind.BLOCKED)
                throw new IllegalStateException("Pure choice became disabled");
            transitions++;
            instructions += transition.instructions();
            sharing = sharing.plus(transition.sharing());
            opcodes += transition.executed().stream()
                    .filter(e -> e.opcode() != null)
                    .count();
            var path = new Path(frame.path, new Selection(actor, transition.executed()), null);
            var next = visit(transition.state(), path, budget, actor, cost, nextSleep);
            if (next != null) stack.push(next);
        }
        return new Result(
                new ArrayList<>(witnesses.values()),
                traversalComplete,
                new Metrics(
                        states,
                        transitions,
                        opcodes,
                        instructions,
                        encodingCalls,
                        encodingBytes,
                        encodingNanos,
                        keyBytes,
                        checkInvocations,
                        checkInstructions,
                        sharing),
                membership.approximate());
    }

    /** Admits one exact state, then classifies its terminal result or enabled choices.
     * @param state owned successor
     * @param path selected prefix
     * @param budget checker budgets
     * @param lastActor last selected actor
     * @param cost exact accumulated preemptions
     * @param sleep complete incoming sleep actions
     * @return an expandable frame, otherwise null */
    private Frame visit(
            BytecodeState state,
            Path path,
            Budget budget,
            int lastActor,
            int cost,
            Set<BytecodeDporAnalysis.Action> sleep) {
        String stop = stopReason();
        if (stop != null) {
            path = withSnapshot(state, path, state.canonicalBytes());
            interrupt(state, path, stop);
            return null;
        }
        long start = System.nanoTime();
        byte[] key = state.canonicalBytes();
        encodingNanos += System.nanoTime() - start;
        encodingCalls++;
        encodingBytes += key.length;
        byte[] canonical = key;
        Integer sleepMask = null;
        if (dpor != null) {
            if (!BytecodeDporAnalysis.runtimeSafe(dpor, state)
                    || (!staticPor
                            && sleep.stream()
                                    .anyMatch(a -> !a.equals(BytecodeDporAnalysis.action(state, a.actor()))))) {
                path = withSnapshot(state, path, canonical);
                interrupt(state, path, "DPOR_CERTIFICATE_CONTRADICTION");
                return null;
            }
            if (!staticPor) {
                // Full state contains each action's complete continuation; the membership mask identifies
                // exactly which unchanged continuations sleep. No ordinal/source Step stands in for it.
                int mask = 0;
                for (var action : sleep) mask |= 1 << action.actor();
                sleepMask = mask;
            }
        }
        key = membership.encode(canonical, maxPreemptions, lastActor, cost, sleepMask);
        if (membership.contains(key)) return null;
        path = withSnapshot(state, path, canonical);
        if (states >= budget.maxStates()) {
            interrupt(state, path, "MAX_STATES");
            return null;
        }
        long required = membership.approximate() ? 0 : key.length;
        if (required > budget.maxKeyBytes() - keyBytes) {
            interrupt(state, path, "KEY_BYTES");
            return null;
        }
        membership.add(key);
        states++;
        keyBytes += required;
        var observed = BytecodeObservations.evaluate(program, state);
        checkInvocations += observed.invocations();
        checkInstructions += observed.instructions();
        if (observed.outcome() != null) {
            if (observed.outcome().kind() == Kind.INTERRUPTED) traversalComplete = false;
            recordOutcome(state, path, observed.outcome());
            if (dpor != null
                    && Set.of(
                                    Kind.CUTOFF,
                                    Kind.OBSERVER_ERROR,
                                    Kind.OBSERVER_LIMIT,
                                    Kind.DEADLOCK,
                                    Kind.UNCAUGHT_EXCEPTION)
                            .contains(observed.outcome().kind()))
                interrupt(state, path, "DPOR_CERTIFICATE_CONTRADICTION");
            return null;
        }
        var enabled = scheduler.choices(state);
        return new Frame(
                state,
                path,
                dpor == null ? enabled : BytecodeDporAnalysis.persistent(dpor, state, enabled),
                lastActor,
                cost,
                sleep);
    }

    /** Describes an enabled choice omitted before execution; neither probes nor witnesses charge fuel.
     * @param program immutable artifact
     * @param state committed prefix
     * @param actor omitted enabled actor
     * @param bound selected preemption allowance
     * @return normalized prefix-ending cutoff */
    static Outcome preemptionCutoff(BytecodeProgram program, BytecodeState state, int actor, int bound) {
        var location = OpcodeExecutor.probe(program, state, actor).location();
        var cutoff = new Cutoff("PREEMPTION_BOUND", location, bound, 1, 0, actor);
        return BytecodeObservations.outcome(state, Kind.CUTOFF, actor, null, cutoff, null, List.of(), null);
    }

    /** Captures owned diagnostics only for public runs and only after a unique boundary is known.
     * @param state committed state
     * @param path selected prefix, null for root
     * @param canonical complete membership payload
     * @return path carrying its immutable public snapshot */
    private Path withSnapshot(BytecodeState state, Path path, byte[] canonical) {
        if (!captureEvidence) return path;
        var snapshot = BytecodeSnapshots.capture(state, canonical);
        if (path == null) {
            initialSnapshot = snapshot;
            return null;
        }
        return new Path(path.previous(), path.selection(), snapshot);
    }

    /** Checks host interruption/deadline at state visits, independently of modeled resources.
     * @return honest external cause, otherwise null */
    private String stopReason() {
        if (Thread.currentThread().isInterrupted()) return "CANCELLED";
        return maxTimeMillis != null && System.currentTimeMillis() - startedMillis >= maxTimeMillis ? "MAX_TIME" : null;
    }

    /** Records a checker stop without inventing a modeled resource cutoff.
     * @param state last committed state
     * @param path real prefix
     * @param reason external checker cause */
    private void interrupt(BytecodeState state, Path path, String reason) {
        traversalComplete = false;
        record(state, path, Kind.INTERRUPTED, -1, null, null, reason, List.of(), null);
    }

    /** Retains one concrete witness per normalized observable outcome.
     * @param state committed terminal state
     * @param path selected prefix
     * @param kind terminal classification
     * @param actor terminal actor or -1
     * @param fault original interpreted fault
     * @param cutoff omitted modeled operation
     * @param interruption external reason
     * @param waits concrete monitor relationships
     * @param observer pure observer failure, otherwise null */
    private void record(
            BytecodeState state,
            Path path,
            Kind kind,
            int actor,
            Fault fault,
            Cutoff cutoff,
            String interruption,
            List<Wait> waits,
            BytecodeChecks.Failure observer) {
        recordOutcome(
                state,
                path,
                BytecodeObservations.outcome(state, kind, actor, fault, cutoff, interruption, waits, observer));
    }

    /** Retains actual schedules and immutable views without replaying a cancelled target execution.
     * @param state committed terminal state
     * @param path actual prefix
     * @param outcome normalized observation */
    private void recordOutcome(BytecodeState state, Path path, Outcome outcome) {
        if (witnesses.containsKey(outcome)) return;
        var schedule = new ArrayList<Selection>();
        var snapshots = new ArrayList<BytecodeEvidence.Snapshot>();
        for (var node = path; node != null; node = node.previous()) {
            schedule.add(node.selection());
            if (captureEvidence) snapshots.add(node.snapshot());
        }
        Collections.reverse(schedule);
        Collections.reverse(snapshots);
        if (captureEvidence) snapshots.addFirst(initialSnapshot);
        witnesses.put(outcome, new Witness(outcome, state, schedule, snapshots));
    }
}
