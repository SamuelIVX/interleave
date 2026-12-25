/** Sharing roots and exact traversal work across publication and orphan promotion. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.bytecode.BytecodeState.*;
import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeSharingTest {
    /** Installs an actor allocation before refresh.
     * @param state owned successor
     * @param type internal type
     * @return new identity */
    private static Ref allocate(BytecodeState state, String type) {
        var ref = new Ref(0, state.heap.size());
        var object = new ObjectValue(type);
        object.shared = false;
        state.heap.put(ref, object);
        return ref;
    }

    /** An exception, its message and its cause are independent roots during propagation. */
    @Test
    void pendingExceptionKeepsItsPayloadLocal() {
        var state = new BytecodeState();
        var actor = new Execution();
        state.executions.put(0, actor);
        actor.phase = Phase.EXCEPTION;
        actor.throwable = allocate(state, "java/lang/Exception");
        actor.faultPayload = new BytecodeThrowables.Payload(
                allocate(state, "java/lang/String"), allocate(state, "java/lang/Exception"), true);
        assertEquals(new BytecodeSharing.Work(1, 3, 0, 0), BytecodeSharing.refresh(state));
    }

    /** Monitor acquisition freezes both operands after they leave the stack. */
    @Test
    void suppressionCallKeepsBothOperandsLocal() {
        var state = new BytecodeState();
        var actor = new Execution();
        state.executions.put(0, actor);
        actor.phase = Phase.INTRINSIC_BODY;
        var receiver = allocate(state, "java/lang/Exception");
        var argument = allocate(state, "java/lang/Exception");
        var id = new BytecodeMethod.Id("java/lang/Throwable", "addSuppressed", "(Ljava/lang/Throwable;)V");
        actor.intrinsic = new BytecodeThrowables.Call(id, receiver, List.of(argument), 2, 0, receiver, null);
        assertEquals(new BytecodeSharing.Work(1, 2, 0, 0), BytecodeSharing.refresh(state));
    }

    /** Publishing an actor's return value promotes the whole array graph permanently. */
    @Test
    void publicationFollowsNonNullArrayEdges() {
        var state = new BytecodeState();
        var array = allocate(state, "[Ljava/lang/Object;");
        var child = allocate(state, "java/lang/Object");
        state.heap.get(array).elements = new ArrayList<>(List.of(NULL, child));
        var actor = new Execution();
        state.executions.put(0, actor);
        actor.phase = Phase.RETURNING;
        actor.returned = array;
        assertEquals(new BytecodeSharing.Work(1, 2, 1, 0), BytecodeSharing.refresh(state));
        state.statics.put(new BytecodeProgram.FieldId("Fixture", "items", "[Ljava/lang/Object;"), array);
        assertEquals(new BytecodeSharing.Work(1, 4, 2, 2), BytecodeSharing.refresh(state));
        assertTrue(state.heap.get(child).shared);
        state.statics.replaceAll((field, value) -> NULL);
        assertEquals(new BytecodeSharing.Work(1, 4, 2, 0), BytecodeSharing.refresh(state));
    }

    /** Losing the parent promotes an otherwise local chain in the same refresh. */
    @Test
    void orphanPromotionClosesOverArrayAndFieldEdges() {
        var state = new BytecodeState();
        var array = allocate(state, "[LNode;");
        var node = allocate(state, "Node");
        var tail = allocate(state, "Node");
        state.heap.get(array).elements = new ArrayList<>(List.of(NULL, node));
        state.heap.get(node).fields.put(new BytecodeProgram.FieldId("Node", "next", "LNode;"), tail);
        var actor = new Execution();
        state.executions.put(0, actor);
        actor.phase = Phase.RETURNING;
        actor.returned = node;
        // Two actor visits and one edge, then three promotion visits and two edges.
        assertEquals(new BytecodeSharing.Work(1, 5, 3, 3), BytecodeSharing.refresh(state));
        assertTrue(state.heap.get(tail).shared);
    }

    /** A fixture field is sufficient to promote an allocation without actor aliases. */
    @Test
    void fixtureRootPromotesItsOnlyChild() {
        var state = new BytecodeState();
        var fixture = new ObjectValue("Fixture");
        state.heap.put(FIXTURE, fixture);
        var child = allocate(state, "java/lang/Object");
        fixture.fields.put(new BytecodeProgram.FieldId("Fixture", "item", "Ljava/lang/Object;"), child);
        assertEquals(new BytecodeSharing.Work(1, 2, 1, 1), BytecodeSharing.refresh(state));
        assertTrue(state.heap.get(child).shared);
    }

    /** Frame ownership survives a local zero overwrite.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void frameRetainsReceiverAndMonitorAfterLocalOverwrite(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                public Fixture() {}
                synchronized void locked() {}
                @Actor(id=0) public void actor() { locked(); }
            }
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var state = new BytecodeState();
        var receiver = allocate(state, "Fixture");
        var monitor = allocate(state, "Fixture");
        state.start(0, program.methods.get(new BytecodeMethod.Id("Fixture", "locked", "()V")), List.of(monitor));
        state.frame(0).methodMonitor = monitor;
        state.frame(0).locals.clear();
        state.start(0, program.methods.get(new BytecodeMethod.Id("Fixture", "<init>", "()V")), List.of(receiver));
        state.frame(0).locals.clear();
        assertEquals(new BytecodeSharing.Work(1, 2, 0, 0), BytecodeSharing.refresh(state));
    }
}
