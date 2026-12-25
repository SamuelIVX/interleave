/** Modeled array storage, constant namespaces and boxed primitive values. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.bytecode.BytecodeState.*;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeValueBoundaryTest {
    /** FNV-1a over the 13-byte identity records, computed independently from the fixed namespaces. */
    @Test
    void constantAndActorHashesKeepTheirNamespaces() {
        assertEquals(1384031437, BytecodeIntrinsics.identityHash(BytecodeThrowables.EMPTY));
        assertEquals(670031317, BytecodeIntrinsics.identityHash(new Ref(8, 1)));
        assertEquals(94837583, BytecodeIntrinsics.identityHash(new Ref(8, 0x200000000L)));
        assertEquals(-2052697649, BytecodeIntrinsics.identityHash(new Ref(8, 0x200000080L)));
        assertEquals(-578508310, BytecodeIntrinsics.identityHash(new Ref(8, 0x6000000ffL)));
        assertEquals(-427013819, BytecodeIntrinsics.identityHash(new Ref(2, 1)));
        assertEquals(1194892194, BytecodeIntrinsics.identityHash(new Ref(-2, 1)));
    }

    /** NaNs compare equal across payloads, but equal hashes alone cannot establish double equality. */
    @Test
    void floatingEqualityDistinguishesCollisionsAndCanonicalNaNs() {
        var first = new DoubleBits(0x3ff0000000000000L);
        var second = new DoubleBits(0x3ff0000100000001L);
        assertEquals(BytecodeWrappers.hash(first), BytecodeWrappers.hash(second));
        assertFalse(BytecodeWrappers.equal(first, second));
        assertTrue(BytecodeWrappers.equal(new DoubleBits(0x7ff8000000000001L), new DoubleBits(0x7ff8000000000002L)));
        assertTrue(BytecodeWrappers.equal(new FloatBits(0x7fc00001), new FloatBits(0x7fc00002)));
        assertFalse(BytecodeWrappers.equal(new DoubleBits(0), new DoubleBits(Long.MIN_VALUE)));
        assertFalse(BytecodeWrappers.equal(new FloatBits(0), new FloatBits(Integer.MIN_VALUE)));
    }

    /** Exact equality and hash signatures remain available alongside primitive accessors. */
    @Test
    void acceptedWrapperSignatures() {
        assertFalse(BytecodeWrappers.handles(null));
        assertTrue(
                BytecodeWrappers.handles(new BytecodeMethod.Id("java/lang/Double", "equals", "(Ljava/lang/Object;)Z")));
        assertTrue(BytecodeWrappers.handles(new BytecodeMethod.Id("java/lang/Float", "hashCode", "()I")));
        assertFalse(BytecodeWrappers.handles(new BytecodeMethod.Id("java/lang/Float", "hashCode", "(F)I")));
    }

    /** Byte and character caches accept their endpoints and reject out-of-range machine values.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void narrowCacheBoundaries(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                public Fixture(){}
                @Actor(id=0) public void actor(){Byte.valueOf((byte)1);Character.valueOf('a');Boolean.valueOf(true);}
            }
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var state = program.initialState();
        var actor = state.executions.get(0);
        var bytes = BytecodeWrappers.kind("java/lang/Byte");
        var chars = BytecodeWrappers.kind("java/lang/Character");
        var bool = BytecodeWrappers.kind("java/lang/Boolean");
        assertEquals(
                new Ref(8, 0x400000000L),
                assertDoesNotThrow(() -> BytecodeWrappers.box(program, state, actor, 0, bytes, new Int(-128))));
        assertEquals(
                new Ref(8, 0x4000000ffL),
                assertDoesNotThrow(() -> BytecodeWrappers.box(program, state, actor, 0, bytes, new Int(127))));
        assertEquals(
                new Ref(8, 0x700000000L),
                assertDoesNotThrow(() -> BytecodeWrappers.box(program, state, actor, 0, chars, new Int(0))));
        assertEquals(new Ref(8, 0x300000001L), BytecodeWrappers.box(program, state, actor, 0, bool, new Int(2)));
        for (int n : List.of(-129, 128))
            assertEquals(
                    "java/lang/ArrayIndexOutOfBoundsException",
                    assertThrows(
                                    OpcodeExecutor.Trap.class,
                                    () -> BytecodeWrappers.box(program, state, actor, 0, bytes, new Int(n)))
                            .getMessage());
        assertThrows(
                OpcodeExecutor.Trap.class, () -> BytecodeWrappers.box(program, state, actor, 0, chars, new Int(-1)));
        assertEquals(0, actor.allocations);
    }

    /** One integer cache costs 512 cells. Fresh boxes use two actor cells outside that cache.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void cacheFitsWithoutChargingActor(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                public Fixture(){}
                @Actor(id=0) public void actor(){Integer.valueOf(127);Integer.valueOf(128);Double.valueOf(1.0);}
            }
            """);
        var limits = new BytecodeLimits(256, 128, 4, 32, 64, 256, 4096, 128, 514, 1024);
        var program = assertDoesNotThrow(() -> BytecodeLoader.load(classes, "Fixture", limits));
        var state = BytecodeFixtures.run(program, program.initialState(), 0);
        assertEquals(514, state.executions.get(SETUP).cells);
        assertEquals(Phase.TERMINATED, state.executions.get(0).phase);
        assertEquals(2, state.executions.get(0).allocations);
        assertEquals(4, state.executions.get(0).cells);
        assertEquals(new Int(128), state.heap.get(new Ref(0, 0)).fields.get(BytecodeWrappers.VALUE));
        assertFalse(state.heap.get(new Ref(0, 0)).shared);
        assertFalse(state.heap.get(new Ref(0, 1)).shared);
    }

    /** A clone needs one cell per element plus a header and a separate identity.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void cloneChargesAndCopiesExactly(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                public Fixture(){}
                @Actor(id=0) public void actor(){int[] a={4,5,6};int[] b=a.clone();b[0]=9;}
            }
            """);
        for (int cells : List.of(7, 8)) {
            var limits = new BytecodeLimits(256, 128, cells, 32, 64, 256, 4096, 128, 64, 1024);
            var program = BytecodeLoader.load(classes, "Fixture", limits);
            var state = program.initialState();
            var charges = new ArrayList<Integer>();
            for (int event = 0; event < 64; event++) {
                var parent = state;
                var opcode = OpcodeExecutor.probe(program, parent, 0).opcode();
                var result = assertDoesNotThrow(() -> OpcodeExecutor.step(program, parent, 0));
                state = result.state();
                if (opcode == Opcode.INVOKEVIRTUAL)
                    charges.add(state.executions.get(0).instructions - parent.executions.get(0).instructions);
                if (result.kind() == OpcodeExecutor.Kind.TERMINAL) break;
            }
            assertEquals(List.of(4), charges);
            var actor = state.executions.get(0);
            assertEquals(List.of(new Int(4), new Int(5), new Int(6)), state.heap.get(new Ref(0, 0)).elements);
            if (cells == 7) {
                assertEquals(Phase.CUTOFF, actor.phase);
                assertEquals(4, actor.cutoff.required());
                assertEquals(3, actor.cutoff.remaining());
                assertEquals(4, actor.cells);
                assertEquals(1, actor.allocations);
            } else {
                assertEquals(Phase.TERMINATED, actor.phase);
                assertEquals(8, actor.cells);
                assertEquals(2, actor.allocations);
                var clone = state.heap.get(new Ref(0, 1));
                assertFalse(clone.shared);
                assertEquals(List.of(new Int(9), new Int(5), new Int(6)), clone.elements);
            }
        }
    }

    /** Null stores into covariant arrays and boolean writes preserve the represented values.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void arrayStoresRespectComponentType(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                Object stored;
                boolean wasSet;
                public Fixture(){}
                @Actor(id=0) public void actor(){
                    Object[] strings=new String[1];
                    strings[0]="x";
                    stored=strings[0];
                    strings[0]=null;
                    boolean[] flags=new boolean[2];
                    flags[0]=true;
                    wasSet=flags[0];
                    flags[0]=false;
                    flags[1]=true;
                }
            }
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var state = assertDoesNotThrow(() -> BytecodeFixtures.run(program, program.initialState(), 0));
        assertEquals(Phase.TERMINATED, state.executions.get(0).phase);
        assertEquals(program.strings.get("x"), state.fixtureField("stored"));
        assertEquals(new Int(1), state.fixtureField("wasSet"));
        assertEquals(List.of(NULL), state.heap.get(new Ref(0, 0)).elements);
        assertEquals(List.of(new Int(0), new Int(1)), state.heap.get(new Ref(0, 1)).elements);
    }

    /** Oversized arrays stop at the allocation instruction without consuming an identity.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void oversizedArrayRetainsLocationAndAllowance(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {public Fixture(){} @Actor(id=0) public void actor(){int[] a=new int[65];}}
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var state = BytecodeFixtures.run(program, program.initialState(), 0);
        var actor = state.executions.get(0);
        assertEquals(Phase.CUTOFF, actor.phase);
        assertEquals(2, state.frame(0).bci);
        assertEquals(
                new Cutoff("ARRAY_LENGTH", new BytecodeLocation("Fixture", "actor", "()V", 2), 64, 65, 64, 0),
                actor.cutoff);
        assertEquals(0, actor.allocations);
    }

    /** Long extrema retain all bits in the selected first argument.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void longExtremaRetainHighBits(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                long value;
                public Fixture(){}
                @Actor(id=0) public void actor(){value=Math.max(4294967297L,1L);}
            }
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var state = BytecodeFixtures.run(program, program.initialState(), 0);
        assertEquals(new LongValue(4294967297L), state.fixtureField("value"));
    }

    /** The operation boundary rejects a null receiver even for identity-only calls.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void nullReceiverCannotProduceAnIdentity(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                public Fixture(){}
                @Actor(id=0) public void actor(){Object o=null;o.hashCode();}
            }
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var state = program.initialState();
        for (int i = 0; i < 3; i++)
            state = OpcodeExecutor.step(program, state, 0).state();
        var frame = state.frame(0);
        var call = BytecodeIntrinsics.plan(program, state, frame, frame.method.ops.get(frame.bci));
        assertNotNull(call);
        assertEquals(NULL, call.receiver());
        var parent = state;
        var fault = assertThrows(
                OpcodeExecutor.Trap.class,
                () -> BytecodeIntrinsics.execute(program, parent, parent.executions.get(0), 0, call));
        assertEquals("java/lang/NullPointerException", fault.getMessage());
    }

    /** A private call keeps its owner even when later interface evolution creates a default conflict.
     * @param directory compiler workspace
     * @throws Exception for fixture or independent JVM failures */
    @Test
    void privateCallBypassesConflictingDefaults(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            interface Left {default int read(){return 2;}}
            interface Right {default int read(){return 3;}}
            class Base {private int read(){return 1;} int call(){return read();}}
            class Child extends Base implements Left,Right {public int read(){return 4;}}
            @Model public class Fixture {
                public int result;
                public Fixture(){}
                @Actor(id=0) public void actor(){result=new Child().call();}
            }
            """);
        var file = classes.resolve("Child.class");
        var api = ClassFile.of();
        Files.write(
                file,
                api.transformClass(
                        api.parse(file),
                        ClassTransform.dropping(e ->
                                e instanceof MethodModel m && m.methodName().equalsString("read"))));
        assertEquals(
                "1",
                BytecodeFixtures.oracle(
                        directory, classes, "Fixture f=new Fixture();f.actor();System.out.print(f.result);"));
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var state = assertDoesNotThrow(() -> BytecodeFixtures.run(program, program.initialState(), 0));
        assertEquals(new Int(1), state.fixtureField("result"));
    }
}
