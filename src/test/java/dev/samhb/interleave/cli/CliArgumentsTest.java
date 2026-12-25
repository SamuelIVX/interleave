/** Argument boundaries, diagnostics and output selection through the reusable CLI. */
package dev.samhb.interleave.cli;

import static dev.samhb.interleave.cli.CliTestSupport.invoke;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import dev.samhb.interleave.bytecode.BytecodeFixtures;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CliArgumentsTest {
    /** A rejected value stops parsing without printing a partial report or usage.
     * @param diagnostic message following the error prefix
     * @param args complete command arguments */
    private static void reject(String diagnostic, String... args) {
        var result = invoke(args);
        assertEquals(1, result.exitCode(), result.output());
        assertEquals("", result.stdout());
        assertEquals("Error: " + diagnostic + System.lineSeparator(), result.stderr());
    }

    /** A missing argument differs from a supplied value outside its domain. */
    @Test
    void missingAndInvalidValues() {
        for (var flag : List.of("--bitstate-size", "--bitstate-k")) {
            reject(flag + " requires a positive integer", flag);
            reject(flag + " must be a positive integer", flag, "0");
            reject(flag + " must be a positive integer", flag, "invalid");
        }
        reject("--max-preemptions requires a non-negative integer", "--max-preemptions");
        reject("--max-preemptions must be a non-negative integer", "--max-preemptions", "-1");
        reject("--strategy requires a value (DFS|STATIC_POR|DPOR|CONTEXT_BOUNDED)", "--strategy");
        reject("--shortest-cutoff requires a non-negative integer candidate limit", "--shortest-cutoff");
        for (var flag : List.of("--source", "--file")) {
            reject(flag + " requires a path argument", flag);
            reject("specify only one bug name, --file, or --source", "peterson", flag, "missing");
        }
        reject("specify only one bug name, --file, or --source", "peterson", "deadlock");
        reject("--all is incompatible with --file, --source, or a named bug", "--all", "peterson");
    }

    /** CBS with an unsafe approximate bound must fail before emitting any benchmark rows. */
    @Test
    void unsafeBitstateBoundExplainsExactAlternative() {
        reject(
                "--max-preemptions 3 with bitstate hashing is unsound. Bitstate filtering can discard a real state,"
                        + " so a bounded run cannot prove absence of a bug. Use --store exact"
                        + " (or a bound of 2 or less) for a meaningful result.",
                "peterson",
                "--strategy",
                "CONTEXT_BOUNDED",
                "--store",
                "bitstate",
                "--max-preemptions",
                "3");
    }

    /** Name lookup must select a later entry and honor both bitstate options. */
    @Test
    void namedProgramWithOneBit() {
        var result = invoke(
                "deadlock",
                "--strategy",
                "dfs",
                "--store",
                "bitstate",
                "--bitstate-size",
                "1",
                "--bitstate-k",
                "1",
                "--json");
        assertEquals(0, result.exitCode(), result.output());
        assertEquals("", result.stderr());
        var rows = JsonParser.parseString(result.stdout()).getAsJsonObject().getAsJsonArray("benchmarks");
        assertEquals(1, rows.size());
        var row = rows.get(0).getAsJsonObject();
        assertEquals("deadlock", row.get("bug").getAsString());
        var metrics = row.getAsJsonObject("bitstateMetrics");
        assertEquals(1, metrics.get("bitCount").getAsInt());
        assertEquals(1.0, metrics.get("bitDensity").getAsDouble());
        // One mark, one bit and one probe give 1 - exp(-1), rounded to six places in JSON.
        assertEquals(0.632121, metrics.get("falsePositiveRate").getAsDouble());
    }

    /** Validate bytecode options before trying to open the class path. */
    @Test
    void bytecodeOptionBoundaries() {
        reject("BYTECODE: Missing value for --class-path", "--class-path");
        reject("BYTECODE: Missing value for --bytecode", "--bytecode", "--json");
        reject("BYTECODE: Duplicate --class-path", "--class-path", "a", "--class-path", "b");
        for (var flag : List.of("--bitstate-size", "--bitstate-k")) {
            reject(
                    "BYTECODE: Positive --bitstate-size and --bitstate-k required",
                    "--class-path",
                    "missing",
                    "--bytecode",
                    "Fixture",
                    flag,
                    "0");
            reject(
                    "BYTECODE: Bitstate options require --store bitstate",
                    "--bytecode",
                    "Fixture",
                    "--class-path",
                    "missing",
                    flag,
                    "1");
        }
    }

    /** Bytecode without --json emits a report with concrete artifact evidence.
     * @param directory fixture workspace
     * @throws IOException if compilation fails */
    @Test
    void bytecodeMarkdown(@TempDir Path directory) throws IOException {
        var classes = BytecodeFixtures.compile(directory, 17, """
            @Model public class Fixture {public Fixture(){}@Actor(id=0)public void actor(){}}
            """);
        var result = invoke("--bytecode", "Fixture", "--class-path", classes.toString());
        assertEquals(0, result.exitCode(), result.output());
        assertEquals("", result.stderr());
        assertTrue(result.stdout().startsWith("# interleave Benchmark Report"));
        assertTrue(result.stdout().contains("## BYTECODE evidence"));
    }

    /** Every generation option takes a value. Only template identifiers accept text. */
    @Test
    void generationDiagnostics() {
        reject("--template requires value", "generate", "--template");
        for (var flag : List.of("--count", "--seed", "--max-steps", "--max-states", "--threads")) {
            reject(flag + " requires value", "generate", flag);
            reject(flag + " requires an integer", "generate", flag, "invalid");
        }
        reject("count must be in [1, 10000]", "generate", "--template", "unknown", "--count", "0");
        reject("maxStepsPerThread must be in [1, 20]", "generate", "--template", "counter-race", "--max-steps", "21");
        reject("maxStates must be in [1, 1000000]", "generate", "--template", "counter-race", "--max-states", "0");
        reject("threadCount must be in [1, 4]", "generate", "--template", "counter-race", "--threads", "5");
        reject("Unknown template: unknown. Known: [lost-update, counter-race]", "generate", "--template", "unknown");
    }

    /** A one-step limit fixes the program shape and a one-state budget forces truncation. */
    @Test
    void generatedCorpusHonorsOptions() {
        var result = invoke(
                "generate",
                "--template",
                "counter-race",
                "--count",
                "2",
                "--seed",
                "4294967297",
                "--threads",
                "3",
                "--max-steps",
                "1",
                "--max-states",
                "1");
        assertEquals(0, result.exitCode(), result.output());
        assertEquals("", result.stderr());
        var entries = JsonParser.parseString(result.stdout()).getAsJsonArray();
        assertEquals(2, entries.size());
        for (int i = 0; i < entries.size(); i++) {
            var entry = entries.get(i).getAsJsonObject();
            assertEquals(i, entry.get("index").getAsInt());
            assertEquals("counter-race", entry.get("templateId").getAsString());
            assertEquals(4294967297L, entry.get("seed").getAsLong());
            assertEquals(3, entry.get("threadCount").getAsInt());
            assertEquals(3, entry.get("totalSteps").getAsInt());
            assertEquals("TRUNCATED", entry.get("expectedVerdict").getAsString());
            assertTrue(entry.get("truncated").getAsBoolean());
        }
    }
}
