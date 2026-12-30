/** Owned integration operations shared by the public loader, runner and strict replay route. */
package dev.samhb.interleave.bytecode;

import dev.samhb.interleave.*;
import dev.samhb.interleave.core.*;
import dev.samhb.interleave.search.TraceOutcome;
import java.lang.classfile.Attributes;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.function.LongSupplier;

/** Deep bytecode integration seam; no mutable execution state or caller-supplied callback is exposed.
 * Library clients normally use {@link dev.samhb.interleave.format.BytecodeProgramLoader}, whose class
 * example shows loading with limits, execution, retained-trace selection and matching strict replay. */
public final class BytecodeRuntime {
    /** Prevents construction of this stateless integration facade. */
    private BytecodeRuntime() {}

    /** Freezes and validates one immutable regular-file directory classpath and interprets setup.
     * @param directory immutable input directory during loading
     * @param modelClass selected binary fixture class name
     * @param limits validated immutable execution allowances
     * @return immutable interpreted artifact, independent of subsequent input changes
     * @throws BytecodeLoadException for input, metadata, unsupported behavior or setup failure */
    public static BytecodeProgram load(Path directory, String modelClass, BytecodeLimits limits) {
        return BytecodeLoader.load(directory, modelClass, limits);
    }

    /** Runs owned exact DFS in the released batched profile, retaining all normalized witness categories.
     * External deadlines are checked at scheduling boundaries; they do not preempt individual opcodes.
     * @param program immutable loaded artifact
     * @param maxStates maximum admitted states, zero for the runner's unlimited selection
     * @param maxTime optional boundary-based millisecond deadline
     * @return immutable result with distinct BYTECODE diagnostics and exact storage metadata
     * @throws NullPointerException for a null program
     * @throws IllegalArgumentException for a negative state limit
     * @throws ArithmeticException if the duration cannot be represented in milliseconds */
    public static TestResult run(BytecodeProgram program, long maxStates, Duration maxTime) {
        return run(
                program,
                maxStates,
                maxTime,
                Strategy.DFS,
                dev.samhb.interleave.cb.ContextBoundedExplorer.DEFAULT_MAX_PREEMPTIONS,
                false);
    }

    /** Runs exact DFS/CBS or conservatively admitted DPOR, with fresh membership per iteration and global external budgets.
     * @param program immutable artifact
     * @param maxStates total state budget, zero for unlimited
     * @param maxTime optional duration across all iterations
     * @param strategy DFS, DPOR or CONTEXT_BOUNDED
     * @param maxPreemptions largest CBS bound; DFS requires the default unused allowance
     * @param iterativeDeepening increase bounds from zero until failure or exhaustion
     * @return actual selected iteration's witnesses and total work
     * @throws IllegalArgumentException for unsupported selection or negative bounds
     * @throws NullPointerException for a null program
     * @throws ArithmeticException if the duration cannot be represented in milliseconds */
    public static TestResult run(
            BytecodeProgram program,
            long maxStates,
            Duration maxTime,
            Strategy strategy,
            int maxPreemptions,
            boolean iterativeDeepening) {
        return run(program, maxStates, maxTime, strategy, maxPreemptions, iterativeDeepening, 0, 0);
    }

    /** Runs with owned exact buckets or one approximate filter per traversal.
     * @param program immutable artifact
     * @param maxStates whole-run state allowance, zero for unlimited
     * @param maxTime optional whole-run deadline
     * @param strategy supported search strategy
     * @param maxPreemptions CBS maximum bound
     * @param iterativeDeepening increase CBS bounds
     * @param bits zero for exact, otherwise positive logical filter capacity
     * @param hashes zero for exact, otherwise positive probes
     * @return concrete findings and honest membership precision
     * @throws IllegalArgumentException for invalid selection
     * @throws NullPointerException for null program
     * @throws ArithmeticException if the selected duration overflows milliseconds */
    public static TestResult run(
            BytecodeProgram program,
            long maxStates,
            Duration maxTime,
            Strategy strategy,
            int maxPreemptions,
            boolean iterativeDeepening,
            int bits,
            int hashes) {
        return run(program, maxStates, maxTime, strategy, maxPreemptions, iterativeDeepening, bits, hashes, JVM);
    }

