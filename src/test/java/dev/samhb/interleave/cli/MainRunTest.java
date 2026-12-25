package dev.samhb.interleave.cli;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.bugs.BenchmarkProgram;
import dev.samhb.interleave.format.SourceProgramLoader;
import dev.samhb.interleave.report.BenchmarkResult;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Contracts for reusable CLI execution without terminating its caller. */
class MainRunTest {
    /** A symmetric model alone cannot certify an arbitrary property. */
    @Test
    void symmetryValidatesTheSelectedProperty() {
        var source = new SourceProgramLoader()
                .load("program pair { shared int x = 0; "
                        + "thread 0 { atomic { x = 1; } } thread 1 { atomic { x = 1; } } }");
        assertDoesNotThrow(() -> Main.validateSymmetry(source));
        var custom = new BenchmarkProgram("pair", source.program(), null, (state, config) -> true);
        var failure = assertThrows(IllegalArgumentException.class, () -> Main.validateSymmetry(custom));
        assertTrue(failure.getMessage().contains("custom callbacks"));
    }

    /** Only argument failures from benchmark execution become diagnostics. */
    @Test
    void benchmarkFailureKeepsMessageAndStatus() {
        var output = new ByteArrayOutputStream();
        var errors = new ByteArrayOutputStream();
        try (var out = new PrintStream(output);
                var err = new PrintStream(errors)) {
            assertEquals(
                    1,
                    Main.writeReport(
                            () -> {
                                throw new IllegalArgumentException("invalid benchmark");
                            },
                            null,
                            false,
                            null,
                            null,
                            out,
                            err));
            assertEquals("Error: invalid benchmark" + System.lineSeparator(), errors.toString(StandardCharsets.UTF_8));
            assertEquals(0, output.size());
            var unexpected = new IllegalStateException();
            assertSame(
                    unexpected,
                    assertThrows(
                            IllegalStateException.class,
                            () -> Main.writeReport(
                                    () -> {
                                        throw unexpected;
                                    },
                                    null,
                                    false,
                                    null,
                                    null,
                                    out,
                                    err)));
        }
    }

    /** An incomplete verdict on its own is insufficient for simplification. */
    @Test
    void missingCutoffTraceIsAControlledError() {
        var source =
                new SourceProgramLoader().load("program single { shared int x = 0; thread 0 { atomic { x = 1; } } }");
        var row = new BenchmarkResult("DFS", "single", 1, 0, 0, "INCOMPLETE");
        var output = new ByteArrayOutputStream();
        var errors = new ByteArrayOutputStream();
        try (var out = new PrintStream(output);
                var err = new PrintStream(errors)) {
            assertEquals(
                    1,
                    assertDoesNotThrow(() ->
                            Main.writeReport(() -> List.of(row), source, true, "--simplify-cutoff", null, out, err)));
            assertEquals(0, output.size());
            assertEquals(
                    "Error: --simplify-cutoff requires an INCOMPLETE selected run with cutoff evidence"
                            + System.lineSeparator(),
                    errors.toString(StandardCharsets.UTF_8));
        }
    }

    /** A controlled failure must return immediately and preserve caller-owned streams. */
    @Test
    void failureReturnsWithoutClosingStreams() {
        var output = new ByteArrayOutputStream();
        var errors = new ByteArrayOutputStream();
        var out = new PrintStream(output, true, StandardCharsets.UTF_8);
        var err = new PrintStream(errors, true, StandardCharsets.UTF_8);
        assertEquals(1, Main.run(new String[] {"--store"}, out, err));
        assertEquals("", output.toString(StandardCharsets.UTF_8));
        assertEquals(
                "Error: --store requires a value (exact|bitstate)" + System.lineSeparator(),
                errors.toString(StandardCharsets.UTF_8));
        out.print("still open");
        err.print("still open");
        assertFalse(out.checkError());
        assertFalse(err.checkError());
        assertEquals("still open", output.toString(StandardCharsets.UTF_8));
    }

