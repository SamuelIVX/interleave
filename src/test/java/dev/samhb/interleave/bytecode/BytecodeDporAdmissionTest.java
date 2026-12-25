/** Resource/effect/cycle admission is conservative and never rejects valid DFS behavior. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.*;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Unknown costs are exhaustive fallbacks, not optimistic dependencies. */
class BytecodeDporAdmissionTest {
    /** Distinct uncertainty classes reach public fallback metadata and preserve strict replay.
     * @param directory compiler workspace
     * @throws Exception for compiler failures */
    @Test
    void possibleExhaustionFallsBackWithoutSentinel(@TempDir Path directory) throws Exception {
        var cases = List.of(
                Map.entry(
                        "CYCLIC_OR_BACKWARD_CONTROL_FLOW",
                        "public int x;@Actor(id=0)public void a(){for(int i=0;i<2;i++)x++;}"),
                Map.entry("CYCLIC_CALL_GRAPH", "@Actor(id=0)public void a(){again();}static void again(){again();}"),
                Map.entry("UNSUMMARIZED", "public Object value;@Actor(id=0)public void a(){value=new Object();}"),
                Map.entry("UNSUMMARIZED", "public int x,z;@Actor(id=0)public void a(){x=1/z;}"),
                Map.entry("UNSUMMARIZED", "public int x;@Actor(id=0)public void a(){x=\"abc\".length();}"));
        for (int n = 0; n < cases.size(); n++) {
            var classes = BytecodeFixtures.compile(
                    directory.resolve("case" + n),
                    26,
                    "@Model public class Fixture {public Fixture(){}"
                            + cases.get(n).getValue() + "}");
            var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
            var run = InterleaveRunner.builder().strategy(Strategy.DPOR).build().runBytecode(program);
            assertEquals("DPOR", run.bytecodeIdentity().requestedStrategy());
            assertEquals("DFS", run.bytecodeIdentity().effectiveStrategy());
            assertTrue(run.bytecodeIdentity()
                    .fallbackReason()
                    .startsWith(cases.get(n).getKey()));
            for (var list : List.of(run.completedTraces(), run.incompleteTraces(), run.failingTraces()))
                for (var trace : list) BytecodeRuntime.replay(program, TraceRecord.fromJson(trace.toJson()));
        }
    }