    /** Whole-run observations, separate from the modeled execution and its resource limits.
     * @param nanos monotonic elapsed-time source
     * @param millis clock for the remaining deadline at each bound
     * @param total committed heap bytes
     * @param free unused committed heap bytes */
    record Measurements(LongSupplier nanos, LongSupplier millis, LongSupplier total, LongSupplier free) {
        /** Samples instantaneous JVM use without requesting collection.
         * @return committed minus free heap bytes */
        long usedHeap() {
            return total.getAsLong() - free.getAsLong();
        }
    }

    /** Bind sources once, without retaining readings or run state. */
    private static final Measurements JVM = new Measurements(
            System::nanoTime,
            System::currentTimeMillis,
            Runtime.getRuntime()::totalMemory,
            Runtime.getRuntime()::freeMemory);

    /** Runs the same search with explicit host measurements. Supplier failures propagate.
     * @param program validated bytecode artifact
     * @param maxStates whole-run state budget, zero for unlimited
     * @param maxTime optional whole-run deadline
     * @param strategy DFS, DPOR or context-bounded search
     * @param maxPreemptions maximum context bound
     * @param iterativeDeepening whether to start at bound zero
     * @param bits filter capacity, zero for exact search
     * @param hashes filter probes, zero for exact search
     * @param measurements clocks and heap sources for this invocation
     * @return selected witnesses, total work and signed heap change
     * @throws IllegalArgumentException for invalid selection
     * @throws NullPointerException for a null program
     * @throws ArithmeticException for a deadline outside the millisecond range */
    static TestResult run(
            BytecodeProgram program,
            long maxStates,
            Duration maxTime,
            Strategy strategy,
            int maxPreemptions,
            boolean iterativeDeepening,
            int bits,
            int hashes,
            Measurements measurements) {
        Objects.requireNonNull(program);
        if (maxStates < 0 || maxPreemptions < 0) throw new IllegalArgumentException("Negative search bound");
        if (strategy != Strategy.DFS
                        && strategy != Strategy.CONTEXT_BOUNDED
                        && strategy != Strategy.DPOR
                        && strategy != Strategy.STATIC_POR
                || strategy != Strategy.CONTEXT_BOUNDED
                        && (iterativeDeepening
                                || maxPreemptions
                                        != dev.samhb.interleave.cb.ContextBoundedExplorer.DEFAULT_MAX_PREEMPTIONS))
            throw new IllegalArgumentException("Bytecode requires DFS, DPOR, STATIC_POR or CBS");
        long started = measurements.nanos.getAsLong(),
                before = measurements.usedHeap(),
                startedMillis = measurements.millis.getAsLong();
        Long millis = maxTime == null ? null : maxTime.toMillis();
        long totalStates = 0;
        boolean staticPor = strategy == Strategy.STATIC_POR;
        var admission = (strategy == Strategy.DPOR || staticPor) ? BytecodeDporAnalysis.analyze(program) : null;
        // These are concrete terminal findings, never a visited/context membership shadow.
        var observedIncomplete = new LinkedHashMap<BytecodeExplorer.Outcome, BytecodeExplorer.Witness>();
        BytecodeExplorer.Result result;
        Integer selectedBound = null;
        int occupiedBits = 0;
        for (long iteration = iterativeDeepening ? 0 : maxPreemptions; ; iteration++) {
            selectedBound = strategy == Strategy.CONTEXT_BOUNDED ? (int) iteration : null;
            Duration remaining = remainingTime(millis, measurements.millis.getAsLong() - startedMillis);
            var explorer = new BytecodeExplorer(
                    program,
                    BytecodeScheduler.Mode.BATCHED,
                    remaining,
                    true,
                    selectedBound,
                    admission != null && admission.admitted() ? admission : null,
                    bits,
                    hashes,
                    staticPor);
            result = explorer.explore(maxStates == 0 ? Long.MAX_VALUE : Math.max(0, maxStates - totalStates));
            totalStates += result.metrics().states();
            occupiedBits = explorer.occupiedBits();
            if (bits > 0 && iterativeDeepening)
                for (var witness : result.witnesses()) {
                    var outcome = witness.outcome();
                    boolean keep = outcome.kind() == BytecodeExplorer.Kind.OBSERVER_ERROR
                            || outcome.kind() == BytecodeExplorer.Kind.OBSERVER_LIMIT
                            || outcome.cutoff() != null
                                    && !outcome.cutoff().reason().equals("PREEMPTION_BOUND");
                    if (keep) observedIncomplete.putIfAbsent(outcome, witness);
                }
            boolean failure = result.witnesses().stream()
                    .anyMatch(w -> Set.of(
                                    BytecodeExplorer.Kind.CHECK_FALSE,
                                    BytecodeExplorer.Kind.UNCAUGHT_EXCEPTION,
                                    BytecodeExplorer.Kind.DEADLOCK)
                            .contains(w.outcome().kind()));
            boolean pruned = result.witnesses().stream()
                    .anyMatch(w -> w.outcome().cutoff() != null
                            && w.outcome().cutoff().reason().equals("PREEMPTION_BOUND"));
            if (!iterativeDeepening
                    || !result.traversalComplete()
                    || failure
                    || (!pruned && !result.approximate())
                    || iteration == maxPreemptions) break;
        }
        var failed = new ArrayList<TraceRecord>();
        var deadlocked = new ArrayList<TraceRecord>();
        var completed = new ArrayList<TraceRecord>();
        var incomplete = new ArrayList<TraceRecord>();
        ResourceLimitReason resource = null;
        var retained = new ArrayList<>(result.witnesses());
        // A lower-bound real prefix is still valid under the selected higher bound. Rebinding only
        // its bound identity lets strict replay authenticate it without reexecuting during capture.
        for (var witness : observedIncomplete.values())
            if (retained.stream().noneMatch(current -> current.outcome().equals(witness.outcome())))
                retained.add(witness);
        for (var witness : retained) {
            var trace = record(program, witness, identity(program, selectedBound, admission, staticPor));
            switch (trace.outcome()) {
                case VIOLATION -> failed.add(trace);
                case DEADLOCK -> deadlocked.add(trace);
                case COMPLETED -> completed.add(trace);
                case INCOMPLETE -> incomplete.add(trace);
            }
            if (witness.outcome().interruption() != null)
                resource = switch (witness.outcome().interruption()) {
                    case "MAX_STATES" -> ResourceLimitReason.MAX_STATES;
                    case "MAX_TIME" -> ResourceLimitReason.MAX_TIME;
                    default -> null;
                };
        }
        return new TestResult(
                        strategy,
                        totalStates,
                        (measurements.nanos.getAsLong() - started) / 1_000_000,
                        measurements.usedHeap() - before,
                        failed,
                        deadlocked,
                        completed,
                        incomplete,
                        !result.traversalComplete())
                .withRunMetadata(false, resource, bits > 0)
                .withBytecodeStorage(new TestResult.BytecodeStorage(
                        identity(program, selectedBound, admission, staticPor), bits, hashes, occupiedBits));
    }

