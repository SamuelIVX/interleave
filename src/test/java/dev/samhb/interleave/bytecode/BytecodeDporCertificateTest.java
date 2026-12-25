/** Direct behavioral probes for owned certificates, continuations and dynamic remaining effects. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.bytecode.BytecodeState.*;
import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Check proof premises as well as the outcomes that depend on them. */
class BytecodeDporCertificateTest {
    /** A write already committed is absent from an actor's remaining dependency, while its next write remains.
     * @param directory compiler workspace
     * @throws Exception for compiler failures */
    @Test
    void remainingEffectsAndActionsUseRealContinuations(@TempDir Path directory) throws Exception {
        var program =
                BytecodeLoader.load(BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {public int x,y;public Fixture(){}
              @Actor(id=0)public void a(){x=1;y=2;}@Actor(id=1)public void b(){x=3;}}
            """), "Fixture", BytecodeLimits.defaults());
        var decision = BytecodeDporAnalysis.analyze(program);
        assertTrue(decision.admitted());
        var scheduler = new BytecodeScheduler(program, BytecodeScheduler.Mode.REFERENCE);
        var state = program.initialState();
        assertFalse(BytecodeDporAnalysis.independent(decision, state, 0, 1));
        var action = BytecodeDporAnalysis.action(state, 0);
        assertEquals(1, action.frames().size());
        assertEquals(0, action.frames().getFirst().location().bci());
        var copy = state.copy();
        copy.executions.get(0).frames.getFirst().locals.put(1, new Int(4));
        assertNotEquals(action, BytecodeDporAnalysis.action(copy, 0));
        assertFalse(action.frames().getFirst().locals().containsKey(1));
        assertThrows(UnsupportedOperationException.class, () -> action.frames().clear());
        // ALOAD, ICONST and PUTFIELD each require one reference-mode transition.
        for (int instruction = 0; instruction < 3; instruction++) {
            var transition = scheduler.advance(state, 0);
            assertEquals(1, transition.executed().size());
            state = transition.state();
        }
        assertEquals(new Int(1), state.fixtureField("x"));
        assertTrue(BytecodeDporAnalysis.independent(decision, state, 0, 1));
        assertEquals(List.of(0), BytecodeDporAnalysis.persistent(decision, state, List.of(0, 1)));
        assertTrue(BytecodeDporAnalysis.persistent(decision, state, List.of()).isEmpty());
        assertEquals(7, BytecodeDporAnalysis.add(3, 4));
        assertEquals(Long.MAX_VALUE, BytecodeDporAnalysis.add(Long.MAX_VALUE - 1, 1));
    }

    /** Repeated accesses keep any write; repeated read-only overlap stays independent.
     * @param directory compiler workspace
     * @throws Exception for compiler failures */
    @Test
    void repeatedAccessesRetainAnyWrite(@TempDir Path directory) throws Exception {
        var bodies = List.of("x=x+x;", "y=x+x;", "y=x;x=1;", "x=1;y=x;");
        for (int n = 0; n < bodies.size(); n++) {
            var program = BytecodeLoader.load(
                    BytecodeFixtures.compile(
                            directory.resolve("merge" + n),
                            26,
                            "@Model public class Fixture {public int x,y,z;public Fixture(){}@Actor(id=0)public void a(){"
                                    + bodies.get(n) + "}@Actor(id=1)public void b(){z=x+x;}}"),
                    "Fixture",
                    BytecodeLimits.defaults());
            var decision = BytecodeDporAnalysis.analyze(program);
            assertTrue(decision.admitted());
            assertEquals(n == 1, BytecodeDporAnalysis.independent(decision, program.initialState(), 0, 1), "case" + n);
        }
    }

    /** Fixed access locations exercise both Boolean merge operand orders despite randomized map order.
     * @param directory compiler workspace
     * @throws Exception for compiler/class-file failures */
    @Test
    void complementaryAccessesRetainWritesInEitherMergeOrder(@TempDir Path directory) throws Exception {
        var orders = new HashSet<List<Boolean>>();
        for (boolean writeFirst : new boolean[] {false, true}) {
            var classes = BytecodeFixtures.compile(
                    directory.resolve(Boolean.toString(writeFirst)),
                    26,
                    "@Model public class Fixture {public int x;public Fixture(){}@Actor(id=0)public void a(){}@Actor(id=1)public void b(){int n=x;}}");
            var path = classes.resolve("Fixture.class");
            var file = java.lang.classfile.ClassFile.of();
            var fixture = java.lang.constant.ClassDesc.of("Fixture");
            java.nio.file.Files.write(
                    path, file.transformClass(file.parse(java.nio.file.Files.readAllBytes(path)), (builder, item) -> {
                        if (item instanceof java.lang.classfile.MethodModel method
                                && method.methodName().equalsString("a"))
                            builder.transformMethod(method, (out, element) -> {
                                if (element instanceof java.lang.classfile.CodeModel)
                                    out.withCode(code -> {
                                        // Both blocks are six bytes with their field access at offset two.
                                        // Swapping read/write roles keeps Map.copyOf's BCI keys identical.
                                        for (int block = 0; block < 2; block++) {
                                            if ((block == 0) == writeFirst)
                                                code.aload(0)
                                                        .iconst_1()
                                                        .putfield(fixture, "x", java.lang.constant.ConstantDescs.CD_int)
                                                        .nop();
                                            else
                                                code.aload(0)
                                                        .nop()
                                                        .getfield(fixture, "x", java.lang.constant.ConstantDescs.CD_int)
                                                        .pop();
                                        }
                                        code.return_();
                                    });
                                else out.with(element);
                            });
                        else builder.with(item);
                    }));
            var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
            var decision = BytecodeDporAnalysis.analyze(program);
            assertTrue(decision.admitted());
            var accesses = decision.summaries().get(program.actors.get(0)).accesses();
            assertEquals(Set.of(2, 8), accesses.keySet());
            orders.add(accesses.values().stream()
                    .map(BytecodeDporAnalysis.Access::write)
                    .toList());
            assertFalse(
                    BytecodeDporAnalysis.independent(decision, program.initialState(), 0, 1),
                    "A remaining write conflicts with the other actor's read");
        }
        assertEquals(
                Set.of(List.of(false, true), List.of(true, false)),
                orders,
                "The fixtures must actually exercise both orders, rather than rely on one JVM's map salt");
    }

    /** Unexpected runtime payloads cannot pass the no-failure/no-monitor certificate premise.
     * @param directory compiler workspace
     * @throws Exception for compiler failures */
    @Test
    void certificateContradictionsFailBeforePruning(@TempDir Path directory) throws Exception {
        var program = BytecodeLoader.load(
                BytecodeFixtures.compile(
                        directory, 26, "@Model public class Fixture {public Fixture(){}@Actor(id=0)public void a(){}}"),
                "Fixture",
                BytecodeLimits.defaults());
        var decision = BytecodeDporAnalysis.analyze(program);
        assertTrue(decision.admitted());
        var initial = program.initialState();
        assertTrue(BytecodeDporAnalysis.runtimeSafe(decision, initial));
        for (int variant = 0; variant < 7; variant++) {
            var state = initial.copy();
            var e = state.executions.get(0);
            switch (variant) {
                case 0 -> e.phase = Phase.EXCEPTION;
                case 1 -> e.instructions = 4097;
                case 2 -> e.allocations = 1;
                case 3 -> e.cells = 1;
                case 4 -> e.throwable = new Ref(0, 1);
                case 5 -> e.frames.add(e.frames.getFirst().copy());
                case 6 -> e.frames.getFirst().methodMonitor = new Ref(0, 1);
                default -> throw new AssertionError();
            }
            assertFalse(BytecodeDporAnalysis.runtimeSafe(decision, state), "variant" + variant);
        }
    }

    /** Local int storage, both switch encodings and primitive statics retain their proven semantics.
     * @param directory compiler workspace
     * @throws Exception for compiler failures */
    @Test
    void localSwitchAndStaticCertificatesMatchDfs(@TempDir Path directory) throws Exception {
        var bodies = List.of(
                "int z=1;z++;x=z;s=2;",
                "int z=y;switch(z){case 0:x=1;break;case 1:x=2;break;default:x=3;}",
                "switch(y){case 2:x=4;break;case 100:x=5;break;default:x=6;}",
                "x=(byte)(-x*3+(y>>1)^(y<<2)|(y>>>1));");
        for (int n = 0; n < bodies.size(); n++) {
            var program = BytecodeLoader.load(
                    BytecodeFixtures.compile(
                            directory.resolve("local" + n),
                            26,
                            "@Model public class Fixture {public int x,y;public static int s;public Fixture(){}@Actor(id=0)public void a(){"
                                    + bodies.get(n) + "}@Actor(id=1)public void b(){y=2;}}"),
                    "Fixture",
                    BytecodeLimits.defaults());
            var decision = BytecodeDporAnalysis.analyze(program);
            assertTrue(decision.admitted(), decision.reason());
            var expected = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED).explore(100000);
            var actual = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED, null, false, null, decision)
                    .explore(100000);
            assertEquals(outcomes(expected), outcomes(actual));
        }
    }

    /** A valid deep-stack method falls back before quadratic analysis copying; target fuel remains separate.
     * @param directory compiler workspace
     * @throws Exception for compiler/class-file failures */
    @Test
    void deepStackAnalysisIsBounded(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory, 26, "@Model public class Fixture {public Fixture(){}@Actor(id=0)public void a(){}}");
        var file = classes.resolve("Fixture.class");
        var parser = java.lang.classfile.ClassFile.of();
        java.nio.file.Files.write(
                file,
                parser.transformClass(parser.parse(java.nio.file.Files.readAllBytes(file)), (builder, element) -> {
                    if (element instanceof java.lang.classfile.MethodModel method
                            && method.methodName().equalsString("a"))
                        builder.transformMethod(method, (out, item) -> {
                            if (item instanceof java.lang.classfile.CodeModel)
                                out.withCode(code -> {
                                    for (int i = 0; i < 512; i++) code.iconst_0();
                                    for (int i = 0; i < 511; i++) code.iadd();
                                    code.pop().return_();
                                });
                            else out.with(item);
                        });
                    else builder.with(element);
                }));
        for (int fuel : new int[] {4096, 16}) {
            var limits = new BytecodeLimits(fuel, 128, 8192, 32, 64, 256, 4096, 128, 8192, 1024);
            var program = BytecodeLoader.load(classes, "Fixture", limits);
            var decision = BytecodeDporAnalysis.analyze(program);
            assertFalse(decision.admitted());
            assertTrue(
                    decision.reason()
                            .startsWith(fuel == 4096 ? "ANALYSIS_WORK_LIMIT:STACK" : "RESOURCE_BOUND_UNPROVEN"),
                    decision.reason());
            var result = dev.samhb.interleave.InterleaveRunner.builder()
                    .strategy(dev.samhb.interleave.Strategy.DPOR)
                    .build()
                    .runBytecode(program);
            assertEquals("DFS", result.bytecodeIdentity().effectiveStrategy());
            assertEquals(fuel == 16, result.hasIncomplete());
            if (fuel == 16) {
                var trace = result.incompleteTraces().getFirst();
                assertEquals(
                        "INSTRUCTION_FUEL",
                        trace.bytecodeEvidence().terminal().cutoff().reason());
                assertEquals(
                        16,
                        trace.bytecodeEvidence().terminal().cutoff().location().bci());
                BytecodeRuntime.replay(program, trace);
            } else assertFalse(result.completedTraces().isEmpty());
        }
    }

    /** Extracts concrete semantic outcomes without path/count assumptions.
     * @param result exact traversal result
     * @return normalized outcomes */
    private static Set<BytecodeExplorer.Outcome> outcomes(BytecodeExplorer.Result result) {
        var values = new HashSet<BytecodeExplorer.Outcome>();
        result.witnesses().forEach(w -> values.add(w.outcome()));
        return values;
    }
}
