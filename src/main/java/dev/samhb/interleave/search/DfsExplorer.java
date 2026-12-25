/** Exhaustive depth-first search oracle for concurrent programs. */
package dev.samhb.interleave.search;

import dev.samhb.interleave.core.*;
import dev.samhb.interleave.state.CanonicalEncoder;
import dev.samhb.interleave.state.HashingStateStore;
import java.util.*;

/**
 * Exhaustive depth-first search oracle for concurrent programs.
 *
 * <p>Explores every reachable <em>configuration</em> up to an optional state budget, with no partial-order
 * reduction. Note that configurations and executions are different things: a configuration reached by
 * several schedules is expanded once, and the second arrival returns at the {@code isVisited} check
 * before its own suffix is explored. So coverage is complete over the configuration space subject to the
 * store and budget — the property that justifies using this as the oracle for the reduced
 * {@link dev.samhb.interleave.por.StaticPorExplorer} and
 * {@link dev.samhb.interleave.dpor.DporExplorer} results — while the trace list is <em>not</em> a
 * per-execution record. Measured on the corpus, {@code peterson} visits 42 configurations and reports 2
 * traces. The trace list is also not simply one entry per terminal configuration: a step returning
 * {@link dev.samhb.interleave.core.StepOutcome#ASSERTION_FAILED} records a violation trace and abandons
 * that edge without ever creating a successor, so traces can exist for edges that reach no terminal
 * configuration. Use the trace list to find a counterexample, not to count executions. Cost is
 * exponential in the number of threads, which is why the budget exists.
 *
 * <p><b>An invariant limits configuration coverage here too.</b> A configuration that violates the
 * invariant is recorded and abandoned without exploring its successors, so no configuration reachable only
 * through a violating one is visited. Measured against a null-invariant run, that is 9 unvisited
 * configurations on {@code broken-peterson} and {@code broken-peterson-v2}, 9 on
 * {@code double-checked-locking} — where the totals match at 17 and only the membership differs — and 1 on
 * {@code torn-counter}. Violation <em>detection</em> stays exhaustive: any violation on an untruncated path
 * is found, and a truncation only happens after one has already been reported. Complete configuration
 * coverage therefore requires passing a null invariant.
 *
 * <p><b>Visited states are keyed through an encoder.</b> The default store is a
 * {@link dev.samhb.interleave.state.HashingStateStore}, so a lossy encoding does not fail loudly — it
 * prunes configurations it has not seen, and a reachable violation can disappear silently. That makes
 * this class the wrong instrument for measuring an encoder, and the reason
 * {@code CanonicalEncoderContractTest} supplies its own value-keyed store instead of using this default:
 * a sample filtered by the encoder under test cannot measure it. See Spec 12.01 §R7.
 *
 * <p>Instance state is reused across calls, so an explorer is not safe for concurrent use.
 */
public final class DfsExplorer {
    /** Default state store. */
    private final HashingStateStore defaultStateStore;
    /** Encoder. */
    private final CanonicalEncoder encoder = new CanonicalEncoder();
    /** Visited states. */
    private final Map<String, Configuration> visitedStates;
    /** Traces. */
    private final List<Trace> traces;
    /** Loop cutoff witnesses already emitted by the current search. */
    private final Set<CutoffEvidence> emittedCutoffs = new HashSet<>();
    /** States explored. */
    private long statesExplored;
    /** State store. */
    private StateStore stateStore;
    /** State visitor. */
    private StateVisitor stateVisitor;
    /** Max states budget. */
    private long maxStatesBudget;

    /** Creates an explorer with an empty visited set and no budget limit. */
    public DfsExplorer() {
        this.defaultStateStore = new HashingStateStore();
        this.visitedStates = new LinkedHashMap<>();
        this.traces = new ArrayList<>();
        this.statesExplored = 0;
        this.maxStatesBudget = Long.MAX_VALUE;
    }

    /**
     * Explores all reachable configurations without invariant.
     *
     * @param program program to explore
     * @return visited configurations, recorded traces, and exploration count
     */
    public DfsResult explore(Program program) {
        return explore(program, null);
    }

    /**
     * Explores with invariant.
     *
     * @param program program to explore
     * @param invariant invariant to check, or null
     * @return visited configurations, recorded traces, and exploration count
     */
    public DfsResult explore(Program program, Invariant invariant) {
        return explore(program, invariant, null, null);
    }

    /**
     * Budget-aware exploration: stops early when budget exhausted.
     *
     * @param program program to explore
     * @param maxStates state budget (truncation threshold)
     * @return visited configurations, recorded traces, and exploration count
     */
    public DfsResult explore(Program program, long maxStates) {
        return explore(program, null, null, null, maxStates);
    }

    /**
     * Full exploration with all options.
     *
     * @param program program
     * @param invariant invariant or null
     * @param stateStore visited store or null
     * @param stateVisitor visitor or null
     * @return visited configurations, recorded traces, and exploration count
     */
    public DfsResult explore(Program program, Invariant invariant, StateStore stateStore, StateVisitor stateVisitor) {
        return explore(program, invariant, stateStore, stateVisitor, Long.MAX_VALUE);
    }

