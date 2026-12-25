/** Isolated CLI argument-loop probe, outside PIT's application-test selection. */
package dev.samhb.mutationharness;

import dev.samhb.interleave.cli.CliTestSupport;

/** Confirms a precise assertion rather than treating a watchdog as a kill. */
public final class CliWorkProbe {
    /** Prevents construction of this process utility. */
    private CliWorkProbe() {}

    /** Exercises two valid options whose reversed second increment revisits the first.
     * @param args optional unknown-name diagnostic mode
     * @throws AssertionError for an unexpected runner result or assertion */
    public static void main(String[] args) {
        System.out.println("READY");
        try {
            boolean unknown = args.length > 0 && args[0].equals("unknown");
            var result = unknown
                    ? CliTestSupport.invoke("__interleave_unknown__")
                    : CliTestSupport.invoke("--store", "exact", "--max-preemptions", "0");
            if (unknown) {
                if (result.exitCode() != 1 || !result.stderr().contains("Unknown bug: __interleave_unknown__"))
                    throw new AssertionError("Wrong unknown-name diagnostic");
                System.out.println("UNKNOWN_NAME");
                return;
            }
            if (result.exitCode() != 1 || !result.stderr().contains("specify a bug name"))
                throw new AssertionError("Wrong normal CLI validation");
            System.out.println("CONTROLLED_FAILURE");
        } catch (AssertionError failure) {
            if (!"CLI argument processing exceeded its finite input bound".equals(failure.getMessage())) throw failure;
            System.out.println("BOUND_EXCEEDED");
        }
    }
}
