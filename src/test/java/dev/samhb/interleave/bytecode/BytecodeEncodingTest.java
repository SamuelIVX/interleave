/** Independent decoding of the versioned canonical-state framing and an explicit initialized fixture. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.bytecode.BytecodeState.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeEncodingTest {
    /** Literal schema expectations ensure even constant tags/counts cannot be omitted without detection.
     *
     * @param directory compiler workspace
     * @throws Exception for fixture/decoding failures */
    @Test
    void initializedStateHasLosslessLengthDelimitedSchema(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture { public int value=7; public Object lock=new Object(); public static final int CONSTANT=3;
              public Fixture() {} @Actor(id=0) public void actor(){value++;}
            }
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        try (var in = new DataInputStream(
                new ByteArrayInputStream(program.initialState().canonicalBytes()))) {
            assertEquals(5, in.readInt());
            assertEquals(3, in.readInt());
            reference(in, -2, 0);
            text(in, "java/lang/Class");
            objectHeader(in);
            assertEquals(0, in.readInt());
            assertFalse(in.readBoolean());
            reference(in, -1, 0);
            text(in, "Fixture");
            objectHeader(in);
            assertEquals(2, in.readInt());
            field(in, "lock", "Ljava/lang/Object;");
            reference(in, -1, 1);
            field(in, "value", "I");
            integer(in, 7);
            assertFalse(in.readBoolean());
            reference(in, -1, 1);
            text(in, "java/lang/Object");
            objectHeader(in);
            assertEquals(0, in.readInt());
            assertFalse(in.readBoolean());
            assertEquals(1, in.readInt());
            field(in, "CONSTANT", "I");
            integer(in, 3);
            assertEquals(2, in.readInt());
            assertEquals(-1, in.readInt());
            assertEquals(6, in.readInt()); // setup TERMINATED
            assertEquals(13, in.readInt());
            assertEquals(2, in.readInt());
            assertEquals(6, in.readInt());
            assertEquals(2L, in.readLong());
            assertEquals(0, in.readUnsignedByte());
            assertFalse(in.readBoolean());
            assertFalse(in.readBoolean()); // pending exception/ref/payload/intrinsic absent
            assertFalse(in.readBoolean());
            location(in, "<init>", 21);
            assertEquals(0, in.readUnsignedByte());
            assertFalse(in.readBoolean());
            assertEquals(0, in.readInt());
            assertEquals(0, in.readInt());
            assertEquals(0, in.readInt()); // actor RUNNING
            assertEquals(0, in.readInt());
            assertEquals(0, in.readInt());
            assertEquals(0, in.readInt());
            assertEquals(0L, in.readLong());
            assertEquals(0, in.readUnsignedByte());
            assertFalse(in.readBoolean());
            assertFalse(in.readBoolean());
            assertFalse(in.readBoolean());
            assertFalse(in.readBoolean());
            assertEquals(0, in.readUnsignedByte());
            assertFalse(in.readBoolean());
            assertEquals(1, in.readInt());
            location(in, "actor", 0);
            assertTrue(in.readBoolean());
            assertEquals(0, in.readUnsignedByte());
            assertEquals(0, in.readUnsignedByte());
            assertEquals(1, in.readInt());
            assertEquals(0, in.readInt());
            reference(in, -1, 0);
            assertEquals(0, in.readInt());
            assertEquals(-1, in.read());
        }
    }

    /** Pending failure/cutoff payloads encode each distinct future-relevant location and resource component.
     *
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void pendingFaultAndCutoffComponentsAreLossless(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory, 26, "@Model public class Fixture {public Fixture(){} @Actor(id=0) public void actor(){} }");
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var location = new BytecodeLocation("Fixture", "actor", "()V", 0);
        var locations = java.util.List.of(
                location,
                new BytecodeLocation("Other", "actor", "()V", 0),
                new BytecodeLocation("Fixture", "other", "()V", 0),
                new BytecodeLocation("Fixture", "actor", "(I)V", 0),
                new BytecodeLocation("Fixture", "actor", "()V", 1));
        var keys = new java.util.HashSet<String>();
        for (var position : locations) {
            var state = program.initialState();
            var execution = state.executions.get(0);
            execution.phase = BytecodeState.Phase.EXCEPTION;
            execution.fault =
                    new BytecodeState.Fault("java/lang/ArithmeticException", position, java.util.List.of(position));
            assertTrue(keys.add(java.util.Base64.getEncoder().encodeToString(state.canonicalBytes())));
            state.frame(0).stack.add(new BytecodeState.Thrown(execution.fault));
            assertTrue(keys.add(java.util.Base64.getEncoder().encodeToString(state.canonicalBytes())));
        }
        for (var fault : java.util.List.of(
                new BytecodeState.Fault("java/lang/NullPointerException", location, java.util.List.of(location)),
                new BytecodeState.Fault("java/lang/ArithmeticException", location, java.util.List.of()),
                new BytecodeState.Fault(
                        "java/lang/ArithmeticException", location, java.util.List.of(location, locations.get(1))))) {
            var state = program.initialState();
            state.executions.get(0).phase = BytecodeState.Phase.EXCEPTION;
            state.executions.get(0).fault = fault;
            assertTrue(keys.add(java.util.Base64.getEncoder().encodeToString(state.canonicalBytes())));
        }
        for (var cutoff : java.util.List.of(
                new BytecodeState.Cutoff("INSTRUCTION_FUEL", location, 256, 1, 0, 0),
                new BytecodeState.Cutoff("CALL_DEPTH", location, 256, 1, 0, 0),
                new BytecodeState.Cutoff("INSTRUCTION_FUEL", locations.get(1), 256, 1, 0, 0),
                new BytecodeState.Cutoff("INSTRUCTION_FUEL", location, 255, 1, 0, 0),
                new BytecodeState.Cutoff("INSTRUCTION_FUEL", location, 256, 2, 0, 0),
                new BytecodeState.Cutoff("INSTRUCTION_FUEL", location, 256, 2, 1, 0),
                new BytecodeState.Cutoff("HEAP_CELLS", location, 256, 1, 0, 0),
                new BytecodeState.Cutoff("HEAP_CELLS", location, 256, 1, 0, -1))) {
            var state = program.initialState();
            state.executions.get(0).phase = BytecodeState.Phase.CUTOFF_PENDING;
            state.executions.get(0).cutoff = cutoff;
            assertTrue(keys.add(java.util.Base64.getEncoder().encodeToString(state.canonicalBytes())));
        }
        assertEquals(21, keys.size()); // ten located/token variants, three fault variants, eight cutoffs.
        var original = program.initialState();
        original.executions.get(0).phase = BytecodeState.Phase.EXCEPTION;
        original.executions.get(0).fault =
                new BytecodeState.Fault("java/lang/ArithmeticException", location, java.util.List.of(location));
        var relocated = original.copy();
        relocated.executions.get(0).fault =
                new BytecodeState.Fault("java/lang/ArithmeticException", locations.get(1), java.util.List.of(location));
        assertFalse(java.util.Arrays.equals(original.canonicalBytes(), relocated.canonicalBytes()));
        var restacked = original.copy();
        restacked.executions.get(0).fault =
                new BytecodeState.Fault("java/lang/ArithmeticException", location, java.util.List.of(locations.get(1)));
        assertFalse(java.util.Arrays.equals(original.canonicalBytes(), restacked.canonicalBytes()));
    }

    /** Independently decodes suspended intrinsic arguments, frozen resource demand and exit result.
     * These format-component values test framing; the loader admits executable invocation semantics.
     * @throws IOException for a truncated or inconsistent encoding */
    @Test
    void intrinsicContinuationIsLossless() throws IOException {
        var receiver = new BytecodeState.Ref(0, 7);
        var argument = new BytecodeState.Ref(1, 9);
        for (boolean getter : java.util.List.of(false, true)) {
            var id = new BytecodeMethod.Id(
                    "java/lang/Throwable",
                    getter ? "getSuppressed" : "addSuppressed",
                    getter ? "()[Ljava/lang/Throwable;" : "(Ljava/lang/Throwable;)V");
            var call = new BytecodeThrowables.Call(
                    id,
                    receiver,
                    getter ? java.util.List.of() : java.util.List.of(argument),
                    getter ? 3 : 2,
                    2,
                    receiver,
                    getter ? argument : null);
            var bytes = new ByteArrayOutputStream();
            BytecodeThrowables.encode(new DataOutputStream(bytes), call);
            try (var in = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                assertTrue(in.readBoolean());
                text(in, "java/lang/Throwable");
                text(in, getter ? "getSuppressed" : "addSuppressed");
                text(in, getter ? "()[Ljava/lang/Throwable;" : "(Ljava/lang/Throwable;)V");
                reference(in, 0, 7);
                assertEquals(getter ? 0 : 1, in.readInt());
                if (!getter) reference(in, 1, 9);
                assertEquals(getter ? 3 : 2, in.readInt());
                assertEquals(2, in.readInt());
                reference(in, 0, 7);
                if (getter) reference(in, 1, 9);
                else assertEquals(0, in.readUnsignedByte());
                assertEquals(-1, in.read());
            }
        }
    }

    /** Checks the always-present sharing, initialization and monitor fields for a fresh setup object.
     *
     * @param in independent reader
     * @throws IOException for truncated data */
    private static void objectHeader(DataInputStream in) throws IOException {
        assertTrue(in.readBoolean());
        assertTrue(in.readBoolean());
        assertEquals(-2, in.readInt());
        assertEquals(0, in.readInt());
    }
    /** Reads a fixture field's complete identity without the production encoder.
     *
     * @param in independent reader
     * @param name expected name
     * @param descriptor expected descriptor
     * @throws IOException for truncated data */
    private static void field(DataInputStream in, String name, String descriptor) throws IOException {
        text(in, "Fixture");
        text(in, name);
        text(in, descriptor);
    }
    /** Reads a tagged integer.
     *
     * @param in independent reader
     * @param value literal expected payload
     * @throws IOException for truncated data */
    private static void integer(DataInputStream in, int value) throws IOException {
        assertEquals(1, in.readUnsignedByte());
        assertEquals(value, in.readInt());
    }
    /** Reads a full-width namespaced reference.
     *
     * @param in independent reader
     * @param owner expected namespace
     * @param sequence expected allocation order
     * @throws IOException for truncated data */
    private static void reference(DataInputStream in, int owner, long sequence) throws IOException {
        assertEquals(2, in.readUnsignedByte());
        assertEquals(owner, in.readInt());
        assertEquals(sequence, in.readLong());
    }
    /** Reads a present real method/BCI location.
     *
     * @param in independent reader
     * @param method expected name
     * @param bci expected instruction byte index
     * @throws IOException for truncated data */
    private static void location(DataInputStream in, String method, int bci) throws IOException {
        assertTrue(in.readBoolean());
        text(in, "Fixture");
        text(in, method);
        text(in, "()V");
        assertEquals(bci, in.readInt());
    }
    /** Reads bounded raw UTF-16 text, including its length boundary.
     *
     * @param in independent reader
     * @param expected literal expected text
     * @throws IOException for truncated data */
    private static void text(DataInputStream in, String expected) throws IOException {
        int length = in.readInt();
        assertEquals(expected.length(), length);
        var value = new StringBuilder();
        for (int i = 0; i < length; i++) value.append(in.readChar());
        assertEquals(expected, value.toString());
    }

    /** Reads raw floating-point bits, wide padding, literal text and a complete thrown frame.
     * @throws IOException for truncated data */
    @Test
    void typedSlotsPreserveTagsAndFaultDepth() throws IOException {
        var position = new BytecodeLocation("Fixture", "actor", "()V", 3);
        var bytes = new ByteArrayOutputStream();
        var out = new DataOutputStream(bytes);
        for (var slot : List.<Value>of(
                new Literal("A\u0000"),
                Unavailable.MESSAGE,
                new LongValue(-7),
                Top.SLOT,
                new FloatBits(0x7fc00001),
                new DoubleBits(Long.MIN_VALUE),
                new Thrown(new Fault("java/lang/Error", position, List.of(position))))) {
            assertDoesNotThrow(() -> value(out, slot), slot.toString());
        }
        var in = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));
        assertEquals(6, in.readUnsignedByte());
        text(in, "A\u0000");
        assertEquals(5, in.readUnsignedByte());
        assertEquals(7, in.readUnsignedByte());
        assertEquals(-7L, in.readLong());
        assertEquals(8, in.readUnsignedByte());
        assertEquals(9, in.readUnsignedByte());
        assertEquals(0x7fc00001, in.readInt());
        assertEquals(10, in.readUnsignedByte());
        assertEquals(Long.MIN_VALUE, in.readLong());
        assertEquals(3, in.readUnsignedByte());
        assertEquals(1, in.read());
        text(in, "java/lang/Error");
        location(in, "actor", 3);
        assertEquals(1, in.readInt());
        location(in, "actor", 3);
        assertEquals(-1, in.read());
    }

    /** Decodes array length and pending exception payload independently of heap traversal.
     * @throws IOException for truncated data */
    @Test
    void arrayAndPendingCauseAreFramed() throws IOException {
        var state = new BytecodeState();
        var array = new ObjectValue("[I");
        array.initialized = true;
        array.elements = new java.util.ArrayList<>(List.of(new Int(7)));
        state.heap.put(new Ref(0, 0), array);
        var execution = new Execution();
        execution.phase = Phase.EXCEPTION;
        execution.faultPayload = new BytecodeThrowables.Payload(new Ref(0, 1), new Ref(0, 2), true);
        state.executions.put(0, execution);
        var in = new DataInputStream(new ByteArrayInputStream(state.canonicalBytes()));
        assertEquals(5, in.readInt());
        assertEquals(1, in.readInt());
        reference(in, 0, 0);
        text(in, "[I");
        objectHeader(in);
        assertEquals(0, in.readInt());
        assertTrue(in.readBoolean());
        assertEquals(1, in.readInt());
        integer(in, 7);
        assertEquals(0, in.readInt());
        assertEquals(1, in.readInt());
        assertEquals(0, in.readInt());
        assertEquals(Phase.EXCEPTION.ordinal(), in.readInt());
        assertEquals(0, in.readInt());
        assertEquals(0, in.readInt());
        assertEquals(0, in.readInt());
        assertEquals(0L, in.readLong());
        assertEquals(0, in.readUnsignedByte());
        assertTrue(in.readBoolean());
        reference(in, 0, 1);
        reference(in, 0, 2);
        assertTrue(in.readBoolean());
        assertFalse(in.readBoolean());
        assertFalse(in.readBoolean());
        assertFalse(in.readBoolean());
        assertEquals(0, in.readUnsignedByte());
        assertFalse(in.readBoolean());
        assertEquals(0, in.readInt());
        assertEquals(-1, in.read());
    }

    /** Sparse locals and nonempty operand stacks retain their boundaries in the final frame.
     * @param directory compiler workspace
     * @throws Exception for fixture or decoding failures */
    @Test
    void sparseLocalAndOperandRetainTheirPositions(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                public static final String NAME="fixture";
                public static class Nested {}
                Nested item;
                public Fixture() {}
                @Actor(id=0) public void actor() { int first=0, value=7; }
            }
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var state = program.initialState();
        assertNotNull(program.strings.get("fixture"));
        assertEquals(
                program.strings.get("fixture"),
                state.statics.get(new BytecodeProgram.FieldId("Fixture", "NAME", "Ljava/lang/String;")));
        assertTrue(program.classes.contains("Fixture$Nested"));
        assertNotEquals(classMonitor("Fixture", program), classMonitor("Fixture$Nested", program));
        // Isolate the actor so the frame boundary is independent of setup and interned objects.
        var isolated = new BytecodeState();
        isolated.executions.put(0, state.executions.get(0).copy());
        isolated.frame(0).locals.put(2, new Int(7));
        isolated.frame(0).stack.add(new Int(9));
        var in = new DataInputStream(new ByteArrayInputStream(isolated.canonicalBytes()));
        assertEquals(5, in.readInt());
        assertEquals(0, in.readInt());
        assertEquals(0, in.readInt());
        assertEquals(1, in.readInt());
        assertEquals(0, in.readInt());
        assertEquals(Phase.RUNNING.ordinal(), in.readInt());
        assertEquals(0, in.readInt());
        assertEquals(0, in.readInt());
        assertEquals(0, in.readInt());
        assertEquals(0L, in.readLong());
        assertEquals(0, in.readUnsignedByte());
        assertFalse(in.readBoolean());
        assertFalse(in.readBoolean());
        assertFalse(in.readBoolean());
        assertFalse(in.readBoolean());
        assertEquals(0, in.readUnsignedByte());
        assertFalse(in.readBoolean());
        assertEquals(1, in.readInt());
        location(in, "actor", 0);
        assertTrue(in.readBoolean());
        assertEquals(0, in.readUnsignedByte());
        assertEquals(0, in.readUnsignedByte());
        assertEquals(2, in.readInt()); // receiver and slot two, with slot one absent
        assertEquals(0, in.readInt());
        reference(in, -1, 0);
        assertEquals(2, in.readInt());
        integer(in, 7);
        assertEquals(1, in.readInt());
        integer(in, 9);
        assertEquals(-1, in.read());
    }
}
