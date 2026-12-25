package dev.samhb.interleave.cli;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

/** Test-only access to the CLI runner with separate and chronological output capture. */
public final class CliTestSupport {
    /** Prevents construction of this test utility. */
    private CliTestSupport() {}

    /** Executes the CLI without changing global streams.
     * @param arguments CLI arguments
     * @return status and captured output */
    public static Result invoke(String... arguments) {
        var output = new ByteArrayOutputStream();
        var errors = new ByteArrayOutputStream();
        var combined = new ByteArrayOutputStream();
        try (var out = capture(output, combined);
                var err = capture(errors, combined)) {
            int status = Main.run(arguments, out, err);
            return new Result(
                    status,
                    output.toString(StandardCharsets.UTF_8),
                    errors.toString(StandardCharsets.UTF_8),
                    combined.toString(StandardCharsets.UTF_8));
        }
    }

    /** Captures a stream separately and in invocation order.
     * @param destination individual stream buffer
     * @param combined ordered shared buffer
     * @return UTF-8 stream owned by the invocation */
    private static PrintStream capture(ByteArrayOutputStream destination, ByteArrayOutputStream combined) {
        return new PrintStream(
                new OutputStream() {
                    /** Writes one byte to both captures.
                     * @param value byte to write */
                    @Override
                    public void write(int value) {
                        destination.write(value);
                        combined.write(value);
                    }
                    /** Writes a byte range to both captures.
                     * @param bytes input bytes
                     * @param offset first byte
                     * @param length number of bytes */
                    @Override
                    public void write(byte[] bytes, int offset, int length) {
                        destination.write(bytes, offset, length);
                        combined.write(bytes, offset, length);
                    }
                },
                true,
                StandardCharsets.UTF_8);
    }

    /** Captured invocation result.
     * @param exitCode controlled CLI status
     * @param stdout report and usage output
     * @param stderr diagnostic output
     * @param output chronological combined output */
    public record Result(int exitCode, String stdout, String stderr, String output) {}
}