    /** Calculates the external allowance left before starting one iteration.
     * @param millis selected millisecond allowance, or null for no deadline
     * @param elapsed milliseconds since the whole run began
     * @return remaining duration, or null when unlimited */
    static Duration remainingTime(Long millis, long elapsed) {
        if (millis == null) return null;
        if (millis <= 0 || elapsed >= millis) return Duration.ZERO;
        return Duration.ofMillis(millis - Math.max(0, elapsed));
    }

    /** Authenticates BYTECODE identity, operations, checks, snapshots, monitors and exact terminal meaning.
     * External records authenticate their captured prefix and retain the original incomplete outcome.
     * @param program frozen selected artifact
     * @param record immutable original record
     * @return owned replay record with separate actual prefix observations
     * @throws dev.samhb.interleave.search.CorruptedTraceException for identity/evidence mismatches
     * @throws IllegalScheduleException for a disabled or foreign actor
     * @throws java.util.concurrent.CancellationException for host interruption */
    public static TraceRecord replay(BytecodeProgram program, TraceRecord record) {
        return BytecodeReplay.replay(program, record);
    }

    /** Constructs selected declaration identity independently of the manifest's possible shared closure.
     * @param program frozen loaded definition
     * @return immutable public profile/model identity */
    static BytecodeEvidence.Identity identity(BytecodeProgram program) {
        return identity(program, null);
    }

