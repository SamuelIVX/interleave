/** Real public DPOR selection and reduction relative to exact execution at identical limits. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.*;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A strategy label alone cannot satisfy the reduction contract. */
class BytecodeDporReductionTest {
    /** Independent writes must preserve observations while reducing admitted states.
     * @param directory compiler workspace
     * @throws Exception for compiler failures */
    @Test
    void acyclicDisjointWritesActuallyReduce(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {public int x,y;public Fixture(){}
              @Actor(id=0)public void a(){x=1;x=2;} @Actor(id=1)public void b(){y=1;y=2;}}
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var samples = new java.util.ArrayList<java.util.Map<String, Object>>();
        TestResult dfs = null, dpor = null;
        for (int sample = 0; sample < 4; sample++) {
            if (sample % 2 == 0) {
                dfs = InterleaveRunner.builder().build().runBytecode(program);
                dpor = InterleaveRunner.builder()
                        .strategy(Strategy.DPOR)
                        .build()
                        .runBytecode(program);
            } else {
                dpor = InterleaveRunner.builder()
                        .strategy(Strategy.DPOR)
                        .build()
                        .runBytecode(program);
                dfs = InterleaveRunner.builder().build().runBytecode(program);
            }
            samples.add(java.util.Map.of(
                    "order",
                    sample % 2 == 0 ? "DFS,DPOR" : "DPOR,DFS",
                    "dfsMillis",
                    dfs.wallTimeMs(),
                    "dporMillis",
                    dpor.wallTimeMs(),
                    "dfsHeapDelta",
                    dfs.heapDeltaBytes(),
                    "dporHeapDelta",
                    dpor.heapDeltaBytes()));
        }
        assertEquals("DPOR", dpor.bytecodeIdentity().requestedStrategy());
        assertEquals("DPOR", dpor.bytecodeIdentity().effectiveStrategy());
        assertNull(dpor.bytecodeIdentity().fallbackReason());
        assertFalse(dpor.hasIncomplete());
        assertEquals(
                dfs.completedTraces().getFirst().states().getLast().fields(),
                dpor.completedTraces().getFirst().states().getLast().fields());
        assertTrue(dpor.statesExplored() < dfs.statesExplored(), "Eligible DPOR must genuinely reduce states");
        long started = System.nanoTime();
        var admission = BytecodeDporAnalysis.analyze(program);
        long analysisNanos = System.nanoTime() - started;
        var exact = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED).explore(100000);
        var reduced = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED, null, false, null, admission)
                .explore(100000);
        assertEquals(36, exact.metrics().states());
        assertEquals(60, exact.metrics().transitions());
        assertEquals(11, reduced.metrics().states());
        assertEquals(10, reduced.metrics().transitions());
        assertTrue(reduced.metrics().transitions() < exact.metrics().transitions());
        java.nio.file.Files.writeString(
                dev.samhb.interleave.TestArtifacts.path("build/bytecode-dpor-measurements.json"),
                new com.google.gson.GsonBuilder()
                        .setPrettyPrinting()
                        .create()
                        .toJson(java.util.Map.of(
                                "admissionNanos",
                                analysisNanos,
                                "dfs",
                                exact.metrics(),
                                "dpor",
                                reduced.metrics(),
                                "samples",
                                samples,
                                "artifactDigest",
                                program.artifactDigest(),
                                "limits",
                                program.limits(),
                                "mode",
                                "BATCHED")));
        for (var trace : dpor.completedTraces()) BytecodeRuntime.replay(program, TraceRecord.fromJson(trace.toJson()));
    }
}
