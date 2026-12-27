/**
 * Spec 139 Stage 4a tests for {@code SwitchBootstraps.typeSwitch} (type patterns, guards,
 * {@code case null}, constant String/Integer bootstrap labels, {@code restartIndex} bounds,
 * and fail-closed rejection of sealed switches without explicit default and record deconstruction patterns).
 */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.format.BytecodeProgramLoader;
import java.lang.classfile.*;
import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.constant.ConstantDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeTypeSwitchTest {
    /** Type patterns with null, String, Integer, custom class, and default match the JVM on Java 21 and 26.
     * @param directory compiler/oracle workspace
     * @throws Exception for fixture or JVM failures */
    @Test
    void typePatternsMatchJvmAcrossReleases(@TempDir Path directory) throws Exception {
        for (int release : new int[] {21, 26}) {
            var work = directory.resolve("types" + release);
            var classes = BytecodeFixtures.compile(work, release, """
                class Box { final int v; Box(int v) { this.v = v; } }
                @Model public class Fixture {
                    public int sum;
                    public Fixture() {}
                    static int classify(Object o) {
                        return switch (o) {
                            case null -> 1;
                            case String s -> s.length();
                            case Integer i -> i + 10;
                            case Box b -> b.v;
                            default -> 100;
                        };
                    }
                    @Actor(id = 0) public void actor() {
                        sum = classify(null) + classify("hi") + classify(5) + classify(new Box(7)) + classify(this);
                    }
                }
                """);
            assertEquals(
                    "125",
                    BytecodeFixtures.oracle(
                            work, classes, "Fixture f = new Fixture(); f.actor(); System.out.print(f.sum);"));
            var program = BytecodeProgramLoader.load(classes, "Fixture");
            assertEquals(
                    new BytecodeState.Int(125),
                    BytecodeFixtures.run(program, program.initialState(), 0).fixtureField("sum"));
        }
    }

    /** Guarded patterns exercise non-zero {@code restartIndex} in {@code SwitchBootstraps.typeSwitch}.
     * @param directory compiler/oracle workspace
     * @throws Exception for fixture or JVM failures */
    @Test
    void guardedPatternsExerciseRestartIndex(@TempDir Path directory) throws Exception {
        var work = directory.resolve("guarded");
        var classes = BytecodeFixtures.compile(work, 21, """
            @Model public class Fixture {
                public int result;
                public Fixture() {}
                static int score(Object o) {
                    return switch (o) {
                        case String s when s.length() > 3 -> 10;
                        case String s when s.isEmpty() -> 20;
                        case String s -> 30;
                        default -> 40;
                    };
                }
                @Actor(id = 0) public void actor() {
                    result = score("abcd") + score("") + score("x") + score(this);
                }
            }
            """);
        assertEquals(
                "100",
                BytecodeFixtures.oracle(
                        work, classes, "Fixture f = new Fixture(); f.actor(); System.out.print(f.result);"));
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        assertEquals(
                new BytecodeState.Int(100),
                BytecodeFixtures.run(program, program.initialState(), 0).fixtureField("result"));
    }

    /** Exhaustive switches over sealed subtypes without explicit default emit MatchException and fail closed;
     * adding an explicit default loads and executes normally.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void exhaustiveSealedSwitchRequiresExplicitDefault(@TempDir Path directory) throws Exception {
        var rejected = BytecodeFixtures.compile(directory.resolve("sealedNoDefault"), 21, """
            sealed interface Shape permits Circle, Square {}
            final class Circle implements Shape {}
            final class Square implements Shape {}
            @Model public class Fixture {
                public int area;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    Shape s = new Circle();
                    area = switch (s) {
                        case Circle c -> 1;
                        case Square q -> 2;
                    };
                }
            }
            """);
        assertEquals(
                "UNSUPPORTED",
                assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(rejected, "Fixture"))
                        .category);

        var accepted = BytecodeFixtures.compile(directory.resolve("sealedWithDefault"), 21, """
            sealed interface Shape permits Circle, Square {}
            final class Circle implements Shape {}
            final class Square implements Shape {}
            @Model public class Fixture {
                public int area;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    Shape s = new Circle();
                    area = switch (s) {
                        case Circle c -> 1;
                        case Square q -> 2;
                        default -> 0;
                    };
                }
            }
            """);
        var program = BytecodeProgramLoader.load(accepted, "Fixture");
        assertEquals(
                new BytecodeState.Int(1),
                BytecodeFixtures.run(program, program.initialState(), 0).fixtureField("area"));
    }

    /** Record deconstruction patterns emit {@code MatchException} + {@code Throwable.toString()} and fail closed.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void recordDeconstructionPatternRemainsRejectedFailClosed(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("recordPattern"), 21, """
            record Pair(int a, int b) {}
            @Model public class Fixture {
                public int result;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    Object o = new Pair(3, 9);
                    result = switch (o) {
                        case Pair(int a, int b) -> a + b;
                        default -> -1;
                    };
                }
            }
            """);
        var failure = assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(classes, "Fixture"));
        assertEquals("UNSUPPORTED", failure.category);
    }

    /** Constant String and boxed Integer case labels inside type switches match the JVM.
     * @param directory compiler/oracle workspace
     * @throws Exception for fixture or JVM failures */
    @Test
    void constantStringAndIntegerLabelsMatchJvm(@TempDir Path directory) throws Exception {
        var work = directory.resolve("constants");
        var classes = BytecodeFixtures.compile(work, 21, """
            @Model public class Fixture {
                public int result;
                public Fixture() {}
                static int label(Object o) {
                    return switch (o) {
                        case String s when s.length() == 3 -> 1;
                        case Integer i when i == 42 -> 2;
                        case String s -> 3;
                        default -> 4;
                    };
                }
                @Actor(id = 0) public void actor() {
                    result = label("abc") + label(42) + label("z") + label(7);
                }
            }
            """);
        assertEquals(
                "10",
                BytecodeFixtures.oracle(
                        work, classes, "Fixture f = new Fixture(); f.actor(); System.out.print(f.result);"));
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        assertEquals(
                new BytecodeState.Int(10),
                BytecodeFixtures.run(program, program.initialState(), 0).fixtureField("result"));
    }

    /** Pure {@code typeSwitch} is allowed inside {@code @Check} methods without purity rejection.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void typeSwitchAllowedInCheck(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("check"), 21, """
            @Model public class Fixture {
                public Object value = "ok";
                public Fixture() {}
                @Actor(id = 0) public void actor() {}
                @Check public boolean valid() {
                    return switch (value) {
                        case String s -> s.length() == 2;
                        default -> false;
                    };
                }
            }
            """);
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var result = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED).explore(100);
        assertTrue(result.traversalComplete());
        assertFalse(result.witnesses().isEmpty());
        for (var witness : result.witnesses()) {
            assertEquals(BytecodeExplorer.Kind.COMPLETED, witness.outcome().kind());
            assertNull(witness.outcome().fault());
        }
    }

    /** Actual String and Integer constant bootstrap labels match String, Number, and Character targets
     * via intValue() semantics, and match the JVM oracle.
     * @param directory compiler/oracle workspace
     * @throws Exception for fixture or JVM failures */
    @Test
    void actualStringAndIntegerBootstrapLabelsMatchJvm(@TempDir Path directory) throws Exception {
        var work = directory.resolve("constBootstrap");
        var classes = BytecodeFixtures.compile(work, 21, """
            @Model public class Fixture {
                public int sMatch, sMiss, iMatch, lMatch, fMatch, dMatch, lMiss;
                public Fixture() {}
                static int matchString(Object o) {
                    return switch (o) {
                        case String s -> 1;
                        case Integer i -> 2;
                        default -> 0;
                    };
                }
                static int matchInt(Object o) {
                    return switch (o) {
                        case Integer i -> 1;
                        default -> 0;
                    };
                }
                @Actor(id = 0) public void actor() {
                    sMatch = matchString("hello");
                    sMiss = matchString("world");
                    iMatch = matchInt(42);
                    lMatch = matchInt(42L);
                    fMatch = matchInt(42.75f);
                    dMatch = matchInt(42.75d);
                    lMiss = matchInt(43L);
                }
            }
            """);
        rewriteTypeSwitchLabels(classes.resolve("Fixture.class"), "matchString", List.of("other", "hello"));
        rewriteTypeSwitchLabels(classes.resolve("Fixture.class"), "matchInt", List.of(42));
        // matchString returns raw typeSwitch index: "hello" -> 1, "world" -> 2 (default)
        // matchInt returns raw typeSwitch index: 42/42L/42.75f/42.75d -> 0, 43L -> 1 (default)
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var state = BytecodeFixtures.run(program, program.initialState(), 0);
        assertEquals(new BytecodeState.Int(1), state.fixtureField("sMatch"));
        assertEquals(new BytecodeState.Int(2), state.fixtureField("sMiss"));
        assertEquals(new BytecodeState.Int(0), state.fixtureField("iMatch"));
        assertEquals(new BytecodeState.Int(0), state.fixtureField("lMatch"));
        assertEquals(new BytecodeState.Int(0), state.fixtureField("fMatch"));
        assertEquals(new BytecodeState.Int(0), state.fixtureField("dMatch"));
        assertEquals(new BytecodeState.Int(1), state.fixtureField("lMiss"));
        assertEquals(
                "1,2,0,0,0,0,1",
                BytecodeFixtures.oracle(
                        work,
                        classes,
                        "Fixture f = new Fixture(); f.actor(); System.out.print(f.sMatch + \",\" + f.sMiss + \",\""
                                + " + f.iMatch + \",\" + f.lMatch + \",\" + f.fMatch + \",\" + f.dMatch + \",\""
                                + " + f.lMiss);"));
    }

    /** Null selector validates restartIndex bounds before returning -1.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void nullTargetValidatesRestartIndexBounds(@TempDir Path directory) throws Exception {
        for (int index : new int[] {-1, 2, 0}) {
            var classes = BytecodeFixtures.compile(directory.resolve("nullBounds" + index), 21, """
                @Model public class Fixture {
                    public int result;
                    public boolean threw;
                    public Fixture() {}
                    @Actor(id = 0) public void actor() {
                        Object o = null;
                        try {
                            result = switch (o) {
                                case String s -> 1;
                                case null -> -1;
                                default -> 2;
                            };
                        } catch (IndexOutOfBoundsException ex) {
                            threw = true;
                        }
                    }
                }
                """);
            if (index != 0) {
                rewriteRestartIndex(classes.resolve("Fixture.class"), index);
            }
            var program = BytecodeProgramLoader.load(classes, "Fixture");
            var state = BytecodeFixtures.run(program, program.initialState(), 0);
            if (index == 0) {
                assertEquals(new BytecodeState.Int(-1), state.fixtureField("result"));
                assertEquals(new BytecodeState.Int(0), state.fixtureField("threw"));
            } else {
                assertEquals(new BytecodeState.Int(1), state.fixtureField("threw"));
            }
        }
    }

    /** Rewrites one method to invoke typeSwitch with exact constant bootstrap labels and return the raw index. */
    private static void rewriteTypeSwitchLabels(Path classFile, String methodName, List<ConstantDesc> labels)
            throws Exception {
        var parser = ClassFile.of();
        var model = parser.parse(Files.readAllBytes(classFile));
        InvokeDynamicInstruction[] found = new InvokeDynamicInstruction[1];
        for (var method : model.methods()) {
            if (method.methodName().equalsString(methodName) && method.code().isPresent()) {
                for (var element : method.code().get()) {
                    if (element instanceof InvokeDynamicInstruction invoke
                            && invoke.bootstrapMethod().methodName().equals("typeSwitch")) {
                        found[0] = invoke;
                    }
                }
            }
        }
        assertNotNull(found[0], "Missing typeSwitch in " + methodName);
        var bsm = java.lang.constant.DynamicCallSiteDesc.of(
                found[0].bootstrapMethod(),
                found[0].name().stringValue(),
                found[0].typeSymbol(),
                labels.toArray(ConstantDesc[]::new));
        byte[] updated = parser.transformClass(
                model,
                ClassTransform.transformingMethods(
                        m -> m.methodName().equalsString(methodName), (methodBuilder, methodElement) -> {
                            if (methodElement instanceof CodeModel) {
                                methodBuilder.withCode(code -> {
                                    code.aload(0);
                                    code.iconst_0();
                                    code.invokedynamic(bsm);
                                    code.ireturn();
                                });
                            } else {
                                methodBuilder.with(methodElement);
                            }
                        }));
        Files.write(classFile, updated);
    }

    /** Replaces the constant restartIndex pushed immediately before typeSwitch in actor(). */
    private static void rewriteRestartIndex(Path classFile, int restartIndex) throws Exception {
        var parser = ClassFile.of();
        byte[] updated = parser.transformClass(
                parser.parse(Files.readAllBytes(classFile)),
                ClassTransform.transformingMethodBodies(
                        m -> m.methodName().equalsString("actor"), (builder, element) -> {
                            if (element instanceof InvokeDynamicInstruction invoke
                                    && invoke.bootstrapMethod().methodName().equals("typeSwitch")) {
                                builder.pop();
                                builder.loadConstant(restartIndex);
                                builder.with(invoke);
                            } else {
                                builder.with(element);
                            }
                        }));
        Files.write(classFile, updated);
    }
}
