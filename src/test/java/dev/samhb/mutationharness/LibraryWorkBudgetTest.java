/** Child-JVM preservation and real mutant-shape checks for library logical-work instrumentation. */
package dev.samhb.mutationharness;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.classfile.*;
import java.lang.classfile.instruction.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LibraryWorkBudgetTest {
    /** Child compiler and replacement workspace. */
    @TempDir
    Path directory;

    /** Unmodified synthetic checker contracts give identical results with and without the agent.
     * @throws Exception for fixture failures */
    @Test
    void preservesFiniteLibraryWork() throws Exception {
        var classes = compile();
        for (String mode : List.of(
                "outer-facts-inputs",
                "outer-facts-returns",
                "outer-facts-fields",
                "outer-facts-elements",
                "outer-facts-escaped",
                "outer-facts-writers",
                "outer-facts-clones",
                "outer-facts-stable",
                "merge",
                "builder",
                "builder-zero")) {
            assertEquals("NORMAL", run(classes, false, mode));
            assertEquals("NORMAL", run(classes, true, mode));
        }
    }

    /** A removed summary write cannot leave changed=true forever without an assertion.
     * @throws Exception for fixture failures */
    @Test
    void detectsNonprogressingOuterPass() throws Exception {
        var classes = compile();
        var file = ClassFile.of();
        var target = classes.resolve("dev/samhb/interleave/bytecode/BytecodeLibraryAnalysis.class");
        int[] changes = {0};
        boolean[] field = {false};
        Files.write(
                target,
                file.transformClass(
                        file.parse(Files.readAllBytes(target)),
                        ClassTransform.transformingMethodBodies(
                                method -> method.methodName().equalsString("grow"), (code, item) -> {
                                    if (item instanceof FieldInstruction access)
                                        field[0] = access.name().equalsString("fields");
                                    if (field[0]
                                            && item instanceof InvokeInstruction call
                                            && call.name().equalsString("put")) {
                                        code.pop2().pop().aconst_null();
                                        changes[0]++;
                                        field[0] = false;
                                    } else code.with(item);
                                })));
        assertEquals(1, changes[0]);
        assertEquals("LOGICAL_ASSERTION", run(classes, true, "outer-bound"));
    }

    /** A negated fixed-point condition cannot repeat a stable pass without an assertion.
     * @throws Exception for fixture failures */
    @Test
    void detectsNegatedStablePassBackedge() throws Exception {
        var classes = compile();
        var file = ClassFile.of();
        var target = classes.resolve("dev/samhb/interleave/bytecode/BytecodeLibraryAnalysis.class");
        int[] changes = {0};
        boolean[] convergence = {false};
        Files.write(
                target,
                file.transformClass(
                        file.parse(Files.readAllBytes(target)),
                        ClassTransform.transformingMethodBodies(
                                method -> method.methodName().equalsString("validate"), (code, item) -> {
                                    if (item instanceof FieldInstruction field
                                            && field.opcode() == Opcode.GETFIELD
                                            && field.name().equalsString("changed")) convergence[0] = true;
                                    if (convergence[0] && item instanceof BranchInstruction branch) {
                                        assertEquals(Opcode.IFNE, branch.opcode());
                                        code.branch(Opcode.IFEQ, branch.target());
                                        changes[0]++;
                                        convergence[0] = false;
                                    } else code.with(item);
                                })));
        assertEquals(1, changes[0]);
        assertEquals("LOGICAL_ASSERTION", run(classes, true, "outer-stable-bound"));
    }

    /** A queue entry requires new frame facts even if its original equality guard is corrupted.
     * @throws Exception for fixture failures */
    @Test
    void detectsRedundantFrameRequeue() throws Exception {
        var classes = compile();
        var file = ClassFile.of();
        var target = classes.resolve("dev/samhb/interleave/bytecode/BytecodeLibraryAnalysis.class");
        int[] changes = {0};
        Files.write(
                target,
                file.transformClass(
                        file.parse(Files.readAllBytes(target)),
                        ClassTransform.transformingMethodBodies(
                                method -> method.methodName().equalsString("merge"), (code, item) -> {
                                    if (item instanceof InvokeInstruction call
                                            && call.name().equalsString("equals")) {
                                        code.pop2().iconst_0();
                                        changes[0]++;
                                    } else code.with(item);
                                })));
        assertEquals(1, changes[0]);
        assertEquals("LOGICAL_ASSERTION", run(classes, true, "merge-bound"));
    }

    /** A reversed payload index fails before growing an unbounded field map.
     * @throws Exception for fixture failures */
    @Test
    void detectsReversedBuilderIncrement() throws Exception {
        var classes = compile();
        var file = ClassFile.of();
        var target = classes.resolve("dev/samhb/interleave/bytecode/BytecodeBuilders.class");
        int[] changes = {0};
        Files.write(
                target,
                file.transformClass(
                        file.parse(Files.readAllBytes(target)),
                        ClassTransform.transformingMethodBodies(
                                method -> method.methodName().equalsString("execute"), (code, item) -> {
                                    if (changes[0] == 0 && item instanceof IncrementInstruction increment) {
                                        code.iinc(increment.slot(), -1);
                                        changes[0]++;
                                    } else code.with(item);
                                })));
        assertEquals(1, changes[0]);
        assertEquals("LOGICAL_ASSERTION", run(classes, true, "builder-bound"));
    }

    /** A reversed empty-capacity loop guard must assert rather than exhaust heap storage.
     * @throws Exception for fixture failures */
    @Test
    void detectsReversedBuilderCondition() throws Exception {
        var classes = compile();
        var file = ClassFile.of();
        var target = classes.resolve("dev/samhb/interleave/bytecode/BytecodeBuilders.class");
        int[] changes = {0};
        Files.write(
                target,
                file.transformClass(
                        file.parse(Files.readAllBytes(target)),
                        ClassTransform.transformingMethodBodies(
                                method -> method.methodName().equalsString("execute"), (code, item) -> {
                                    if (changes[0] == 0
                                            && item instanceof BranchInstruction branch
                                            && branch.opcode() == Opcode.IF_ICMPGE) {
                                        code.branch(Opcode.IF_ICMPLT, branch.target());
                                        changes[0]++;
                                    } else code.with(item);
                                })));
        assertEquals(1, changes[0]);
        assertEquals("LOGICAL_ASSERTION", run(classes, true, "builder-zero-bound"));
    }

    /** Missing owned bindings reject; one removed write is tolerated only for a PIT redefinition.
     * @throws Exception for fixture failures */
    @Test
    void rejectsShapeDriftAndAllowsSingleRemovedCheckpoint() throws Exception {
        var classes = compile();
        var file = ClassFile.of();
        var target = classes.resolve("dev/samhb/interleave/bytecode/BytecodeBuilders.class");
        var original = file.parse(Files.readAllBytes(target));
        var missing = file.transformClass(original, (out, item) -> {
            if (!(item instanceof MethodModel method) || !method.methodName().equalsString("execute")) out.with(item);
        });
        assertThrows(
                IllegalArgumentException.class,
                () -> LibraryWorkBudget.instrument(missing, false, getClass().getClassLoader()));
        int[] changes = {0};
        var removed = file.transformClass(
                original,
                ClassTransform.transformingMethodBodies(
                        method -> method.methodName().equalsString("execute"), (code, item) -> {
                            if (changes[0] == 0
                                    && item instanceof InvokeInstruction call
                                    && call.owner().asInternalName().equals("java/util/NavigableMap")
                                    && call.name().equalsString("put")) {
                                code.pop2().pop().aconst_null();
                                changes[0]++;
                            } else code.with(item);
                        }));
        assertEquals(1, changes[0]);
        assertThrows(
                IllegalArgumentException.class,
                () -> LibraryWorkBudget.instrument(removed, false, getClass().getClassLoader()));
        assertDoesNotThrow(
                () -> LibraryWorkBudget.instrument(removed, true, getClass().getClassLoader()));
    }

    /** Compiles trusted host-checker shapes outside the production and library artifacts.
     * @return child class directory
     * @throws Exception for fixture failures */
    private Path compile() throws Exception {
        var classes = Files.createTempDirectory(directory, "classes");
        var source = classes.resolve("LibraryCheckers.java");
        try (var input = getClass().getResourceAsStream("/mutation/library/LibraryCheckers.java")) {
            Files.write(source, Objects.requireNonNull(input).readAllBytes());
        }
        assertEquals(
                0,
                ToolProvider.getSystemJavaCompiler()
                        .run(
                                null,
                                null,
                                null,
                                "--release",
                                "26",
                                "-cp",
                                System.getProperty("interleave.testRuntimeClasspath"),
                                "-d",
                                classes.toString(),
                                source.toString()));
        return classes;
    }

    /** Reaps each child; the watchdog is safety only, never accepted as a logical detection.
     * @param classes child checker definitions
     * @param agent whether to attach the established mutation agent
     * @param mode normal or exact-assertion expectation
     * @return successful output
     * @throws Exception for fixture failures */
    private String run(Path classes, boolean agent, String mode) throws Exception {
        var command = new ArrayList<String>();
        command.add(Path.of(System.getProperty("java.home"), "bin/java").toString());
        if (agent) command.add("-javaagent:" + System.getProperty("interleave.mutationHarnessJar"));
        command.addAll(List.of(
                "-Xmx128m",
                "-cp",
                classes + java.io.File.pathSeparator + System.getProperty("interleave.testRuntimeClasspath"),
                "dev.samhb.interleave.bytecode.LibraryCheckers",
                mode));
        var output = Files.createTempFile(directory, "child", ".log");
        var child = new ProcessBuilder(command)
                .redirectErrorStream(true)
                .redirectOutput(output.toFile())
                .start();
        try {
            assertTrue(child.waitFor(15, TimeUnit.SECONDS), "Logical assertion did not stop checker loop");
            String text = Files.readString(output);
            assertEquals(0, child.exitValue(), text);
            return text.strip();
        } finally {
            if (child.isAlive()) {
                child.destroyForcibly();
                assertTrue(child.waitFor(5, TimeUnit.SECONDS));
            }
        }
    }
}
