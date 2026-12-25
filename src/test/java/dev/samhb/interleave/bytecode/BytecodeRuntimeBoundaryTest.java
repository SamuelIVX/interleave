/** Public search identity, execution evidence and retained observer findings. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.Strategy;
import dev.samhb.interleave.core.ResourceLimitReason;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeRuntimeBoundaryTest {
    /** Each overload records the selected strategy and the real actors in a completed schedule.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void overloadsPreserveIdentityAndActors(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                public Fixture(){}
                @Actor(id=0) public void a(){}
                @Actor(id=1) public void b(){}
            }
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        long start = System.nanoTime();
        var dfs = assertDoesNotThrow(() -> BytecodeRuntime.run(program, 0, Duration.ofDays(1)));
        long elapsed = (System.nanoTime() - start) / 1_000_000;
        assertNotNull(dfs);
        assertTrue(dfs.wallTimeMs() >= 0 && dfs.wallTimeMs() <= elapsed);
        assertEquals(BytecodeRuntime.identity(program), dfs.bytecodeIdentity());
        assertFalse(dfs.completedTraces().isEmpty());
        var transitions = dfs.completedTraces().getFirst().bytecodeEvidence().transitions();
        assertEquals(Set.of(0, 1), transitions.stream().map(t -> t.actor()).collect(Collectors.toSet()));
        var cbs = assertDoesNotThrow(() -> BytecodeRuntime.run(program, 0, null, Strategy.CONTEXT_BOUNDED, 1, false));
        assertNotNull(cbs);
        assertEquals(BytecodeRuntime.identity(program, 1), cbs.bytecodeIdentity());
    }

    /** Time covers all iterations and reclaimed heap stays negative in bytecode reports.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void wholeRunReadingsAndDeadline(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                public Fixture() {}
                @Actor(id=0) public void actor() {}
            }
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        // The first iteration has a day to finish. The second has no allowance left.
        var millis = new ArrayDeque<>(List.of(172800000L, 172800000L, 259200000L));
        var nanos = new ArrayDeque<>(List.of(9000000L, 26750000L));
        var total = new ArrayDeque<>(List.of(1400L, 900L));
        var free = new ArrayDeque<>(List.of(800L, 700L));
        var readings = new BytecodeRuntime.Measurements(nanos::remove, millis::remove, total::remove, free::remove);
        var result = BytecodeRuntime.run(
                program, 0, Duration.ofDays(1), Strategy.CONTEXT_BOUNDED, 2, true, 4096, 2, readings);
        assertEquals(1, result.bytecodeIdentity().maxPreemptions());
        assertEquals(ResourceLimitReason.MAX_TIME, result.resourceLimitReason());
        assertTrue(result.statesExplored() > 0);
        assertEquals(17, result.wallTimeMs());
        assertEquals(-400, result.heapDeltaBytes());
    }

    /** Program validation precedes search bound validation. */
    @Test
    void missingProgramPrecedesInvalidBound() {
        assertThrows(NullPointerException.class, () -> BytecodeRuntime.run(null, -1, null));
    }

    /** A repeated observer fault remains one finding across approximate CBS iterations.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void repeatedObserverFaultRetainedOnce(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                int x;
                public Fixture(){}
                @Actor(id=0) public void a(){}
                @Check public boolean valid(){return 1/x==0;}
            }
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var result = assertDoesNotThrow(
                () -> BytecodeRuntime.run(program, 0, null, Strategy.CONTEXT_BOUNDED, 2, true, 4096, 2));
        assertEquals(2, result.bytecodeIdentity().maxPreemptions());
        assertEquals(1, result.incompleteTraces().size());
        assertEquals(
                "OBSERVER_ERROR",
                result.incompleteTraces()
                        .getFirst()
                        .bytecodeEvidence()
                        .terminal()
                        .kind());
    }

    /** A final interrupted iteration must preserve distinct earlier observer failures just once.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void interruptedDeepeningRetainsEachObserverFinding(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                int x;
                public Fixture() {}
                @Actor(id=0) public void a(){x=1;}
                @Actor(id=1) public void b(){x=2;}
                @Check public boolean valid(){
                    if(x==1) while(true){}
                    return 1/(x-2)==0;
                }
            }
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        // Spend the whole state allowance at bounds zero and one. Bound two stops at its root.
        var first = BytecodeRuntime.run(program, 0, null, Strategy.CONTEXT_BOUNDED, 1, true, 65537, 2);
        var result =
                BytecodeRuntime.run(program, first.statesExplored(), null, Strategy.CONTEXT_BOUNDED, 2, true, 65537, 2);
        assertEquals(2, result.bytecodeIdentity().maxPreemptions());
        assertEquals(ResourceLimitReason.MAX_STATES, result.resourceLimitReason());
        var kinds = result.incompleteTraces().stream()
                .map(trace -> trace.bytecodeEvidence().terminal().kind())
                .toList();
        assertEquals(List.of("INTERRUPTED", "OBSERVER_ERROR", "OBSERVER_LIMIT"), kinds);
        // Bound zero runs b to completion before a. At bound one, b can yield to a
        // after its write and resume afterwards. Both schedules exhaust observer fuel.
        var selected = first.incompleteTraces().stream()
                .map(t -> t.bytecodeEvidence())
                .filter(e -> e.terminal().kind().equals("OBSERVER_LIMIT"))
                .toList();
        assertEquals(1, selected.size());
        assertEquals(
                List.of(1, 0, 0, 0, 0, 1, 1, 1),
                selected.getFirst().transitions().stream().map(t -> t.actor()).toList());
        var retained = result.incompleteTraces().getLast().bytecodeEvidence();
        assertEquals(
                List.of(1, 1, 1, 1, 0, 0, 0, 0),
                retained.transitions().stream().map(t -> t.actor()).toList());

        // Exact search reports only the selected iteration's witnesses.
        var exact = BytecodeRuntime.run(program, 0, null, Strategy.CONTEXT_BOUNDED, 0, false);
        var interrupted = BytecodeRuntime.run(program, exact.statesExplored(), null, Strategy.CONTEXT_BOUNDED, 1, true);
        assertEquals(1, interrupted.bytecodeIdentity().maxPreemptions());
        assertEquals(ResourceLimitReason.MAX_STATES, interrupted.resourceLimitReason());
        assertEquals(1, interrupted.incompleteTraces().size());
        assertEquals(
                "INTERRUPTED",
                interrupted
                        .incompleteTraces()
                        .getFirst()
                        .bytecodeEvidence()
                        .terminal()
                        .kind());
    }

    /** A store into a shared reference array refreshes sharing without growing the heap.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void arrayPublicationRefreshesSharing(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                Object[] values=new Object[1];
                public Fixture(){}
                @Actor(id=0) public void a(){values[0]=this;}
            }
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var scheduler = new BytecodeScheduler(program, BytecodeScheduler.Mode.REFERENCE);
        var state = program.initialState();
        for (int i = 0; i < program.methods.get(program.actors.getFirst()).ops.size(); i++) {
            var step = scheduler.advance(state, 0);
            if (step.executed().getFirst().opcode() == java.lang.classfile.Opcode.AASTORE) {
                assertEquals(1, step.sharing().traversals());
                return;
            }
            state = step.state();
        }
        fail("Missing reference store");
    }

    /** A cutoff event at the next opcode consumes no additional fuel.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void cutoffRetainsEvent(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory,
                26,
                "@Model public class Fixture {int x; public Fixture(){} @Actor(id=0) public void a(){x=1;}}");
        var program = BytecodeLoader.load(classes, "Fixture", new BytecodeLimits(1, 8, 64, 8, 8, 8, 64, 8, 64, 8));
        var scheduler = new BytecodeScheduler(program, BytecodeScheduler.Mode.REFERENCE);
        var first = scheduler.advance(program.initialState(), 0);
        var cutoff = scheduler.advance(first.state(), 0);
        assertEquals(0, cutoff.instructions());
        assertEquals("FUEL_CUTOFF", cutoff.executed().getFirst().event());
    }
}
