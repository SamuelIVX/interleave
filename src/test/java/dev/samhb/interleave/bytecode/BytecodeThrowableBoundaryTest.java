/** Modeled exception payloads, suppression and monitor transitions. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.bytecode.BytecodeState.*;
import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeThrowableBoundaryTest {
    /** Reads one modeled Throwable property from the interpreted heap.
     * @param object modeled throwable
     * @param name property name
     * @return retained value */
    private static Value property(ObjectValue object, String name) {
        return object.fields.get(new BytecodeProgram.FieldId("@Throwable", name, "internal"));
    }

    /** Throwable construction keeps suppression and writable stack flags independent.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void constructorFlagsControlMonitorAndPayload(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            class Custom extends Throwable {
                Custom(boolean suppress,boolean writable){super(null,null,suppress,writable);}
            }
            @Model public class Fixture {
                public Fixture(){}
                @Actor(id=0) public void actor(){
                    new Custom(true,false);new Custom(false,true);new Throwable();
                }
            }
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var state = program.initialState();
        var bodies = new ArrayList<Ref>();
        for (int i = 0; i < 80; i++) {
            var actor = state.executions.get(0);
            var parent = state;
            state = assertDoesNotThrow(() -> OpcodeExecutor.step(program, parent, 0))
                    .state();
            if (actor.phase == Phase.INTRINSIC_BODY) {
                var receiver = actor.intrinsic.receiver();
                bodies.add(receiver);
                assertEquals(receiver.sequence() == 2, state.heap.get(receiver).initialized);
            }
            if (state.executions.get(0).phase == Phase.TERMINATED) break;
        }
        assertEquals(Phase.TERMINATED, state.executions.get(0).phase);
        assertEquals(List.of(new Ref(0, 1), new Ref(0, 2)), bodies);
        for (int i = 0; i < 3; i++) {
            var object = state.heap.get(new Ref(0, i));
            assertTrue(object.initialized);
            assertEquals(new Int(i == 2 ? 0 : 1), property(object, "causeInitialized"));
            assertEquals(new Int(i == 1 ? 0 : 1), property(object, "suppressionEnabled"));
            assertEquals(new Int(i == 0 ? 0 : 1), property(object, "writableStackTrace"));
        }
    }

    /** The last allowed suppression entry produces a fresh array and a complete release event.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void suppressionSnapshotRetainsPendingRelease(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                public Fixture(){}
                @Actor(id=0) public void actor(){
                    Throwable first=new Throwable();first.addSuppressed(new Throwable());first.getSuppressed();
                }
            }
            """);
        var limits = new BytecodeLimits(256, 128, 64, 32, 1, 256, 4096, 128, 256, 1024);
        var program = BytecodeLoader.load(classes, "Fixture", limits);
        var state = program.initialState();
        var first = new Ref(0, 0);
        for (int i = 0; i < 64; i++) {
            var actor = state.executions.get(0);
            if (actor.phase == Phase.INTRINSIC_EXIT
                    && actor.intrinsic.method().name().equals("getSuppressed")) {
                var call = actor.intrinsic;
                assertEquals(first, call.receiver());
                assertEquals(first, call.monitor());
                assertEquals(2, call.cost());
                assertEquals(1, call.suppressionCount());
                assertEquals(new Ref(0, 2), call.result());
                var array = state.heap.get(call.result());
                assertFalse(array.shared);
                assertEquals(List.of(new Ref(0, 1)), array.elements);
                assertEquals(1, state.heap.get(first).monitorDepth);
                var released = OpcodeExecutor.step(program, state, 0).state();
                assertEquals(0, released.heap.get(first).monitorDepth);
                assertEquals(call.result(), released.frame(0).stack.getLast());
                return;
            }
            state = OpcodeExecutor.step(program, state, 0).state();
        }
        fail("Missing snapshot release");
    }

    /** Caught self-suppression and null suppression faults carry different causes and messages.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void validationFaultsKeepTheirOriginalPayload(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                public Fixture(){}
                @Actor(id=0) public void actor(){
                    Throwable t=new Throwable();
                    try {t.addSuppressed(t);} catch(IllegalArgumentException ignored){}
                    try {t.addSuppressed(null);} catch(NullPointerException ignored){}
                }
            }
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var state = assertDoesNotThrow(() -> BytecodeFixtures.run(program, program.initialState(), 0));
        var actor = state.executions.get(0);
        assertEquals(Phase.TERMINATED, actor.phase);
        assertEquals(3, actor.allocations);
        assertEquals(3, actor.nextSequence);
        for (int i = 1; i <= 2; i++) {
            var fault = state.heap.get(new Ref(0, i));
            assertNotNull(fault);
            assertFalse(fault.shared);
            assertTrue(fault.initialized);
            assertEquals(i == 1 ? "java/lang/IllegalArgumentException" : "java/lang/NullPointerException", fault.type);
            var message = assertInstanceOf(Ref.class, property(fault, "message"));
            assertEquals(
                    i == 1 ? "Self-suppression not permitted" : "Cannot suppress a null exception.",
                    BytecodeStrings.text(state, message));
            assertEquals(i == 1 ? new Ref(0, 0) : NULL, property(fault, "cause"));
            assertEquals(new Int(i == 1 ? 1 : 0), property(fault, "causeInitialized"));
            assertEquals(new Int(1), property(fault, "suppressionEnabled"));
            assertEquals(new Int(1), property(fault, "writableStackTrace"));
            assertEquals(
                    fault.type,
                    assertInstanceOf(Thrown.class, property(fault, "origin"))
                            .fault()
                            .type());
        }
    }

    /** A materialization failure retains the remaining cells and original fault location.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void materializationCutoffKeepsThrowSite(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                int zero;
                public Fixture(){}
                int fail(){return 1/zero;}
                @Actor(id=0) public void actor(){try{fail();}catch(ArithmeticException ignored){}}
            }
            """);
        var limits = new BytecodeLimits(256, 128, 5, 32, 64, 256, 4096, 128, 256, 1024);
        var program = BytecodeLoader.load(classes, "Fixture", limits);
        var state = BytecodeFixtures.run(program, program.initialState(), 0);
        var actor = state.executions.get(0);
        assertEquals(Phase.CUTOFF, actor.phase);
        assertEquals(
                new Cutoff("HEAP_CELLS", new BytecodeLocation("Fixture", "fail", "()I", 5), 5, 6, 5, 0), actor.cutoff);
        assertEquals(0, actor.allocations);
    }

    /** Null receiver faults precede receiver monitor entry and payload inspection.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void nullThrowableDoesNotAcquireOrRead(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                public Fixture(){}
                @Actor(id=0) public void message(){NullPointerException t=null;t.getMessage();}
                @Actor(id=1) public void snapshot(){Throwable t=null;t.getSuppressed();}
            }
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        for (int owner : List.of(0, 1)) {
            var state = assertDoesNotThrow(() -> BytecodeFixtures.run(program, program.initialState(), owner));
            var actor = state.executions.get(owner);
            assertEquals(Phase.FAILED, actor.phase);
            assertEquals("java/lang/NullPointerException", actor.fault.type());
            assertNull(actor.intrinsic);
        }
    }
}
