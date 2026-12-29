/**
 * Spec 143 Stage 1 ({@code F10}) tests for summarized SC scalar atomic effects
 * ({@code AtomicInteger} and {@code AtomicBoolean}) in exact bytecode DPOR.
 */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.InterleaveRunner;
import dev.samhb.interleave.Strategy;
import dev.samhb.interleave.TraceRecord;
import dev.samhb.interleave.core.BytecodeEvidence;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeDporAtomicsTest {
    /** Distinct final AtomicInteger and AtomicBoolean fields are admitted to DPOR,
     * reduce explored states relative to DFS, and preserve identical terminal outcomes.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void independentAtomicIntAndBooleanReduceUnderDpor(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("indepAtomics"), 26, """
            import java.util.concurrent.atomic.AtomicBoolean;
            import java.util.concurrent.atomic.AtomicInteger;
            @Model public class Fixture {
                public final AtomicInteger a = new AtomicInteger(0);
                public final AtomicBoolean b = new AtomicBoolean(false);
                public final AtomicInteger c = new AtomicInteger(0);
                public Fixture() {}
                @Actor(id = 0) public void t0() { a.set(1); a.set(2); }
                @Actor(id = 1) public void t1() { b.set(true); b.set(false); }
                @Actor(id = 2) public void t2() { c.set(3); }
                @Check(when = Check.When.FINAL) public boolean ok() {
                    return a.get() == 2 && !b.get() && c.get() == 3;
                }
            }
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var dpor = InterleaveRunner.builder().strategy(Strategy.DPOR).build().runBytecode(program);
        var dfs = InterleaveRunner.builder().strategy(Strategy.DFS).build().runBytecode(program);
        assertEquals("DPOR", dpor.bytecodeIdentity().requestedStrategy());
        assertEquals("DPOR", dpor.bytecodeIdentity().effectiveStrategy());
        assertNull(dpor.bytecodeIdentity().fallbackReason());
        assertFalse(dpor.hasViolation());
        assertFalse(dpor.hasIncomplete());
        assertTrue(
                dpor.statesExplored() < dfs.statesExplored(),
                "Expected DPOR reduction: dpor=" + dpor.statesExplored() + " dfs=" + dfs.statesExplored());
        assertEquals(terminals(dfs), terminals(dpor));
        for (var trace : dpor.completedTraces()) BytecodeRuntime.replay(program, TraceRecord.fromJson(trace.toJson()));
    }

    /** Conflicting compareAndSet/set/get on the same AtomicInteger or AtomicBoolean stay dependent
     * and preserve every outcome discovered by exhaustive DFS.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void conflictingAtomicCasAndSetPreserveAllDfsOutcomes(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("conflictCas"), 26, """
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
        var dpor = InterleaveRunner.builder().strategy(Strategy.DPOR).build().runBytecode(program);
        var dfs = InterleaveRunner.builder().strategy(Strategy.DFS).build().runBytecode(program);
        assertEquals("DPOR", dpor.bytecodeIdentity().effectiveStrategy());
        assertNull(dpor.bytecodeIdentity().fallbackReason());
        assertFalse(dpor.hasViolation());
        assertEquals(terminals(dfs), terminals(dpor));
        var dporWinners = finalTriples(dpor);
        var dfsWinners = finalTriples(dfs);
        assertEquals(dfsWinners, dporWinners);
        assertTrue(dporWinners.contains("1:0:1"), "Expected actor 0 CAS winner (1,0,1), got " + dporWinners);
        assertTrue(dporWinners.contains("0:1:2"), "Expected actor 1 CAS winner (0,1,2), got " + dporWinners);
        for (var trace : dpor.completedTraces()) BytecodeRuntime.replay(program, TraceRecord.fromJson(trace.toJson()));

        var raceClasses = BytecodeFixtures.compile(directory.resolve("conflictRace"), 26, """
            import java.util.concurrent.atomic.AtomicBoolean;
            @Model public class Fixture {
                public final AtomicBoolean flag = new AtomicBoolean(false);
                public Fixture() {}
                @Actor(id = 0) public void t0() { flag.set(true); }
                @Actor(id = 1) public void t1() { flag.set(false); }
                @Check(when = Check.When.FINAL) public boolean alwaysTrue() {
                    return flag.get();
                }
            }
            """);
        var raceProgram = BytecodeLoader.load(raceClasses, "Fixture", BytecodeLimits.defaults());
        var raceDpor =
                InterleaveRunner.builder().strategy(Strategy.DPOR).build().runBytecode(raceProgram);
        var raceDfs = InterleaveRunner.builder().strategy(Strategy.DFS).build().runBytecode(raceProgram);
        assertEquals("DPOR", raceDpor.bytecodeIdentity().effectiveStrategy());
        assertTrue(raceDpor.hasViolation());
        assertEquals(terminals(raceDfs), terminals(raceDpor));
    }

    /** AtomicReference and non-final AtomicInteger fields still fall back to DFS with UNSUMMARIZED_ATOMIC_EFFECTS.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void atomicReferenceAndNonFinalAtomicsFallBack(@TempDir Path directory) throws Exception {
        var cases = List.of("""
                import java.util.concurrent.atomic.AtomicReference;
                @Model public class Fixture {
                    public final AtomicReference<Object> ref = new AtomicReference<>();
                    public Fixture() {}
                    @Actor(id = 0) public void t0() { ref.set(null); }
                }
                """, """
                import java.util.concurrent.atomic.AtomicInteger;
                @Model public class Fixture {
                    public AtomicInteger a = new AtomicInteger(0);
                    public Fixture() {}
                    @Actor(id = 0) public void t0() { a.set(1); }
                }
                """, """
                import java.util.concurrent.atomic.AtomicInteger;
                @Model public class Fixture {
                    public final AtomicInteger a = new AtomicInteger(0);
                    public final AtomicInteger b = a;
                    public Fixture() {}
                    @Actor(id = 0) public void t0() { a.set(1); }
                    @Actor(id = 1) public void t1() { b.set(2); }
                }
                """, """
                import java.util.concurrent.atomic.AtomicInteger;
                @Model public class Fixture {
                    public final AtomicInteger a = new AtomicInteger(0);
                    public Fixture() {}
                    @Actor(id = 0) public void t0() { AtomicInteger local = a; local.set(1); }
                }
                """);
        for (int i = 0; i < cases.size(); i++) {
            var classes = BytecodeFixtures.compile(directory.resolve("fb" + i), 26, cases.get(i));
            var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
            var run = InterleaveRunner.builder().strategy(Strategy.DPOR).build().runBytecode(program);
            assertEquals("DPOR", run.bytecodeIdentity().requestedStrategy());
            assertEquals("DFS", run.bytecodeIdentity().effectiveStrategy());
            assertEquals("UNSUMMARIZED_ATOMIC_EFFECTS", run.bytecodeIdentity().fallbackReason(), "case " + i);
        }
    }

    /** ALWAYS checks keep observeAll=true so transient atomic violations are never pruned.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void alwaysCheckWithAtomicPreservesViolation(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("alwaysAtomic"), 26, """
            import java.util.concurrent.atomic.AtomicInteger;
            @Model public class Fixture {
                public final AtomicInteger a = new AtomicInteger(0);
                public final AtomicInteger b = new AtomicInteger(0);
                public Fixture() {}
                @Actor(id = 0) public void t0() { a.set(1); a.set(0); }
                @Actor(id = 1) public void t1() { b.set(2); }
                @Check(when = Check.When.ALWAYS) public boolean invariant() {
                    return a.get() == 0;
                }
            }
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var decision = BytecodeDporAnalysis.analyze(program);
        assertTrue(decision.admitted());
        assertTrue(decision.observeAll());
        var run = InterleaveRunner.builder().strategy(Strategy.DPOR).build().runBytecode(program);
        assertTrue(run.hasViolation());
    }

    /** Collects normalized terminal payloads across all trace buckets for exact oracle comparison.
     * @param result completed run result
     * @return distinct normalized terminal outcomes */
    private static HashSet<BytecodeEvidence.Terminal> terminals(dev.samhb.interleave.TestResult result) {
        var set = new HashSet<BytecodeEvidence.Terminal>();
        for (var list : List.of(
                result.completedTraces(), result.failingTraces(), result.deadlockedTraces(), result.incompleteTraces()))
            for (var trace : list) set.add(trace.bytecodeEvidence().terminal());
        return set;
    }

    /** Extracts distinct final (w0, w1, x) values from completed trace snapshots.
     * @param result completed run result
     * @return set of {@code w0:w1:x} winner signatures */
    private static HashSet<String> finalTriples(dev.samhb.interleave.TestResult result) {
        var triples = new HashSet<String>();
        for (var trace : result.completedTraces()) {
            var fields = trace.bytecodeEvidence().snapshots().getLast().fields();
            String w0 = fields.entrySet().stream()
                    .filter(e -> e.getKey().endsWith(".w0:I"))
                    .map(e -> e.getValue().raw())
                    .findFirst()
                    .orElse("?");
            String w1 = fields.entrySet().stream()
                    .filter(e -> e.getKey().endsWith(".w1:I"))
                    .map(e -> e.getValue().raw())
                    .findFirst()
                    .orElse("?");
            String x = fields.entrySet().stream()
                    .filter(e -> e.getKey().endsWith("AtomicInteger.value:I"))
                    .map(e -> e.getValue().raw())
                    .findFirst()
                    .orElse("?");
            triples.add(w0 + ":" + w1 + ":" + x);
        }
        return triples;
    }
}
