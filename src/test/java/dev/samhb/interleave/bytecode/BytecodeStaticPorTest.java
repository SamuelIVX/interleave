/**
 * Spec 145 Stage 1 ({@code F12}) tests for bytecode static persistent-set POR
 * (via {@link BytecodeExplorer} with {@code staticPor = true}) and conservative
 * actor symmetry eligibility ({@link BytecodeSymmetry}).
 */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeStaticPorTest {
    /** Independent fields and final scalar atomics reduce explored states under static POR
     * while producing the exact same terminal outcomes as exhaustive DFS.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void disjointFieldsAndAtomicsReduceUnderStaticPor(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("staticDisjoint"), 26, """
            import java.util.concurrent.atomic.AtomicInteger;
            @Model public class Fixture {
                public final AtomicInteger a = new AtomicInteger(0);
                public final AtomicInteger b = new AtomicInteger(0);
                public int c;
                public Fixture() {}
                @Actor(id = 0) public void t0() { a.set(1); a.set(2); }
                @Actor(id = 1) public void t1() { b.set(1); b.set(2); }
                @Actor(id = 2) public void t2() { c = 3; }
                @Check(when = Check.When.FINAL) public boolean ok() {
                    return a.get() == 2 && b.get() == 2 && c == 3;
                }
            }
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var decision = BytecodeDporAnalysis.analyze(program);
        assertTrue(decision.admitted());
        var dfs = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED, null, true, null, null, 0, 0, false)
                .explore(10000);
        var staticPor = new BytecodeExplorer(
                        program, BytecodeScheduler.Mode.BATCHED, null, true, null, decision, 0, 0, true)
                .explore(10000);
        assertTrue(dfs.traversalComplete());
        assertTrue(staticPor.traversalComplete());
        assertTrue(
                staticPor.metrics().states() < dfs.metrics().states(),
                "Expected static POR reduction: staticPor="
                        + staticPor.metrics().states()
                        + " dfs="
                        + dfs.metrics().states());
        assertEquals(outcomes(dfs), outcomes(staticPor));
    }

    /** Conflicting CAS operations stay dependent under static POR and preserve both winners.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void conflictingWritesAndCasPreserveAllDfsOutcomes(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("staticCas"), 26, """
            import java.util.concurrent.atomic.AtomicInteger;
            @Model public class Fixture {
                public final AtomicInteger x = new AtomicInteger(0);
                public int w0;
                public int w1;
                public Fixture() {}
                @Actor(id = 0) public void t0() { if (x.compareAndSet(0, 1)) w0 = 1; }
                @Actor(id = 1) public void t1() { if (x.compareAndSet(0, 2)) w1 = 1; }
                @Check(when = Check.When.FINAL) public boolean oneWinner() {
                    return w0 + w1 == 1 && x.get() != 0;
                }
            }
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var decision = BytecodeDporAnalysis.analyze(program);
        assertTrue(decision.admitted());
        var dfs = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED, null, true, null, null, 0, 0, false)
                .explore(10000);
        var staticPor = new BytecodeExplorer(
                        program, BytecodeScheduler.Mode.BATCHED, null, true, null, decision, 0, 0, true)
                .explore(10000);
        assertTrue(staticPor.traversalComplete());
        assertEquals(outcomes(dfs), outcomes(staticPor));
        assertTrue(winners(staticPor).contains("1:0:1"));
        assertTrue(winners(staticPor).contains("0:1:2"));
        assertEquals(winners(dfs), winners(staticPor));
    }

    /** ALWAYS checks keep observeAll=true so static POR catches transient violations identically to DFS.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void alwaysCheckPreservesTransientViolation(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("staticAlways"), 26, """
            @Model public class Fixture {
                public int a;
                public int b;
                public Fixture() {}
                @Actor(id = 0) public void t0() { a = 1; a = 0; }
                @Actor(id = 1) public void t1() { b = 2; }
                @Check(when = Check.When.ALWAYS) public boolean invariant() { return a == 0 || b == 0; }
            }
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var decision = BytecodeDporAnalysis.analyze(program);
        assertTrue(decision.admitted());
        assertTrue(decision.observeAll());
        var dfs = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED, null, true, null, null, 0, 0, false)
                .explore(10000);
        var staticPor = new BytecodeExplorer(
                        program, BytecodeScheduler.Mode.BATCHED, null, true, null, decision, 0, 0, true)
                .explore(10000);
        assertTrue(dfs.witnesses().stream().anyMatch(w -> w.outcome().kind() == BytecodeExplorer.Kind.CHECK_FALSE));
        assertTrue(
                staticPor.witnesses().stream().anyMatch(w -> w.outcome().kind() == BytecodeExplorer.Kind.CHECK_FALSE));
    }

    /** BytecodeSymmetry groups identical actors and fails closed on unsafe features.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void symmetryDetectsIdenticalActorsAndRejectsUnsafeModels(@TempDir Path directory) throws Exception {
        var symClasses = BytecodeFixtures.compile(directory.resolve("symOk"), 26, """
            @Model public class Fixture {
                public int x;
                public Fixture() {}
                @Actor(id = 0) public void a0() { x = x + 1; }
                @Actor(id = 1) public void a1() { x = x + 1; }
            }
            """);
        var sym = BytecodeSymmetry.analyze(BytecodeLoader.load(symClasses, "Fixture", BytecodeLimits.defaults()));
        assertTrue(sym.eligible());
        assertNull(sym.reason());
        assertEquals(List.of(List.of(0, 1)), sym.classes());

        var distinctClasses = BytecodeFixtures.compile(directory.resolve("symDistinct"), 26, """
            @Model public class Fixture {
                public int x;
                public Fixture() {}
                @Actor(id = 0) public void a0() { x = 1; }
                @Actor(id = 1) public void a1() { x = 2; }
            }
            """);
        var distinct =
                BytecodeSymmetry.analyze(BytecodeLoader.load(distinctClasses, "Fixture", BytecodeLimits.defaults()));
        assertFalse(distinct.eligible());
        assertEquals("NO_IDENTICAL_ACTORS", distinct.reason());

        var alwaysClasses = BytecodeFixtures.compile(directory.resolve("symAlways"), 26, """
            @Model public class Fixture {
                public int x;
                public Fixture() {}
                @Actor(id = 0) public void a0() { x = 1; }
                @Actor(id = 1) public void a1() { x = 1; }
                @Check(when = Check.When.ALWAYS) public boolean ok() { return true; }
            }
            """);
        assertEquals(
                "OBSERVE_ALL_CHECK",
                BytecodeSymmetry.analyze(BytecodeLoader.load(alwaysClasses, "Fixture", BytecodeLimits.defaults()))
                        .reason());

        var threadClasses = BytecodeFixtures.compile(directory.resolve("symThread"), 26, """
            @Model public class Fixture {
                public Fixture() {}
                @Actor(id = 0) public void a0() { new Thread(() -> {}).start(); }
            }
            """);
        assertEquals(
                "DYNAMIC_THREADS",
                BytecodeSymmetry.analyze(BytecodeLoader.load(threadClasses, "Fixture", BytecodeLimits.defaults()))
                        .reason());

        var waitClasses = BytecodeFixtures.compile(directory.resolve("symWait"), 26, """
            @Model public class Fixture {
                public final Object lock = new Object();
                public Fixture() {}
                @Actor(id = 0) public void a0() { synchronized (lock) { lock.notify(); } }
            }
            """);
        assertEquals(
                "WAIT_NOTIFY_STATE",
                BytecodeSymmetry.analyze(BytecodeLoader.load(waitClasses, "Fixture", BytecodeLimits.defaults()))
                        .reason());

        var branchClasses = BytecodeFixtures.compile(directory.resolve("symBranch"), 26, """
            @Model public class Fixture {
                public int x;
                public Fixture() {}
                @Actor(id = 0) public void a0() { if (x == 0) x = 1; }
                @Actor(id = 1) public void a1() { if (x == 0) x = 1; }
            }
            """);
        var branch = BytecodeSymmetry.analyze(BytecodeLoader.load(branchClasses, "Fixture", BytecodeLimits.defaults()));
        assertTrue(branch.eligible());
        assertEquals(List.of(List.of(0, 1)), branch.classes());

        var monitorClasses = BytecodeFixtures.compile(directory.resolve("symMonitor"), 26, """
            @Model public class Fixture {
                public final Object lock = new Object();
                public int x;
                public Fixture() {}
                @Actor(id = 0) public void a0() { synchronized (lock) { x = 1; } }
                @Actor(id = 1) public void a1() { synchronized (lock) { x = 1; } }
            }
            """);
        assertEquals(
                "UNSUMMARIZED_MONITOR_OR_EXCEPTION",
                BytecodeSymmetry.analyze(BytecodeLoader.load(monitorClasses, "Fixture", BytecodeLimits.defaults()))
                        .reason());

        var arrayClasses = BytecodeFixtures.compile(directory.resolve("symArray"), 26, """
            @Model public class Fixture {
                public Object arr;
                public Fixture() {}
                @Actor(id = 0) public void a0() { arr = new int[1]; }
                @Actor(id = 1) public void a1() { arr = new boolean[1]; }
            }
            """);
        var arraySym =
                BytecodeSymmetry.analyze(BytecodeLoader.load(arrayClasses, "Fixture", BytecodeLimits.defaults()));
        assertFalse(arraySym.eligible());
        assertEquals("NO_IDENTICAL_ACTORS", arraySym.reason());

        var stringClasses = BytecodeFixtures.compile(directory.resolve("symStr"), 26, """
            @Model public class Fixture {
                public String s;
                public Fixture() {}
                @Actor(id = 0) public void a0() { s = "a;PUTFIELD:Fixture.s:Ljava/lang/String;;ALOAD_0@0;LDC=b"; }
                @Actor(id = 1) public void a1() { s = "a"; s = "b"; }
            }
            """);
        var stringSym =
                BytecodeSymmetry.analyze(BytecodeLoader.load(stringClasses, "Fixture", BytecodeLimits.defaults()));
        assertFalse(stringSym.eligible());
        assertEquals("NO_IDENTICAL_ACTORS", stringSym.reason());
    }

    /** Public Strategy.STATIC_POR routes through InterleaveRunner, emits schema version 6,
     * reduces disjoint models, round-trips JSON, and replays strictly.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void publicStaticPorReducesSerializesAndReplays(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("pubStaticPor"), 26, """
            import java.util.concurrent.atomic.AtomicInteger;
            @Model public class Fixture {
                public final AtomicInteger a = new AtomicInteger(0);
                public final AtomicInteger b = new AtomicInteger(0);
                public Fixture() {}
                @Actor(id = 0) public void t0() { a.set(1); a.set(2); }
                @Actor(id = 1) public void t1() { b.set(3); }
                @Check(when = Check.When.FINAL) public boolean ok() { return a.get() == 2 && b.get() == 3; }
            }
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var dfs = dev.samhb.interleave.InterleaveRunner.builder()
                .strategy(dev.samhb.interleave.Strategy.DFS)
                .build()
                .runBytecode(program);
        var run = dev.samhb.interleave.InterleaveRunner.builder()
                .strategy(dev.samhb.interleave.Strategy.STATIC_POR)
                .build()
                .runBytecode(program);
        assertEquals("STATIC_POR", run.bytecodeIdentity().requestedStrategy());
        assertEquals("STATIC_POR", run.bytecodeIdentity().effectiveStrategy());
        assertNull(run.bytecodeIdentity().fallbackReason());
        assertFalse(run.hasViolation());
        assertTrue(run.statesExplored() < dfs.statesExplored());
        assertFalse(run.completedTraces().isEmpty());
        var trace = run.completedTraces().getFirst();
        assertEquals(6, trace.bytecodeEvidence().version());
        BytecodeRuntime.replay(program, dev.samhb.interleave.TraceRecord.fromJson(trace.toJson()));
    }

    /** Unsupported models requested with Strategy.STATIC_POR fall back honestly to DFS with exact reason.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void unsupportedModelsFallBackWithExactReason(@TempDir Path directory) throws Exception {
        var cases = List.of(
                "CYCLIC_OR_BACKWARD_CONTROL_FLOW",
                "@Model public class Fixture { public int x; public Fixture() {} @Actor(id=0) public void a() { for (int i=0;i<2;i++) x++; } }",
                "UNSUMMARIZED_ATOMIC_EFFECTS",
                "import java.util.concurrent.atomic.AtomicReference; @Model public class Fixture { public final AtomicReference<Object> r = new AtomicReference<>(); public Fixture() {} @Actor(id=0) public void a() { r.set(null); } }",
                "DYNAMIC_THREADS",
                "@Model public class Fixture { public Fixture() {} @Actor(id=0) public void a() { new Thread(() -> {}).start(); } }");
        for (int i = 0; i < cases.size(); i += 2) {
            var classes = BytecodeFixtures.compile(directory.resolve("pubStaticFb" + i), 26, cases.get(i + 1));
            var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
            var run = dev.samhb.interleave.InterleaveRunner.builder()
                    .strategy(dev.samhb.interleave.Strategy.STATIC_POR)
                    .build()
                    .runBytecode(program);
            assertEquals("STATIC_POR", run.bytecodeIdentity().requestedStrategy());
            assertEquals("DFS", run.bytecodeIdentity().effectiveStrategy());
            assertEquals(cases.get(i), run.bytecodeIdentity().fallbackReason(), "case " + i);
            for (var trace : run.completedTraces()) {
                assertEquals(6, trace.bytecodeEvidence().version());
                BytecodeRuntime.replay(program, dev.samhb.interleave.TraceRecord.fromJson(trace.toJson()));
            }
        }
    }

    /** Extracts distinct normalized outcome kinds.
     * @param result exploration result
     * @return outcome kind set */
    private static HashSet<BytecodeExplorer.Kind> outcomes(BytecodeExplorer.Result result) {
        var set = new HashSet<BytecodeExplorer.Kind>();
        for (var w : result.witnesses()) set.add(w.outcome().kind());
        return set;
    }

    /** Extracts final (w0, w1, x) winner triples from completed witnesses.
     * @param result exploration result
     * @return set of {@code w0:w1:x} strings */
    private static HashSet<String> winners(BytecodeExplorer.Result result) {
        var set = new HashSet<String>();
        for (var w : result.witnesses()) {
            if (w.outcome().kind() != BytecodeExplorer.Kind.COMPLETED) continue;
            var s = w.state();
            int w0 = ((BytecodeState.Int) s.fixtureField("w0")).value();
            int w1 = ((BytecodeState.Int) s.fixtureField("w1")).value();
            var xRef = (BytecodeState.Ref) s.fixtureField("x");
            int x = ((BytecodeState.Int) s.heap.get(xRef)
                            .fields
                            .get(BytecodeAtomics.payload("java/util/concurrent/atomic/AtomicInteger")))
                    .value();
            set.add(w0 + ":" + w1 + ":" + x);
        }
        return set;
    }
}