    /** Freezes the actual strategy and iteration bound without host-path identities.
     * @param program validated artifact
     * @param bound CBS iteration bound, or null for DFS
     * @return complete replay identity */
    static BytecodeEvidence.Identity identity(BytecodeProgram program, Integer bound) {
        return identity(program, bound, null);
    }

    /** Binds requested/effective traversal to the deterministic admission result.
     * @param program immutable artifact
     * @param bound actual CBS iteration bound
     * @param admission DPOR decision, absent for other strategies
     * @return exact public search identity */
    static BytecodeEvidence.Identity identity(
            BytecodeProgram program, Integer bound, BytecodeDporAnalysis.Decision admission) {
        return identity(program, bound, admission, false);
    }

    /** Binds requested/effective traversal (including STATIC_POR) to the deterministic admission result.
     * @param program immutable artifact
     * @param bound actual CBS iteration bound
     * @param admission DPOR/STATIC_POR decision, absent for other strategies
     * @param staticPor whether requested strategy is STATIC_POR
     * @return exact public search identity */
    static BytecodeEvidence.Identity identity(
            BytecodeProgram program, Integer bound, BytecodeDporAnalysis.Decision admission, boolean staticPor) {
        var actors = new ArrayList<BytecodeEvidence.Actor>();
        for (int actor = 0; actor < program.actors.size(); actor++)
            actors.add(new BytecodeEvidence.Actor(actor, method(program.actors.get(actor))));
        var checks = program.checks.stream()
                .map(check -> new BytecodeEvidence.Check(method(check.method()), check.always() ? "ALWAYS" : "FINAL"))
                .toList();
        String requested =
                staticPor ? "STATIC_POR" : admission != null ? "DPOR" : bound == null ? "DFS" : "CONTEXT_BOUNDED";
        String effective = admission != null ? (admission.admitted() ? requested : "DFS") : requested;
        return new BytecodeEvidence.Identity(
                program.artifactDigest(),
                program.profileVersion(),
                program.modelClass(),
                actors,
                checks,
                program.limits(),
                "BATCHED",
                requested,
                effective,
                admission == null ? null : admission.reason(),
                bound);
    }

    /** Converts a genuine retained witness without reexecuting cancelled or faulted model code.
     * @param program frozen artifact supplying debug metadata
     * @param witness actual selected path and owned snapshots
     * @param identity actual traversal selection
     * @return public immutable trace */
    private static TraceRecord record(
            BytecodeProgram program, BytecodeExplorer.Witness witness, BytecodeEvidence.Identity identity) {
        var transitions = witness.schedule().stream()
                .map(selection -> transition(program, selection))
                .toList();
        var terminal = terminal(witness.outcome());
        var evidence = new BytecodeEvidence(
                identity.requestedStrategy().equals("STATIC_POR")
                        ? 6
                        : identity.requestedStrategy().equals("DPOR") ? 5 : identity.maxPreemptions() == null ? 3 : 4,
                identity,
                transitions,
                witness.snapshots(),
                terminal,
                null);
        var choices = witness.schedule().stream()
                .map(BytecodeExplorer.Selection::actor)
                .toList();
        var outcomes =
                witness.schedule().stream().map(BytecodeRuntime::stepOutcome).toList();
        return new TraceRecord(
                choices,
                outcomes,
                traceOutcome(terminal),
                program.artifactDigest(),
                witness.snapshots().stream().map(BytecodeSnapshots::display).toList(),
                null,
                evidence);
    }

    /** Converts real selected opcode/event positions using frozen optional debug metadata.
     * @param program frozen artifact
     * @param selection actual actor operation sequence
     * @return immutable descriptor/BCI transition */
    static BytecodeEvidence.Transition transition(BytecodeProgram program, BytecodeExplorer.Selection selection) {
        return new BytecodeEvidence.Transition(
                selection.actor(),
                selection.executed().stream()
                        .map(operation -> new BytecodeEvidence.Operation(
                                operation.location(),
                                line(program, operation.location()),
                                operation.opcode() == null
                                        ? null
                                        : operation.opcode().name(),
                                operation.event()))
                        .toList());
    }

