/** Bytecode reports preserve precision, measured data and replayable evidence. */
package dev.samhb.interleave.report;

import static dev.samhb.interleave.testsupport.JsonAssertions.parseObject;
import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.*;
import dev.samhb.interleave.bugs.BenchmarkProgram;
import dev.samhb.interleave.bytecode.BytecodeFixtures;
import dev.samhb.interleave.bytecode.BytecodeProgram;
import dev.samhb.interleave.format.BytecodeProgramLoader;
import dev.samhb.interleave.testsupport.TestPrograms;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeReportTest {
    /** Loads one terminating actor with a backward edge that forces DPOR fallback.
     * @param directory isolated compiler workspace
     * @return the loaded model
     * @throws Exception if compilation or loading fails */
    private static BytecodeProgram model(Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
              public int x;
              public Fixture() {}
              @Actor(id=0) public void run() { for (int i=0; i<2; i++) x++; }
            }
            """);
        return BytecodeProgramLoader.load(classes, "Fixture");
    }

    /** Empty selections cannot silently produce empty reports. A single actor exhausts K=0.
     * @param directory compiler workspace
     * @throws Exception on fixture failure */
    @Test
    void selectedSearches(@TempDir Path directory) throws Exception {
        var program = model(directory);
        assertThrows(
                IllegalArgumentException.class,
                () -> new BenchmarkHarness(128, 2, Set.of(), Set.of("DFS")).runBytecode(program));
        assertThrows(
                IllegalArgumentException.class,
                () -> new BenchmarkHarness(128, 2, Set.of(StoreType.EXACT), Set.of()).runBytecode(program));
        var harness = new BenchmarkHarness(128, 2, Set.of(StoreType.EXACT), Set.of("CONTEXT_BOUNDED"), 3, true);
        var row = assertDoesNotThrow(() -> harness.runBytecode(program).getFirst());
        assertEquals(0, row.preemptionsUsed());
        assertEquals("PASS", row.verdict());
    }

    /** Row metrics come from the captured run, even when no schedule was retained.
     * @param directory compiler workspace
     * @throws Exception on fixture failure */
    @Test
    void ownedMetrics(@TempDir Path directory) throws Exception {
        var program = model(directory);
        var identity = InterleaveRunner.builder().build().runBytecode(program).bytecodeIdentity();
        var run = new TestResult(Strategy.DFS, 19, 37, 53, List.of(), List.of(), List.of(), false);
        var filter = new TestResult.BytecodeStorage(identity, 128, 2, 32);
        var row = assertDoesNotThrow(() -> new BenchmarkResult(program, run.withBytecodeStorage(filter)));
        assertEquals("Fixture", row.bugName());
        assertEquals(19, row.statesExplored());
        assertEquals(37, row.wallTimeMs());
        assertEquals(53, row.heapDeltaBytes());
        assertEquals(StoreType.BITSTATE, row.storeType());
        assertEquals("APPROXIMATE_PASS", row.verdict());
        assertEquals(32, row.bitstateBitCount());
        assertEquals(0.25, row.bitstateBitDensity());
        assertEquals(0.0625, row.estimatedFalsePositiveRate());
        assertEquals(List.of(), row.states());
        assertEquals(List.of(), row.incompleteTraces());
        assertEquals(List.of(), row.incompleteStates());
        assertTrue(assertDoesNotThrow(() -> new SoundnessAttestation(List.of(row), List.of()))
                .isSound());

        var exact = new TestResult.BytecodeStorage(identity, 0, 0, 0);
        var stopped = new TestResult(Strategy.DFS, 1, 0, -17, List.of(), List.of(), List.of(), true);
        var partial = new BenchmarkResult(program, stopped.withBytecodeStorage(exact));
        assertEquals(StoreType.EXACT, partial.storeType());
        assertEquals("INCOMPLETE", partial.verdict());
        assertEquals(-17, partial.heapDeltaBytes());
        var attestation = assertDoesNotThrow(() -> new SoundnessAttestation(List.of(partial), List.of()));
        assertFalse(attestation.isSound());
        assertEquals("Missing BYTECODE evidence", attestation.failureReason());
    }

    /** Both failure buckets must be replayed against their own program.
     * @param directory compiler workspace
     * @throws Exception on fixture failure */
    @Test
    void invalidEvidenceFailsAttestation(@TempDir Path directory) throws Exception {
        var program = model(directory);
        var run = InterleaveRunner.builder().build().runBytecode(program);
        var original = run.completedTraces().getFirst();
        var states = new java.util.ArrayList<>(original.states());
        states.set(0, states.getLast());
        assertNotEquals(original.states().getFirst(), states.getFirst());
        var invalid = original.withStates(states);
        for (boolean deadlock : List.of(false, true)) {
            var bad = new TestResult(
                            Strategy.DFS,
                            1,
                            0,
                            0,
                            deadlock ? List.of() : List.of(invalid),
                            deadlock ? List.of(invalid) : List.of(),
                            List.of(),
                            false)
                    .withBytecodeStorage(run.bytecodeStorage());
            var row = new BenchmarkResult(program, bad);
            var attestation = assertDoesNotThrow(() -> new SoundnessAttestation(List.of(row), List.of()));
            assertFalse(attestation.isSound());
            assertEquals(
                    "BYTECODE replay failed for Fixture: Bytecode state/monitor/frame snapshot mismatch at boundary 0",
                    attestation.failureReason());
        }
    }

    /** Reports embed the original run, retain fallback provenance and isolate legacy name collisions.
     * @param directory compiler workspace
     * @throws Exception on fixture failure */
    @Test
    void fallbackReport(@TempDir Path directory) throws Exception {
        var program = model(directory);
        var rows = new BenchmarkHarness(128, 2, Set.of(StoreType.EXACT), Set.of("DPOR", "DFS")).runBytecode(program);
        var legacy = new BenchmarkProgram("Fixture", TestPrograms.independentFlags(), "VIOLATION");
        var writer = new ReportWriter(rows, List.of(legacy));
        var json = assertDoesNotThrow(writer::writeJson);
        var report = assertDoesNotThrow(() -> parseObject(json));
        assertTrue(report.get("soundness").getAsBoolean());
        var entries = report.getAsJsonArray("benchmarks");
        assertEquals(2, entries.size());
        assertEquals(
                new com.google.gson.JsonPrimitive("Fixture"),
                entries.get(0).getAsJsonObject().get("bug"));
        var markdown = assertDoesNotThrow(writer::writeMarkdown);
        var run = rows.getLast().bytecodeResult();
        var id = run.bytecodeIdentity();
        assertTrue(id.fallbackReason().startsWith("CYCLIC_OR_BACKWARD_CONTROL_FLOW"));
        assertTrue(markdown.contains("Artifact: `" + id.artifactDigest() + "` · profile `" + id.profileVersion()
                + "` · requested/effective DPOR → DFS · fallback " + id.fallbackReason() + " · EXACT · PASS\n"));
        assertTrue(markdown.contains("requested/effective DFS → DFS · EXACT · PASS\n"));
        assertTrue(markdown.contains("```json\n" + run.toJson() + "\n```\n"));
    }
}
