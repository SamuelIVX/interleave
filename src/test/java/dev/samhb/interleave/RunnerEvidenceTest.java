/** Public evidence retained across complete and interrupted searches. */
package dev.samhb.interleave;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.bugs.DeadlockProgram;
import dev.samhb.interleave.core.PetersonState;
import dev.samhb.interleave.format.ProgramLoader;
import dev.samhb.interleave.format.SourceProgramLoader;
import dev.samhb.interleave.state.BitstateStore;
import dev.samhb.interleave.testsupport.TestPrograms;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class RunnerEvidenceTest {
    /** The circular wait begins only after both threads publish intent. */
    @Test
    void circularWaitIncludesBothFlags() {
        var result = assertDoesNotThrow(() ->
                InterleaveRunner.builder().build().run(DeadlockProgram.program().program()));
        assertFalse(result.deadlockedTraces().isEmpty());
        for (var trace : result.deadlockedTraces()) {
            assertEquals(3, trace.states().size());
            assertArrayEquals(new boolean[] {false, false}, (boolean[])
                    trace.states().getFirst().fields().get("flag"));
            assertArrayEquals(new boolean[] {true, true}, (boolean[])
                    trace.states().getLast().fields().get("flag"));
        }
    }

    /** Certified symmetry preserves the root and the write that disables its peer. */
    @Test
    void symmetricDeadlockRetainsCommittedWrite() {
        var program = new ProgramLoader().load("""
            {"format":"declarative","name":"gate","state":{"fields":[{"name":"x","type":"int","init":0}],"locals":[]},
             "threads":[{"id":0,"steps":[{"guard":"x == 0","effects":["x = 1"]}]},
                        {"id":1,"steps":[{"guard":"x == 0","effects":["x = 1"]}]}]}
            """).program();
        var result = assertDoesNotThrow(
                () -> InterleaveRunner.builder().symmetryReduction(true).build().run(program));
        assertTrue(result.symmetryReduction());
        assertFalse(result.deadlockedTraces().isEmpty());
        var trace = result.deadlockedTraces().getFirst();
        assertEquals(2, trace.states().size());
        assertEquals(0, trace.states().getFirst().fields().get("x"));
        assertEquals(1, trace.states().getLast().fields().get("x"));
    }

    /** A partial run retains the earlier deadlock independently of the stopped branch. */
    @Test
    void interruptedSearchKeepsDeadlock() {
        var program = new ProgramLoader().load("""
            {"format":"declarative","name":"gate","state":{"fields":[{"name":"x","type":"int","init":0}],"locals":[]},
             "threads":[{"id":0,"steps":[{"effects":["x = 1"]}]},
                        {"id":1,"steps":[{"guard":"x == 0","effects":["x = 2"]}]}]}
            """).program();
        var result = InterleaveRunner.builder().maxStates(3).build().run(program);
        assertTrue(result.limitExceeded());
        assertEquals(3, result.statesExplored());
        assertEquals(1, result.deadlockedTraces().size());
        var trace = result.deadlockedTraces().getFirst();
        assertEquals(List.of(0), trace.threadIds());
        assertEquals(2, trace.states().size());
        assertEquals(1, trace.states().getLast().fields().get("x"));
    }

    /** A concrete deadlock ends approximate deepening at the first bound. */
    @Test
    void deadlockStopsDeepening() {
        var program = new SourceProgramLoader()
                .load("program gate { shared int x = 0; thread 0 { atomic when (false) { x = 1; } } }")
                .program();
        var stores = new AtomicInteger();
        var result = InterleaveRunner.builder()
                .strategy(Strategy.CONTEXT_BOUNDED)
                .maxPreemptions(2)
                .iterativeDeepening(true)
                .stateStoreFactory(() -> {
                    stores.incrementAndGet();
                    return new BitstateStore(1024, 2);
                })
                .build()
                .run(program);
        assertEquals(1, result.deadlockedTraces().size());
        assertEquals(1, stores.get());
    }

    /** A violation retains the state that first breaks the property. */
    @Test
    void failingScheduleRetainsTheWrite() {
        var program = TestPrograms.independentFlags();
        var result = InterleaveRunner.builder()
                .invariant((state, config) -> !((PetersonState) state).flag(0))
                .build()
                .run(program);
        assertFalse(result.failingTraces().isEmpty());
        for (var trace : result.failingTraces()) {
            assertEquals(trace.threadIds().size() + 1, trace.states().size());
            assertFalse(((boolean[]) trace.states().getFirst().fields().get("flag"))[0]);
            assertTrue(((boolean[]) trace.states().getLast().fields().get("flag"))[0]);
        }
    }
}
