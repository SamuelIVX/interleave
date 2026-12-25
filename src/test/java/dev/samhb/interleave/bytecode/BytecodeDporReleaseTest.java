/** Public DPOR selection, exhaustive fallback and artifact-bound consumer evidence. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import dev.samhb.interleave.*;
import dev.samhb.interleave.report.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Fresh current-jar outputs are also the browser's compatibility fixtures. */
class BytecodeDporReleaseTest {
    /** All entry points attest actual traversal and specific conservative reasons.
     * @param directory isolated compiler/process workspace
     * @throws Exception for compiler, process or filesystem failures */
    @Test
    void allConsumersReportRequestedAndEffectiveTraversal(@TempDir Path directory) throws Exception {
        // The default-limit case needs 258 assignment opcodes plus RETURN, above default fuel256.
        var bodies = Map.of(
                "admitted",
                "x=1;",
                "cycle",
                "for(int i=0;i<2;i++)x++;",
                "cost",
                "x=\"text\".length();",
                "limit",
                "x=1;",
                "default-limit",
                "x=1;".repeat(86));
        for (var name : List.of("admitted", "cycle", "cost", "limit", "default-limit")) {
            var work = directory.resolve(name);
            Files.createDirectories(work);
            var classes = BytecodeFixtures.compile(
                    work,
                    26,
                    "@Model public class Fixture {public int x;public Fixture(){}@Actor(id=0)public void a(){"
                            + bodies.get(name) + "}}");
            var defaults = BytecodeLimits.defaults();
            var limits = name.equals("limit")
                    ? new BytecodeLimits(
                            1,
                            defaults.actorAllocations(),
                            defaults.actorHeapCells(),
                            defaults.maxCallDepth(),
                            defaults.maxArrayLength(),
                            defaults.maxStringLength(),
                            defaults.setupInstructions(),
                            defaults.setupAllocations(),
                            defaults.setupHeapCells(),
                            defaults.checkInstructions())
                    : defaults;
            var program = BytecodeLoader.load(classes, "Fixture", limits);
            var rows = new BenchmarkHarness(10000, 1, Set.of(StoreType.EXACT), Set.of("DPOR")).runBytecode(program);
            var writer = new ReportWriter(rows);
            var report = JsonParser.parseString(writer.writeJson()).getAsJsonObject();
            var row = report.getAsJsonArray("benchmarks").get(0).getAsJsonObject();
            assertEquals("DPOR", row.get("requestedStrategy").getAsString());
            assertEquals("DPOR", row.get("strategy").getAsString());
            assertTrue(report.get("soundness").getAsBoolean());
            assertEquals(
                    name.equals("admitted") ? "DPOR" : "DFS",
                    row.get("effectiveStrategy").getAsString());
            if (!name.equals("admitted")) {
                String reason = row.get("fallbackReason").getAsString();
                assertTrue(
                        reason.startsWith(
                                switch (name) {
                                    case "cycle" -> "CYCLIC_OR_BACKWARD_CONTROL_FLOW";
                                    case "cost" -> "UNSUMMARIZED";
                                    default -> "RESOURCE_BOUND_UNPROVEN";
                                }),
                        reason);
                assertTrue(writer.writeMarkdown().contains(reason));
            }
            Files.writeString(
                    dev.samhb.interleave.TestArtifacts.path("build/bytecode-dpor-" + name + ".json"),
                    writer.writeJson());
            var run = InterleaveRunner.builder().strategy(Strategy.DPOR).build().runBytecode(program);
            var traces = new ArrayList<TraceRecord>();
            traces.addAll(run.completedTraces());
            traces.addAll(run.incompleteTraces());
            assertFalse(traces.isEmpty());
            if (name.equals("default-limit")) {
                assertTrue(run.hasIncomplete());
                assertTrue(run.completedTraces().isEmpty());
            }
            for (var trace : traces) {
                assertEquals(5, trace.bytecodeEvidence().version());
                assertEquals(
                        trace.states(),
                        BytecodeRuntime.replay(program, TraceRecord.fromJson(trace.toJson()))
                                .states());
                var bytes = new java.io.ByteArrayOutputStream();
                try (var out = new java.io.ObjectOutputStream(bytes)) {
                    out.writeObject(trace);
                }
                try (var in = new java.io.ObjectInputStream(new java.io.ByteArrayInputStream(bytes.toByteArray()))) {
                    var restored = (TraceRecord) in.readObject();
                    assertEquals(trace.bytecodeEvidence(), restored.bytecodeEvidence());
                    assertEquals(
                            trace.states(),
                            BytecodeRuntime.replay(program, restored).states());
                }
                var wrong = JsonParser.parseString(trace.toJson()).getAsJsonObject();
                wrong.getAsJsonObject("bytecodeEvidence")
                        .getAsJsonObject("identity")
                        .addProperty("fallbackReason", "invented");
                var failure = assertThrows(
                        RuntimeException.class,
                        () -> BytecodeRuntime.replay(program, TraceRecord.fromJson(wrong.toString())));
                assertTrue(failure instanceof IllegalArgumentException
                        || failure instanceof dev.samhb.interleave.search.CorruptedTraceException);
            }
            if (name.equals("limit")) continue; // CLI's default limits are deliberately unchanged.
            var cli = BytecodeReleaseTest.cli(
                    work, "--bytecode", "Fixture", "--class-path", classes.toString(), "--strategy", "DPOR", "--json");
            assertEquals(0, cli.getKey(), cli.getValue());
            var cliRow = JsonParser.parseString(cli.getValue())
                    .getAsJsonObject()
                    .getAsJsonArray("benchmarks")
                    .get(0)
                    .getAsJsonObject();
            assertEquals("DPOR", cliRow.get("requestedStrategy").getAsString());
            assertEquals(row.get("effectiveStrategy"), cliRow.get("effectiveStrategy"));
            assertEquals(row.get("fallbackReason"), cliRow.get("fallbackReason"));
            var jar = Path.of(Objects.requireNonNull(System.getProperty("interleave.releaseJar")));
            var output = work.resolve("jar.log");
            var process = new ProcessBuilder(
                            Path.of(System.getProperty("java.home"), "bin", "java")
                                    .toString(),
                            "-cp",
                            jar + java.io.File.pathSeparator + BytecodeFixtures.classpath(com.google.gson.Gson.class),
                            "dev.samhb.interleave.cli.Main",
                            "--bytecode",
                            "Fixture",
                            "--class-path",
                            classes.toString(),
                            "--strategy",
                            "DPOR",
                            "--json")
                    .redirectErrorStream(true)
                    .redirectOutput(output.toFile())
                    .start();
            try {
                assertTrue(process.waitFor(20, java.util.concurrent.TimeUnit.SECONDS));
                var text = Files.readString(output);
                assertEquals(0, process.exitValue(), text);
                var jarRow = JsonParser.parseString(text)
                        .getAsJsonObject()
                        .getAsJsonArray("benchmarks")
                        .get(0)
                        .getAsJsonObject();
                assertEquals("DPOR", jarRow.get("requestedStrategy").getAsString());
                assertEquals(row.get("effectiveStrategy"), jarRow.get("effectiveStrategy"));
                assertEquals(row.get("fallbackReason"), jarRow.get("fallbackReason"));
            } finally {
                if (process.isAlive()) process.destroyForcibly();
            }
        }
    }
}
