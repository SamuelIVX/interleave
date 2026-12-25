/** Fresh atomic producers and strict consumer/replay compatibility for the additive SC6 profile. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import dev.samhb.interleave.*;
import dev.samhb.interleave.format.BytecodeProgramLoader;
import dev.samhb.interleave.report.*;
import dev.samhb.interleave.search.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeAtomicReleaseTest {
    /** All consumers expose payload identity, successful CAS and explicit exhaustive fallback.
     * @param directory compiler/process workspace
     * @throws Exception for fixture or serialization failures */
    @Test
    void atomicDescriptorsAndConsumersStayClosed(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            import java.util.concurrent.atomic.*;
            @Model public class Fixture {AtomicReference<Object> r;Object expected,replacement;public boolean won;
              public Fixture(){expected=new Object();replacement=new Object();r=new AtomicReference<>(expected);}
              @Actor(id=0)public void actor(){won=r.compareAndSet(expected,replacement);}
              @Check public boolean check(){return won && r.get()==replacement;}}
            """);
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        assertEquals("BYTECODE-SC-6", program.profileVersion());
        for (var strategy : List.of(Strategy.DFS, Strategy.CONTEXT_BOUNDED, Strategy.DPOR)) {
            var builder = InterleaveRunner.builder().strategy(strategy);
            if (strategy == Strategy.CONTEXT_BOUNDED) builder.maxPreemptions(1);
            var result = builder.build().runBytecode(program);
            assertFalse(result.hasViolation());
            assertFalse(result.hasIncomplete());
            var trace = result.completedTraces().getFirst();
            assertEquals(
                    trace.states(),
                    new TraceReplayer()
                            .replayBytecode(program, TraceRecord.fromJson(trace.toJson()))
                            .states());
            var bytes = new ByteArrayOutputStream();
            try (var output = new ObjectOutputStream(bytes)) {
                output.writeObject(trace);
            }
            try (var input = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                var restored = (TraceRecord) input.readObject();
                assertEquals(trace.bytecodeEvidence(), restored.bytecodeEvidence());
                assertEquals(
                        trace.states(),
                        new TraceReplayer().replayBytecode(program, restored).states());
            }
            assertTamperingRejected(program, trace);
            String suffix = strategy == Strategy.DPOR ? "-dpor" : strategy == Strategy.CONTEXT_BOUNDED ? "-cbs" : "";
            Files.writeString(
                    dev.samhb.interleave.TestArtifacts.path("build/bytecode-atomic" + suffix + ".json"),
                    result.toJson());
        }
        var report = new ReportWriter(
                new BenchmarkHarness(10000, 1, Set.of(StoreType.EXACT), Set.of("DPOR")).runBytecode(program));
        assertTrue(report.writeMarkdown().contains("UNSUMMARIZED_ATOMIC_EFFECTS"));
        Files.writeString(
                dev.samhb.interleave.TestArtifacts.path("build/bytecode-atomic-report.json"), report.writeJson());
        var cli = BytecodeReleaseTest.cli(
                directory, "--bytecode", "Fixture", "--class-path", classes.toString(), "--strategy", "DPOR", "--json");
        assertEquals(0, cli.getKey(), cli.getValue());
        assertTrue(cli.getValue().contains("BYTECODE-SC-6"));
        assertTrue(cli.getValue().contains("UNSUMMARIZED_ATOMIC_EFFECTS"));
        Files.writeString(dev.samhb.interleave.TestArtifacts.path("build/bytecode-atomic-cli.json"), cli.getValue());
        var limits = new BytecodeLimits(4, 128, 8192, 32, 64, 256, 4096, 128, 8192, 1024);
        var bounded = BytecodeProgramLoader.load(classes, "Fixture", limits);
        var cutoff = InterleaveRunner.builder().strategy(Strategy.DPOR).build().runBytecode(bounded);
        assertTrue(cutoff.hasIncomplete());
        assertTrue(cutoff.completedTraces().isEmpty());
        var prefix = cutoff.incompleteTraces().getFirst();
        assertEquals(
                prefix.states(),
                new TraceReplayer().replayBytecode(bounded, prefix).states());
        Files.writeString(
                dev.samhb.interleave.TestArtifacts.path("build/bytecode-atomic-cutoff.json"), cutoff.toJson());
    }

    /** Tampering with current payload, expected operand or recorded CAS result is rejected.
     * Display projections are changed coherently so replay must authenticate the actual execution.
     * @param program frozen artifact
     * @param trace genuine completed witness */
    private static void assertTamperingRejected(BytecodeProgram program, TraceRecord trace) {
        int casBci = program.methods.get(program.actors.getFirst()).ops.values().stream()
                .filter(op -> op.instruction() instanceof java.lang.classfile.instruction.InvokeInstruction call
                        && call.name().equalsString("compareAndSet"))
                .findFirst()
                .orElseThrow()
                .bci();
        for (String target : List.of("current", "expected", "result")) {
            var altered = JsonParser.parseString(trace.toJson()).getAsJsonObject();
            var snapshots = altered.getAsJsonObject("bytecodeEvidence").getAsJsonArray("snapshots");
            var displays = altered.getAsJsonArray("states");
            boolean changed = false;
            for (int index = 0; index < snapshots.size() && !changed; index++) {
                var snapshot = snapshots.get(index).getAsJsonObject();
                var display = displays.get(index).getAsJsonObject();
                var fields = target.equals("expected")
                        ? snapshot.getAsJsonObject("locals").getAsJsonObject("0")
                        : snapshot.getAsJsonObject("fields");
                var projected = target.equals("expected")
                        ? display.getAsJsonObject("locals").getAsJsonObject("0")
                        : display.getAsJsonObject("fields");
                for (String key : fields.keySet()) {
                    var value = fields.getAsJsonObject(key);
                    String type = value.get("type").getAsString();
                    boolean selected = switch (target) {
                        case "current" ->
                            key.contains("@java/util/concurrent/atomic/AtomicReference.value")
                                    && type.equals("REFERENCE");
                        case "expected" ->
                            fields.getAsJsonObject("frame0.bci")
                                            .get("raw")
                                            .getAsString()
                                            .equals(Integer.toString(casBci))
                                    && key.equals("frame0.stack1")
                                    && type.equals("REFERENCE");
                        default ->
                            key.endsWith(".Fixture.won:Z")
                                    && value.get("raw").getAsString().equals("1");
                    };
                    if (!selected) continue;
                    if (target.equals("result")) {
                        value.addProperty("raw", "0");
                        projected.addProperty(key, "int:0");
                    } else {
                        value.addProperty("type", "NULL");
                        value.addProperty("raw", "");
                        projected.addProperty(key, "null:");
                    }
                    changed = true;
                    break;
                }
            }
            assertTrue(changed, target + " must exist in actual witness");
            var forged = TraceRecord.fromJson(altered.toString());
            assertThrows(
                    CorruptedTraceException.class, () -> new TraceReplayer().replayBytecode(program, forged), target);
        }
    }
}
