/** Actor transitions, reference changes and observer accounting on loaded fixtures. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.bytecode.BytecodeState.*;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.classfile.Opcode;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.FutureTask;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeOpcodeBoundaryTest {
    /** Loads a single model with optional supporting classes.
     * @param directory compiler workspace
     * @param source fixture declarations
     * @return admitted model
     * @throws Exception for compilation or loading failures */
    private static BytecodeProgram load(Path directory, String source) throws Exception {
        return BytecodeLoader.load(
                BytecodeFixtures.compile(directory, 26, source), "Fixture", BytecodeLimits.defaults());
    }

    /** Completed observations include the two opcodes from each constant boolean check.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void normalCompletionChargesBothChecks(@TempDir Path directory) throws Exception {
        var program = load(directory, """
            @Model public class Fixture {
                public Fixture(){}
                @Actor(id=0) public void actor(){}
                @Check(when=Check.When.ALWAYS) public boolean first(){return true;}
                @Check(when=Check.When.FINAL) public boolean last(){return false;}
            }
            """);
        var state = BytecodeFixtures.run(program, program.initialState(), 0);
        var observation = BytecodeObservations.evaluate(program, state);
        assertEquals(BytecodeExplorer.Kind.CHECK_FALSE, observation.outcome().kind());
        assertEquals(2, observation.invocations());
        assertEquals(4, observation.instructions());
    }

    /** Interrupt between the constant push and return without depending on wall time.
     * @param directory compiler workspace
     * @throws Exception for fixture or worker failures */
    @Test
    void interruptedCheckRetainsCompletedWork(@TempDir Path directory) throws Exception {
        var program = load(directory, """
            @Model public class Fixture {
                public Fixture(){}
                @Actor(id=0) public void actor(){}
                @Check(when=Check.When.ALWAYS) public boolean ok(){return true;}
            }
            """);
        var state = program.initialState();
        var task = new FutureTask<>(() -> BytecodeObservations.evaluate(program, state));
        var worker = new Thread(task) {
            private int polls;
            /** Signals cancellation at the second instruction boundary. */
            @Override
            public boolean isInterrupted() {
                return super.isInterrupted() || (currentThread() == this && ++polls >= 2);
            }
        };
        worker.setDaemon(true);
        worker.start();
        var observation = task.get(10, java.util.concurrent.TimeUnit.SECONDS);
        assertEquals(BytecodeExplorer.Kind.INTERRUPTED, observation.outcome().kind());
        assertEquals(1, observation.invocations());
        assertEquals(1, observation.instructions());
    }

    /** Construction, Object initialization and dynamic concatenation stay independently visible.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void objectAndConcatBoundaries(@TempDir Path directory) throws Exception {
        var program = load(directory, """
            @Model public class Fixture {
                int x;
                public Fixture(){}
                @Actor(id=0) public void actor(){ Object o=new Object(); String s="value="+x; }
            }
            """);
        var state = program.initialState();
        var visible = new ArrayList<Opcode>();
        for (int i = 0; i < 32; i++) {
            var probe = OpcodeExecutor.probe(program, state, 0);
            if (probe.observable()) visible.add(probe.opcode());
            if (probe.opcode() == Opcode.RETURN) break;
            state = OpcodeExecutor.step(program, state, 0).state();
        }
        assertEquals(
                List.of(Opcode.NEW, Opcode.INVOKESPECIAL, Opcode.GETFIELD, Opcode.INVOKEDYNAMIC, Opcode.RETURN),
                visible);
    }

    /** A delegating constructor leaves its receiver unfinished until the outer return.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void constructorChainInitializesOnce(@TempDir Path directory) throws Exception {
        var program = load(directory, """
            class Node { int number; Object next; Node(){this(1);} Node(int ignored){} }
            @Model public class Fixture {
                public Fixture(){}
                @Actor(id=0) public void actor(){new Node();}
            }
            """);
        var state = program.initialState();
        var ref = new Ref(0, 0);
        var initialized = new ArrayList<Boolean>();
        for (int i = 0; i < 32; i++) {
            var returning = state.executions.get(0).phase == Phase.RETURNING;
            state = OpcodeExecutor.step(program, state, 0).state();
            var node = state.heap.get(ref);
            if (i == 0) {
                assertEquals(new Int(0), node.fields.get(new BytecodeProgram.FieldId("Node", "number", "I")));
                assertEquals(NULL, node.fields.get(new BytecodeProgram.FieldId("Node", "next", "Ljava/lang/Object;")));
            }
            if (returning && state.executions.get(0).phase == Phase.RUNNING) initialized.add(node.initialized);
            if (state.executions.get(0).phase == Phase.TERMINATED) break;
        }
        assertEquals(Phase.TERMINATED, state.executions.get(0).phase);
        assertEquals(List.of(false, true), initialized);
    }

    /** Delivery clears operands below a failing division before pushing the throwable.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void handlerReplacesResidualStack(@TempDir Path directory) throws Exception {
        var program = load(directory, """
            @Model public class Fixture {
                int zero;
                public Fixture(){}
                @Actor(id=0) public void actor(){try {zero=4+1/zero;} catch(ArithmeticException ignored){}}
            }
            """);
        var state = program.initialState();
        for (int i = 0; i < 16 && state.executions.get(0).phase == Phase.RUNNING; i++)
            state = OpcodeExecutor.step(program, state, 0).state();
        assertEquals(Phase.EXCEPTION, state.executions.get(0).phase);
        assertFalse(state.frame(0).stack.isEmpty());
        state = OpcodeExecutor.step(program, state, 0).state();
        assertEquals(Phase.RUNNING, state.executions.get(0).phase);
        assertEquals(1, state.frame(0).stack.size());
        assertInstanceOf(Ref.class, state.frame(0).stack.getFirst());
    }

    /** Rethrowing one object preserves the original throwing instruction and its call stack.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void rethrowPreservesOriginalFrame(@TempDir Path directory) throws Exception {
        var program = load(directory, """
            @Model public class Fixture {
                public Fixture(){}
                void fail(){throw new RuntimeException();}
                @Actor(id=0) public void actor(){try {fail();} catch(RuntimeException e){throw e;}}
            }
            """);
        var state = BytecodeFixtures.run(program, program.initialState(), 0);
        var execution = state.executions.get(0);
        assertEquals(Phase.FAILED, execution.phase);
        // NEW (3 bytes), DUP (1) and INVOKESPECIAL (3) precede ATHROW in fail.
        var origin = new BytecodeLocation("Fixture", "fail", "()V", 7);
        assertEquals(origin, execution.fault.location());
        // The actor invokes fail immediately after ALOAD_0.
        assertEquals(List.of(origin, new BytecodeLocation("Fixture", "actor", "()V", 1)), execution.fault.stack());
    }

    /** Throwable construction reports new edges for both monitored and direct bodies, unlike reads.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void throwableBodiesReportReferenceChanges(@TempDir Path directory) throws Exception {
        var program = load(directory, """
            class Quiet extends Throwable { Quiet(){super("quiet",null,false,false);} }
            @Model public class Fixture {
                public Fixture(){}
                @Actor(id=0) public void actor(){
                    new RuntimeException("loud");
                    Quiet q=new Quiet();
                    q.getMessage();
                }
            }
            """);
        var state = program.initialState();
        var changes = new ArrayList<Boolean>();
        for (int i = 0; i < 64; i++) {
            var phase = state.executions.get(0).phase;
            var opcode = OpcodeExecutor.probe(program, state, 0).opcode();
            var result = OpcodeExecutor.step(program, state, 0);
            if (phase == Phase.INTRINSIC_BODY
                    || opcode == Opcode.INVOKEVIRTUAL
                    || opcode == Opcode.INVOKESPECIAL
                            && state.frame(0).method.id.owner().equals("Quiet"))
                changes.add(result.referencesChanged());
            state = result.state();
            if (state.executions.get(0).phase == Phase.TERMINATED) break;
        }
        assertEquals(Phase.TERMINATED, state.executions.get(0).phase);
        assertEquals(List.of(true, true, false), changes);
    }

    /** Repeating a store to the same atomic identity does not request a second refresh.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void atomicStoreReportsOnlyIdentityChanges(@TempDir Path directory) throws Exception {
        var program = load(directory, """
            @Model public class Fixture {
                java.util.concurrent.atomic.AtomicReference<Object> cell=new java.util.concurrent.atomic.AtomicReference<>();
                public Fixture(){}
                @Actor(id=0) public void actor(){cell.set(this);cell.set(this);cell.set(null);}
            }
            """);
        var state = program.initialState();
        var changes = new ArrayList<Boolean>();
        for (int i = 0; i < 32; i++) {
            var opcode = OpcodeExecutor.probe(program, state, 0).opcode();
            var result = OpcodeExecutor.step(program, state, 0);
            if (opcode == Opcode.INVOKEVIRTUAL) changes.add(result.referencesChanged());
            state = result.state();
            if (state.executions.get(0).phase == Phase.TERMINATED) break;
        }
        assertEquals(Phase.TERMINATED, state.executions.get(0).phase);
        assertEquals(List.of(true, false, true), changes);
    }
}
