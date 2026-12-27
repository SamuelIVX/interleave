/**
 * Spec 139 Stage 3 tests for admitted Java records (construction, accessors, compact constructors,
 * cross-actor immutable publication, and fail-closed rejection of ObjectMethods.bootstrap).
 */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.format.BytecodeProgramLoader;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeRecordTest {
    /** Simple records construct and expose primitive and String component accessors matching the JVM.
     * @param directory compiler/oracle workspace
     * @throws Exception for fixture or JVM failures */
    @Test
    void simpleRecordConstructionAndAccessorsMatchJvm(@TempDir Path directory) throws Exception {
        for (int release : new int[] {17, 21, 26}) {
            var work = directory.resolve("simple" + release);
            var classes = BytecodeFixtures.compile(work, release, """
                record Item(int count, String label) {}
                @Model public class Fixture {
                    public int total;
                    public Fixture() {}
                    @Actor(id = 0) public void actor() {
                        Item item = new Item(5, "abc");
                        total = item.count() + item.label().length();
                    }
                }
                """);
            assertEquals(
                    "8",
                    BytecodeFixtures.oracle(
                            work, classes, "Fixture f = new Fixture(); f.actor(); System.out.print(f.total);"));
            var program = BytecodeProgramLoader.load(classes, "Fixture");
            assertEquals(
                    new BytecodeState.Int(8),
                    BytecodeFixtures.run(program, program.initialState(), 0).fixtureField("total"));
        }
    }

    /** Compact canonical constructors validate and normalize arguments inside the modeled interpreter.
     * @param directory compiler/oracle workspace
     * @throws Exception for fixture or JVM failures */
    @Test
    void compactConstructorValidationAndNormalization(@TempDir Path directory) throws Exception {
        var work = directory.resolve("compact");
        var classes = BytecodeFixtures.compile(work, 17, """
            record Positive(int value) {
                Positive {
                    if (value <= 0) throw new IllegalArgumentException("non-positive");
                    value = value * 2;
                }
            }
            @Model public class Fixture {
                public int result;
                public boolean rejected;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    Positive ok = new Positive(3);
                    result = ok.value();
                    try {
                        new Positive(0);
                    } catch (IllegalArgumentException ex) {
                        rejected = true;
                    }
                }
            }
            """);
        assertEquals(
                "6:true",
                BytecodeFixtures.oracle(
                        work,
                        classes,
                        "Fixture f = new Fixture(); f.actor(); System.out.print(f.result + \":\" + f.rejected);"));
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var state = BytecodeFixtures.run(program, program.initialState(), 0);
        assertEquals(new BytecodeState.Int(6), state.fixtureField("result"));
        assertEquals(new BytecodeState.Int(1), state.fixtureField("rejected"));
    }

    /** Records published through shared fields are readable across actors with immutable component values.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void recordPublicationAcrossActorsObservesConsistentFields(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("pub"), 17, """
            record Pair(int a, int b) {}
            @Model public class Fixture {
                public Pair shared;
                public int seen;
                public Fixture() {}
                @Actor(id = 0) public void writer() {
                    shared = new Pair(3, 4);
                }
                @Actor(id = 1) public void reader() {
                    Pair p = shared;
                    if (p != null) {
                        seen = p.a() + p.b();
                    }
                }
                @Check public boolean valid() {
                    return seen == 0 || seen == 7;
                }
            }
            """);
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var result = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED).explore(10000);
        assertTrue(result.traversalComplete());
        assertFalse(result.witnesses().isEmpty());
        boolean sawSeven = false;
        boolean sawZero = false;
        for (var witness : result.witnesses()) {
            assertNull(
                    witness.outcome().fault(),
                    () -> "Unexpected fault: " + witness.outcome().fault());
            int seen = ((BytecodeState.Int) witness.state().fixtureField("seen")).value();
            assertTrue(seen == 0 || seen == 7, "Unexpected seen sum: " + seen);
            if (seen == 7) sawSeven = true;
            if (seen == 0) sawZero = true;
        }
        assertTrue(sawSeven, "Expected interleaving where reader observes Pair(3, 4)");
        assertTrue(sawZero, "Expected interleaving where reader observes null before writer publishes");
    }

    /** Generated equals/hashCode/toString rely on ObjectMethods.bootstrap and fail closed with UNSUPPORTED.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void objectMethodsBootstrapRemainsRejectedFailClosed(@TempDir Path directory) throws Exception {
        for (String call : new String[] {"i.equals(i)", "i.hashCode()", "i.toString()"}) {
            var classes = BytecodeFixtures.compile(
                    directory.resolve("obj-" + call.replaceAll("[^a-zA-Z0-9]", "")),
                    17,
                    "record Item(int x) {} @Model public class Fixture { public Object out; public Fixture() {} "
                            + "@Actor(id = 0) public void actor() { Item i = new Item(1); out = "
                            + call
                            + "; } }");
            var failure = assertThrows(
                    BytecodeLoadException.class, () -> BytecodeProgramLoader.load(classes, "Fixture"), call);
            assertEquals("UNSUPPORTED", failure.category, call);
        }
    }

    /** Custom overridden equals/hashCode/toString that avoid ObjectMethods.bootstrap execute normally.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void customRecordEqualsWithoutBootstrapExecutes(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("custom"), 17, """
            record Tag(int id) {
                @Override public boolean equals(Object other) {
                    return other instanceof Tag t && t.id == this.id;
                }
                @Override public int hashCode() {
                    return id * 31;
                }
            }
            @Model public class Fixture {
                public boolean same;
                public int hash;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    Tag a = new Tag(4);
                    Tag b = new Tag(4);
                    same = a.equals(b);
                    hash = a.hashCode();
                }
            }
            """);
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var state = BytecodeFixtures.run(program, program.initialState(), 0);
        assertEquals(new BytecodeState.Int(1), state.fixtureField("same"));
        assertEquals(new BytecodeState.Int(124), state.fixtureField("hash"));
    }
}
