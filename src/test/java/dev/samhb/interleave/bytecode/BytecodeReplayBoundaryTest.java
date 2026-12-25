/** Replay must distinguish cancellation, malformed choices and genuine bound witnesses. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.InterleaveRunner;
import dev.samhb.interleave.Strategy;
import dev.samhb.interleave.TraceRecord;
import dev.samhb.interleave.core.BytecodeEvidence;
import dev.samhb.interleave.search.CorruptedTraceException;
import dev.samhb.interleave.search.TraceOutcome;
import dev.samhb.interleave.search.TraceReplayer;
import dev.samhb.interleave.testsupport.TestPrograms;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeReplayBoundaryTest {
    /** Loads a real two-actor model whose first shared access permits a preemption.
     * @param directory fixture workspace
     * @return immutable model
     * @throws Exception for fixture failures */
    private static BytecodeProgram actors(Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture { public int x; public Fixture() {}
              @Actor(id=0) public void first() { x++; }
              @Actor(id=1) public void second() { x++; } }
            """);
        return BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
    }

    /** Null inputs fail before cancellation. A pre-interrupted caller never starts authentication.
     * @param directory fixture workspace
     * @throws Exception for fixture failures */
    @Test
    void cancellationAtEntry(@TempDir Path directory) throws Exception {
        var program = actors(directory);
        var legacy = new TraceRecord(List.of(), List.of(), TraceOutcome.COMPLETED, null);
        var replayer = new TraceReplayer();
        Thread.currentThread().interrupt();
        try {
            assertThrows(NullPointerException.class, () -> replayer.replayBytecode(null, legacy));
            assertThrows(NullPointerException.class, () -> replayer.replayBytecode(program, null));
            assertThrows(CancellationException.class, () -> replayer.replayBytecode(program, legacy));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    /** An omitted choice cannot name the actor already running.
     * @param directory fixture workspace
     * @throws Exception for fixture failures */
    @Test
    void boundRequiresSwitch(@TempDir Path directory) throws Exception {
        var program = actors(directory);
        var result = InterleaveRunner.builder()
                .strategy(Strategy.CONTEXT_BOUNDED)
                .maxPreemptions(0)
                .build()
                .runBytecode(program);
        var prefix = result.incompleteTraces().stream()
                .filter(t -> t.bytecodeEvidence().terminal().cutoff().reason().equals("PREEMPTION_BOUND"))
                .findFirst()
                .orElseThrow();
        var data = prefix.bytecodeEvidence();
        var last = prefix.threadIds().getLast();
        assertNotEquals(last, data.terminal().actor());
        var scheduler = new BytecodeScheduler(program, BytecodeScheduler.Mode.BATCHED);
        var state = program.initialState();
        for (int actor : prefix.threadIds())
            state = scheduler.advance(state, actor).state();
        var location = OpcodeExecutor.probe(program, state, last).location();
        var cutoff = new BytecodeEvidence.Cutoff("PREEMPTION_BOUND", location, 0, 1, 0, last);
        var end = new BytecodeEvidence.Terminal("CUTOFF", last, null, cutoff, null, List.of(), null);
        var forged = new BytecodeEvidence(4, data.identity(), data.transitions(), data.snapshots(), end, null);
        var record = new TraceRecord(
                prefix.threadIds(),
                prefix.outcomes(),
                prefix.outcome(),
                prefix.programHash(),
                prefix.states(),
                null,
                forged);
        assertThrows(CorruptedTraceException.class, () -> new TraceReplayer().replayBytecode(program, record));
    }

    /** Diagnostic frames retain empty monitor and constructor slots for ordinary actor methods.
     * @param directory fixture workspace
     * @throws Exception for fixture failures */
    @Test
    void ordinaryFrameSlots(@TempDir Path directory) throws Exception {
        var state = actors(directory).initialState();
        var snapshot = BytecodeSnapshots.capture(state, state.canonicalBytes());
        var row = snapshot.locals().get("0");
        assertEquals(new BytecodeEvidence.Value("NULL", ""), row.get("frame0.monitor"));
        assertEquals(new BytecodeEvidence.Value("NULL", ""), row.get("frame0.constructor"));
    }

    /** A pending cancellation takes precedence over the next disabled actor.
     * @param directory fixture workspace
     * @throws Exception for fixture or worker failures */
    @Test
    void cancelBeforeChoice(@TempDir Path directory) throws Exception {
        var program = actors(directory);
        var trace = InterleaveRunner.builder()
                .build()
                .runBytecode(program)
                .completedTraces()
                .getFirst();
        var choices = new java.util.ArrayList<>(trace.threadIds());
        choices.set(0, 7);
        var invalid = new TraceRecord(
                choices,
                trace.outcomes(),
                trace.outcome(),
                trace.programHash(),
                trace.states(),
                null,
                trace.bytecodeEvidence());
        assertThrows(
                dev.samhb.interleave.core.IllegalScheduleException.class,
                () -> new TraceReplayer().replayBytecode(program, invalid));
        cancelAfterEntry(program, invalid);
    }

    /** Cancellation inside a root observer cannot be reported as a failed check.
     * @param directory fixture workspace
     * @throws Exception for fixture or worker failures */
    @Test
    void cancelObserver(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture { public Fixture() {}
              @Actor(id=0) public void run() {}
              @Check(when=Check.When.ALWAYS) public boolean valid() { return false; } }
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var root = InterleaveRunner.builder()
                .build()
                .runBytecode(program)
                .failingTraces()
                .getFirst();
        assertTrue(root.threadIds().isEmpty());
        assertThrows(
                CorruptedTraceException.class, () -> new TraceReplayer().enrich(TestPrograms.independentFlags(), root));
        cancelAfterEntry(program, root);
    }

    /** Injects interruption after entry without depending on wall-clock timing.
     * @param program loaded fixture
     * @param trace record under replay
     * @throws Exception for worker failures */
    private static void cancelAfterEntry(BytecodeProgram program, TraceRecord trace) throws Exception {
        var task = new FutureTask<>(() -> new TraceReplayer().replayBytecode(program, trace));
        var worker = new Thread(task) {
            private int polls;
            /** Interrupt from the second worker poll onward. */
            @Override
            public boolean isInterrupted() {
                return super.isInterrupted() || (currentThread() == this && ++polls >= 2);
            }
        };
        worker.setDaemon(true);
        worker.start();
        var failure = assertThrows(java.util.concurrent.ExecutionException.class, () -> task.get(10, TimeUnit.SECONDS));
        assertInstanceOf(CancellationException.class, failure.getCause());
    }
}
