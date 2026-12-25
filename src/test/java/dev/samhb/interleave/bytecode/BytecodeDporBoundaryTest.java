/** Admission, graph limits and continuation identity at DPOR boundaries. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.classfile.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeDporBoundaryTest {
    /** Compile a model with the supplied members.
     * @param directory compiler workspace
     * @param members fixture declarations
     * @return loaded model
     * @throws Exception for fixture failures */
    private static BytecodeProgram model(Path directory, String members) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory, 26, "@Model public class Fixture {public Fixture(){}" + members + "}");
        return BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
    }

    /** A recursive virtual method creates a cycle even when the actor itself does not recur.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void virtualCycleRequiresFallback(@TempDir Path directory) throws Exception {
        var program = model(directory, "@Actor(id=0) public void a(){again();} void again(){again();}");
        var decision = assertDoesNotThrow(() -> BytecodeDporAnalysis.analyze(program));
        assertEquals("CYCLIC_CALL_GRAPH", decision.reason());
    }

    /** Acyclic calls must reach summary fallback, with the first unsummarized declaration identified.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void directHelperIsNotACycle(@TempDir Path directory) throws Exception {
        var program = model(directory, """
            @Actor(id=0) public void z(){helper();}
            @Actor(id=1) public void y(){helper();}
            @Check public boolean valid(){return true;}
            static void helper(){}
            """);
        var decision = assertDoesNotThrow(() -> BytecodeDporAnalysis.analyze(program));
        assertEquals("UNSUMMARIZED_CALL_OR_DISPATCH:Fixture.helper()V", decision.reason());
    }

    /** At exact setup and observer bounds, Object construction costs one extra instruction.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void exactCertificateIncludesCheckAndSetup(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                public Fixture(){}
                @Actor(id=0) public void actor(){}
                @Check public boolean check(){return true;}
            }
            """);
        var limits = new BytecodeLimits(1, 1, 1, 1, 1, 1, 4, 1, 2, 2);
        var program = BytecodeLoader.load(classes, "Fixture", limits);
        var decision = assertDoesNotThrow(() -> BytecodeDporAnalysis.analyze(program));
        assertTrue(decision.admitted(), decision.reason());
        assertEquals(
                4,
                decision.summaries()
                        .get(new BytecodeMethod.Id("Fixture", "<init>", "()V"))
                        .fuel());
        assertEquals(
                2, decision.summaries().get(program.checks.getFirst().method()).fuel());
    }

    /** A short setup path can run even when the full forward summary exceeds the allowance.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void setupSummaryIncludesSkippedBranch(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                int x;
                public Fixture(){if(x!=0)x=1;}
                @Actor(id=0) public void actor(){}
            }
            """);
        var limits = new BytecodeLimits(8, 8, 64, 8, 8, 8, 9, 8, 64, 8);
        var program = BytecodeLoader.load(classes, "Fixture", limits);
        var decision = assertDoesNotThrow(() -> BytecodeDporAnalysis.analyze(program));
        assertEquals("RESOURCE_BOUND_UNPROVEN:SETUP_INSTRUCTIONS:Fixture.<init>()V", decision.reason());
    }

    /** Frozen actions retain the operand stack even when the owned frame advances.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void frozenActionOwnsItsOperands(@TempDir Path directory) throws Exception {
        var program = model(directory, "int x; @Actor(id=0) public void a(){x=1;}");
        var state = OpcodeExecutor.step(program, program.initialState(), 0).state();
        var action = assertDoesNotThrow(() -> BytecodeDporAnalysis.action(state, 0));
        state.frame(0).stack.clear();
        assertEquals(List.of(BytecodeState.FIXTURE), action.frames().getFirst().stack());
    }

    /** Replace the empty actor with an independently verified instruction sequence.
     * @param directory compiler workspace
     * @param body complete actor body
     * @return loaded model
     * @throws Exception for fixture failures */
    private static BytecodeProgram generated(Path directory, Consumer<CodeBuilder> body) throws Exception {
        return generated(directory, "", Map.of("a", body));
    }

    /** Replace selected methods while retaining their declarations and annotations.
     * @param directory compiler workspace
     * @param members additional fixture methods
     * @param bodies replacements by unique method name
     * @return loaded model
     * @throws Exception for fixture failures */
    private static BytecodeProgram generated(Path directory, String members, Map<String, Consumer<CodeBuilder>> bodies)
            throws Exception {
        var classes = generatedClasses(directory, members, bodies);
        return BytecodeLoader.load(
                classes, "Fixture", new BytecodeLimits(4096, 128, 8192, 32, 64, 256, 4096, 128, 8192, 1024));
    }

    /** Write the transformed fixture so a test can also supply nonstandard debug metadata.
     * @param directory compiler workspace
     * @param members additional fixture declarations
     * @param bodies replacement method bodies by name
     * @return class directory
     * @throws Exception for fixture failures */
    private static Path generatedClasses(Path directory, String members, Map<String, Consumer<CodeBuilder>> bodies)
            throws Exception {
        var classes = BytecodeFixtures.compile(
                directory,
                26,
                "@Model public class Fixture {public Fixture(){} @Actor(id=0) public void a(){}" + members + "}");
        var file = classes.resolve("Fixture.class");
        var api = ClassFile.of();
        Files.write(file, api.transformClass(api.parse(file), (builder, element) -> {
            if (element instanceof MethodModel method
                    && bodies.containsKey(method.methodName().stringValue()))
                builder.transformMethod(method, (out, item) -> {
                    if (item instanceof CodeModel)
                        out.withCode(bodies.get(method.methodName().stringValue()));
                    else out.with(item);
                });
            else builder.with(element);
        }));
        return classes;
    }

    /** Admission includes both incoming and outgoing copies of each live operand.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void copiedStackLimitIsInclusive(@TempDir Path directory) throws Exception {
        for (int extra : List.of(0, 1)) {
            var program = generated(directory.resolve("depth" + extra), c -> {
                // 2*223^2 for the ramp, 2*223 for the peak NOP and 2*47 at depth one.
                // The constructor supplies the remaining two slots to reach 100000.
                for (int i = 0; i < 223; i++) c.iconst_0();
                c.nop();
                for (int i = 0; i < 222; i++) c.pop();
                for (int i = 0; i < 47 + extra; i++) c.nop();
                c.pop().return_();
            });
            var decision = assertDoesNotThrow(() -> BytecodeDporAnalysis.analyze(program));
            if (extra == 0) assertTrue(decision.admitted(), decision.reason());
            else assertEquals("ANALYSIS_WORK_LIMIT:STACK:Fixture.a()V", decision.reason());
        }
    }

    /** Paths joining at the return must all consume their branch operands.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void forwardJoinsConsumeOperands(@TempDir Path directory) throws Exception {
        var program = generated(directory, c -> {
            var end = c.newLabel();
            c.iconst_0()
                    .ifeq(end)
                    .iconst_1()
                    .istore(1)
                    .iconst_0()
                    .ifne(end)
                    .iconst_1()
                    .iconst_0()
                    .if_icmpeq(end)
                    .iconst_1()
                    .lookupswitch(end, List.of())
                    .labelBinding(end)
                    .return_();
        });
        var decision = assertDoesNotThrow(() -> BytecodeDporAnalysis.analyze(program));
        assertTrue(decision.admitted(), decision.reason());
    }

    /** Unsupported operations retain their distinct fallback reasons.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void unsupportedOperationsExplainFallback(@TempDir Path directory) throws Exception {
        var examples = Map.of(
                "PUBLICATION_OR_FIELD",
                "Object value=x;",
                "INTRINSIC_OR_CALL",
                "Math.abs(1);",
                "BRANCH",
                "if(this==null)return;");
        for (var entry : examples.entrySet()) {
            var program = model(
                    directory.resolve(entry.getKey()),
                    "Object x; @Actor(id=0) public void a(){" + entry.getValue() + "}");
            var decision = assertDoesNotThrow(() -> BytecodeDporAnalysis.analyze(program));
            assertEquals("UNSUMMARIZED_" + entry.getKey() + ":Fixture.a()V", decision.reason());
        }
    }

    /** The graph scan counts each instruction and successor before resource admission.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void graphWorkIncludesSuccessors(@TempDir Path directory) throws Exception {
        for (int extra : List.of(0, 1)) {
            var program = generated(directory.resolve("graph" + extra), c -> {
                // Five units in the constructor, two per NOP and one for RETURN.
                for (int i = 0; i < 49997 + extra; i++) c.nop();
                c.return_();
            });
            var decision = assertDoesNotThrow(() -> BytecodeDporAnalysis.analyze(program));
            assertEquals(
                    extra == 0 ? "RESOURCE_BOUND_UNPROVEN:INSTRUCTION_COUNT:Fixture.a()V" : "ANALYSIS_WORK_LIMIT",
                    decision.reason());
        }
    }
    /** A line starts at its own BCI and continues up to the next entry.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void frozenLinesIncludeExactStart(@TempDir Path directory) throws Exception {
        var program = generated(
                directory,
                c -> c.nop().lineNumber(42).nop().nop().lineNumber(12).return_());
        assertNull(BytecodeRuntime.line(program, new BytecodeLocation("Fixture", "a", "()V", 0)));
        assertEquals(42, BytecodeRuntime.line(program, new BytecodeLocation("Fixture", "a", "()V", 1)));
        assertEquals(42, BytecodeRuntime.line(program, new BytecodeLocation("Fixture", "a", "()V", 2)));
        assertEquals(12, BytecodeRuntime.line(program, new BytecodeLocation("Fixture", "a", "()V", 3)));
    }

    /** Out-of-order debug entries use the nearest start, with the last entry winning ties.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void unorderedLinesUseNearestStart(@TempDir Path directory) throws Exception {
        var classes = generatedClasses(
                directory,
                "",
                Map.of(
                        "a",
                        c -> c.lineNumber(10)
                                .nop()
                                .lineNumber(20)
                                .nop()
                                .lineNumber(30)
                                .nop()
                                .lineNumber(40)
                                .return_()));
        // CodeBuilder only emits ordered starts. Locate the unique four-entry table before editing it.
        var file = classes.resolve("Fixture.class");
        byte[] bytes = Files.readAllBytes(file);
        var data = java.nio.ByteBuffer.wrap(bytes);
        int table = -1;
        for (int i = 2; i <= bytes.length - 16; i++) {
            if (data.getShort(i - 2) == 4
                    && data.getLong(i) == 0x0000_000a_0001_0014L
                    && data.getLong(i + 8) == 0x0002_001e_0003_0028L) {
                assertEquals(-1, table);
                table = i;
            }
        }
        assertTrue(table >= 0);
        // (start, line) pairs become (2,10), (2,20), (1,30), (3,0).
        data.putShort(table, (short) 2)
                .putShort(table + 4, (short) 2)
                .putShort(table + 8, (short) 1)
                .putShort(table + 14, (short) 0);
        Files.write(file, bytes);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        assertEquals(30, BytecodeRuntime.line(program, new BytecodeLocation("Fixture", "a", "()V", 1)));
        assertEquals(20, BytecodeRuntime.line(program, new BytecodeLocation("Fixture", "a", "()V", 2)));
        assertNull(BytecodeRuntime.line(program, new BytecodeLocation("Fixture", "a", "()V", 3)));
    }

    /** Cancellation during choice, execution or observation retains the initial prefix.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void cancellationRetainsPrefix(@TempDir Path directory) throws Exception {
        var empty = model(directory.resolve("empty"), "@Actor(id=0) public void a(){}");
        var checked = model(
                directory.resolve("checked"),
                "@Actor(id=0) public void a(){} @Check(when=Check.When.ALWAYS) public boolean ok(){return true;}");
        // Poll one visits the root. The next polls check choice and dispatch, or the ALWAYS check.
        record Boundary(BytecodeProgram program, int poll) {}
        for (var boundary : List.of(new Boundary(empty, 2), new Boundary(empty, 3), new Boundary(checked, 2))) {
            var program = boundary.program();
            var explorer = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED, null, true, null, null);
            var task = new java.util.concurrent.FutureTask<>(() -> explorer.explore(100));
            var worker = new Thread(task) {
                private int polls;
                /** Signal a single interruption at the chosen boundary. */
                @Override
                public boolean isInterrupted() {
                    return super.isInterrupted() || (currentThread() == this && ++polls == boundary.poll());
                }
            };
            worker.setDaemon(true);
            worker.start();
            var result = task.get(10, java.util.concurrent.TimeUnit.SECONDS);
            assertFalse(result.traversalComplete());
            assertEquals(1, result.witnesses().size());
            var witness = result.witnesses().getFirst();
            assertEquals("CANCELLED", witness.outcome().interruption());
            assertTrue(witness.schedule().isEmpty());
            assertEquals(1, witness.snapshots().size());
        }
    }

    /** An injected certificate cannot hide an unexpected observer fault.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void observerFaultInvalidatesCertificate(@TempDir Path directory) throws Exception {
        var program =
                model(directory, "int x; @Actor(id=0) public void a(){} @Check public boolean valid(){return 1/x==0;}");
        var proof = BytecodeDporAnalysis.analyze(model(directory.resolve("safe"), "@Actor(id=0) public void a(){}"));
        var injected = new BytecodeDporAnalysis.Decision(program, null, proof.summaries(), false);
        var result = assertDoesNotThrow(() ->
                new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED, null, true, null, injected).explore(100));
        assertFalse(result.traversalComplete());
        assertTrue(
                result.witnesses().stream().anyMatch(w -> w.outcome().kind() == BytecodeExplorer.Kind.OBSERVER_ERROR));
        assertTrue(result.witnesses().stream()
                .anyMatch(
                        w -> "DPOR_CERTIFICATE_CONTRADICTION".equals(w.outcome().interruption())));
    }

    /** A static target does not dispatch back to a same-named actor.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void staticTargetIsDirect(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                public Fixture(){}
                @Actor(id=0) public void a(){Helper.a();}
            }
            class Helper {static void a(){}}
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var decision = assertDoesNotThrow(() -> BytecodeDporAnalysis.analyze(program));
        assertEquals("UNSUMMARIZED_INTRINSIC_OR_CALL:Fixture.a()V", decision.reason());
    }

    /** Both paths to the return have consumed the field receiver.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void conditionalWriteConsumesReceiver(@TempDir Path directory) throws Exception {
        var program = model(directory, "int x; @Actor(id=0) public void a(){if(x!=0)x=1;}");
        var decision = assertDoesNotThrow(() -> BytecodeDporAnalysis.analyze(program));
        assertTrue(decision.admitted(), decision.reason());
    }

    /** Count all instructions before checking either method for loops.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void instructionLimitPrecedesGraphScan(@TempDir Path directory) throws Exception {
        for (int extra : List.of(0, 1)) {
            // Both actors start with a back edge so method iteration order cannot affect the verdict.
            // The constructor takes three instructions and each actor has three besides its NOPs.
            var program = generated(
                    directory.resolve("ops" + extra),
                    "@Actor(id=1) public void b(){}",
                    Map.of("a", loopWithPadding(49995), "b", loopWithPadding(49996 + extra)));
            var decision = assertDoesNotThrow(() -> BytecodeDporAnalysis.analyze(program));
            assertNotNull(decision);
            assertEquals(extra == 0 ? "CYCLIC_OR_BACKWARD_CONTROL_FLOW" : "ANALYSIS_WORK_LIMIT", decision.reason());
        }
    }

    /** Emit a conditional back edge followed by a reachable straight-line tail.
     * @param count number of padding instructions
     * @return actor body */
    private static Consumer<CodeBuilder> loopWithPadding(int count) {
        return c -> {
            var start = c.newLabel();
            c.labelBinding(start).iconst_0().ifne(start);
            for (int i = 0; i < count; i++) c.nop();
            c.return_();
        };
    }

    /** A virtual target adds one unit beyond the graph budget before cycle detection.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void graphWorkCountsVirtualTargets(@TempDir Path directory) throws Exception {
        var program = generated(directory, c -> {
            // Constructor 5, first call sequence 5, NOPs 99986 and second call sequence 5.
            var owner = java.lang.constant.ClassDesc.of("Fixture");
            var signature = java.lang.constant.MethodTypeDesc.of(java.lang.constant.ConstantDescs.CD_void);
            c.aload(0).invokevirtual(owner, "a", signature);
            for (int i = 0; i < 49993; i++) c.nop();
            c.aload(0).invokevirtual(owner, "a", signature);
            c.return_();
        });
        var decision = assertDoesNotThrow(() -> BytecodeDporAnalysis.analyze(program));
        assertEquals("ANALYSIS_WORK_LIMIT", decision.reason());
    }

    /** An indirect dependency keeps both writers eligible but avoids commuting duplicates.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void indirectConflictsPreserveSleepAcrossWrites(@TempDir Path directory) throws Exception {
        var program = model(directory, """
            int x,y;
            @Actor(id=0) public void copy(){x=y;}
            @Actor(id=1) public void left(){x=1;}
            @Actor(id=2) public void right(){y=1;y=2;}
            """);
        var proof = BytecodeDporAnalysis.analyze(program);
        assertTrue(proof.admitted(), proof.reason());
        var explorer = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED, null, true, null, proof);
        var result = assertDoesNotThrow(() -> explorer.explore(1000));
        assertTrue(result.exhaustive());
        var values = new HashSet<BytecodeState.Value>();
        for (var witness : result.witnesses()) values.add(witness.state().fixtureField("x"));
        assertEquals(Set.of(new BytecodeState.Int(0), new BytecodeState.Int(1), new BytecodeState.Int(2)), values);
        // Spec 127 enumerates copy, left and right prefixes with two sleeping states.
        assertEquals(64, result.metrics().states());
        assertEquals(69, result.metrics().transitions());
        // All 64 keys have distinct probes at 444 bits. Encoding sleeping actor 1 as actor 0
        // or dropping it collides with a different state (see the Spec 135 enumeration).
        var filtered = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED, null, true, null, proof, 444, 1);
        var approximate = filtered.explore(1000);
        assertTrue(approximate.traversalComplete());
        assertEquals(64, filtered.occupiedBits());
        assertEquals(69, approximate.metrics().transitions());
        var approximateValues = new HashSet<BytecodeState.Value>();
        for (var witness : approximate.witnesses())
            approximateValues.add(witness.state().fixtureField("x"));
        assertEquals(values, approximateValues);
        // Even the empty sleep set needs a mask in the root membership key.
        var budget = new BytecodeExplorer.Budget(1000, program.initialState().canonicalBytes().length);
        var stopped = explorer.explore(budget);
        assertEquals(0, stopped.metrics().states());
        assertEquals("KEY_BYTES", stopped.witnesses().getFirst().outcome().interruption());
    }

    /** An instruction with no incoming path cannot supply a receiver proof.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void unreachableInstructionRequiresFallback(@TempDir Path directory) throws Exception {
        var program = generated(directory, c -> {
            var end = c.newLabel();
            c.goto_(end).nop().labelBinding(end).return_();
        });
        var decision = assertDoesNotThrow(() -> BytecodeDporAnalysis.analyze(program));
        assertEquals("UNPROVEN_UNREACHABLE_CODE:Fixture.a()V", decision.reason());
    }
}
