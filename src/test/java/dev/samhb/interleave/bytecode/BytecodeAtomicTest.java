/** Sequential JVM oracles and resource/publication contracts for narrow modeled atomics. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.format.BytecodeProgramLoader;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class BytecodeAtomicTest {
    /** Strong CAS compares primitive values and reference identities, never application equals.
     * @param release compiled class-file release
     * @param directory compiler/oracle workspace
     * @throws Exception for fixture failures */
    @ParameterizedTest
    @ValueSource(ints = {17, 21, 26})
    void strongCasMatchesValueOrReferenceIdentity(int release, @TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, release, """
            import java.util.concurrent.atomic.*;
            class Box {public boolean equals(Object other){return true;}}
            @Model public class Fixture {public boolean correct;public Fixture(){}
              @Actor(id=0)public void actor(){
                AtomicInteger i=new AtomicInteger();AtomicInteger j=new AtomicInteger(-7);
                AtomicBoolean b=new AtomicBoolean();AtomicBoolean t=new AtomicBoolean(true);
                Object x=new Box(),y=new Box();AtomicReference<Object> r=new AtomicReference<>(x);
                AtomicReference<Object> empty=new AtomicReference<>();
                correct=i.get()==0 && j.get()==-7 && !b.get() && t.get()
                  && i.compareAndSet(0,0) && !i.compareAndSet(1,2) && i.compareAndSet(0,-9)
                  && b.compareAndSet(false,true) && !b.compareAndSet(false,false)
                  && !r.compareAndSet(y,y) && r.get()==x && r.compareAndSet(x,null)
                  && r.compareAndSet(null,y) && r.get()==y && empty.compareAndSet(null,null);
                i.set(42);b.set(false);r.set(x);correct=correct && i.get()==42 && !b.get() && r.get()==x;
              }
              @Check public boolean check(){return correct;}}
            """);
        assertEquals(
                "true",
                BytecodeFixtures.oracle(
                        directory, classes, "Fixture f=new Fixture();f.actor();System.out.print(f.correct);"));
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var state = BytecodeFixtures.run(program, program.initialState(), 0);
        assertEquals(BytecodeState.Phase.TERMINATED, state.executions.get(0).phase);
        assertEquals(new BytecodeState.Int(1), state.fixtureField("correct"));
        assertEquals(8, state.executions.get(0).allocations);
        assertEquals(14, state.executions.get(0).cells);
        assertTrue(state.heap.values().stream()
                .filter(object -> object.type.startsWith("java/util/concurrent/atomic/"))
                .allMatch(object -> object.initialized));
    }

    /** Only committed replacement edges publish; descendants and allocator charges survive escape.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void casPublicationIsTransitiveOnlyOnSuccess(@TempDir Path directory) throws Exception {
        for (String operation : new String[] {"set", "success", "failure", "local", "subclass"}) {
            String store = operation.equals("set")
                    ? "destination.set(root);"
                    : "boolean changed=destination.compareAndSet(" + (!operation.equals("failure") ? "null" : "root")
                            + ",root);";
            String type = operation.equals("subclass") ? "RefCell" : "AtomicReference<Node>";
            var classes = BytecodeFixtures.compile(
                    directory.resolve(operation),
                    26,
                    "import java.util.concurrent.atomic.*;class Node {Node child;}class RefCell extends AtomicReference<Node>{RefCell(){super();}}"
                            + "@Model public class Fixture {"
                            + type + " r;public Fixture(){r="
                            + (operation.equals("subclass") ? "new RefCell()" : "new AtomicReference<>()") + ";}"
                            + "@Actor(id=0)public void actor(){"
                            + type + " destination=" + (operation.equals("local") ? "new AtomicReference<>()" : "r")
                            + ";Node root=new Node();Node leaf=new Node();root.child=leaf;" + store
                            + "root.child=leaf;}}");
            var program = BytecodeProgramLoader.load(classes, "Fixture");
            var state = program.initialState();
            var scheduler = new BytecodeScheduler(program, BytecodeScheduler.Mode.REFERENCE);
            boolean observed = false;
            for (int event = 0; event < 100; event++) {
                var frame = state.executions.get(0).frames.getLast();
                var op = frame.method.ops.get(frame.bci);
                boolean replacement = op.instruction() instanceof java.lang.classfile.instruction.InvokeInstruction call
                        && (call.name().equalsString("set") || call.name().equalsString("compareAndSet"));
                var next = scheduler.advance(state, 0);
                state = next.state();
                if (!replacement) continue;
                observed = true;
                var nodes = state.heap.entrySet().stream()
                        .filter(e -> e.getValue().type.equals("Node"))
                        .toList();
                assertEquals(2, nodes.size());
                for (var node : nodes) {
                    assertEquals(0, node.getKey().owner());
                    assertEquals(!operation.equals("failure") && !operation.equals("local"), node.getValue().shared);
                }
                assertEquals(operation.equals("local") ? 3 : 2, state.executions.get(0).allocations);
                assertEquals(operation.equals("local") ? 6 : 4, state.executions.get(0).cells);
                assertEquals(
                        operation.equals("failure") || operation.equals("local") ? 0 : 2,
                        next.sharing().promotions());
                break;
            }
            assertTrue(observed, "Replacement invocation must execute");
        }
    }

    /** Two-fuel bodies preflight completely and preserve exact-limit returns and omitted calls.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void atomicFuelAndCellChargesAreExact(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            import java.util.concurrent.atomic.*;
            @Model public class Fixture {AtomicInteger a;public Fixture(){a=new AtomicInteger();}
              @Actor(id=0)public void actor(){a.set(1);}}
            """);
        for (int fuel : new int[] {4, 5, 6}) {
            var limits = new BytecodeLimits(fuel, 128, 8192, 32, 64, 256, 4096, 128, 8192, 1024);
            var program = BytecodeProgramLoader.load(classes, "Fixture", limits);
            var state = BytecodeFixtures.run(program, program.initialState(), 0);
            var actor = state.executions.get(0);
            var reference = (BytecodeState.Ref) state.fixtureField("a");
            assertEquals(
                    new BytecodeState.Int(fuel == 4 ? 0 : 1),
                    state.heap
                            .get(reference)
                            .fields
                            .get(BytecodeAtomics.payload("java/util/concurrent/atomic/AtomicInteger")));
            assertEquals(fuel == 4 ? 3 : fuel, actor.instructions);
            assertEquals(fuel == 6 ? BytecodeState.Phase.TERMINATED : BytecodeState.Phase.CUTOFF, actor.phase);
            if (fuel == 4) {
                assertEquals("INSTRUCTION_FUEL", actor.cutoff.reason());
                assertEquals(2, actor.cutoff.required());
                assertEquals(1, actor.cutoff.remaining());
            }
        }
        var allocated = BytecodeFixtures.compile(directory.resolve("cells"), 26, """
            import java.util.concurrent.atomic.*;
            @Model public class Fixture {public Fixture(){}@Actor(id=0)public void actor(){new AtomicInteger();new AtomicBoolean();}}
            """);
        var limits = new BytecodeLimits(256, 128, 2, 32, 64, 256, 4096, 128, 8192, 1024);
        var program = BytecodeProgramLoader.load(allocated, "Fixture", limits);
        var state = BytecodeFixtures.run(program, program.initialState(), 0);
        var actor = state.executions.get(0);
        assertEquals(BytecodeState.Phase.CUTOFF, actor.phase);
        assertEquals(1, actor.allocations);
        assertEquals(2, actor.cells);
        assertEquals("HEAP_CELLS", actor.cutoff.reason());
        assertEquals(2, actor.cutoff.required());
        assertEquals(0, actor.cutoff.remaining());
    }

    /** Atomic reads are pure observations; mutating checks and every unselected overload reject.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void atomicDescriptorsAndChecksStayClosed(@TempDir Path directory) throws Exception {
        for (String expression : new String[] {
            "a.get()==0",
            "a.compareAndSet(0,1)",
            "mutate()",
            "a.getAndIncrement()==0",
            "a.weakCompareAndSetPlain(0,1)",
            "a.getAcquire()==0",
            "a.getAndUpdate(x->x+1)==0"
        }) {
            var classes = BytecodeFixtures.compile(
                    directory.resolve(Integer.toString(expression.hashCode())),
                    26,
                    "import java.util.concurrent.atomic.*;@Model public class Fixture {AtomicInteger a;public Fixture(){a=new AtomicInteger();}"
                            + "boolean mutate(){a.set(1);return true;}@Actor(id=0)public void actor(){}@Check public boolean check(){return "
                            + expression + ";}}");
            if (expression.equals("a.get()==0")) assertNotNull(BytecodeProgramLoader.load(classes, "Fixture"));
            else
                assertThrows(
                        BytecodeLoadException.class, () -> BytecodeProgramLoader.load(classes, "Fixture"), expression);
        }
    }

    /** Null operations remain modeled faults and preflight does not commit partial intrinsic work.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void nullAtomicReceiverIsModeled(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            import java.util.concurrent.atomic.*;
            @Model public class Fixture {AtomicInteger a;public Fixture(){}
              @Actor(id=0)public void actor(){a.set(1);}}
            """);
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var state = BytecodeFixtures.run(program, program.initialState(), 0);
        var actor = state.executions.get(0);
        assertEquals(BytecodeState.Phase.FAILED, actor.phase);
        assertEquals("java/lang/NullPointerException", actor.fault.type());
        assertEquals(5, actor.instructions);
    }

    /** Atomic transport cannot erase tracked builder escapes or aliases to concurrently written arrays.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void atomicTransportPreservesLibraryAdmissionProofs(@TempDir Path directory) throws Exception {
        var bodies = java.util.List.of(
                "AtomicReference<StringBuilder> r=new AtomicReference<>();StringBuilder b=new StringBuilder();r.set(b);b.append(1);",
                "StringBuilder b=new StringBuilder();AtomicReference<StringBuilder> r=new AtomicReference<>(b);b.append(1);",
                "AtomicReference<StringBuilder> r=new AtomicReference<>();StringBuilder b=new StringBuilder();r.compareAndSet(null,b);b.append(1);");
        for (int sample = 0; sample < bodies.size(); sample++) {
            var classes = BytecodeFixtures.compile(
                    directory.resolve("builder" + sample),
                    26,
                    "import java.util.concurrent.atomic.*;@Model public class Fixture {public Fixture(){}@Actor(id=0)public void actor(){"
                            + bodies.get(sample) + "}}");
            assertEquals(
                    "UNSUPPORTED",
                    assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(classes, "Fixture"))
                            .category);
        }
        var classes = BytecodeFixtures.compile(directory.resolve("array"), 26, """
            import java.util.concurrent.atomic.*;
            @Model public class Fixture {AtomicReference<int[]> r;public Fixture(){r=new AtomicReference<>(new int[1]);}
              @Actor(id=0)public void first(){r.get()[0]=1;}@Actor(id=1)public void second(){int[] copy=r.get().clone();}}
            """);
        assertEquals(
                "UNSUPPORTED",
                assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(classes, "Fixture"))
                        .category);
    }

    /** Unselected methods reject in actor code as well as observers; no host fallback exists.
     * @param body unsupported invocation
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "i.lazySet(1);",
                "i.getAndIncrement();",
                "i.weakCompareAndSet(0,1);",
                "i.compareAndExchange(0,1);",
                "i.getPlain();",
                "i.setRelease(1);",
                "i.getOpaque();",
                "b.weakCompareAndSetPlain(false,true);",
                "r.getAndSet(null);",
                "r.getAcquire();"
            })
    void unsupportedAtomicMethodsReject(String body, @TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory,
                26,
                "import java.util.concurrent.atomic.*;@Model public class Fixture {AtomicInteger i;AtomicBoolean b;AtomicReference<Object> r;"
                        + "public Fixture(){i=new AtomicInteger();b=new AtomicBoolean();r=new AtomicReference<>();}@Actor(id=0)public void actor(){"
                        + body + "}}");
        var failure = assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(classes, "Fixture"));
        assertEquals("UNSUPPORTED", failure.category);
        assertNotNull(failure.location);
    }

    /** Inherited atomic payloads retain application fields and normal allocator accounting.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void atomicSubclassKeepsPayloadAndApplicationFields(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 21, """
            import java.util.concurrent.atomic.*;
            class Counter extends AtomicInteger {int extra;Counter(){super(3);extra=4;}}
            @Model public class Fixture {public boolean correct;public Fixture(){}
              @Actor(id=0)public void actor(){Counter c=new Counter();correct=c.compareAndSet(3,5)&&c.get()==5&&c.extra==4;}}
            """);
        assertEquals(
                "true",
                BytecodeFixtures.oracle(
                        directory, classes, "Fixture f=new Fixture();f.actor();System.out.print(f.correct);"));
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var state = BytecodeFixtures.run(program, program.initialState(), 0);
        assertEquals(new BytecodeState.Int(1), state.fixtureField("correct"));
        assertEquals(1, state.executions.get(0).allocations);
        assertEquals(3, state.executions.get(0).cells);
    }

    /** A pure get still pays its independent observer budget; it cannot consume actor fuel.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void atomicObserverFuelIsIndependent(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 17, """
            import java.util.concurrent.atomic.*;
            @Model public class Fixture {AtomicInteger a;public Fixture(){a=new AtomicInteger();}
              @Actor(id=0)public void actor(){}@Check(when=Check.When.ALWAYS)public boolean check(){return a.get()==0;}}
            """);
        var limits = new BytecodeLimits(256, 128, 8192, 32, 64, 256, 4096, 128, 8192, 3);
        var program = BytecodeProgramLoader.load(classes, "Fixture", limits);
        var result = dev.samhb.interleave.InterleaveRunner.builder().build().runBytecode(program);
        assertTrue(result.hasIncomplete());
        assertFalse(result.hasViolation());
        var trace = result.incompleteTraces().getFirst();
        var cutoff = trace.bytecodeEvidence().terminal().check().cutoff();
        assertEquals(-4, cutoff.budgetOwner());
        assertEquals(3, cutoff.limit());
        assertEquals(2, cutoff.required());
        assertEquals(1, cutoff.remaining());
        var parent = program.initialState();
        var observation = BytecodeChecks.evaluate(program, parent, true);
        assertEquals(BytecodeChecks.Kind.LIMIT, observation.failure().kind());
        assertEquals(2, observation.instructions());
        assertEquals(0, parent.executions.get(0).instructions);
        assertEquals(
                new dev.samhb.interleave.core.BytecodeEvidence.Value("INT", "0"),
                trace.bytecodeEvidence().snapshots().getLast().locals().get("0").get("instructions"));
        assertEquals(
                trace.states(),
                new dev.samhb.interleave.search.TraceReplayer()
                        .replayBytecode(program, trace)
                        .states());
    }
}
