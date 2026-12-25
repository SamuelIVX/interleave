/** Released CBS selections, strict wire replay, report attestation and current-jar CLI evidence. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import dev.samhb.interleave.*;
import dev.samhb.interleave.report.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Every public consumer sees the same selected bound and exact precision. */
class BytecodeCbsReleaseTest {
    /** Produces real current-schema fixtures for browser checks and authenticates report witnesses.
     * @param directory compiler workspace
     * @throws Exception for fixture/filesystem failures */
    @Test
    void cbsConsumersRetainLimitsAndPrecision(@TempDir Path directory) throws Exception {
        var classes = fixture(directory);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        assertThrows(
                IllegalArgumentException.class, () -> BytecodeRuntime.run(program, 0, null, Strategy.DFS, 0, false));
        var harness = new BenchmarkHarness(100, 1, Set.of(StoreType.EXACT), Set.of("CONTEXT_BOUNDED"), 0, false);
        var rows = harness.runBytecode(program);
        var writer = new ReportWriter(rows);
        var report = JsonParser.parseString(writer.writeJson()).getAsJsonObject();
        assertTrue(report.get("soundness").getAsBoolean());
        var row = report.getAsJsonArray("benchmarks").get(0).getAsJsonObject();
        assertEquals("CONTEXT_BOUNDED", row.get("strategy").getAsString());
        assertEquals("EXACT", row.get("storeType").getAsString());
        assertEquals(0, row.get("preemptionsUsed").getAsInt());
        assertEquals("INCOMPLETE", row.get("verdict").getAsString());
        assertTrue(writer.writeMarkdown().contains("CONTEXT_BOUNDED"));
        assertTrue(writer.writeMarkdown().contains("bound 0"));
        var prefix = TraceRecord.fromJson(row.get("incompleteTrace").toString());
        assertEquals(4, prefix.bytecodeEvidence().version());
        assertEquals(0, prefix.bytecodeEvidence().identity().maxPreemptions());
        assertEquals(prefix.states(), BytecodeRuntime.replay(program, prefix).states());
        var mixed = new BenchmarkHarness(100, 1, Set.of(StoreType.EXACT), Set.of("DFS", "CONTEXT_BOUNDED"), 0, false)
                .runBytecode(program);
        assertEquals(
                List.of("DFS", "CONTEXT_BOUNDED"),
                mixed.stream().map(BenchmarkResult::strategy).toList());
        assertNull(mixed.getFirst().preemptionsUsed());
        assertEquals(0, mixed.getLast().preemptionsUsed());
        Files.writeString(
                dev.samhb.interleave.TestArtifacts.path("build/bytecode-cbs-report.json"), writer.writeJson());
        Files.writeString(
                dev.samhb.interleave.TestArtifacts.path("build/bytecode-cbs-zero.json"),
                InterleaveRunner.builder()
                        .strategy(Strategy.CONTEXT_BOUNDED)
                        .maxPreemptions(0)
                        .build()
                        .runBytecode(program)
                        .toJson());
        Files.writeString(
                dev.samhb.interleave.TestArtifacts.path("build/bytecode-cbs-iterative.json"),
                InterleaveRunner.builder()
                        .strategy(Strategy.CONTEXT_BOUNDED)
                        .maxPreemptions(2)
                        .iterativeDeepening(true)
                        .build()
                        .runBytecode(program)
                        .toJson());
        var cli = BytecodeReleaseTest.cli(
                directory,
                "--bytecode",
                "Fixture",
                "--class-path",
                classes.toString(),
                "--strategy",
                "CONTEXT_BOUNDED",
                "--max-preemptions",
                "0",
                "--json");
        assertEquals(0, cli.getKey(), cli.getValue());
        Files.writeString(dev.samhb.interleave.TestArtifacts.path("build/bytecode-cbs-cli.json"), cli.getValue());
    }

