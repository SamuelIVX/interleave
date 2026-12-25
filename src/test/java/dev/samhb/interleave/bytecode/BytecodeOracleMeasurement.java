/** Opt-in paired oracle measurements and real-suite eligibility audit; no ordinary test benchmark. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.*;
import java.util.*;

/** Fresh-process experiment driver; every measured request still launches its own oracle JVM. */
final class BytecodeOracleMeasurement {
    /** Prevents construction of this opt-in entry point. */
    private BytecodeOracleMeasurement() {}
    /** One independently specified input/outcome.
     * @param classes fixed target bytes
     * @param statement oracle body
     * @param expected literal independent outcome */
    private record Input(Path classes, String statement, String expected) {}
    /** One arm's wall time and real work, excluding process launch of the measurement driver.
     * @param elapsed measured workload nanoseconds
     * @param launches actual child starts
     * @param processNanos inclusive process work, not child CPU time
     * @param stats owned compiler observations */
    private record Sample(long elapsed, long launches, long processNanos, BytecodeOracleCompiler.Stats stats) {}

    /** Runs one fresh fork or the real-suite audit. Directory must be new to preserve evidence.
     * @param args fork id (or audit), output directory
     * @throws Exception for input/compiler/JVM/measurement failures */
    public static void main(String[] args) throws Exception {
        assertEquals(2, args.length);
        Path root = Path.of(args[1]);
        assertFalse(Files.exists(root));
        Files.createDirectories(root);
        if (args[0].equals("audit")) {
            audit(root);
            return;
        }
        var inputs = inputs(root.resolve("targets"));
        Files.writeString(
                root.resolve("conditions.txt"),
                "java=" + System.getProperty("java.runtime.version") + "\nvm=" + System.getProperty("java.vm.name")
                        + "\nos="
                        + System.getProperty("os.name") + "/" + System.getProperty("os.arch") + "\nargs="
                        + java.lang.management.ManagementFactory.getRuntimeMXBean()
                                .getInputArguments()
                        + "\nMain candidate code in both arms; zero retention skips target fingerprinting. Four inputs, three repetitions per warm arm. One disabled four-input warmup outside timing.\n");
        sample(root.resolve("warmup"), inputs, false, 1);
        var rows = new ArrayList<String>();
        rows.add(
                "fork,pair,workload,enabled,elapsedNanos,launches,processNanos,compilerCalls,hits,entries,payloadBytes,compileNanos,inspectionNanos,materializeNanos");
        for (int pair = 0; pair < 3; pair++) {
            for (boolean enabled : pair % 2 == 0 ? new boolean[] {false, true} : new boolean[] {true, false}) {
                var result = sample(root.resolve("pair" + pair + "-" + enabled), inputs, enabled, 3);
                assertEquals(12, result.launches);
                assertEquals(enabled ? 4 : 12, result.stats.compilerCalls());
                assertEquals(enabled ? 8 : 0, result.stats.hits());
                rows.add(row(args[0], pair, "repeated", enabled, result));
            }
        }
        for (boolean enabled : new boolean[] {true, false}) {
            var result = sample(root.resolve("cold-" + enabled), inputs, enabled, 1);
            assertEquals(4, result.launches);
            assertEquals(4, result.stats.compilerCalls());
            assertEquals(0, result.stats.hits());
            rows.add(row(args[0], 0, "unique", enabled, result));
        }
        Files.write(root.resolve("samples.csv"), rows);
    }

    /** Constructs fixed literal-output targets before timing, exercising multiple class versions.
     * @param root target workspaces
     * @return four distinct byte/source inputs
     * @throws Exception for compilation failures */
    private static List<Input> inputs(Path root) throws Exception {
        var bodies = List.of(
                "public static final int VALUE=7;",
                "static class Inner {int value=11;}public static int value(){return new Inner().value;}",
                "public static long value(){return Long.MIN_VALUE;}",
                "public static final String VALUE=\"λ\";");
        var statements = List.of("Fixture.VALUE", "Fixture.value()", "Fixture.value()", "Fixture.VALUE");
        var expected = List.of("7:1", "11:1", "-9223372036854775808:1", "λ:1");
        var result = new ArrayList<Input>();
        for (int n = 0; n < 4; n++) {
            var classes = BytecodeFixtures.compile(
                    root.resolve("input" + n),
                    new int[] {17, 21, 26, 26}[n],
                    "public class Fixture {public static int counter;" + bodies.get(n) + "}",
                    n % 2 == 0);
            result.add(new Input(
                    classes,
                    "System.out.print(" + statements.get(n) + "+\":\"+(++Fixture.counter));",
                    expected.get(n)));
        }
        return List.copyOf(result);
    }

