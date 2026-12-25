/** Exact argument-counter mutation and shape checks for the PIT-only CLI work guard. */
package dev.samhb.mutationharness;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.classfile.*;
import java.lang.classfile.instruction.IncrementInstruction;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CliWorkBudgetTest {
    /** Real CLI class replaced at the start of each isolated child classpath. */
    private static final String TARGET = "dev/samhb/interleave/cli/Main.class";
    /** Temporary definitions and transcripts. */
    @TempDir
    Path directory;

    /** Normal validation remains identical with and without the agent.
     * @throws Exception if the child cannot be prepared or reaped */
    @Test
    void preservesControlledFailure() throws Exception {
        assertTrue(run(null, false).endsWith("CONTROLLED_FAILURE" + System.lineSeparator()));
        assertTrue(run(null, true).endsWith("CONTROLLED_FAILURE" + System.lineSeparator()));
    }

    /** Terminal unknown-name diagnostics retain their final argument read under the agent.
     * @throws Exception if the child cannot be prepared or reaped */
    @Test
    void preservesUnknownNameDiagnostic() throws Exception {
        assertTrue(run(null, false, "unknown").endsWith("UNKNOWN_NAME" + System.lineSeparator()));
        assertTrue(run(null, true, "unknown").endsWith("UNKNOWN_NAME" + System.lineSeparator()));
    }

    /** The exact reversed max-preemptions increment must fail the finite-input assertion.
     * @throws Exception if production bytes or the child cannot be read */
    @Test
    void catchesReversedArgumentIncrement() throws Exception {
        var file = ClassFile.of();
        int[] increments = {0};
        byte[] mutant = file.transformClass(
                file.parse(bytes()),
                ClassTransform.transformingMethodBodies(
                        method -> method.methodName().equalsString("run"), (code, element) -> {
                            if (element instanceof IncrementInstruction increment
                                    && increment.constant() == 2
                                    && ++increments[0] == 4) code.iinc(increment.slot(), -2);
                            else code.with(element);
                        }));
        assertEquals(7, increments[0]);
        assertEquals(List.of(), file.verify(mutant));
        assertEquals(
                List.of(),
                file.verify(CliWorkBudget.instrument(mutant, getClass().getClassLoader())));
        assertTrue(run(mutant, true).endsWith("BOUND_EXCEEDED" + System.lineSeparator()));
    }

    /** A missing argument-read checkpoint must reject instrumentation instead of silently drifting.
     * @throws Exception if actual class bytes cannot be read */
    @Test
    void rejectsCheckpointDrift() throws Exception {
        var file = ClassFile.of();
        int[] removed = {0};
        byte[] drift = file.transformClass(
                file.parse(bytes()),
                ClassTransform.transformingMethodBodies(
                        method -> method.methodName().equalsString("run"), (code, element) -> {
                            if (element instanceof Instruction instruction
                                    && instruction.opcode() == Opcode.AALOAD
                                    && removed[0]++ == 0) code.pop2().aconst_null();
                            else code.with(element);
                        }));
        assertThrows(
                IllegalArgumentException.class,
                () -> CliWorkBudget.instrument(drift, getClass().getClassLoader()));
    }

    /** Reads actual CLI bytecode rather than a copied parser fixture.
     * @return compiled CLI definition
     * @throws Exception if its resource cannot be read */
    private static byte[] bytes() throws Exception {
        try (var input = CliWorkBudgetTest.class.getClassLoader().getResourceAsStream(TARGET)) {
            assertNotNull(input);
            return input.readAllBytes();
        }
    }

    /** Launches a narrow child probe and always reaps it; the watchdog cannot earn application kills.
     * @param replacement optional mutated CLI bytes
     * @param agent whether to attach the PIT-only agent
     * @param arguments optional probe mode
     * @return complete successful child transcript
     * @throws Exception if process or filesystem operations fail */
    private String run(byte[] replacement, boolean agent, String... arguments) throws Exception {
        Path classes = Files.createTempDirectory(directory, "classes");
        if (replacement != null) {
            Path target = classes.resolve(TARGET);
            Files.createDirectories(target.getParent());
            Files.write(target, replacement);
        }
        var command = new ArrayList<String>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        if (agent) command.add("-javaagent:" + System.getProperty("interleave.mutationHarnessJar"));
        command.add("-cp");
        command.add(classes + java.io.File.pathSeparator + System.getProperty("interleave.testRuntimeClasspath"));
        command.add(CliWorkProbe.class.getName());
        command.addAll(List.of(arguments));
        Path output = Files.createTempFile(directory, "cli", ".log");
        Process child = new ProcessBuilder(command)
                .redirectErrorStream(true)
                .redirectOutput(output.toFile())
                .start();
        try {
            assertTrue(child.waitFor(15, TimeUnit.SECONDS), "CLI probe did not terminate");
            String text = Files.readString(output);
            assertEquals(0, child.exitValue(), text);
            return text;
        } finally {
            if (child.isAlive()) {
                child.destroyForcibly();
                assertTrue(child.waitFor(5, TimeUnit.SECONDS), "CLI probe could not be reaped");
            }
        }
    }
}
