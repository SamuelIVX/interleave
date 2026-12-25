/** Benchmark classification, concrete witnesses and diagnostic snapshots. */
package dev.samhb.interleave.report;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.bugs.BenchmarkProgram;
import dev.samhb.interleave.bugs.DeadlockProgram;
import dev.samhb.interleave.core.Program;
import dev.samhb.interleave.format.SourceProgramLoader;
import dev.samhb.interleave.testsupport.TestPrograms;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BenchmarkOutcomeTest {
    /** Exact DFS reports both the expected verdict and the model that contradicted it. */
    @Test
    void exactMismatchNamesProgram() {
        var model = new BenchmarkProgram("two flags", TestPrograms.independentFlags(), "VIOLATION");
        var harness = new BenchmarkHarness(128, 2, Set.of(StoreType.EXACT), Set.of("DFS"));
        var error = assertThrows(IllegalStateException.class, () -> harness.runProgram(model));
        assertEquals("Expected verdict VIOLATION for two flags but got PASS", error.getMessage());
    }

    /** A source limit is inconclusive and retains the root where the action was omitted. */
    @Test
    void sourceLimitRetainsRoot() {
        var source = new SourceProgramLoader().load("""
            program guard { shared int x = 7;
              thread 0 { atomic { while (true) limit 0 {} } }
            }
            """).program();
        var harness = new BenchmarkHarness(128, 2, Set.of(StoreType.EXACT), Set.of("DFS"));
        var row = assertDoesNotThrow(() -> harness.runProgram(new BenchmarkProgram("guard", source, "PASS"))
                .getFirst());
        assertEquals("INCOMPLETE", row.verdict());
        assertEquals(1, row.incompleteStates().size());
        assertEquals(7, row.incompleteStates().getFirst().fields().get("x"));

        // Without source identity or symmetry the same bound cannot waive the exact expectation.
        var plain = new Program(source.initialConfiguration().state(), source.threads());
        var error = assertThrows(
                IllegalStateException.class, () -> harness.runProgram(new BenchmarkProgram("plain", plain, "PASS")));
        assertEquals("Expected verdict PASS for plain but got INCOMPLETE", error.getMessage());
    }

    /** Source symmetry still requires source-aware replay when capturing the final violation. */
    @Test
    void symmetricSourceFailureKeepsSnapshots() {
        var model = new SourceProgramLoader().load("""
            program increments { shared int x = 0;
              thread 0 { atomic { x = x + 1; } }
              thread 1 { atomic { x = x + 1; } }
              invariant final (x == 3);
            }
            """);
        var harness = new BenchmarkHarness(128, 2, Set.of(StoreType.EXACT), Set.of("DFS"), 2, false, true);
        var row = harness.runProgram(model).getFirst();
        assertEquals("VIOLATION", row.verdict());
        assertEquals(3, row.states().size());
        assertEquals(2, row.states().getLast().fields().get("x"));
    }

    /** A circular wait is conclusive even when an approximate store cannot prove exhaustion. */
    @Test
    void deadlockStopsDeepening() {
        var harness = new BenchmarkHarness(1000003, 4, Set.of(StoreType.BITSTATE), Set.of("CONTEXT_BOUNDED"), 4, true);
        var row = harness.runProgram(DeadlockProgram.program()).getFirst();
        assertEquals("DEADLOCK", row.verdict());
        assertEquals(1, row.preemptionsUsed());
    }
}
