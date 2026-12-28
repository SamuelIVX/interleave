/**
 * Spec 139 Stage 4b tests for {@code LambdaMetafactory.metafactory} (non-capturing, capturing,
 * instance-capturing, method references, concurrency/replay, and fail-closed rejections).
 */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.format.BytecodeProgramLoader;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeLambdaTest {
    /** Non-capturing and primitive-capturing lambdas match the JVM oracle across Java 17, 21, and 26.
     * @param directory compiler/oracle workspace
     * @throws Exception for fixture or JVM failures */
    @Test
    void nonCapturingAndCapturingLambdasMatchJvm(@TempDir Path directory) throws Exception {
        for (int release : new int[] {17, 21, 26}) {
            var work = directory.resolve("basic" + release);
            var classes = BytecodeFixtures.compile(work, release, """
                interface IntOp { int apply(int x); }
                @Model public class Fixture {
                    public int result;
                    public Fixture() {}
                    @Actor(id = 0) public void actor() {
                        int k = 10;
                        IntOp inc = x -> x + 1;
                        IntOp addK = x -> x + k;
                        result = inc.apply(5) + addK.apply(3);
                    }
                }
                """);
            assertEquals(
                    "19",
                    BytecodeFixtures.oracle(
                            work, classes, "Fixture f = new Fixture(); f.actor(); System.out.print(f.result);"));
            var program = BytecodeProgramLoader.load(classes, "Fixture");
            assertEquals(
                    new BytecodeState.Int(19),
                    BytecodeFixtures.run(program, program.initialState(), 0).fixtureField("result"));
        }
    }

    /** Wide (long) and reference captures preserve exact slot order and values.
     * @param directory compiler/oracle workspace
     * @throws Exception for fixture or JVM failures */
    @Test
    void wideAndReferenceCapturesMatchJvm(@TempDir Path directory) throws Exception {
        var work = directory.resolve("wide");
        var classes = BytecodeFixtures.compile(work, 17, """
            interface LongOp { long apply(long x); }
            @Model public class Fixture {
                public long result;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    long base = 100L;
                    String tag = "ok";
                    LongOp op = x -> x + base + tag.length();
                    result = op.apply(7L);
                }
            }
            """);
        assertEquals(
                "109",
                BytecodeFixtures.oracle(
                        work, classes, "Fixture f = new Fixture(); f.actor(); System.out.print(f.result);"));
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        assertEquals(
                new BytecodeState.LongValue(109L),
                BytecodeFixtures.run(program, program.initialState(), 0).fixtureField("result"));
    }

    /** Instance-capturing lambda (private instance method handle) and concurrent exploration work.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void instanceCapturingLambdaExecutesAcrossActors(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("instance"), 17, """
            interface Action { void run(); }
            @Model public class Fixture {
                public int count;
                public final Object lock = new Object();
                public Fixture() {}
                private void bump(int delta) {
                    synchronized (lock) {
                        count += delta;
                    }
                }
                @Actor(id = 0) public void first() {
                    Action a = () -> bump(2);
                    a.run();
                }
                @Actor(id = 1) public void second() {
                    Action a = () -> bump(5);
                    a.run();
                }
                @Check public boolean valid() {
                    return count == 7;
                }
            }
            """);
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var result = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED).explore(10000);
        assertTrue(result.traversalComplete());
        assertFalse(result.witnesses().isEmpty());
        for (var witness : result.witnesses()) {
            assertEquals(BytecodeExplorer.Kind.COMPLETED, witness.outcome().kind());
            assertEquals(new BytecodeState.Int(7), witness.state().fixtureField("count"));
        }
    }

    /** Static and bound virtual method references match the JVM oracle.
     * @param directory compiler/oracle workspace
     * @throws Exception for fixture or JVM failures */
    @Test
    void methodReferencesMatchJvm(@TempDir Path directory) throws Exception {
        var work = directory.resolve("refs");
        var classes = BytecodeFixtures.compile(work, 17, """
            interface IntOp { int apply(int x); }
            class MathHelper {
                static int triple(int x) { return x * 3; }
                int addBase(int x) { return x + base; }
                final int base;
                MathHelper(int base) { this.base = base; }
            }
            @Model public class Fixture {
                public int result;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    MathHelper h = new MathHelper(4);
                    IntOp a = MathHelper::triple;
                    IntOp b = h::addBase;
                    result = a.apply(5) + b.apply(6);
                }
            }
            """);
        assertEquals(
                "25",
                BytecodeFixtures.oracle(
                        work, classes, "Fixture f = new Fixture(); f.actor(); System.out.print(f.result);"));
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        assertEquals(
                new BytecodeState.Int(25),
                BytecodeFixtures.run(program, program.initialState(), 0).fixtureField("result"));
    }

    /** Constructor references and generic/adapted functional signatures reject fail-closed with UNSUPPORTED.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void unsupportedLambdaFormsRejectFailClosed(@TempDir Path directory) throws Exception {
        var ctor = BytecodeFixtures.compile(directory.resolve("ctor"), 17, """
            class Box { int x; Box(int x) { this.x = x; } }
            interface Maker { Box make(int x); }
            @Model public class Fixture {
                public Box box;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    Maker m = Box::new;
                    box = m.make(1);
                }
            }
            """);
        assertEquals(
                "UNSUPPORTED",
                assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(ctor, "Fixture")).category);

        var generic = BytecodeFixtures.compile(directory.resolve("generic"), 17, """
            interface BoxOp<T> { T apply(T value); }
            @Model public class Fixture {
                public Integer out;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    BoxOp<Integer> op = x -> x;
                    out = op.apply(1);
                }
            }
            """);
        assertEquals(
                "UNSUPPORTED",
                assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(generic, "Fixture"))
                        .category);
    }

    /** Lambda closure allocation is rejected inside pure @Check methods.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void lambdaRejectedInCheck(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("check"), 17, """
            interface Pred { boolean test(int x); }
            @Model public class Fixture {
                public int value = 1;
                public Fixture() {}
                @Actor(id = 0) public void actor() {}
                @Check public boolean valid() {
                    Pred p = x -> x > 0;
                    return p.test(value);
                }
            }
            """);
        assertEquals(
                "PURITY",
                assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(classes, "Fixture"))
                        .category);
    }
}