    /** Options and failure state do not leak between repeated invocations. */
    @Test
    void invocationsKeepOptionsAndStreamsLocal() {
        var first = CliTestSupport.invoke("generate", "--template", "lost-update", "--count", "1", "--seed", "17");
        assertEquals(0, first.exitCode(), first.output());
        assertEquals(
                1,
                com.google.gson.JsonParser.parseString(first.stdout())
                        .getAsJsonArray()
                        .size());
        assertEquals("", first.stderr());
        var failure = CliTestSupport.invoke("generate", "--count", "bad", "--template", "lost-update");
        assertEquals(1, failure.exitCode());
        assertEquals("", failure.stdout());
        assertEquals("Error: --count requires an integer" + System.lineSeparator(), failure.stderr());
        assertEquals(
                first, CliTestSupport.invoke("generate", "--template", "lost-update", "--count", "1", "--seed", "17"));
    }

    /** Usage belongs to stdout while diagnostics precede it in the combined transcript. */
    @Test
    void outputDestinationsAndValidationOrderAreStable() {
        var empty = CliTestSupport.invoke();
        assertEquals(1, empty.exitCode());
        assertTrue(empty.stdout().startsWith("Usage: interleave <bug-name>"));
        String sectionBreak = System.lineSeparator().repeat(2);
        assertTrue(empty.stdout().contains(sectionBreak + "Flags:"));
        assertTrue(empty.stdout().contains(sectionBreak + "Available bugs:"));
        for (String option : List.of(
                "interleave --file <path>",
                "interleave --source <path.ilv>",
                "interleave --bytecode <binary-name>",
                "BYTECODE: bounded",
                "interleave --all",
                "interleave generate --template",
                "Flags:",
                "--shortest-cutoff N",
                "--json ",
                "--symmetry ",
                "--simplify-cutoff ",
                "--store exact|bitstate",
                "--strategy DFS|STATIC_POR|DPOR|CONTEXT_BOUNDED",
                "--max-preemptions N",
                "--iterative-deepening ",
                "--bitstate-size N",
                "--bitstate-k N",
                "--all ")) {
            assertTrue(
                    empty.stdout().lines().map(String::stripLeading).anyMatch(line -> line.startsWith(option)), option);
        }
        assertEquals("", empty.stderr());
        var unknown = CliTestSupport.invoke("--unknown", "--store");
        assertEquals(1, unknown.exitCode());
        assertTrue(unknown.stderr().contains("Error: unknown flag '--unknown'"), unknown.stderr());
        assertEquals(empty.stdout(), unknown.stdout());
        assertEquals(unknown.stderr() + unknown.stdout(), unknown.output());
        var noSelection = CliTestSupport.invoke("--json");
        assertEquals(1, noSelection.exitCode());
        assertEquals(
                "Error: specify a bug name, --file, --source, or --all" + System.lineSeparator(), noSelection.stderr());
        assertEquals(empty.stdout(), noSelection.stdout());
    }

    /** An unknown bug lists the same choices as help without emitting a benchmark report. */
    @Test
    void unknownBugListsAvailableNames() {
        var available = CliTestSupport.invoke()
                .stdout()
                .lines()
                .filter(line -> line.startsWith("Available bugs: "))
                .findFirst()
                .orElseThrow();
        assertTrue(available.contains("peterson"));
        assertTrue(available.contains("torn-counter"));
        var result = CliTestSupport.invoke("unknown-bug");
        assertEquals(1, result.exitCode());
        assertEquals("", result.stdout());
        assertEquals(
                List.of("Unknown bug: unknown-bug", available),
                result.stderr().lines().toList());
    }

    /** Generation usage lists the templates, options and defaults on both selection errors. */
    @Test
    void generationHelp() {
        var missing = CliTestSupport.invoke("generate");
        assertEquals(1, missing.exitCode());
        assertEquals("Error: --template is required" + System.lineSeparator(), missing.stderr());
        assertTrue(missing.stdout().startsWith("Usage: interleave generate --template <id>"));
        for (String detail : List.of(
                "Flags:",
                "available: lost-update, counter-race",
                "--count N",
                "--seed N",
                "--max-steps N",
                "--max-states N",
                "--threads N",
                "default 42",
                "default 10000")) {
            assertTrue(missing.stdout().contains(detail), detail);
        }
        var unknown = CliTestSupport.invoke("generate", "--other");
        assertEquals(1, unknown.exitCode());
        assertEquals("Error: unknown flag '--other' for generate" + System.lineSeparator(), unknown.stderr());
        assertEquals(missing.stdout(), unknown.stdout());
        assertEquals(unknown.stderr() + missing.stdout(), unknown.output());
    }
}
