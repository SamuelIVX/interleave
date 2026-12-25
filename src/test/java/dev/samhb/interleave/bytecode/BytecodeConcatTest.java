/** Bootstrap validation and omitted-concat resource behavior through real class files. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.bytecode.BytecodeState.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.InterleaveRunner;
import dev.samhb.interleave.TraceRecord;
import dev.samhb.interleave.format.BytecodeProgramLoader;
import dev.samhb.interleave.search.TraceReplayer;
import java.lang.classfile.*;
import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.constant.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeConcatTest {
    /** Null String operands and every allowed constant family retain deterministic UTF-16 text.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void nullOperandsAndRecipeConstantsMatchJvm(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {public String value;public Fixture(){}
              static String join(String a,String b){return a+b;}
              @Actor(id=0)public void actor(){value=join(null,"b");}}
            """);
        transform(
                classes,
                (code, invoke) -> code.invokedynamic(DynamicCallSiteDesc.of(
                        invoke.bootstrapMethod(),
                        invoke.name().stringValue(),
                        invoke.typeSymbol(),
                        "[\u0001:\u0002\u0002\u0002\u0002\u0002:\u0001]",
                        "X",
                        7,
                        -8L,
                        1.5f,
                        -0.0d)));
        assertEquals(
                "[null:X7-81.5-0.0:b]",
                BytecodeFixtures.oracle(
                        directory, classes, "Fixture f=new Fixture();f.actor();System.out.print(f.value);"));
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var state = BytecodeFixtures.run(program, program.initialState(), 0);
        assertEquals("[null:X7-81.5-0.0:b]", BytecodeStrings.text(state, (Ref) state.fixtureField("value")));
        var result = InterleaveRunner.builder().build().runBytecode(program);
        assertTrue(result.completedTraces().getFirst().bytecodeEvidence().transitions().stream()
                .flatMap(t -> t.operations().stream())
                .anyMatch(op -> "INVOKEDYNAMIC".equals(op.opcode())));
        Files.createDirectories(Path.of("build"));
        Files.writeString(
                dev.samhb.interleave.TestArtifacts.path("build/bytecode-library-concat.json"), result.toJson());
    }

    /** Unsupported Object conversion and bootstrap constants reject at the actual concat callsite.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void callbackOperandsAndUnsupportedConstantsReject(@TempDir Path directory) throws Exception {
        for (String variant : List.of("object", "empty", "class-constant")) {
            var classes = BytecodeFixtures.compile(directory.resolve(variant), 26, """
                @Model public class Fixture {public Fixture(){}static String join(String a,String b){return a+b;}
                  @Actor(id=0)public void actor(){join("a","b");}}
                """);
            transform(classes, (code, invoke) -> {
                var type = variant.equals("object")
                        ? invoke.typeSymbol().changeParameterType(0, ConstantDescs.CD_Object)
                        : invoke.typeSymbol();
                ConstantDesc[] constants = switch (variant) {
                    case "empty" -> new ConstantDesc[0];
                    case "class-constant" -> new ConstantDesc[] {"\u0001\u0001\u0002", ConstantDescs.CD_Object};
                    default -> new ConstantDesc[] {"\u0001\u0001"};
                };
                code.invokedynamic(DynamicCallSiteDesc.of(
                        invoke.bootstrapMethod(), invoke.name().stringValue(), type, constants));
            });
            var failure =
                    assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(classes, "Fixture"));
            assertEquals("UNSUPPORTED", failure.category);
            assertNotNull(failure.location);
        }
    }
    /** Repeated recipe constants can exceed int work without materializing the result.
     * 40,000 copies of65,000 units plus two one-unit arguments =2,600,000,002 units;
     * invoke1 and two conversions add3, giving2,600,000,005 fuel.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void hugeOmittedConcatPreservesExactWorkAndReplay(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {public String value;public Fixture(){}
              static String join(String a,String b){return a+b;}
              @Actor(id=0)public void actor(){value=join("a","b");}}
            """);
        transform(classes, (code, invoke) -> {
            var constants = new ConstantDesc[40001];
            constants[0] = "\u0001\u0001" + "\u0002".repeat(40000);
            Arrays.fill(constants, 1, constants.length, "x".repeat(65000));
            code.invokedynamic(DynamicCallSiteDesc.of(
                    invoke.bootstrapMethod(), invoke.name().stringValue(), invoke.typeSymbol(), constants));
        });
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var state = atConcat(program);
        byte[] before = state.canonicalBytes();
        assertTrue(OpcodeExecutor.probe(program, state, 0).exhausted());
        assertArrayEquals(before, state.canonicalBytes());
        var stopped = OpcodeExecutor.step(program, state, 0).state();
        assertEquals(2600000005L, stopped.executions.get(0).cutoff.required());
        assertEquals(state.executions.get(0).instructions, stopped.executions.get(0).instructions);
        assertEquals(
                state.executions.get(0).frames.getLast().stack,
                stopped.executions.get(0).frames.getLast().stack);
        assertEquals(0, stopped.executions.get(0).allocations);
        assertEquals(0, stopped.executions.get(0).nextSequence);
        var result = InterleaveRunner.builder().build().runBytecode(program);
        var trace = result.incompleteTraces().getFirst();
        assertEquals(2600000005L, trace.bytecodeEvidence().terminal().cutoff().required());
        assertEquals(
                trace.states(),
                new TraceReplayer()
                        .replayBytecode(program, TraceRecord.fromJson(trace.toJson()))
                        .states());
        Files.createDirectories(Path.of("build"));
        Files.writeString(
                dev.samhb.interleave.TestArtifacts.path("build/bytecode-library-large-cutoff.json"), result.toJson());
    }

    /** A normal concat charges exact result units and conversions, with no short-call effects.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void concatExactFuelAndOneShort(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {public String value;public Fixture(){}
              static String join(int number,String text){return "["+number+":"+text+"]";}
              @Actor(id=0)public void actor(){value=join(12,"ab");}}
            """);
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var state = atConcat(program);
        // "[12:ab]" is7 UTF-16 units; two operands plus invoke make10 fuel.
        state.executions.get(0).instructions = 246;
        var exact = OpcodeExecutor.step(program, state, 0).state();
        assertEquals(256, exact.executions.get(0).instructions);
        assertEquals("[12:ab]", BytecodeStrings.text(exact, (Ref)
                exact.executions.get(0).frames.getLast().stack.getLast()));
        assertEquals(9, exact.executions.get(0).cells);
        assertEquals(1, exact.executions.get(0).allocations);
        state.executions.get(0).instructions = 247;
        var shortCall = OpcodeExecutor.step(program, state, 0).state();
        assertEquals(10, shortCall.executions.get(0).cutoff.required());
        assertEquals(9, shortCall.executions.get(0).cutoff.remaining());
        assertEquals(247, shortCall.executions.get(0).instructions);
        assertEquals(0, shortCall.executions.get(0).allocations);
    }

    /** The trusted bootstrap counts category-two slots and validates recipe arity before setup.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void slotAndRecipeValidation(@TempDir Path directory) throws Exception {
        String parameters = java.util.stream.IntStream.range(0, 100)
                .mapToObj(i -> "long a" + i)
                .collect(java.util.stream.Collectors.joining(","));
        String expression = "\"\"+"
                + java.util.stream.IntStream.range(0, 100)
                        .mapToObj(i -> "a" + i)
                        .collect(java.util.stream.Collectors.joining("+"));
        var classes = BytecodeFixtures.compile(
                directory,
                26,
                "@Model public class Fixture {public Fixture(){}static String join(" + parameters + "){return "
                        + expression + ";}@Actor(id=0)public void actor(){join(" + "0L,".repeat(99) + "0L);}}");
        for (int operands : new int[] {100, 101}) {
            transform(classes, (code, invoke) -> {
                // javac can split near its slot limit. Replace each site with exactly100 longs,
                // then one extra long for the rejected201+ slot case.
                for (int i = 0; i < invoke.typeSymbol().parameterCount(); i++) {
                    String descriptor = invoke.typeSymbol()
                            .parameterType(invoke.typeSymbol().parameterCount() - 1 - i)
                            .descriptorString();
                    if (descriptor.equals("J") || descriptor.equals("D")) code.pop2();
                    else code.pop();
                }
                for (int i = 0; i < operands; i++) code.lconst_0();
                var type = MethodTypeDesc.ofDescriptor("(" + "J".repeat(operands) + ")Ljava/lang/String;");
                code.invokedynamic(DynamicCallSiteDesc.of(
                        invoke.bootstrapMethod(), invoke.name().stringValue(), type, "\u0001".repeat(operands)));
            });
            if (operands == 100) {
                assertNotNull(BytecodeProgramLoader.load(classes, "Fixture"));
                assertEquals(
                        "ok",
                        BytecodeFixtures.oracle(
                                directory.resolve("oracle100"),
                                classes,
                                "Fixture f=new Fixture();f.actor();System.out.print(\"ok\");"));
            } else
                assertTrue(
                        assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(classes, "Fixture"))
                                .getMessage()
                                .contains("200 parameter slots"));
        }
        var malformed = BytecodeFixtures.compile(
                directory.resolve("recipe"),
                26,
                "@Model public class Fixture {public Fixture(){}@Actor(id=0)public void actor(){String a=\"x\";String b=a+a;}}");
        transform(
                malformed,
                (code, invoke) -> code.invokedynamic(DynamicCallSiteDesc.of(
                        invoke.bootstrapMethod(), invoke.name().stringValue(), invoke.typeSymbol(), "\u0001")));
        assertEquals(
                "MALFORMED",
                assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(malformed, "Fixture"))
                        .category);
    }

    /** Advances through the approved instruction-level executor seam to the actual concat BCI.
     * @param program admitted fixture
     * @return committed state with invoke operands intact */
    private static BytecodeState atConcat(BytecodeProgram program) {
        var state = program.initialState();
        for (int steps = 0; steps < 100; steps++) {
            var frame = state.executions.get(0).frames.getLast();
            if (frame.method.ops.get(frame.bci).instruction() instanceof InvokeDynamicInstruction) return state;
            state = OpcodeExecutor.step(program, state, 0).state();
        }
        throw new AssertionError("Concat not reached");
    }

    /** Rewrites dynamic metadata without loading the target into the host VM.
     * @param classes fixture class directory
     * @param replacement exact call-site transformation
     * @throws Exception for file or class-file errors */
    private static void transform(
            Path classes, java.util.function.BiConsumer<CodeBuilder, InvokeDynamicInstruction> replacement)
            throws Exception {
        var parser = ClassFile.of();
        var file = classes.resolve("Fixture.class");
        Files.write(
                file,
                parser.transformClass(
                        parser.parse(Files.readAllBytes(file)),
                        ClassTransform.transformingMethodBodies((code, item) -> {
                            if (item instanceof InvokeDynamicInstruction invoke) replacement.accept(code, invoke);
                            else code.with(item);
                        })));
    }
}
