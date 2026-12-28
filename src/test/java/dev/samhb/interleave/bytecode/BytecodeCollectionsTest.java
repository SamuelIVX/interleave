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
}