    /** Maps actual selected events into the legacy coarse step vocabulary without source continuations.
     * @param selection committed transition
     * @return coarse step outcome; precise cause remains in BYTECODE evidence */
    static StepOutcome stepOutcome(BytecodeExplorer.Selection selection) {
        String event = selection.executed().getLast().event();
        return event.equals("TERMINATION")
                ? StepOutcome.TERMINATED
                : event.equals("FAILURE") ? StepOutcome.ASSERTION_FAILED : StepOutcome.ADVANCED;
    }

    /** Maps precise terminal meaning to the existing four public outcome categories.
     * @param terminal actual bytecode observation
     * @return public terminal category */
    static TraceOutcome traceOutcome(BytecodeEvidence.Terminal terminal) {
        return switch (terminal.kind()) {
            case "COMPLETED" -> TraceOutcome.COMPLETED;
            case "DEADLOCK" -> TraceOutcome.DEADLOCK;
            case "CHECK_FALSE", "UNCAUGHT_EXCEPTION" -> TraceOutcome.VIOLATION;
            default -> TraceOutcome.INCOMPLETE;
        };
    }

    /** Exports normalized actor/check/resource meaning, preserving the original cause and stack.
     * @param outcome internal observation, null for a runnable replay prefix
     * @return immutable public terminal/prefix */
    static BytecodeEvidence.Terminal terminal(BytecodeExplorer.Outcome outcome) {
        if (outcome == null) return new BytecodeEvidence.Terminal("PREFIX", -1, null, null, null, List.of(), null);
        var check = outcome.observer();
        var failure = check == null
                ? null
                : new BytecodeEvidence.CheckFailure(
                        check.kind().name(),
                        method(check.check()),
                        check.location(),
                        fault(check.fault()),
                        cutoff(check.cutoff()));
        return new BytecodeEvidence.Terminal(
                outcome.kind().name(),
                outcome.actor(),
                fault(outcome.fault()),
                cutoff(outcome.cutoff()),
                failure,
                outcome.waits().stream()
                        .map(wait -> new BytecodeEvidence.Wait(
                                wait.actor(), wait.owner(), BytecodeSnapshots.identity(wait.monitor()), wait.depth()))
                        .toList(),
                outcome.interruption());
    }

    /** Retains descriptor-complete declaration identity.
     * @param method immutable internal declaration
     * @return public method identity */
    private static BytecodeEvidence.Method method(BytecodeMethod.Id method) {
        return new BytecodeEvidence.Method(method.owner(), method.name(), method.descriptor());
    }

    /** Copies original modeled fault identity, excluding host exception objects.
     * @param fault optional modeled token
     * @return immutable fault, otherwise null */
    private static BytecodeEvidence.Fault fault(BytecodeState.Fault fault) {
        return fault == null ? null : new BytecodeEvidence.Fault(fault.type(), fault.location(), fault.stack());
    }

    /** Copies exact omitted work and allowance.
     * @param cutoff optional modeled cutoff
     * @return public cutoff, otherwise null */
    private static BytecodeEvidence.Cutoff cutoff(BytecodeState.Cutoff cutoff) {
        return cutoff == null
                ? null
                : new BytecodeEvidence.Cutoff(
                        cutoff.reason(),
                        cutoff.location(),
                        cutoff.limit(),
                        cutoff.required(),
                        cutoff.remaining(),
                        cutoff.budgetOwner());
    }

    /** Reads optional compiler lines from already frozen metadata, with no filesystem or source-span inference.
     * @param program frozen artifact
     * @param location real interpreted position
     * @return positive compiler line, otherwise null */
    static Integer line(BytecodeProgram program, BytecodeLocation location) {
        var method =
                program.methods.get(new BytecodeMethod.Id(location.owner(), location.name(), location.descriptor()));
        var table = method.code.findAttribute(Attributes.lineNumberTable());
        int start = -1;
        Integer line = null;
        if (table.isPresent())
            for (var entry : table.get().lineNumbers())
                if (entry.startPc() <= location.bci() && entry.startPc() >= start) {
                    start = entry.startPc();
                    line = entry.lineNumber() > 0 ? entry.lineNumber() : null;
                }
        return line;
    }
}
