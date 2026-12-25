/** Public library/CLI/report/native/replay producers for the finite library profile. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import dev.samhb.interleave.*;
import dev.samhb.interleave.format.BytecodeProgramLoader;
import dev.samhb.interleave.search.*;
import java.io.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeLibraryReleaseTest {
    /** Real producers retain cache identities and UTF-16 payloads across every public consumer.
     * @param directory compiler workspace
     * @throws Exception for fixture/process/serialization failures */
    @Test
    void libraryConsumersReplayAndEmitFreshArtifacts(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {public String text;public Integer number;public Fixture(){}
              @Actor(id=0)public void actor(){int[] a=new int[1];a[0]=Math.abs(-7);int[] b=a.clone();a[0]=8;
                StringBuilder s=new StringBuilder(4);s.append("n=").append(b[0]);text=s.toString();number=Integer.valueOf(b[0]);}
              @Check public boolean check(){return java.util.Objects.nonNull(text)&&text.equals("n=7")&&number.intValue()==7;}}
            """);
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var result = InterleaveRunner.builder().build().runBytecode(program);
        assertFalse(result.hasViolation());
        assertFalse(result.hasIncomplete());
        var trace = result.completedTraces().getFirst();
        assertEquals(3, trace.bytecodeEvidence().version());
        assertEquals("BYTECODE-SC-5", trace.bytecodeEvidence().identity().profileVersion());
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
        var altered = JsonParser.parseString(trace.toJson()).getAsJsonObject();
        var snapshots = altered.getAsJsonObject("bytecodeEvidence").getAsJsonArray("snapshots");
        var fields = snapshots.get(snapshots.size() - 1).getAsJsonObject().getAsJsonObject("fields");
        String key = fields.keySet().stream()
                .filter(k -> k.startsWith("actor:") && k.endsWith(".@String.unit0:I"))
                .findFirst()
                .orElseThrow();
        fields.getAsJsonObject(key).addProperty("raw", "120");
        var displays = altered.getAsJsonArray("states");
        displays.get(displays.size() - 1)
                .getAsJsonObject()
                .getAsJsonObject("fields")
                .addProperty(key, "int:120");
        var changed = TraceRecord.fromJson(altered.toString());
        assertThrows(CorruptedTraceException.class, () -> new TraceReplayer().replayBytecode(program, changed));
        var legacy = JsonParser.parseString(trace.toJson()).getAsJsonObject();
        var evidence = legacy.getAsJsonObject("bytecodeEvidence");
        evidence.addProperty("version", 2);
        evidence.getAsJsonObject("identity").addProperty("profileVersion", "BYTECODE-SC-4");
        var old = TraceRecord.fromJson(legacy.toString());
        assertEquals(2, old.bytecodeEvidence().version());
        assertThrows(CorruptedTraceException.class, () -> new TraceReplayer().replayBytecode(program, old));
        Files.createDirectories(Path.of("build"));
        Files.writeString(dev.samhb.interleave.TestArtifacts.path("build/bytecode-library.json"), result.toJson());
        var report = new dev.samhb.interleave.report.ReportWriter(
                        new dev.samhb.interleave.report.BenchmarkHarness().runBytecode(program))
                .writeJson();
        assertTrue(report.contains("BYTECODE-SC-5"));
        Files.writeString(dev.samhb.interleave.TestArtifacts.path("build/bytecode-library-report.json"), report);
        var cli = BytecodeReleaseTest.cli(
                directory, "--bytecode", "Fixture", "--class-path", classes.toString(), "--json");
        assertEquals(0, cli.getKey());
        assertTrue(cli.getValue().contains("BYTECODE-SC-5"));
        Files.writeString(dev.samhb.interleave.TestArtifacts.path("build/bytecode-library-cli.json"), cli.getValue());
    }
}
