/**
 * Spec 144 Stage 1 ({@code F11}) tests for wider SC atomic RMW helpers on
 * {@code AtomicInteger}, {@code AtomicBoolean}, and {@code AtomicReference},
 * plus PR #226 DPOR fallback-reason regressions.
 */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.InterleaveRunner;
import dev.samhb.interleave.Strategy;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeWiderAtomicsTest {
    /** getAndSet returns the previous value and atomically writes the new value on all three atomic types.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void getAndSetAcrossAllThreeAtomicTypes(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("gas"), 26, """
            import java.util.concurrent.atomic.*;
            @Model public class Fixture {
                public final AtomicInteger i = new AtomicInteger(10);
                public final AtomicBoolean b = new AtomicBoolean(false);
                public final AtomicReference<String> r = new AtomicReference<>("first");
                public int oldI;
                public int newI;
                public boolean oldB;
                public boolean newB;
                public String oldR;
                public String newR;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    oldI = i.getAndSet(42);
                    newI = i.get();
                    oldB = b.getAndSet(true);
                    newB = b.get();
                    oldR = r.getAndSet("second");
                    newR = r.get();
                }
            }
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var state = BytecodeFixtures.run(program, program.initialState(), 0);
        assertEquals(new BytecodeState.Int(10), state.fixtureField("oldI"));
        assertEquals(new BytecodeState.Int(42), state.fixtureField("newI"));
        assertEquals(new BytecodeState.Int(0), state.fixtureField("oldB"));
        assertEquals(new BytecodeState.Int(1), state.fixtureField("newB"));
        assertEquals("first", BytecodeStrings.text(state, (BytecodeState.Ref) state.fixtureField("oldR")));
        assertEquals("second", BytecodeStrings.text(state, (BytecodeState.Ref) state.fixtureField("newR")));
        assertTrue(state.heap.get((BytecodeState.Ref) state.fixtureField("newR")).shared);
    }

    /** Integer RMW helpers match exact JVM two's-complement wrap-around semantics.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void integerRmwHelpersMatchJvmAndWrapAround(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("rmw"), 26, """
            import java.util.concurrent.atomic.AtomicInteger;
            @Model public class Fixture {
                public final AtomicInteger i = new AtomicInteger(Integer.MAX_VALUE);
                public int a, b, c, d, e, f, g;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    a = i.getAndIncrement(); // MAX_VALUE -> MIN_VALUE
                    b = i.incrementAndGet(); // MIN_VALUE -> MIN_VALUE + 1
                    c = i.getAndDecrement(); // MIN_VALUE + 1 -> MIN_VALUE
                    d = i.decrementAndGet(); // MIN_VALUE -> MAX_VALUE
                    e = i.getAndAdd(5);      // MAX_VALUE -> MIN_VALUE + 4
                    f = i.addAndGet(-5);     // MIN_VALUE + 4 -> MAX_VALUE
                    g = i.get();
                }
            }
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var state = BytecodeFixtures.run(program, program.initialState(), 0);
        assertEquals(new BytecodeState.Int(Integer.MAX_VALUE), state.fixtureField("a"));
        assertEquals(new BytecodeState.Int(Integer.MIN_VALUE + 1), state.fixtureField("b"));
        assertEquals(new BytecodeState.Int(Integer.MIN_VALUE + 1), state.fixtureField("c"));
        assertEquals(new BytecodeState.Int(Integer.MAX_VALUE), state.fixtureField("d"));
        assertEquals(new BytecodeState.Int(Integer.MAX_VALUE), state.fixtureField("e"));
        assertEquals(new BytecodeState.Int(Integer.MAX_VALUE), state.fixtureField("f"));
        assertEquals(new BytecodeState.Int(Integer.MAX_VALUE), state.fixtureField("g"));
    }

    /** Concurrent getAndIncrement() across two actors never loses updates and yields distinct return values.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void concurrentGetAndIncrementHasNoLostUpdates(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("concInc"), 26, """
            import java.util.concurrent.atomic.AtomicInteger;
            @Model public class Fixture {
                public final AtomicInteger i = new AtomicInteger(0);
                public int r0;
                public int r1;
                public Fixture() {}
                @Actor(id = 0) public void t0() { r0 = i.getAndIncrement(); }
                @Actor(id = 1) public void t1() { r1 = i.getAndIncrement(); }
                @Check(when = Check.When.FINAL) public boolean exact() {
                    return i.get() == 2 && r0 != r1 && r0 + r1 == 1;
                }
            }
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var dpor = InterleaveRunner.builder().strategy(Strategy.DPOR).build().runBytecode(program);
        var dfs = InterleaveRunner.builder().strategy(Strategy.DFS).build().runBytecode(program);
        assertEquals("DPOR", dpor.bytecodeIdentity().effectiveStrategy());
        assertNull(dpor.bytecodeIdentity().fallbackReason());
        assertFalse(dpor.hasViolation());
        assertFalse(dpor.hasIncomplete());
        var dporTriples = rmwTriples(dpor);
        var dfsTriples = rmwTriples(dfs);
        assertEquals(dfsTriples, dporTriples);
        assertTrue(dporTriples.contains("0:1:2"), "Expected (0,1,2), got " + dporTriples);
        assertTrue(dporTriples.contains("1:0:2"), "Expected (1,0,2), got " + dporTriples);
    }

    /** Extracts distinct final (r0, r1, i) values from completed trace snapshots.
     * @param result completed run result
     * @return set of {@code r0:r1:i} signatures */
    private static java.util.HashSet<String> rmwTriples(dev.samhb.interleave.TestResult result) {
        var triples = new java.util.HashSet<String>();
        for (var trace : result.completedTraces()) {
            var fields = trace.bytecodeEvidence().snapshots().getLast().fields();
            String r0 = fields.entrySet().stream()
                    .filter(e -> e.getKey().endsWith(".r0:I"))
                    .map(e -> e.getValue().raw())
                    .findFirst()
                    .orElse("?");
            String r1 = fields.entrySet().stream()
                    .filter(e -> e.getKey().endsWith(".r1:I"))
                    .map(e -> e.getValue().raw())
                    .findFirst()
                    .orElse("?");
            String v = fields.entrySet().stream()
                    .filter(e -> e.getKey().endsWith("AtomicInteger.value:I"))
                    .map(e -> e.getValue().raw())
                    .findFirst()
                    .orElse("?");
            triples.add(r0 + ":" + r1 + ":" + v);
        }
        return triples;
    }

    /** AtomicReference.getAndSet propagates prior payload origins so cloning a concurrently mutated array rejects.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void atomicReferenceGetAndSetPropagatesOrigins(@TempDir Path directory) throws Exception {
        var racy = BytecodeFixtures.compile(directory.resolve("refGasClone"), 26, """
            import java.util.concurrent.atomic.AtomicReference;
            @Model public class Fixture {
                public final AtomicReference<int[]> ref = new AtomicReference<>(new int[] {1});
                public int[] copy;
                public Fixture() {}
                @Actor(id = 0) public void writer() { ref.get()[0] = 2; }
                @Actor(id = 1) public void cloner() { copy = ref.getAndSet(new int[] {3}).clone(); }
            }
            """);
        assertEquals(
                "UNSUPPORTED",
                assertThrows(
                                BytecodeLoadException.class,
                                () -> BytecodeLoader.load(racy, "Fixture", BytecodeLimits.defaults()))
                        .category);
    }

    /** Null receiver throws NullPointerException; @Check rejects new RMW methods with PURITY.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void nullAndCheckPurityEnforced(@TempDir Path directory) throws Exception {
        var nullClasses = BytecodeFixtures.compile(directory.resolve("nullRmw"), 26, """
            import java.util.concurrent.atomic.AtomicInteger;
            @Model public class Fixture {
                public AtomicInteger i;
                public int caught;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    try { i.getAndIncrement(); } catch (NullPointerException ex) { caught = 1; }
                }
            }
            """);
        var program = BytecodeLoader.load(nullClasses, "Fixture", BytecodeLimits.defaults());
        assertEquals(
                new BytecodeState.Int(1),
                BytecodeFixtures.run(program, program.initialState(), 0).fixtureField("caught"));

        var checkClasses = BytecodeFixtures.compile(directory.resolve("checkRmw"), 26, """
            import java.util.concurrent.atomic.AtomicInteger;
            @Model public class Fixture {
                public final AtomicInteger i = new AtomicInteger(0);
                public Fixture() {}
                @Actor(id = 0) public void actor() {}
                @Check public boolean valid() { return i.getAndIncrement() == 0; }
            }
            """);
        assertEquals(
                "PURITY",
                assertThrows(
                                BytecodeLoadException.class,
                                () -> BytecodeLoader.load(checkClasses, "Fixture", BytecodeLimits.defaults()))
                        .category);
    }

    /** PR #226 follow-ups: actor-local atomic allocations and incompatible atomic receiver merges
     * both preserve the UNSUMMARIZED_ATOMIC_EFFECTS fallback reason.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void actorAllocationAndAtomicMergeKeepAtomicFallbackReason(@TempDir Path directory) throws Exception {
        var cases = List.of("""
                import java.util.concurrent.atomic.AtomicInteger;
                @Model public class Fixture {
                    public Fixture() {}
                    @Actor(id = 0) public void t0() { new AtomicInteger(0).set(1); }
                }
                """, """
                import java.util.concurrent.atomic.AtomicInteger;
                @Model public class Fixture {
                    public final AtomicInteger a = new AtomicInteger(0);
                    public final AtomicInteger b = new AtomicInteger(0);
                    public int choose;
                    public Fixture() {}
                    @Actor(id = 0) public void t0() { (choose == 0 ? a : b).set(1); }
                }
                """);
        for (int i = 0; i < cases.size(); i++) {
            var classes = BytecodeFixtures.compile(directory.resolve("fbRmw" + i), 26, cases.get(i));
            var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
            var run = InterleaveRunner.builder().strategy(Strategy.DPOR).build().runBytecode(program);
            assertEquals("DPOR", run.bytecodeIdentity().requestedStrategy());
            assertEquals("DFS", run.bytecodeIdentity().effectiveStrategy());
            assertEquals("UNSUMMARIZED_ATOMIC_EFFECTS", run.bytecodeIdentity().fallbackReason(), "case " + i);
        }
    }
}