    /** Starts a fresh owner for an arm and retains it across every request in that arm.
     * @param root owned request workspaces
     * @param inputs immutable target corpus
     * @param enabled retain successful output bytes
     * @param repetitions corpus repetitions
     * @return real compiler/process work and total elapsed time
     * @throws Exception for compiler/process failures */
    private static Sample sample(Path root, List<Input> inputs, boolean enabled, int repetitions) throws Exception {
        var compiler = new BytecodeOracleCompiler(
                BytecodeFixtures.classpath(Model.class), enabled ? 1024 : 0, 16L * 1024 * 1024, 256);
        var directories = new ArrayList<Path>();
        for (int n = 0; n < repetitions * inputs.size(); n++)
            directories.add(Files.createDirectories(root.resolve("call" + n)));
        long launches = BytecodeFixtures.oracleLaunches(),
                processNanos = BytecodeFixtures.oracleProcessNanos(),
                start = System.nanoTime();
        int call = 0;
        for (int repeat = 0; repeat < repetitions; repeat++)
            for (var input : inputs)
                assertEquals(
                        input.expected,
                        BytecodeFixtures.oracle(compiler, directories.get(call++), input.classes, input.statement));
        long elapsed = System.nanoTime() - start;
        return new Sample(
                elapsed,
                BytecodeFixtures.oracleLaunches() - launches,
                BytecodeFixtures.oracleProcessNanos() - processNanos,
                compiler.stats());
    }

    /** Writes one measurement without rounding away variability.
     * @param fork fresh process id
     * @param pair pair ordinal
     * @param workload repeated or unique inputs
     * @param enabled retention selection
     * @param sample measured result
     * @return CSV row */
    private static String row(String fork, int pair, String workload, boolean enabled, Sample sample) {
        var s = sample.stats;
        return fork + "," + pair + "," + workload + "," + enabled + "," + sample.elapsed + "," + sample.launches + ","
                + sample.processNanos + "," + s.compilerCalls() + "," + s.hits() + "," + s.entries() + ","
                + s.payloadBytes() + "," + s.compileNanos() + "," + s.inspectionNanos() + "," + s.materializeNanos();
    }

    /** Runs real broad-path and release workloads twice in fresh directories, without global resets.
     * @param root fresh audit workspace
     * @throws Exception for any existing regression failure */
    private static void audit(Path root) throws Exception {
        var rows = new ArrayList<String>();
        rows.add("family,round,compilerCalls,hits,launches,bypassReasons");
        for (int round = 0; round < 2; round++)
            for (String family : List.of("generated", "compiler-matrix", "built-jar")) {
                var before = BytecodeFixtures.oracleCompilationStats();
                long launches = BytecodeFixtures.oracleLaunches();
                var work = root.resolve(family + round);
                switch (family) {
                    case "generated" -> new BytecodeGeneratedTest().generatedProgramsMatchJvmWithShrinking(work);
                    case "compiler-matrix" ->
                        new BytecodeCompilerMatrixTest().supportedCompilerConstructsMatchJvm(work);
                    case "built-jar" -> new BytecodeReleaseTest().publicBytecodeLoaderAndRunnerWorkFromJar(work);
                    default -> throw new AssertionError(family);
                }
                var after = BytecodeFixtures.oracleCompilationStats();
                if (round == 1) {
                    assertEquals(before.compilerCalls(), after.compilerCalls(), family);
                    assertTrue(after.hits() > before.hits(), family);
                }
                rows.add(family + "," + round + "," + (after.compilerCalls() - before.compilerCalls()) + ","
                        + (after.hits() - before.hits()) + "," + (BytecodeFixtures.oracleLaunches() - launches) + ",\""
                        + after.reasons() + "\"");
            }
        Files.write(root.resolve("eligibility.csv"), rows);
    }
}
