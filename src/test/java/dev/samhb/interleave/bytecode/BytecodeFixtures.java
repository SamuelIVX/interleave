/** Compiler/oracle support isolated to tests; the production loader never compiles or launches targets. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

public final class BytecodeFixtures {
    /** Test annotation classpath, without relying on Gradle's worker bootstrap classpath. */
    private static final String ANNOTATIONS = classpath(Model.class);
    /** Shared bounded byte owner for this test classloader; fixture state remains fresh. */
    private static final BytecodeFixtureCompiler COMPILER = new BytecodeFixtureCompiler(ANNOTATIONS);
    /** Compilation only; each oracle invocation still owns a fresh JVM. */
    private static final BytecodeOracleCompiler ORACLE_COMPILER = new BytecodeOracleCompiler(ANNOTATIONS);
    /** Actual successful oracle process starts, not compiler hits or requested calls. */
    private static final java.util.concurrent.atomic.AtomicLong ORACLE_LAUNCHES =
            new java.util.concurrent.atomic.AtomicLong();
    /** Inclusive process start/wait/output/cleanup time for opt-in workload measurements. */
    private static final java.util.concurrent.atomic.AtomicLong ORACLE_PROCESS_NANOS =
            new java.util.concurrent.atomic.AtomicLong();

    /** Resolves local class directories or jars through the active launcher's class resources.
     * Child probes use the on-disk classes; they do not claim to execute PIT's in-memory mutations.
     *
     * @param types required test/production classes
     * @return platform-separated runtime roots */
    static String classpath(Class<?>... types) {
        var entries = new LinkedHashSet<String>();
        try {
            for (var type : types) {
                String name = type.getName().replace('.', '/') + ".class";
                var resource = Objects.requireNonNull(type.getResource("/" + name), "Missing runtime class resource");
                Path entry;
                if (resource.getProtocol().equals("jar")) {
                    var archive = (java.net.JarURLConnection) resource.openConnection();
                    entry = Path.of(archive.getJarFileURL().toURI());
                } else {
                    assertEquals("file", resource.getProtocol(), "Unsupported nonlocal test launcher");
                    entry = Path.of(resource.toURI());
                    for (String ignored : name.split("/")) entry = entry.getParent();
                }
                entries.add(entry.toString());
            }
            return String.join(File.pathSeparator, entries);
        } catch (java.net.URISyntaxException | IOException failure) {
            throw new AssertionError("Cannot resolve test classpath", failure);
        }
    }

    /** Compiles one supported/rejected application fixture.
     *
     * @param directory test workspace
     *
     * @param release Java input release
     *
     * @param body fixture body after imports
     *
     * @return class directory
     *
     * @throws IOException for fixture file failures
     */
    public static Path compile(Path directory, int release, String body) throws IOException {
        return compile(directory, release, body, true);
    }

    /** Compiles with optional real debug tables and isolated process-local byte templates.
     * @param directory workspace
     * @param release input release
     * @param body Java fixture
     * @param debug whether to emit debug metadata
     * @return compiled directory
     * @throws IOException for file failures */
    static Path compile(Path directory, int release, String body, boolean debug) throws IOException {
        return COMPILER.compile(directory, release, body, debug);
    }

    /** Executes a separate JVM solely as the independent sequential oracle.
     *
     * @param directory test workspace
     *
     * @param classes previously compiled application
     *
     * @param statement bounded oracle body
     *
     * @return stripped oracle output
     *
     * @throws Exception for compiler/process/fixture failures
     */
    static String oracle(Path directory, Path classes, String statement) throws Exception {
        return oracle(ORACLE_COMPILER, directory, classes, statement);
    }

    /** Reports compilation-only work for opt-in real-suite measurement without resetting state.
     * @return immutable classloader-local counters */
    static BytecodeOracleCompiler.Stats oracleCompilationStats() {
        return ORACLE_COMPILER.stats();
    }

    /** Reports actual starts for fixed-workload preservation measurements.
     * @return successful independent process launches */
    static long oracleLaunches() {
        return ORACLE_LAUNCHES.get();
    }

    /** Reports inclusive process work separately from wrapper compilation.
     * @return cumulative nanoseconds, not child CPU time */
    static long oracleProcessNanos() {
        return ORACLE_PROCESS_NANOS.get();
    }

    /** Executes the same independent oracle with an explicitly owned compiler for tests/measurement.
     * @param compiler fixed-profile compilation owner
     * @param directory exclusively owned workspace
     * @param classes immutable target bytes
     * @param statement oracle main body
     * @return stripped independent JVM output
     * @throws Exception for compiler, process or file failures */
    static String oracle(BytecodeOracleCompiler compiler, Path directory, Path classes, String statement)
            throws Exception {
        Path output = compiler.compile(directory, classes, statement);
        String classpath = classes + File.pathSeparator + compiler.dependencyClasspath();
        Path capture = directory.resolve("oracle-output.txt");
        long processStarted = System.nanoTime();
        Process process = new ProcessBuilder(
                        Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                        "-cp",
                        output + File.pathSeparator + classpath,
                        "Oracle")
                .redirectErrorStream(true)
                .redirectOutput(capture.toFile())
                .start();
        ORACLE_LAUNCHES.incrementAndGet();
        try {
            assertTrue(process.waitFor(10, TimeUnit.SECONDS), "Sequential oracle exceeded10 seconds");
            assertEquals(0, process.exitValue(), Files.readString(capture));
            return Files.readString(capture).strip();
        } finally {
            if (process.isAlive()) process.destroyForcibly();
            ORACLE_PROCESS_NANOS.addAndGet(System.nanoTime() - processStarted);
        }
    }
    /** Drives the instruction seam with a test-only event ceiling, turning stalled event progress into an assertion.
     *
     * @param program immutable artifact
     * @param parent owned starting state
     * @param owner selected actor
     *
     * @return terminal state */
    static BytecodeState run(BytecodeProgram program, BytecodeState parent, int owner) {
        var state = parent;
        for (int event = 0; event < 16384; event++) {
            assertFalse(Thread.currentThread().isInterrupted(), "Sequential driver cancelled");
            var result = OpcodeExecutor.step(program, state, owner);
            state = result.state();
            if (result.kind() == OpcodeExecutor.Kind.TERMINAL) return state;
            assertNotEquals(OpcodeExecutor.Kind.BLOCKED, result.kind(), "Sequential execution blocked");
        }
        throw new AssertionError("Instruction/event protocol did not terminate within the test ceiling");
    }
}
