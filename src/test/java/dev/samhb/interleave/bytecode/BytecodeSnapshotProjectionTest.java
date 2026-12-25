/** Checks the diagnostic values exposed at bytecode search boundaries. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.bytecode.BytecodeState.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.core.BytecodeEvidence;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class BytecodeSnapshotProjectionTest {
    /** A constant array and an actor array with equal sequence numbers must remain distinct. */
    @Test
    void arrayOwnershipAndNullElements() {
        var state = new BytecodeState();
        var array = new ObjectValue("[Ljava/lang/Throwable;");
        array.elements = new ArrayList<>(List.of(NULL, BytecodeThrowables.EMPTY));
        state.heap.put(new Ref(1, 0), array);
        var empty = new ObjectValue("[Ljava/lang/Throwable;");
        empty.elements = new ArrayList<>();
        state.heap.put(BytecodeThrowables.EMPTY, empty);
        state.heap.put(new Ref(-2, 0), new ObjectValue("java/lang/Class"));
        var snapshot = assertDoesNotThrow(() -> BytecodeSnapshots.capture(state, state.canonicalBytes()));
        assertTrue(snapshot.heap().stream()
                .anyMatch(object ->
                        object.identity().equals("class:0") && object.type().equals("java/lang/Class")));
        var fields = snapshot.fields();
        assertEquals(new BytecodeEvidence.Value("INT", "2"), fields.get("actor:1:0.length"));
        assertEquals(new BytecodeEvidence.Value("INT", "0"), fields.get("constant:0.length"));
        assertEquals(new BytecodeEvidence.Value("NULL", ""), fields.get("actor:1:0[0]"));
        assertEquals(new BytecodeEvidence.Value("REFERENCE", "constant:0"), fields.get("actor:1:0[1]"));
    }

    /** Pending calls preserve the receiver, lock, ordered arguments, charge and result separately. */
    @Test
    void pendingCallAndDisplay() {
        var state = new BytecodeState();
        var call = new Execution();
        var add = new BytecodeMethod.Id("java/lang/Throwable", "addSuppressed", "(Ljava/lang/Throwable;)V");
        var receiver = new Ref(1, 2);
        call.phase = Phase.INTRINSIC_BODY;
        call.intrinsic = new BytecodeThrowables.Call(add, receiver, List.of(new Ref(0, 3)), 2, 0, receiver, null);
        state.executions.put(1, call);
        var returning = new Execution();
        returning.phase = Phase.INTRINSIC_EXIT;
        var get = new BytecodeMethod.Id("java/lang/Throwable", "getSuppressed", "()[Ljava/lang/Throwable;");
        returning.intrinsic =
                new BytecodeThrowables.Call(get, FIXTURE, List.of(), 2, 0, FIXTURE, BytecodeThrowables.EMPTY);
        state.executions.put(0, returning);
        var snapshot = assertDoesNotThrow(() -> BytecodeSnapshots.capture(state, state.canonicalBytes()));
        var locals =
                assertDoesNotThrow(() -> BytecodeSnapshots.display(snapshot)).locals();
        var row = locals.get("1");
        assertEquals("reference:actor:1:2", row.get("intrinsic.receiver"));
        assertEquals("reference:actor:1:2", row.get("intrinsic.monitor"));
        assertEquals("int:2", row.get("intrinsic.cost"));
        assertEquals("reference:actor:0:3", row.get("intrinsic.argument0"));
        assertEquals("reference:constant:0", locals.get("0").get("intrinsic.result"));
    }

    /** A pending fault retains its cause and message alongside the original site and resource bound. */
    @Test
    void pendingFaultAndReturn() {
        var state = new BytecodeState();
        var site = new BytecodeLocation("Fixture", "run", "()V", 4);
        var fault = new Execution();
        fault.phase = Phase.CUTOFF_PENDING;
        fault.faultPayload = new BytecodeThrowables.Payload(new Literal("detail"), new Ref(1, 3), true);
        fault.throwable = new Ref(0, 5);
        fault.fault = new Fault("java/lang/ArithmeticException", site, List.of(site));
        fault.cutoff = new Cutoff("INSTRUCTION_FUEL", site, 12, 13, 0, 0);
        state.executions.put(0, fault);
        var other = new Execution();
        other.phase = Phase.RETURNING;
        other.returned = new LongValue(9007199254740993L);
        state.executions.put(1, other);
        var snapshot = assertDoesNotThrow(() -> BytecodeSnapshots.capture(state, state.canonicalBytes()));
        var row = snapshot.locals().get("0");
        assertEquals(new BytecodeEvidence.Value("TEXT", "detail"), row.get("pending.message"));
        assertEquals(new BytecodeEvidence.Value("REFERENCE", "actor:1:3"), row.get("pending.cause"));
        assertEquals(new BytecodeEvidence.Value("BOOLEAN", "true"), row.get("pending.causeInitialized"));
        assertEquals(new BytecodeEvidence.Value("REFERENCE", "actor:0:5"), row.get("pending.throwable"));
        assertEquals(new BytecodeEvidence.Value("TEXT", fault.fault.toString()), row.get("pending.fault"));
        assertEquals(new BytecodeEvidence.Value("TEXT", fault.cutoff.toString()), row.get("pending.cutoff"));
        assertEquals(
                new BytecodeEvidence.Value("LONG", "9007199254740993"),
                snapshot.locals().get("1").get("pending.return"));
    }
}
