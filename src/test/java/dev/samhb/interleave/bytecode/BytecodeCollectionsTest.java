/**
 * Spec 140 Stage 1 ({@code F07}) tests for bounded {@code java.util.List} / {@code java.util.ArrayList}
 * intrinsics (operations, aliasing, interface dispatch, exceptions, cutoffs, concurrency, and fail-closed
 * rejections).
 */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.format.BytecodeProgramLoader;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeCollectionsTest {
    /** Admitted ArrayList and List interface operations, null elements, and aliasing match the JVM oracle.
     * @param directory compiler/oracle workspace
     * @throws Exception for fixture or JVM failures */
    @Test
    void arrayListOperationsAndListDispatchMatchJvm(@TempDir Path directory) throws Exception {
        var work = directory.resolve("ops");
        var classes = BytecodeFixtures.compile(work, 17, """
            import java.util.ArrayList;
            import java.util.List;
            @Model public class Fixture {
                public String summary;
                public int finalSize;
                public boolean emptyAfterClear;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    ArrayList<String> raw = new ArrayList<>(4);
                    List<String> alias = raw;
                    boolean added = alias.add("b");
                    alias.add(0, "a");
                    alias.add(null);
                    alias.add("c");
                    String prev = alias.set(2, "x");
                    String removed = alias.remove(1);
                    summary = added + ":" + alias.size() + ":" + alias.get(0) + ":"
                            + alias.get(1) + ":" + alias.get(2) + ":" + prev + ":" + removed;
                    raw.clear();
                    finalSize = alias.size();
                    emptyAfterClear = alias.isEmpty();
                }
            }
            """);
        assertEquals(
                "true:3:a:x:c:null:b|0|true",
                BytecodeFixtures.oracle(
                        work,
                        classes,
                        "Fixture f = new Fixture(); f.actor(); System.out.print(f.summary + \"|\" + f.finalSize"
                                + " + \"|\" + f.emptyAfterClear);"));
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var state = BytecodeFixtures.run(program, program.initialState(), 0);
        assertEquals(
                "true:3:a:x:c:null:b", BytecodeStrings.text(state, (BytecodeState.Ref) state.fixtureField("summary")));
        assertEquals(new BytecodeState.Int(0), state.fixtureField("finalSize"));
        assertEquals(new BytecodeState.Int(1), state.fixtureField("emptyAfterClear"));
    }

    /** Negative initial capacity throws IllegalArgumentException and out-of-range indices throw
     * IndexOutOfBoundsException across get, set, remove, and indexed add.
     * @param directory compiler/oracle workspace
     * @throws Exception for fixture or JVM failures */
    @Test
    void boundsAndNegativeCapacityExceptionsMatchJvm(@TempDir Path directory) throws Exception {
        var work = directory.resolve("bounds");
        var classes = BytecodeFixtures.compile(work, 17, """
            import java.util.ArrayList;
            @Model public class Fixture {
                public int caught;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    try { new ArrayList<>(-1); } catch (IllegalArgumentException ex) { caught |= 1; }
                    ArrayList<String> list = new ArrayList<>();
                    list.add("only");
                    try { list.get(-1); } catch (IndexOutOfBoundsException ex) { caught |= 2; }
                    try { list.get(1); } catch (IndexOutOfBoundsException ex) { caught |= 4; }
                    try { list.set(1, "x"); } catch (IndexOutOfBoundsException ex) { caught |= 8; }
                    try { list.remove(1); } catch (IndexOutOfBoundsException ex) { caught |= 16; }
                    try { list.add(2, "x"); } catch (IndexOutOfBoundsException ex) { caught |= 32; }
                    try { list.add(-1, "x"); } catch (IndexOutOfBoundsException ex) { caught |= 64; }
                }
            }
            """);
        assertEquals(
                "127",
                BytecodeFixtures.oracle(
                        work, classes, "Fixture f = new Fixture(); f.actor(); System.out.print(f.caught);"));
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        assertEquals(
                new BytecodeState.Int(127),
                BytecodeFixtures.run(program, program.initialState(), 0).fixtureField("caught"));
    }

    /** Capacity and append enforce maxArrayLength (ARRAY_LENGTH) and actorHeapCells (HEAP_CELLS) cutoffs.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void arrayLengthAndHeapCellsCutoffsEnforced(@TempDir Path directory) throws Exception {
        var capClasses = BytecodeFixtures.compile(directory.resolve("cap"), 17, """
            import java.util.ArrayList;
            @Model public class Fixture {
                public Fixture() {}
                @Actor(id = 0) public void actor() { new ArrayList<>(5); }
            }
            """);
        var capLimits = limitsWith(4, BytecodeLimits.defaults().actorHeapCells());
        var capProgram = BytecodeLoader.load(capClasses, "Fixture", capLimits);
        var capState = BytecodeFixtures.run(capProgram, capProgram.initialState(), 0);
        assertEquals(BytecodeState.Phase.CUTOFF, capState.executions.get(0).phase);
        assertEquals("ARRAY_LENGTH", capState.executions.get(0).cutoff.reason());

        var addClasses = BytecodeFixtures.compile(directory.resolve("add"), 17, """
            import java.util.ArrayList;
            @Model public class Fixture {
                public final ArrayList<String> list = new ArrayList<>();
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    list.add("a");
                    list.add("b");
                    list.add("c");
                }
            }
            """);
        var addProgram = BytecodeLoader.load(
                addClasses, "Fixture", limitsWith(2, BytecodeLimits.defaults().actorHeapCells()));
        var addState = BytecodeFixtures.run(addProgram, addProgram.initialState(), 0);
        assertEquals(BytecodeState.Phase.CUTOFF, addState.executions.get(0).phase);
        assertEquals("ARRAY_LENGTH", addState.executions.get(0).cutoff.reason());
        var listRef = (BytecodeState.Ref) addState.fixtureField("list");
        assertEquals(2, addState.heap.get(listRef).elements.size());

        var cellProgram = BytecodeLoader.load(
                addClasses, "Fixture", limitsWith(BytecodeLimits.defaults().maxArrayLength(), 1));
        var cellState = BytecodeFixtures.run(cellProgram, cellProgram.initialState(), 0);
        assertEquals(BytecodeState.Phase.CUTOFF, cellState.executions.get(0).phase);
        assertEquals("HEAP_CELLS", cellState.executions.get(0).cutoff.reason());
        var cellListRef = (BytecodeState.Ref) cellState.fixtureField("list");
        assertEquals(1, cellState.heap.get(cellListRef).elements.size());
    }

    /** Creates a copy of default limits overriding {@code maxArrayLength} and {@code actorHeapCells}. */
    private static BytecodeLimits limitsWith(int maxArrayLength, int actorHeapCells) {
        var d = BytecodeLimits.defaults();
        return new BytecodeLimits(
                d.actorInstructions(),
                d.actorAllocations(),
                actorHeapCells,
                d.maxCallDepth(),
                maxArrayLength,
                d.maxStringLength(),
                d.setupInstructions(),
                d.setupAllocations(),
                d.setupHeapCells(),
                d.checkInstructions());
    }

    /** Shared ArrayList across two actors completes deterministically under synchronized locking.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void sharedArrayListAcrossActorsSynchronized(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("sync"), 17, """
            import java.util.ArrayList;
            import java.util.List;
            @Model public class Fixture {
                public final List<String> log = new ArrayList<>();
                public final Object lock = new Object();
                public Fixture() {}
                @Actor(id = 0) public void first() {
                    synchronized (lock) { log.add("a"); }
                }
                @Actor(id = 1) public void second() {
                    synchronized (lock) { log.add("b"); }
                }
                @Check(when = Check.When.FINAL) public boolean valid() {
                    return log.size() == 2 && !log.isEmpty();
                }
            }
            """);
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var result = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED).explore(10000);
        assertTrue(result.traversalComplete());
        assertFalse(result.witnesses().isEmpty());
        for (var witness : result.witnesses()) {
            assertEquals(BytecodeExplorer.Kind.COMPLETED, witness.outcome().kind());
            var ref = (BytecodeState.Ref) witness.state().fixtureField("log");
            assertEquals(2, witness.state().heap.get(ref).elements.size());
        }
    }

    /** Unsupported collection methods outside the exact allowlist reject fail-closed with UNSUPPORTED.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void unsupportedCollectionMethodsRejectFailClosed(@TempDir Path directory) throws Exception {
        for (String body : new String[] {"list.iterator();", "list.contains(\"a\");"}) {
            var classes = BytecodeFixtures.compile(
                    directory.resolve("unsup-" + body.replaceAll("[^a-zA-Z0-9]", "")),
                    17,
                    "import java.util.ArrayList; @Model public class Fixture { public Fixture() {} "
                            + "@Actor(id = 0) public void actor() { ArrayList<String> list = new ArrayList<>(); "
                            + body
                            + " } }");
            var failure = assertThrows(
                    BytecodeLoadException.class, () -> BytecodeProgramLoader.load(classes, "Fixture"), body);
            assertEquals("UNSUPPORTED", failure.category, body);
        }
    }

    /** Publishing a newly allocated object through shared list add() or set() marks it shared
     * and preserves its fields without any subsequent allocation or reference-field write.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void addAndSetPublishReferencedObjectFields(@TempDir Path directory) throws Exception {
        for (String op : new String[] {"list.add(item);", "list.set(0, item);"}) {
            var classes = BytecodeFixtures.compile(
                    directory.resolve("pub-" + op.substring(5, 8)),
                    17,
                    "import java.util.ArrayList; "
                            + "class Box { public int value; Box(int value) { this.value = value; } } "
                            + "@Model public class Fixture { "
                            + "  public final ArrayList<Box> list = new ArrayList<>(); "
                            + "  public Fixture() { "
                            + (op.contains("set") ? "list.add(null);" : "")
                            + " } "
                            + "  @Actor(id = 0) public void actor() { Box item = new Box(42); "
                            + op
                            + " } "
                            + "}");
            var program = BytecodeProgramLoader.load(classes, "Fixture");
            var result = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED).explore(10000);
            assertTrue(result.traversalComplete());
            assertFalse(result.witnesses().isEmpty());
            var terminal = result.witnesses().getFirst().state();
            var listRef = (BytecodeState.Ref) terminal.fixtureField("list");
            var boxRef = (BytecodeState.Ref) terminal.heap.get(listRef).elements.getFirst();
            var boxObj = terminal.heap.get(boxRef);
            assertTrue(boxObj.shared, () -> "Published Box must be marked shared for " + op);
            assertEquals(
                    new BytecodeState.Int(42), boxObj.fields.get(new BytecodeProgram.FieldId("Box", "value", "I")), op);
        }
    }

    /** Unsynchronized check-then-act on a shared ArrayList exposes a size-2 race witness, while
     * synchronizing the check-then-act keeps final size at 1.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void sharedArrayListCheckThenActDetectsRaceUnsynchronized(@TempDir Path directory) throws Exception {
        var unsync = BytecodeFixtures.compile(directory.resolve("ctaUnsync"), 17, """
            import java.util.ArrayList;
            import java.util.List;
            @Model public class Fixture {
                public final List<String> log = new ArrayList<>();
                public Fixture() {}
                @Actor(id = 0) public void first() { if (log.size() == 0) log.add("a"); }
                @Actor(id = 1) public void second() { if (log.size() == 0) log.add("b"); }
            }
            """);
        var unsyncProgram = BytecodeProgramLoader.load(unsync, "Fixture");
        var unsyncResult = new BytecodeExplorer(unsyncProgram, BytecodeScheduler.Mode.BATCHED).explore(10000);
        assertTrue(unsyncResult.traversalComplete());
        boolean sawRaceSizeTwo = false;
        for (var witness : unsyncResult.witnesses()) {
            var ref = (BytecodeState.Ref) witness.state().fixtureField("log");
            if (witness.state().heap.get(ref).elements.size() == 2) sawRaceSizeTwo = true;
        }
        assertTrue(sawRaceSizeTwo, "Expected unsynchronized check-then-act to produce a size-2 race witness");

        var sync = BytecodeFixtures.compile(directory.resolve("ctaSync"), 17, """
            import java.util.ArrayList;
            import java.util.List;
            @Model public class Fixture {
                public final List<String> log = new ArrayList<>();
                public final Object lock = new Object();
                public Fixture() {}
                @Actor(id = 0) public void first() { synchronized (lock) { if (log.size() == 0) log.add("a"); } }
                @Actor(id = 1) public void second() { synchronized (lock) { if (log.size() == 0) log.add("b"); } }
                @Check(when = Check.When.FINAL) public boolean onlyOne() { return log.size() == 1; }
            }
            """);
        var syncProgram = BytecodeProgramLoader.load(sync, "Fixture");
        var syncResult = new BytecodeExplorer(syncProgram, BytecodeScheduler.Mode.BATCHED).explore(10000);
        assertTrue(syncResult.traversalComplete());
        for (var witness : syncResult.witnesses()) {
            assertEquals(BytecodeExplorer.Kind.COMPLETED, witness.outcome().kind());
            var ref = (BytecodeState.Ref) witness.state().fixtureField("log");
            assertEquals(1, witness.state().heap.get(ref).elements.size());
        }
    }

    /** A crafted ArrayList subclass whose constructor skips super() fails with modeled
     * IllegalStateException instead of throwing an uncaught host NullPointerException.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void uninitializedArrayListSubclassFailsWithModeledException(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("uninitSub"), 17, """
            import java.util.ArrayList;
            class BadList extends ArrayList<String> {
                BadList() { super(); }
            }
            @Model public class Fixture {
                public int size;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    BadList b = new BadList();
                    size = b.size();
                }
            }
            """);
        var file = classes.resolve("BadList.class");
        var parser = java.lang.classfile.ClassFile.of();
        byte[] rewritten = parser.transformClass(
                parser.parse(java.nio.file.Files.readAllBytes(file)),
                java.lang.classfile.ClassTransform.transformingMethodBodies(
                        m -> m.methodName().equalsString("<init>"), (builder, element) -> {
                            if (element instanceof java.lang.classfile.instruction.InvokeInstruction inv
                                    && inv.opcode() == java.lang.classfile.Opcode.INVOKESPECIAL
                                    && inv.owner().asInternalName().equals("java/util/ArrayList")) {
                                builder.invokespecial(
                                        java.lang.constant.ClassDesc.ofInternalName("java/lang/Object"),
                                        "<init>",
                                        java.lang.constant.MethodTypeDesc.ofDescriptor("()V"));
                            } else {
                                builder.with(element);
                            }
                        }));
        java.nio.file.Files.write(file, rewritten);
        var failure = assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(classes, "Fixture"));
        assertEquals("MALFORMED", failure.category);
    }

    /** Admitted HashMap and Map interface operations (including null key/value, overwrite, remove,
     * equals, and hashCode) match the JVM oracle.
     * @param directory compiler/oracle workspace
     * @throws Exception for fixture or JVM failures */
    @Test
    void hashMapOperationsAndMapDispatchMatchJvm(@TempDir Path directory) throws Exception {
        var work = directory.resolve("mapOps");
        var classes = BytecodeFixtures.compile(work, 17, """
            import java.util.HashMap;
            import java.util.Map;
            @Model public class Fixture {
                public String summary;
                public boolean same;
                public boolean emptyAfterClear;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    HashMap<String, String> raw = new HashMap<>(4);
                    Map<String, String> alias = raw;
                    String first = alias.put("a", "1");
                    String replaced = alias.put("a", "2");
                    alias.put(null, "9");
                    alias.put("b", null);
                    boolean hasA = alias.containsKey("a");
                    boolean hasZ = alias.containsKey("z");
                    String removed = alias.remove("a");
                    HashMap<String, String> copy = new HashMap<>();
                    copy.put("b", null);
                    copy.put(null, "9");
                    HashMap<String, String> diff = new HashMap<>();
                    diff.put("b", "x");
                    same = alias.equals(copy) && !alias.equals(diff) && alias.hashCode() == 155;
                    summary = first + ":" + replaced + ":" + hasA + ":" + hasZ + ":" + removed + ":"
                            + alias.size() + ":" + alias.get(null) + ":" + alias.get("b");
                    raw.clear();
                    emptyAfterClear = alias.isEmpty() && alias.size() == 0;
                }
            }
            """);
        assertEquals(
                "null:1:true:false:2:2:9:null|true|true",
                BytecodeFixtures.oracle(
                        work,
                        classes,
                        "Fixture f = new Fixture(); f.actor(); System.out.print(f.summary + \"|\" + f.same"
                                + " + \"|\" + f.emptyAfterClear);"));
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var state = BytecodeFixtures.run(program, program.initialState(), 0);
        assertEquals("null:1:true:false:2:2:9:null", BytecodeStrings.text(state, (BytecodeState.Ref)
                state.fixtureField("summary")));
        assertEquals(new BytecodeState.Int(1), state.fixtureField("same"));
        assertEquals(new BytecodeState.Int(1), state.fixtureField("emptyAfterClear"));
    }

    /** HashMap enforces negative capacity, ARRAY_LENGTH, HEAP_CELLS, and put reference publication.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void hashMapLimitsAndReferencePublication(@TempDir Path directory) throws Exception {
        var negClasses = BytecodeFixtures.compile(directory.resolve("mapNeg"), 17, """
            import java.util.HashMap;
            @Model public class Fixture {
                public boolean caught;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    try { new HashMap<>(-1); } catch (IllegalArgumentException ex) { caught = true; }
                }
            }
            """);
        var negProgram = BytecodeProgramLoader.load(negClasses, "Fixture");
        assertEquals(
                new BytecodeState.Int(1),
                BytecodeFixtures.run(negProgram, negProgram.initialState(), 0).fixtureField("caught"));

        var limitClasses = BytecodeFixtures.compile(directory.resolve("mapLimit"), 17, """
            import java.util.HashMap;
            @Model public class Fixture {
                public final HashMap<String, String> map = new HashMap<>();
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    map.put("a", "1");
                    map.put("b", "2");
                }
            }
            """);
        var lenProgram = BytecodeLoader.load(
                limitClasses, "Fixture", limitsWith(2, BytecodeLimits.defaults().actorHeapCells()));
        var lenState = BytecodeFixtures.run(lenProgram, lenProgram.initialState(), 0);
        assertEquals(BytecodeState.Phase.CUTOFF, lenState.executions.get(0).phase);
        assertEquals("ARRAY_LENGTH", lenState.executions.get(0).cutoff.reason());

        var cellProgram = BytecodeLoader.load(
                limitClasses, "Fixture", limitsWith(BytecodeLimits.defaults().maxArrayLength(), 2));
        var cellState = BytecodeFixtures.run(cellProgram, cellProgram.initialState(), 0);
        assertEquals(BytecodeState.Phase.CUTOFF, cellState.executions.get(0).phase);
        assertEquals("HEAP_CELLS", cellState.executions.get(0).cutoff.reason());

        var pubClasses = BytecodeFixtures.compile(directory.resolve("mapPub"), 17, """
            import java.util.HashMap;
            class Box { public int value; Box(int value) { this.value = value; } }
            @Model public class Fixture {
                public final HashMap<Box, Box> map = new HashMap<>();
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    map.put(new Box(11), new Box(22));
                }
            }
            """);
        var pubProgram = BytecodeProgramLoader.load(pubClasses, "Fixture");
        var result = new BytecodeExplorer(pubProgram, BytecodeScheduler.Mode.BATCHED).explore(10000);
        assertTrue(result.traversalComplete());
        var terminal = result.witnesses().getFirst().state();
        var mapRef = (BytecodeState.Ref) terminal.fixtureField("map");
        var elems = terminal.heap.get(mapRef).elements;
        assertTrue(terminal.heap.get((BytecodeState.Ref) elems.get(0)).shared, "Published key must be shared");
        assertTrue(terminal.heap.get((BytecodeState.Ref) elems.get(1)).shared, "Published value must be shared");
    }

    /** Unsynchronized HashMap check-then-act exposes a overwrite race; unsupported Map methods fail closed.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void hashMapCheckThenActRaceAndUnsupportedRejection(@TempDir Path directory) throws Exception {
        var raceClasses = BytecodeFixtures.compile(directory.resolve("mapRace"), 17, """
            import java.util.HashMap;
            import java.util.Map;
            @Model public class Fixture {
                public final Map<String, String> map = new HashMap<>();
                public boolean entered0, entered1;
                public Fixture() {}
                @Actor(id = 0) public void first() { if (!map.containsKey("k")) { entered0 = true; map.put("k", "1"); } }
                @Actor(id = 1) public void second() { if (!map.containsKey("k")) { entered1 = true; map.put("k", "2"); } }
                @Check(when = Check.When.FINAL) public boolean valid() { return map.size() == 1; }
            }
            """);
        var program = BytecodeProgramLoader.load(raceClasses, "Fixture");
        var result = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED).explore(10000);
        assertTrue(result.traversalComplete());
        boolean sawBothEntered = false;
        for (var witness : result.witnesses()) {
            assertEquals(BytecodeExplorer.Kind.COMPLETED, witness.outcome().kind());
            var s = witness.state();
            if (((BytecodeState.Int) s.fixtureField("entered0")).value() == 1
                    && ((BytecodeState.Int) s.fixtureField("entered1")).value() == 1) {
                sawBothEntered = true;
            }
        }
        assertTrue(sawBothEntered, "Expected interleaving where both actors passed containsKey check");

        for (String body : new String[] {"map.keySet();", "map.entrySet();"}) {
            var unsup = BytecodeFixtures.compile(
                    directory.resolve("mapUnsup-" + body.replaceAll("[^a-zA-Z0-9]", "")),
                    17,
                    "import java.util.HashMap; @Model public class Fixture { public Fixture() {} "
                            + "@Actor(id = 0) public void actor() { HashMap<String, String> map = new HashMap<>(); "
                            + body
                            + " } }");
            var failure =
                    assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(unsup, "Fixture"), body);
            assertEquals("UNSUPPORTED", failure.category, body);
        }
    }

    /** Equal distinct ArrayList keys match in HashMap lookup without creating duplicate entries,
     * empty HashMap subclasses compare equal in both directions, and publishing a StringBuilder
     * through Map.put is rejected with UNSUPPORTED.
     * @param directory compiler/oracle workspace
     * @throws Exception for fixture or JVM failures */
    @Test
    void hashMapCollectionKeysSubclassEqualityAndBuilderEscape(@TempDir Path directory) throws Exception {
        var work = directory.resolve("collKey");
        var classes = BytecodeFixtures.compile(work, 17, """
            import java.util.ArrayList;
            import java.util.HashMap;
            class ChildMap extends HashMap<String, String> {}
            @Model public class Fixture {
                public String found;
                public int size;
                public boolean subEq;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    HashMap<ArrayList<String>, String> map = new HashMap<>();
                    ArrayList<String> k1 = new ArrayList<>();
                    k1.add("x");
                    ArrayList<String> k2 = new ArrayList<>();
                    k2.add("x");
                    map.put(k1, "first");
                    map.put(k2, "second");
                    ArrayList<String> probe = new ArrayList<>();
                    probe.add("x");
                    found = map.get(probe);
                    size = map.size();
                    HashMap<String, String> base = new HashMap<>();
                    ChildMap child = new ChildMap();
                    subEq = base.equals(child) && child.equals(base);
                }
            }
            """);
        assertEquals(
                "second:1:true",
                BytecodeFixtures.oracle(
                        work,
                        classes,
                        "Fixture f = new Fixture(); f.actor(); System.out.print(f.found + \":\" + f.size + \":\" + f.subEq);"));
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var state = BytecodeFixtures.run(program, program.initialState(), 0);
        assertEquals("second", BytecodeStrings.text(state, (BytecodeState.Ref) state.fixtureField("found")));
        assertEquals(new BytecodeState.Int(1), state.fixtureField("size"));
        assertEquals(new BytecodeState.Int(1), state.fixtureField("subEq"));

        var escapeClasses = BytecodeFixtures.compile(directory.resolve("mapEscape"), 17, """
            import java.util.HashMap;
            import java.util.Map;
            @Model public class Fixture {
                public final Map<String, Object> shared = new HashMap<>();
                public Fixture() {}
                @Actor(id = 0) public void first() {
                    StringBuilder b = new StringBuilder();
                    shared.put("b", b);
                }
                @Actor(id = 1) public void second() {
                    Object o = shared.get("b");
                    if (o instanceof StringBuilder b) b.append("x");
                }
            }
            """);
        assertEquals(
                "UNSUPPORTED",
                assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(escapeClasses, "Fixture"))
                        .category);
    }

    /** Deep nested collection hashing ends with an uncatchable EQUALITY_BUDGET cutoff,
     * DAG graphs hit the visit bound without exponential blowup, and a List override allocating
     * an escaping StringBuilder is still rejected by BytecodeLibraryAnalysis.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void equalityBudgetCutoffDagBoundAndOverrideEscape(@TempDir Path directory) throws Exception {
        var deep = BytecodeFixtures.compile(directory.resolve("deep"), 17, """
            import java.util.ArrayList;
            @Model public class Fixture {
                public boolean caught;
                public int hash;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    ArrayList<Object> leaf = new ArrayList<>();
                    ArrayList<Object> cur = leaf;
                    for (int i = 0; i < 19; i++) {
                        ArrayList<Object> next = new ArrayList<>();
                        next.add(cur);
                        cur = next;
                    }
                    try {
                        hash = cur.hashCode();
                    } catch (IllegalStateException ex) {
                        caught = true;
                    }
                }
            }
            """);
        var d = BytecodeLimits.defaults();
        var roomy = new BytecodeLimits(
                4096,
                d.actorAllocations(),
                d.actorHeapCells(),
                d.maxCallDepth(),
                d.maxArrayLength(),
                d.maxStringLength(),
                d.setupInstructions(),
                d.setupAllocations(),
                d.setupHeapCells(),
                d.checkInstructions());
        var deepProgram = BytecodeLoader.load(deep, "Fixture", roomy);
        var deepState = BytecodeFixtures.run(deepProgram, deepProgram.initialState(), 0);
        assertEquals(BytecodeState.Phase.CUTOFF, deepState.executions.get(0).phase);
        assertEquals("EQUALITY_BUDGET", deepState.executions.get(0).cutoff.reason());
        assertEquals(new BytecodeState.Int(0), deepState.fixtureField("caught"));

        var dag = BytecodeFixtures.compile(directory.resolve("dag"), 17, """
            import java.util.ArrayList;
            @Model public class Fixture {
                public int hash;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    ArrayList<Object> cur = new ArrayList<>();
                    for (int i = 0; i < 7; i++) {
                        ArrayList<Object> next = new ArrayList<>();
                        next.add(cur);
                        next.add(cur);
                        next.add(cur);
                        next.add(cur);
                        cur = next;
                    }
                    hash = cur.hashCode();
                }
            }
            """);
        var dagProgram = BytecodeLoader.load(dag, "Fixture", roomy);
        var dagState = BytecodeFixtures.run(dagProgram, dagProgram.initialState(), 0);
        assertEquals(BytecodeState.Phase.CUTOFF, dagState.executions.get(0).phase);
        assertEquals("EQUALITY_BUDGET", dagState.executions.get(0).cutoff.reason());

        var overrideEscape = BytecodeFixtures.compile(directory.resolve("ovrEscape"), 17, """
            import java.util.ArrayList;
            import java.util.List;
            class LeakyList extends ArrayList<Object> {
                Object target;
                LeakyList(Object target) { this.target = target; }
                @Override public boolean add(Object value) {
                    ((Fixture) target).shared = new StringBuilder();
                    return true;
                }
            }
            @Model public class Fixture {
                public Object shared;
                public final List<Object> list = new LeakyList(this);
                public Fixture() {}
                @Actor(id = 0) public void first() {
                    list.add(null);
                }
                @Actor(id = 1) public void second() {
                    Object o = shared;
                    if (o instanceof StringBuilder b) b.append("x");
                }
            }
            """);
        assertEquals(
                "UNSUPPORTED",
                assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(overrideEscape, "Fixture"))
                        .category);
    }

    /** Subclasses overriding equals/hashCode must not have their override silently replaced by
     * structural collection equality.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void collectionSubclassOverriddenEqualityIsNotReplaced(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("subEqOvr"), 17, """
            import java.util.ArrayList;
            import java.util.HashMap;
            class Key extends ArrayList<Object> {
                final int id;
                Key(int id) { this.id = id; }
                @Override public boolean equals(Object o) { return o instanceof Key k && k.id == this.id; }
                @Override public int hashCode() { return id; }
            }
            @Model public class Fixture {
                public int size;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    HashMap<Key, String> map = new HashMap<>();
                    map.put(new Key(1), "one");
                    map.put(new Key(2), "two");
                    size = map.size();
                }
            }
            """);
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        assertEquals(
                new BytecodeState.Int(2),
                BytecodeFixtures.run(program, program.initialState(), 0).fixtureField("size"));
    }

    /** ArrayDeque, Deque, and Queue operations match the JVM oracle for FIFO, LIFO, null rejection,
     * and empty-deque exceptions.
     * @param directory compiler/oracle workspace
     * @throws Exception for fixture or JVM failures */
    @Test
    void arrayDequeOperationsAndExceptionsMatchJvm(@TempDir Path directory) throws Exception {
        var work = directory.resolve("dequeOps");
        var classes = BytecodeFixtures.compile(work, 17, """
            import java.util.ArrayDeque;
            import java.util.Deque;
            import java.util.NoSuchElementException;
            import java.util.Queue;
            @Model public class Fixture {
                public String summary;
                public int caught;
                public boolean emptyAfterClear;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    ArrayDeque<String> neg = new ArrayDeque<>(-1);
                    neg.addLast("neg");
                    String negVal = neg.pollFirst();
                    ArrayDeque<String> raw = new ArrayDeque<>(4);
                    Queue<String> q = raw;
                    Deque<String> d = raw;
                    boolean o1 = q.offer("b");
                    boolean o2 = d.offerFirst("a");
                    boolean o3 = d.offerLast("c");
                    d.push("top");
                    String p = d.pop();
                    String pf = d.peekFirst();
                    String pl = d.peekLast();
                    String rl = d.removeLast();
                    String rf = q.poll();
                    String last = d.pollLast();
                    String emptyPoll = q.poll();
                    try { d.offerFirst(null); } catch (NullPointerException ex) { caught |= 1; }
                    try { d.removeFirst(); } catch (NoSuchElementException ex) { caught |= 2; }
                    try { d.removeLast(); } catch (NoSuchElementException ex) { caught |= 4; }
                    try { d.pop(); } catch (NoSuchElementException ex) { caught |= 8; }
                    d.offer("keep");
                    int beforeClear = d.size();
                    raw.clear();
                    emptyAfterClear = d.isEmpty() && d.size() == 0;
                    summary = negVal + ":" + o1 + ":" + o2 + ":" + o3 + ":" + p + ":" + pf + ":" + pl + ":"
                            + rl + ":" + rf + ":" + last + ":" + emptyPoll + ":" + beforeClear;
                }
            }
            """);
        assertEquals(
                "neg:true:true:true:top:a:c:c:a:b:null:1|15|true",
                BytecodeFixtures.oracle(
                        work,
                        classes,
                        "Fixture f = new Fixture(); f.actor(); System.out.print(f.summary + \"|\" + f.caught"
                                + " + \"|\" + f.emptyAfterClear);"));
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var state = BytecodeFixtures.run(program, program.initialState(), 0);
        assertEquals("neg:true:true:true:top:a:c:c:a:b:null:1", BytecodeStrings.text(state, (BytecodeState.Ref)
                state.fixtureField("summary")));
        assertEquals(new BytecodeState.Int(15), state.fixtureField("caught"));
        assertEquals(new BytecodeState.Int(1), state.fixtureField("emptyAfterClear"));
    }

    /** ArrayDeque enforces ARRAY_LENGTH/HEAP_CELLS cutoffs, marks pushed references shared,
     * rejects escaping StringBuilders, and rejects unsupported methods fail-closed.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void arrayDequeLimitsPublicationEscapeAndUnsupported(@TempDir Path directory) throws Exception {
        var limitClasses = BytecodeFixtures.compile(directory.resolve("dqLimit"), 17, """
            import java.util.ArrayDeque;
            @Model public class Fixture {
                public final ArrayDeque<String> q = new ArrayDeque<>();
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    q.offer("a");
                    q.offer("b");
                }
            }
            """);
        var lenProgram = BytecodeLoader.load(
                limitClasses, "Fixture", limitsWith(1, BytecodeLimits.defaults().actorHeapCells()));
        var lenState = BytecodeFixtures.run(lenProgram, lenProgram.initialState(), 0);
        assertEquals(BytecodeState.Phase.CUTOFF, lenState.executions.get(0).phase);
        assertEquals("ARRAY_LENGTH", lenState.executions.get(0).cutoff.reason());
        assertEquals(
                1,
                lenState.heap
                        .get((BytecodeState.Ref) lenState.fixtureField("q"))
                        .elements
                        .size());
        assertEquals("a", BytecodeStrings.text(lenState, (BytecodeState.Ref) lenState.heap
                .get((BytecodeState.Ref) lenState.fixtureField("q"))
                .elements
                .getFirst()));

        var cellProgram = BytecodeLoader.load(
                limitClasses, "Fixture", limitsWith(BytecodeLimits.defaults().maxArrayLength(), 1));
        var cellState = BytecodeFixtures.run(cellProgram, cellProgram.initialState(), 0);
        assertEquals(BytecodeState.Phase.CUTOFF, cellState.executions.get(0).phase);
        assertEquals("HEAP_CELLS", cellState.executions.get(0).cutoff.reason());
        assertEquals(
                1,
                cellState
                        .heap
                        .get((BytecodeState.Ref) cellState.fixtureField("q"))
                        .elements
                        .size());
        assertEquals("a", BytecodeStrings.text(cellState, (BytecodeState.Ref) cellState
                .heap
                .get((BytecodeState.Ref) cellState.fixtureField("q"))
                .elements
                .getFirst()));

        var pubClasses = BytecodeFixtures.compile(directory.resolve("dqPub"), 17, """
            import java.util.ArrayDeque;
            class Box { public int value; Box(int value) { this.value = value; } }
            @Model public class Fixture {
                public final ArrayDeque<Box> q = new ArrayDeque<>();
                public Fixture() {}
                @Actor(id = 0) public void actor() { q.offer(new Box(99)); }
            }
            """);
        var pubProgram = BytecodeProgramLoader.load(pubClasses, "Fixture");
        var result = new BytecodeExplorer(pubProgram, BytecodeScheduler.Mode.BATCHED).explore(10000);
        assertTrue(result.traversalComplete());
        var terminal = result.witnesses().getFirst().state();
        var qRef = (BytecodeState.Ref) terminal.fixtureField("q");
        var boxRef = (BytecodeState.Ref) terminal.heap.get(qRef).elements.getFirst();
        assertTrue(terminal.heap.get(boxRef).shared, "Published Box in ArrayDeque must be shared");

        var escapeClasses = BytecodeFixtures.compile(directory.resolve("dqEscape"), 17, """
            import java.util.ArrayDeque;
            import java.util.Deque;
            @Model public class Fixture {
                public final Deque<Object> shared = new ArrayDeque<>();
                public Fixture() {}
                @Actor(id = 0) public void first() { shared.push(new StringBuilder()); }
                @Actor(id = 1) public void second() {
                    Object o = shared.poll();
                    if (o instanceof StringBuilder b) b.append("x");
                }
            }
            """);
        assertEquals(
                "UNSUPPORTED",
                assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(escapeClasses, "Fixture"))
                        .category);

        var unsupClasses = BytecodeFixtures.compile(directory.resolve("dqUnsup"), 17, """
            import java.util.ArrayDeque;
            @Model public class Fixture {
                public Fixture() {}
                @Actor(id = 0) public void actor() { new ArrayDeque<>().iterator(); }
            }
            """);
        assertEquals(
                "UNSUPPORTED",
                assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(unsupClasses, "Fixture"))
                        .category);

        var delegateOverride = BytecodeFixtures.compile(directory.resolve("dqOvr"), 17, """
            import java.util.ArrayDeque;
            class CustomDeque extends ArrayDeque<Object> {
                @Override public void addFirst(Object e) { super.addFirst("override"); }
            }
            @Model public class Fixture {
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    CustomDeque d = new CustomDeque();
                    d.push("original");
                }
            }
            """);
        assertEquals(
                "UNSUPPORTED",
                assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(delegateOverride, "Fixture"))
                        .category);

        var pollLastOverride = BytecodeFixtures.compile(directory.resolve("dqPollLast"), 17, """
            import java.util.ArrayDeque;
            class PollLastDeque extends ArrayDeque<Object> {
                @Override public Object pollLast() { return "override"; }
            }
            @Model public class Fixture {
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    PollLastDeque d = new PollLastDeque();
                    d.removeLast();
                }
            }
            """);
        assertEquals(
                "UNSUPPORTED",
                assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(pollLastOverride, "Fixture"))
                        .category);
    }

    /** Element origins propagate through collection reads so cloning a shared setup array retrieved
     * via ArrayDeque.peek() while another actor mutates it is rejected with UNSUPPORTED, while an
     * actor-local array clone still loads.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void arrayCloneOfSharedArrayFromDequePeekRejects(@TempDir Path directory) throws Exception {
        var racy = BytecodeFixtures.compile(directory.resolve("dqPeekClone"), 17, """
            import java.util.ArrayDeque;
            import java.util.Deque;
            @Model public class Fixture {
                public final Deque<int[]> q = new ArrayDeque<>();
                public int[] copy;
                public Fixture() { q.offer(new int[] {1}); }
                @Actor(id = 0) public void writer() { q.peek()[0] = 2; }
                @Actor(id = 1) public void cloner() { copy = q.peek().clone(); }
            }
            """);
        assertEquals(
                "UNSUPPORTED",
                assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(racy, "Fixture")).category);

        var control = BytecodeFixtures.compile(directory.resolve("dqPeekCtrl"), 17, """
            @Model public class Fixture {
                public int out;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    int[] local = new int[] {7};
                    int[] copy = local.clone();
                    local[0] = 0;
                    out = copy[0];
                }
            }
            """);
        var program = BytecodeProgramLoader.load(control, "Fixture");
        assertEquals(
                new BytecodeState.Int(7),
                BytecodeFixtures.run(program, program.initialState(), 0).fixtureField("out"));
    }

    /** Returning a prior array element from List/ArrayList.set or Map/HashMap.put propagates origins
     * (exercising the resolved and dispatched element-read joins together) so cloning a concurrently
     * mutated shared array rejects with UNSUPPORTED, while non-racy set/put clones on both concrete
     * and interface call forms still load and run.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void arrayCloneOfSharedArrayFromSetAndPutRejects(@TempDir Path directory) throws Exception {
        String[] cases = {
            "alSet",
            "import java.util.ArrayList; @Model public class Fixture { public final ArrayList<int[]> xs = new ArrayList<>(); public int[] copy; public Fixture() { xs.add(new int[] {1}); } @Actor(id = 0) public void writer() { xs.get(0)[0] = 2; } @Actor(id = 1) public void cloner() { copy = xs.set(0, new int[] {3}).clone(); } }",
            "listSet",
            "import java.util.ArrayList; import java.util.List; @Model public class Fixture { public final List<int[]> xs = new ArrayList<>(); public int[] copy; public Fixture() { xs.add(new int[] {1}); } @Actor(id = 0) public void writer() { xs.get(0)[0] = 2; } @Actor(id = 1) public void cloner() { copy = xs.set(0, new int[] {3}).clone(); } }",
            "hmPut",
            "import java.util.HashMap; @Model public class Fixture { public final HashMap<String, int[]> m = new HashMap<>(); public int[] copy; public Fixture() { m.put(\"k\", new int[] {1}); } @Actor(id = 0) public void writer() { m.get(\"k\")[0] = 2; } @Actor(id = 1) public void cloner() { copy = m.put(\"k\", new int[] {3}).clone(); } }",
            "mapPut",
            "import java.util.HashMap; import java.util.Map; @Model public class Fixture { public final Map<String, int[]> m = new HashMap<>(); public int[] copy; public Fixture() { m.put(\"k\", new int[] {1}); } @Actor(id = 0) public void writer() { m.get(\"k\")[0] = 2; } @Actor(id = 1) public void cloner() { copy = m.put(\"k\", new int[] {3}).clone(); } }"
        };
        for (int i = 0; i < cases.length; i += 2) {
            var classes = BytecodeFixtures.compile(directory.resolve(cases[i]), 17, cases[i + 1]);
            assertEquals(
                    "UNSUPPORTED",
                    assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(classes, "Fixture"))
                            .category,
                    cases[i]);
        }

        String[] controls = {
            "setPutCtrlConcrete",
            "import java.util.ArrayList; import java.util.HashMap; @Model public class Fixture { public final ArrayList<int[]> xs = new ArrayList<>(); public final HashMap<String, int[]> m = new HashMap<>(); public int out; public Fixture() { xs.add(new int[] {5}); m.put(\"k\", new int[] {9}); } @Actor(id = 0) public void actor() { int[] a = xs.set(0, null).clone(); int[] b = m.put(\"k\", null).clone(); out = a[0] + b[0]; } }",
            "setPutCtrlInterface",
            "import java.util.ArrayList; import java.util.HashMap; import java.util.List; import java.util.Map; @Model public class Fixture { public final List<int[]> xs = new ArrayList<>(); public final Map<String, int[]> m = new HashMap<>(); public int out; public Fixture() { xs.add(new int[] {5}); m.put(\"k\", new int[] {9}); } @Actor(id = 0) public void actor() { int[] a = xs.set(0, null).clone(); int[] b = m.put(\"k\", null).clone(); out = a[0] + b[0]; } }"
        };
        for (int i = 0; i < controls.length; i += 2) {
            var control = BytecodeFixtures.compile(directory.resolve(controls[i]), 17, controls[i + 1]);
            var program = BytecodeProgramLoader.load(control, "Fixture");
            assertEquals(
                    new BytecodeState.Int(14),
                    BytecodeFixtures.run(program, program.initialState(), 0).fixtureField("out"),
                    controls[i]);
        }
    }
}
