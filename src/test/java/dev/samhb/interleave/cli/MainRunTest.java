package dev.samhb.interleave.cli;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Contracts for reusable CLI execution without terminating its caller. */
class MainRunTest {
    /** A controlled failure must return immediately and preserve caller-owned streams. */
    @Test void failureReturnsWithoutClosingStreams() {
        var output = new ByteArrayOutputStream();
        var errors = new ByteArrayOutputStream();
        var out = new PrintStream(output, true, StandardCharsets.UTF_8);
        var err = new PrintStream(errors, true, StandardCharsets.UTF_8);
        assertEquals(1, Main.run(new String[]{"--store"}, out, err));
        assertEquals("", output.toString(StandardCharsets.UTF_8));
        assertEquals("Error: --store requires a value (exact|bitstate)" + System.lineSeparator(), errors.toString(StandardCharsets.UTF_8));
        out.print("still open");
        err.print("still open");
        assertFalse(out.checkError());
        assertFalse(err.checkError());
        assertEquals("still open", output.toString(StandardCharsets.UTF_8));
    }

    /** Options and failure state do not leak between repeated invocations. */
    @Test void invocationsKeepOptionsAndStreamsLocal() {
        var first = CliTestSupport.invoke("generate", "--template", "lost-update", "--count", "1", "--seed", "17");
        assertEquals(0, first.exitCode(), first.output());
        assertEquals(1, com.google.gson.JsonParser.parseString(first.stdout()).getAsJsonArray().size());
        assertEquals("", first.stderr());
        var failure = CliTestSupport.invoke("generate", "--count", "bad", "--template", "lost-update");
        assertEquals(1, failure.exitCode());
        assertEquals("", failure.stdout());
        assertEquals("Error: --count requires an integer" + System.lineSeparator(), failure.stderr());
        assertEquals(first, CliTestSupport.invoke("generate", "--template", "lost-update", "--count", "1", "--seed", "17"));
    }

    /** Usage belongs to stdout while diagnostics precede it in the combined transcript. */
    @Test void outputDestinationsAndValidationOrderAreStable() {
        var empty = CliTestSupport.invoke();
        assertEquals(1, empty.exitCode());
        assertTrue(empty.stdout().startsWith("Usage: interleave"));
        assertEquals("", empty.stderr());
        var unknown = CliTestSupport.invoke("--unknown", "--store");
        assertEquals(1, unknown.exitCode());
        assertTrue(unknown.stderr().contains("Error: unknown flag '--unknown'"), unknown.stderr());
        assertTrue(unknown.stdout().startsWith("Usage: interleave"));
        assertEquals(unknown.stderr() + unknown.stdout(), unknown.output());
        var missing = CliTestSupport.invoke("generate");
        assertEquals(1, missing.exitCode());
        assertEquals("Error: --template is required" + System.lineSeparator(), missing.stderr());
        assertTrue(missing.stdout().startsWith("Usage: interleave generate"));
    }
}