    /**
     * Full exploration with budget.
     *
     * @param program program
     * @param invariant invariant or null
     * @param stateStore visited store or null
     * @param stateVisitor visitor or null
     * @param maxStates budget; Long.MAX_VALUE for no limit
     * @return visited configurations, recorded traces, and exploration count
     * @throws IllegalArgumentException if a symmetry store is bound to another program, property or strategy
     */
    public DfsResult explore(
            Program program, Invariant invariant, StateStore stateStore, StateVisitor stateVisitor, long maxStates) {
        this.stateStore = stateStore != null ? stateStore : defaultStateStore;
        this.stateVisitor = stateVisitor;
        this.maxStatesBudget = maxStates;
        if (this.stateStore instanceof dev.samhb.interleave.search.CheckedSymmetryStore symmetry) {
            symmetry.requireRun(program, invariant, dev.samhb.interleave.Strategy.DFS);
        }
        this.stateStore.clear();
        visitedStates.clear();
        traces.clear();
        emittedCutoffs.clear();
        statesExplored = 0;

        Configuration initial = program.initialConfiguration();
        dfs(program, initial, new ArrayList<>(), new ArrayList<>(), TracePrefix.empty(), invariant);

        return new DfsResult(visitedStates, traces, statesExplored);
    }

    /**
     * Explores successors recursively, restoring the mutable execution prefix on return.
     * @param program modeled program whose threads are explored
     * @param config current search configuration
     * @param currentThreadIds mutable thread-choice prefix, restored after recursive exploration
     * @param currentOutcomes mutable step-outcome prefix, restored after recursive exploration
     * @param prefix immutable source evidence for actual traversal edges
     * @param invariant property to check, or null when no property is supplied
     */
    private void dfs(
            Program program,
            Configuration config,
            List<Integer> currentThreadIds,
            List<StepOutcome> currentOutcomes,
            TracePrefix prefix,
            Invariant invariant) {
        if (statesExplored >= maxStatesBudget) return;
        if (stateStore.isVisited(config)) {
            return;
        }

        stateStore.markVisited(config);
        visitedStates.put(encoder.configurationKey(config), config);
        statesExplored++;

        if (stateVisitor != null) {
            try {
                stateVisitor.onStateVisited(config);
            } catch (dev.samhb.interleave.LimitExceededException interrupted) {
                if (program.isSource()) {
                    stateVisitor.onInterruptedPrefix(
                            config,
                            prefix.trace(
                                    program,
                                    currentThreadIds,
                                    currentOutcomes,
                                    TraceOutcome.INCOMPLETE,
                                    null,
                                    config,
                                    null));
                }
                throw interrupted;
            }
        }

        if (invariant != null && !invariant.holds(config.state(), config)) {
            Trace trace = prefix.trace(
                    program,
                    List.copyOf(currentThreadIds),
                    List.copyOf(currentOutcomes),
                    TraceOutcome.VIOLATION,
                    invariant,
                    config,
                    null);
            traces.add(trace);
            if (stateVisitor != null) {
                stateVisitor.onTraceCreated(trace);
            }
            return;
        }

        if (config.allTerminated()) {
            Trace trace = prefix.trace(
                    program,
                    List.copyOf(currentThreadIds),
                    List.copyOf(currentOutcomes),
                    TraceOutcome.COMPLETED,
                    invariant,
                    config,
                    null);
            traces.add(trace);
            if (stateVisitor != null) {
                stateVisitor.onTraceCreated(trace);
            }
            return;
        }

        for (int threadId : config.enabledThreadIds()) {
            if (statesExplored >= maxStatesBudget) return;
            StepTransition execution = TransitionExecutor.execute(program, config, threadId);
            if (execution.cutoff() != null) {
                if (emittedCutoffs.add(execution.cutoff())) {
                    Trace cutoff = prefix.trace(
                            program,
                            currentThreadIds,
                            currentOutcomes,
                            TraceOutcome.INCOMPLETE,
                            invariant,
                            config,
                            execution.cutoff());
                    traces.add(cutoff);
                    if (stateVisitor != null) stateVisitor.onTraceCreated(cutoff);
                }
                continue;
            }
            StepOutcome outcome = execution.outcome();
            TracePrefix nextPrefix = prefix.append(program, config, threadId, execution);

            List<Integer> nextThreadIds = new ArrayList<>(currentThreadIds);
            nextThreadIds.add(threadId);

            List<StepOutcome> nextOutcomes = new ArrayList<>(currentOutcomes);
            nextOutcomes.add(outcome);

            if (outcome == StepOutcome.ASSERTION_FAILED) {
                Trace trace = nextPrefix.trace(
                        program,
                        List.copyOf(nextThreadIds),
                        List.copyOf(nextOutcomes),
                        TraceOutcome.VIOLATION,
                        invariant,
                        config,
                        null);
                traces.add(trace);
                if (stateVisitor != null) {
                    stateVisitor.onTraceCreated(trace);
                }
                continue;
            }

            Configuration nextConfig = execution.successor();

            dfs(program, nextConfig, nextThreadIds, nextOutcomes, nextPrefix, invariant);
        }

        if (config.enabledThreadIds().isEmpty() && !config.allTerminated()) {
            Trace trace = prefix.trace(
                    program,
                    List.copyOf(currentThreadIds),
                    List.copyOf(currentOutcomes),
                    TraceOutcome.DEADLOCK,
                    invariant,
                    config,
                    null);
            traces.add(trace);
            if (stateVisitor != null) {
                stateVisitor.onTraceCreated(trace);
            }
        }
    }
}