    /** Current built jar admits CBS and validates bounds/options before reading nonexistent input.
     * @param directory compiler/process workspace
     * @throws Exception for compiler/process failures */
    @Test
    void cbsCliAndBuiltJarHaveCompleteSelection(@TempDir Path directory) throws Exception {
        var classes = fixture(directory);
        for (var extra : List.of(
                new String[] {"--strategy", "CONTEXT_BOUNDED"},
                new String[] {"--strategy", "CONTEXT_BOUNDED", "--max-preemptions", "1", "--iterative-deepening"},
                new String[] {"--strategy", "CONTEXT_BOUNDED", "--max-preemptions", "0", "--iterative-deepening"})) {
            var args = new ArrayList<String>(
                    List.of("--bytecode", "Fixture", "--class-path", classes.toString(), "--json"));
            args.addAll(List.of(extra));
            var result = BytecodeReleaseTest.cli(directory, args.toArray(String[]::new));
            assertEquals(0, result.getKey(), result.getValue());
            var report = JsonParser.parseString(result.getValue()).getAsJsonObject();
            assertTrue(report.get("soundness").getAsBoolean());
            var row = report.getAsJsonArray("benchmarks").get(0).getAsJsonObject();
            assertEquals("CONTEXT_BOUNDED", row.get("strategy").getAsString());
            if (List.of(extra).contains("0"))
                assertEquals(
                        0,
                        row.getAsJsonObject("bytecodeIdentity")
                                .get("maxPreemptions")
                                .getAsInt());
        }
        for (var extra : List.of(
                new String[] {"--strategy", "CONTEXT_BOUNDED", "--max-preemptions", "-1"},
                new String[] {"--strategy", "CONTEXT_BOUNDED", "--max-preemptions", "2147483648"},
                new String[] {"--strategy", "CONTEXT_BOUNDED", "--max-preemptions", "x"},
                new String[] {"--iterative-deepening"},
                new String[] {"--max-preemptions", "0"})) {
            var args = new ArrayList<String>(List.of(
                    "--bytecode",
                    "Fixture",
                    "--class-path",
                    directory.resolve("missing").toString()));
            args.addAll(List.of(extra));
            var result = BytecodeReleaseTest.cli(directory, args.toArray(String[]::new));
            assertEquals(1, result.getKey());
            assertTrue(
                    result.getValue().contains("preemptions")
                            || result.getValue().contains("CBS options"),
                    result.getValue());
        }
        var jar = Path.of(Objects.requireNonNull(System.getProperty("interleave.releaseJar")));
        var output = directory.resolve("jar-cbs.log");
        var process = new ProcessBuilder(
                        Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                        "-cp",
                        jar + java.io.File.pathSeparator + BytecodeFixtures.classpath(com.google.gson.Gson.class),
                        "dev.samhb.interleave.cli.Main",
                        "--bytecode",
                        "Fixture",
                        "--class-path",
                        classes.toString(),
                        "--strategy",
                        "CONTEXT_BOUNDED",
                        "--max-preemptions",
                        "0",
                        "--json")
                .redirectErrorStream(true)
                .redirectOutput(output.toFile())
                .start();
        try {
            assertTrue(process.waitFor(20, java.util.concurrent.TimeUnit.SECONDS));
            var text = Files.readString(output);
            assertEquals(0, process.exitValue(), text);
            assertTrue(JsonParser.parseString(text)
                    .getAsJsonObject()
                    .get("soundness")
                    .getAsBoolean());
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    /** Compiles the smallest real lost-update profile used across consumer checks.
     * @param directory workspace
     * @return isolated fixture classes
     * @throws Exception for compiler failures */
    private static Path fixture(Path directory) throws Exception {
        return BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {public int x;public Fixture(){}
              @Actor(id=0)public void first(){x++;} @Actor(id=1)public void second(){x++;}
              @Check public boolean valid(){return x==2;}}
            """);
    }
}
