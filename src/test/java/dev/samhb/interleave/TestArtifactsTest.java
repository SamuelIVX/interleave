// Exercises ordinary artifact compatibility and independent minion ownership through real JVMs.
package dev.samhb.interleave;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** Tests the path interface used by every fixed-name artifact producer. */
class TestArtifactsTest {
    /** Independent mutation processes cannot overwrite each other's identical artifact names.
     * @throws Exception for process or filesystem failures
     */
    @Test
    void independentProcessesOwnOutputs() throws Exception {
        String name = "build/artifact-isolation-" + UUID.randomUUID() + "/nested.json";
        Path first = probe(name, true), second = probe(name, true), ordinary = probe(name, false);
        assertNotEquals(first, second);
        assertNotEquals(first, ordinary);
        assertTrue(first.startsWith(Path.of("build/mutation-artifacts")));
        assertEquals(Path.of(name), ordinary);
        assertEquals("evidence", Files.readString(first));
        assertEquals("evidence", Files.readString(second));
        assertEquals("evidence", Files.readString(ordinary));
    }
    /** Relative escape and absolute paths cannot redirect generated evidence elsewhere. */
    @Test
    void rejectsEscapes() {
        for (String value : List.of("../outside.json", "build/../outside.json", "build", "/tmp/outside.json"))
            assertThrows(IllegalArgumentException.class, () -> TestArtifacts.path(value));
    }
    /** Runs the actual helper with a process-local mutation mode, without changing test JVM globals.
     * @param name same requested artifact name
     * @param mutation whether this process represents a PIT minion
     * @return the path emitted by the producer
     * @throws Exception for child-process failures
     */
    private static Path probe(String name, boolean mutation) throws Exception {
        String classpath = Path.of(TestArtifacts.class
                        .getProtectionDomain()
                        .getCodeSource()
                        .getLocation()
                        .toURI())
                .toString();
        var process = new ProcessBuilder(
                        Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                        "-Dinterleave.mutationArtifacts=" + mutation,
                        "-cp",
                        classpath,
                        Probe.class.getName(),
                        name)
                .redirectErrorStream(true)
                .start();
        try {
            assertTrue(process.waitFor(10, TimeUnit.SECONDS), "artifact child exceeded bound");
            String output =
                    new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertEquals(0, process.exitValue(), output);
            return Path.of(output.trim());
        } finally {
            process.destroyForcibly().waitFor();
        }
    }
    /** Real child producer used by the isolation regression.
     */
    public static final class Probe {
        /** Writes one artifact without any JUnit or production dependency.
         * @param args artifact name
         * @throws Exception for evidence I/O failures
         */
        public static void main(String[] args) throws Exception {
            Path result = TestArtifacts.path(args[0]);
            Files.writeString(result, "evidence");
            System.out.println(result);
        }
    }
}
