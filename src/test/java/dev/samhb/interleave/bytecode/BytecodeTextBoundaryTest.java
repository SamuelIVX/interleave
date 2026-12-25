/** Text identity, UTF-16 storage and work at modeled library boundaries. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.bytecode.BytecodeState.*;
import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeTextBoundaryTest {
    /** Selects independent actor, setup and character allowances.
     * @param cells actor cells
     * @param setup setup cells
     * @param units maximum UTF-16 units
     * @return bounded profile */
    private static BytecodeLimits limits(int cells, int setup, int units) {
        return new BytecodeLimits(256, 128, cells, 32, 64, units, 4096, 128, setup, 1024);
    }

    /** Only the exact boolean conversion and builder rendering supply implicit literals. */
    @Test
    void constantPoolIncludesOnlyRequiredText() {
        var field = new BytecodeProgram.FieldId("Fixture", "NAME", "Ljava/lang/String;");
        var fields = Map.of(
                field,
                new BytecodeProgram.Field(
                        field,
                        java.lang.classfile.ClassFile.ACC_STATIC | java.lang.classfile.ClassFile.ACC_FINAL,
                        new Literal("fixed")));
        var bool = new BytecodeMethod.Id("java/lang/String", "valueOf", "(Z)Ljava/lang/String;");
        var render = new BytecodeMethod.Id("java/lang/StringBuilder", "toString", "()Ljava/lang/String;");
        assertEquals(
                Map.of("", new Ref(8, 1), "false", new Ref(8, 2), "fixed", new Ref(8, 3), "true", new Ref(8, 4)),
                BytecodeStrings.identities(Map.of(), fields, Set.of(bool, render)));
        for (var other : List.of(
                new BytecodeMethod.Id("java/lang/String", "valueOf", "(I)Ljava/lang/String;"),
                new BytecodeMethod.Id("java/lang/String", "toString", "()Ljava/lang/String;"),
                new BytecodeMethod.Id("java/lang/StringBuilder", "length", "()I")))
            assertTrue(BytecodeStrings.identities(Map.of(), Map.of(), Set.of(other))
                    .isEmpty());
    }

    /** Pure observers can read builder lengths and reuse booleans but cannot allocate snapshots. */
    @Test
    void observerRegistryDistinguishesReadsFromAllocation() {
        var builder = "java/lang/StringBuilder";
        assertTrue(assertDoesNotThrow(() -> BytecodeIntrinsics.pure(new BytecodeMethod.Id(builder, "length", "()I"))));
        assertFalse(BytecodeIntrinsics.pure(new BytecodeMethod.Id(builder, "toString", "()Ljava/lang/String;")));
        assertFalse(BytecodeIntrinsics.pure(new BytecodeMethod.Id(builder, "append", "(I)Ljava/lang/StringBuilder;")));
        assertFalse(BytecodeIntrinsics.pure(new BytecodeMethod.Id("[I", "clone", "()Ljava/lang/Object;")));
        assertFalse(BytecodeIntrinsics.pure(new BytecodeMethod.Id("java/lang/String", "<init>", "()V")));
        assertFalse(BytecodeIntrinsics.pure(
                new BytecodeMethod.Id("java/lang/String", "concat", "(Ljava/lang/String;)Ljava/lang/String;")));
        assertTrue(BytecodeIntrinsics.pure(
                new BytecodeMethod.Id("java/lang/Boolean", "valueOf", "(Z)Ljava/lang/Boolean;")));
        assertTrue(
                BytecodeIntrinsics.pure(new BytecodeMethod.Id("java/lang/String", "valueOf", "(Z)Ljava/lang/String;")));
        assertFalse(
                BytecodeIntrinsics.pure(new BytecodeMethod.Id("java/lang/String", "valueOf", "(I)Ljava/lang/String;")));
    }

    /** The shared empty suppression array needs one setup cell even without literals.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void suppressionArrayNeedsOneSetupCell(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                public Fixture(){}
                @Actor(id=0) public void actor(){new Throwable().getSuppressed();}
            }
            """);
        var rejected = assertThrows(
                BytecodeLoadException.class, () -> BytecodeLoader.load(classes, "Fixture", limits(64, 2, 16)));
        assertEquals("LIMIT", rejected.category());
        assertTrue(rejected.getMessage().contains("Empty suppression constant"));
        var state = BytecodeLoader.load(classes, "Fixture", limits(64, 3, 16)).initialState();
        assertEquals(3, state.executions.get(SETUP).cells);
        assertTrue(state.heap.get(BytecodeThrowables.EMPTY).elements.isEmpty());
    }

    /** A copy charges exactly three units beyond the two cells reserved by NEW.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void copyAtHeapBoundaryIsAtomic(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                public Fixture(){}
                @Actor(id=0) public void actor(){new String("abc");}
            }
            """);
        for (int cells : List.of(5, 4)) {
            var program = BytecodeLoader.load(classes, "Fixture", limits(cells, 64, 3));
            var state = assertDoesNotThrow(() -> BytecodeFixtures.run(program, program.initialState(), 0));
            var actor = state.executions.get(0);
            var ref = new Ref(0, 0);
            assertEquals(1, actor.allocations);
            if (cells == 5) {
                assertEquals(Phase.TERMINATED, actor.phase);
                assertEquals(5, actor.cells);
                assertTrue(state.heap.get(ref).initialized);
                assertEquals("abc", BytecodeStrings.text(state, ref));
            } else {
                assertEquals(Phase.CUTOFF, actor.phase);
                assertEquals(
                        new Cutoff("HEAP_CELLS", new BytecodeLocation("Fixture", "actor", "()V", 6), 4, 3, 2, 0),
                        actor.cutoff);
                assertEquals(2, actor.cells);
                assertFalse(state.heap.get(ref).initialized);
                assertTrue(state.heap.get(ref).fields.isEmpty());
            }
        }
    }

    /** Setup copies charge setup even when the actor cannot afford the same content.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void setupOwnsCopiedUnits(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                String copy;
                public Fixture(){copy=new String("abc");}
                @Actor(id=0) public void actor(){}
            }
            """);
        var state = assertDoesNotThrow(() -> BytecodeLoader.load(classes, "Fixture", limits(1, 13, 3)))
                .initialState();
        assertEquals(13, state.executions.get(SETUP).cells);
        var ref = (Ref) state.fixtureField("copy");
        assertEquals(SETUP, ref.owner());
        assertTrue(state.heap.get(ref).shared);
        assertEquals("abc", BytecodeStrings.text(state, ref));
    }

    /** Reject overlong content before writing any part of the allocated receiver.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void initializationRejectsOversizedPayload(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {public Fixture(){} @Actor(id=0) public void actor(){new String();}}
            """);
        var program = BytecodeLoader.load(classes, "Fixture", limits(32, 64, 2));
        var state = OpcodeExecutor.step(program, program.initialState(), 0).state();
        var actor = state.executions.get(0);
        var ref = (Ref) state.frame(0).stack.getLast();
        var exact = state.copy();
        assertTrue(BytecodeStrings.initialize(program, exact, exact.executions.get(0), ref, "ab"));
        assertEquals("ab", BytecodeStrings.text(exact, ref));
        assertEquals(4, exact.executions.get(0).cells);
        var shortHeap = state.copy();
        shortHeap.executions.get(0).cells = 31;
        assertFalse(BytecodeStrings.initialize(program, shortHeap, shortHeap.executions.get(0), ref, "ab"));
        assertEquals("HEAP_CELLS", shortHeap.executions.get(0).cutoff.reason());
        assertFalse(BytecodeStrings.initialize(program, state, actor, ref, "abc"));
        assertEquals(new Cutoff("STRING_LENGTH", state.frame(0).method.location(3), 2, 3, 2, 0), actor.cutoff);
        assertEquals(2, actor.cells);
        assertFalse(state.heap.get(ref).initialized);
        assertTrue(state.heap.get(ref).fields.isEmpty());
    }

    /** Conversion and copying pay per UTF-16 unit, while length and empty copies pay the minimum.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void textCallsChargeExactInstructionWork(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                public Fixture(){}
                @Actor(id=0) public void actor(){
                    String.valueOf(1234);
                    new String("abc");
                    new String("");
                    "ab".concat("cde");
                    "".concat("");
                    "abc".length();
                    StringBuilder b=new StringBuilder("abc");
                    b.length();
                    b.append('d');
                    b.toString();
                }
            }
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var state = program.initialState();
        var charges = new ArrayList<Integer>();
        for (int i = 0; i < 80 && state.executions.get(0).phase != Phase.TERMINATED; i++) {
            var actor = state.executions.get(0);
            var opcode = OpcodeExecutor.probe(program, state, 0).opcode();
            var parent = state;
            state = assertDoesNotThrow(() -> OpcodeExecutor.step(program, parent, 0))
                    .state();
            if (opcode != null && opcode.name().startsWith("INVOKE"))
                charges.add(state.executions.get(0).instructions - actor.instructions);
        }
        assertEquals(Phase.TERMINATED, state.executions.get(0).phase);
        // Each invoke costs one plus at least one body unit, including empty results.
        assertEquals(List.of(5, 4, 2, 6, 2, 2, 4, 2, 5, 5), charges);
    }

    /** Unused capacity stays zeroed after appending the first character.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void builderCapacityFitsExactly(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                public Fixture(){}
                @Actor(id=0) public void actor(){new StringBuilder(3).append('a');}
            }
            """);
        for (int cells : List.of(6, 5)) {
            var program = BytecodeLoader.load(classes, "Fixture", limits(cells, 64, 3));
            var state = assertDoesNotThrow(() -> BytecodeFixtures.run(program, program.initialState(), 0));
            var actor = state.executions.get(0);
            var ref = new Ref(0, 0);
            var builder = state.heap.get(ref);
            if (cells == 6) {
                assertEquals(Phase.TERMINATED, actor.phase);
                assertEquals(6, actor.cells);
                assertEquals("a", BytecodeBuilders.text(state, ref));
                assertEquals(5, builder.fields.size());
                for (int i = 1; i < 3; i++)
                    assertEquals(
                            new Int(0),
                            builder.fields.get(new BytecodeProgram.FieldId("@StringBuilder", "unit" + i, "I")));
            } else {
                assertEquals(Phase.CUTOFF, actor.phase);
                assertEquals("HEAP_CELLS", actor.cutoff.reason());
                assertEquals(3, actor.cutoff.required());
                assertEquals(2, actor.cutoff.remaining());
                assertEquals(3, actor.cells);
                assertTrue(builder.fields.isEmpty());
            }
        }
    }

    /** Capacity beyond the text ceiling reports its full request without installing storage.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void capacityCutoffReportsBothBounds(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {public Fixture(){} @Actor(id=0) public void actor(){new StringBuilder(4);}}
            """);
        var program = BytecodeLoader.load(classes, "Fixture", limits(64, 64, 3));
        var state = BytecodeFixtures.run(program, program.initialState(), 0);
        var actor = state.executions.get(0);
        assertEquals(
                new Cutoff("STRING_LENGTH", new BytecodeLocation("Fixture", "actor", "()V", 5), 3, 4, 3, 0),
                actor.cutoff);
        assertEquals(3, actor.cells);
        assertTrue(state.heap.get(new Ref(0, 0)).fields.isEmpty());
    }

    /** Setup pays for builder capacity without consuming actor cells.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void setupBuilderUsesSetupAllowance(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                public Fixture(){new StringBuilder(2).append('x');}
                @Actor(id=0) public void actor(){}
            }
            """);
        var state = assertDoesNotThrow(() -> BytecodeLoader.load(classes, "Fixture", limits(1, 7, 2)))
                .initialState();
        assertEquals(7, state.executions.get(SETUP).cells);
        assertEquals(0, state.executions.get(0).cells);
        assertEquals("x", BytecodeBuilders.text(state, new Ref(SETUP, 1)));
    }

    /** A result exceeding both limits must report the full text length before heap space.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void concatChecksLengthBeforeHeap(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {public Fixture(){} @Actor(id=0) public void actor(){"abcd".concat("xyz");}}
            """);
        var program = BytecodeLoader.load(classes, "Fixture", limits(1, 64, 4));
        var state = BytecodeFixtures.run(program, program.initialState(), 0);
        var actor = state.executions.get(0);
        assertEquals(Phase.CUTOFF, actor.phase);
        assertEquals(
                new Cutoff("STRING_LENGTH", new BytecodeLocation("Fixture", "actor", "()V", 4), 4, 7, 4, 0),
                actor.cutoff);
        assertEquals(0, actor.allocations);
        assertEquals(0, actor.cells);
    }

    /** Conversion allocates new private text only if the header and every character fit.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void conversionBoundsIncludeHeaderAndDigits(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                boolean empty;
                public Fixture(){}
                @Actor(id=0) public void actor(){empty=String.valueOf(123).isEmpty();}
            }
            """);
        for (int cells : List.of(5, 4, 3)) {
            var program = BytecodeLoader.load(classes, "Fixture", limits(cells, 64, cells == 3 ? 2 : 3));
            var state = BytecodeFixtures.run(program, program.initialState(), 0);
            var actor = state.executions.get(0);
            var ref = new Ref(0, 0);
            if (cells == 5) {
                assertEquals(Phase.TERMINATED, actor.phase);
                assertEquals(5, actor.cells);
                assertEquals("123", BytecodeStrings.text(state, ref));
                assertFalse(state.heap.get(ref).shared);
                assertEquals(new Int(0), state.fixtureField("empty"));
            } else {
                assertEquals(Phase.CUTOFF, actor.phase);
                assertEquals(cells == 4 ? "HEAP_CELLS" : "STRING_LENGTH", actor.cutoff.reason());
                assertEquals(cells == 4 ? 5 : 3, actor.cutoff.required());
                assertEquals(0, actor.cells);
                assertEquals(0, actor.allocations);
                assertFalse(state.heap.containsKey(ref));
            }
        }
    }

    /** Null text arguments and a null builder fault inside the model after minimum work.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void nullArgumentsDoNotFaultDuringPlanning(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                public Fixture(){}
                @Actor(id=0) public void copy(){new String((String)null);}
                @Actor(id=1) public void concat(){"abc".concat(null);}
                @Actor(id=2) public void builder(){StringBuilder b=null;b.append(1);}
            }
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        for (int owner : List.of(0, 1, 2)) {
            var state = assertDoesNotThrow(() -> BytecodeFixtures.run(program, program.initialState(), owner));
            var actor = state.executions.get(owner);
            assertEquals(Phase.FAILED, actor.phase);
            assertEquals("java/lang/NullPointerException", actor.fault.type());
            // Four, two and four setup opcodes respectively, then the two-unit faulting call.
            assertEquals(List.of(6, 4, 6).get(owner), actor.instructions);
        }
    }
}
