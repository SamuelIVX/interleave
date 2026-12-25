/** Exact concurrent atomic outcomes, bounded retries and conservative reduction admission. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.*;
import dev.samhb.interleave.search.TraceReplayer;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeCasLoopTest {
    /** Real retry bytecode remains usable through bounded exact searches, with visible DPOR fallback.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void casRetryLoopsUseBoundedExhaustiveFallback(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            import java.util.concurrent.atomic.*;
            @Model public class Fixture {AtomicInteger a;public Fixture(){a=new AtomicInteger();}
              @Actor(id=0)public void first(){int old;do{old=a.get();}while(!a.compareAndSet(old,old+1));}
              @Actor(id=1)public void second(){int old;do{old=a.get();}while(!a.compareAndSet(old,old+1));}
              @Check public boolean check(){return a.get()==2;}}
            """);
        var limits = new BytecodeLimits(24, 128, 8192, 32, 64, 256, 4096, 128, 8192, 1024);
        var program = BytecodeLoader.load(classes, "Fixture", limits);
        var certificate = BytecodeDporAnalysis.analyze(program);
        assertFalse(certificate.admitted());
        assertEquals("CYCLIC_OR_BACKWARD_CONTROL_FLOW", certificate.reason());
        var dfs = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED).explore(100000);
        var dpor = InterleaveRunner.builder().strategy(Strategy.DPOR).build().runBytecode(program);
        assertEquals("DFS", dpor.bytecodeIdentity().effectiveStrategy());
        assertEquals(certificate.reason(), dpor.bytecodeIdentity().fallbackReason());
        assertTrue(dfs.traversalComplete());
        assertFalse(dpor.completedTraces().isEmpty());
        assertTrue(dpor.hasIncomplete());
        assertTrue(dfs.witnesses().stream().anyMatch(w -> w.outcome().kind() == BytecodeExplorer.Kind.COMPLETED));
        assertTrue(dfs.witnesses().stream().anyMatch(w -> w.outcome().kind() == BytecodeExplorer.Kind.CUTOFF));
        assertTrue(dfs.witnesses().stream().noneMatch(w -> w.outcome().kind() == BytecodeExplorer.Kind.CHECK_FALSE));
        for (var witness : dfs.witnesses())
            if (witness.outcome().cutoff() != null) {
                var cutoff = witness.outcome().cutoff();
                assertEquals("INSTRUCTION_FUEL", cutoff.reason());
                assertEquals(24, cutoff.limit());
                assertEquals(witness.outcome().actor(), cutoff.budgetOwner());
                assertNotNull(cutoff.location());
            }
        var cbs = InterleaveRunner.builder()
                .strategy(Strategy.CONTEXT_BOUNDED)
                .maxPreemptions(1)
                .build()
                .runBytecode(program);
        assertFalse(cbs.completedTraces().isEmpty());
        assertTrue(cbs.hasIncomplete());
        assertFalse(cbs.hasViolation());
        for (var trace : cbs.incompleteTraces())
            assertEquals(
                    trace.states(),
                    new TraceReplayer().replayBytecode(program, trace).states());
    }

    /** Atomic invocation boundaries preserve outcomes, including early checks and competing cutoffs.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void atomicBatchingMatchesInstructionEnumeration(@TempDir Path directory) throws Exception {
        for (int fuel : new int[] {4, 16}) {
            var classes = BytecodeFixtures.compile(directory.resolve("fuel" + fuel), 17, """
                import java.util.concurrent.atomic.*;
                @Model public class Fixture {AtomicInteger a;public boolean won;public Fixture(){a=new AtomicInteger();}
                  @Actor(id=0)public void first(){won=a.compareAndSet(0,1);}
                  @Actor(id=1)public void second(){a.set(2);}
                  @Check(when=Check.When.ALWAYS)public boolean check(){return a.get()!=2;}}
                """);
            var limits = new BytecodeLimits(fuel, 128, 8192, 32, 64, 256, 4096, 128, 8192, 1024);
            var program = BytecodeLoader.load(classes, "Fixture", limits);
            BytecodeBatchingOracleTest.compare(program);
            assertEquals(
                    "UNSUMMARIZED_ATOMIC_EFFECTS",
                    BytecodeDporAnalysis.analyze(program).reason());
        }
    }

    /** Atomic get and set remain separate choices, so a compound increment can lose an update.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void atomicGetAndSetRemainDistinctSchedulingChoices(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 21, """
            import java.util.concurrent.atomic.*;
            @Model public class Fixture {AtomicInteger a;public Fixture(){a=new AtomicInteger();}
              @Actor(id=0)public void first(){a.set(a.get()+1);}
              @Actor(id=1)public void second(){a.set(a.get()+1);}
              @Check public boolean check(){return a.get()==2;}}
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        BytecodeBatchingOracleTest.compare(program);
        var actual = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED).explore(100000);
        assertTrue(actual.traversalComplete());
        assertEquals(
                Set.of(BytecodeExplorer.Kind.COMPLETED, BytecodeExplorer.Kind.CHECK_FALSE),
                actual.witnesses().stream().map(w -> w.outcome().kind()).collect(java.util.stream.Collectors.toSet()));
    }
}