    /** Fallback preserves competing failures, monitor cleanup and escaped aliases as exact DFS.
     * @param directory compiler workspace
     * @throws Exception for compiler failures */
    @Test
    void fallbackPreservesAdversarialTerminals(@TempDir Path directory) throws Exception {
        var bodies = List.of(
                "public int x;@Actor(id=0)public void a(){while(true){}}@Actor(id=1)public void b(){x=1;}@Check(when=Check.When.ALWAYS)public boolean ok(){return x==0;}",
                "public Object lock=new Object();public int x;@Actor(id=0)public void a(){synchronized(lock){synchronized(lock){x=1/zero();}}}static int zero(){return 0;}@Actor(id=1)public void b(){synchronized(lock){x=2;}}",
                "public Object shared;@Actor(id=0)public void a(){Object value=new Object();shared=value;}@Actor(id=1)public void b(){Object alias=shared;if(alias!=null)synchronized(alias){}}",
                "public int x;@Actor(id=0)public void a(){Object value=null;synchronized(value){x=1;}}@Actor(id=1)public void b(){x=2;}");
        for (int n = 0; n < bodies.size(); n++) {
            var program = BytecodeLoader.load(
                    BytecodeFixtures.compile(
                            directory.resolve("adversary" + n),
                            26,
                            "@Model public class Fixture {public Fixture(){}" + bodies.get(n) + "}"),
                    "Fixture",
                    limits(16, 4096, 1024));
            var decision = BytecodeDporAnalysis.analyze(program);
            assertFalse(decision.admitted());
            var expected = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED).explore(100000);
            var run = InterleaveRunner.builder().strategy(Strategy.DPOR).build().runBytecode(program);
            assertEquals("DFS", run.bytecodeIdentity().effectiveStrategy());
            var actual = new java.util.HashSet<dev.samhb.interleave.core.BytecodeEvidence.Terminal>();
            for (var list :
                    List.of(run.completedTraces(), run.incompleteTraces(), run.failingTraces(), run.deadlockedTraces()))
                for (var trace : list) {
                    actual.add(trace.bytecodeEvidence().terminal());
                    BytecodeRuntime.replay(program, TraceRecord.fromJson(trace.toJson()));
                }
            var terminals = new java.util.HashSet<dev.samhb.interleave.core.BytecodeEvidence.Terminal>();
            expected.witnesses().forEach(w -> terminals.add(BytecodeRuntime.terminal(w.outcome())));
            assertEquals(terminals, actual, "adversary" + n);
            if (n == 0) {
                assertTrue(run.hasViolation());
                assertTrue(run.hasIncomplete());
            }
        }
    }

    /** Includes setup's intrinsic, actor exact return and separately budgeted observer paths.
     * @param directory compiler workspace
     * @throws Exception for compiler failures */
    @Test
    void admissionIncludesImplicitAndObserverCosts(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory,
                26,
                "@Model public class Fixture {public int x;public Fixture(){} @Actor(id=0)public void a(){x=1;} @Check public boolean ok(){return x==1;}}");
        var exact = BytecodeLoader.load(classes, "Fixture", limits(4, 4, 1024));
        assertTrue(BytecodeDporAnalysis.analyze(exact).admitted());
        assertFalse(InterleaveRunner.builder()
                .strategy(Strategy.DPOR)
                .build()
                .runBytecode(exact)
                .hasIncomplete());
        for (var limits : List.of(limits(3, 4, 1024), limits(256, 4096, 1))) {
            var program = BytecodeLoader.load(classes, "Fixture", limits);
            var decision = BytecodeDporAnalysis.analyze(program);
            assertFalse(decision.admitted());
            assertTrue(decision.reason().startsWith("RESOURCE_BOUND_UNPROVEN"));
            assertEquals(
                    "DFS",
                    InterleaveRunner.builder()
                            .strategy(Strategy.DPOR)
                            .build()
                            .runBytecode(program)
                            .bytecodeIdentity()
                            .effectiveStrategy());
        }
        assertEquals(Long.MAX_VALUE, BytecodeDporAnalysis.add(Long.MAX_VALUE, 1));
        assertEquals(7, BytecodeDporAnalysis.add(3, 4));
    }

    /** An injected bad certificate cannot turn runtime exhaustion into reduced absence.
     * The injection exists only at the owned package test seam, never the public runner.
     * @param directory compiler workspace
     * @throws Exception for compiler failures */
    @Test
    void runtimeContradictionIsAnHonestAnalysisAbort(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory,
                26,
                "@Model public class Fixture {public int x;public Fixture(){}@Actor(id=0)public void a(){x=1;}}");
        var program = BytecodeLoader.load(classes, "Fixture", limits(1, 4096, 1024));
        var proved = BytecodeDporAnalysis.analyze(BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults()));
        var injected = new BytecodeDporAnalysis.Decision(program, null, proved.summaries(), false);
        var result =
                new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED, null, true, null, injected).explore(1000);
        assertFalse(result.traversalComplete());
        assertFalse(result.exhaustive());
        var stopped = result.witnesses().stream()
                .filter(w -> "DPOR_CERTIFICATE_CONTRADICTION".equals(w.outcome().interruption()))
                .findFirst();
        assertTrue(stopped.isPresent());
        var witness = stopped.get();
        assertFalse(witness.schedule().isEmpty());
        assertEquals(witness.schedule().size() + 1, witness.snapshots().size());
        assertNotNull(witness.snapshots().getLast());
    }

    /** Selects independent test allowances without changing the rest of the execution profile.
     * @param actor actor fuel
     * @param setup setup fuel
     * @param observer per-invocation check fuel
     * @return immutable limits */
    private static BytecodeLimits limits(int actor, int setup, int observer) {
        return new BytecodeLimits(actor, 128, 8192, 32, 64, 256, setup, 128, 8192, observer);
    }
}
