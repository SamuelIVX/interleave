/** Randomized concurrent differential testing across reference, batched, DFS, DPOR, and bitstate. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.samhb.interleave.InterleaveRunner;
import dev.samhb.interleave.Strategy;
import dev.samhb.interleave.TestResult;
import dev.samhb.interleave.TraceRecord;
import dev.samhb.interleave.search.TraceReplayer;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Generates bounded 2-3 actor Java fixtures and checks differential soundness across execution
 * granularities and strategies.
 *
 * <p>Uses a fixed seed ({@code 20261225}) during ordinary test runs; nightly fuzzing overrides
 * {@code -DfuzzSeed} and {@code -DfuzzCount}.
 */
final class BytecodeDifferentialFuzzTest {
    private static final BytecodeExplorer.Budget BUDGET = new BytecodeExplorer.Budget(100_000, 64L * 1024 * 1024);

    /**
     * Generates bounded 2-3 actor concurrent fixtures and checks normalized outcome equality across
     * {@code REFERENCE}, {@code BATCHED}, {@code DPOR} (when admitted or falling back), and
     * {@code BITSTATE} soundness with strict replay.
     *
     * <p>Controlled by {@code -DfuzzSeed} (default {@code 20261225}) and {@code -DfuzzCount}
     * (default {@code 16}, allowed {@code 1..500}).
     *
     * @param tempDir JUnit-managed temporary compilation directory
     * @throws IOException if fixture compilation or loading fails
     */
    @Test
    void randomizedConcurrentFixturesAgreeAcrossModesStrategiesAndBitstate(@TempDir Path tempDir) throws IOException {
        long seed = parseLongProperty("fuzzSeed", 20261225L);
        int count = parseIntProperty("fuzzCount", 16);
        assertTrue(count > 0 && count <= 500, "fuzzCount must be in 1..500");

        int observedViolations = 0;
        Random rng = new Random(seed);
        for (int i = 0; i < count; i++) {
            String className = "Fixture";
            String source = generateFixture(className, rng, i);
            String context = "seed=" + seed + " index=" + i + "\n" + source;

            Path classDir = tempDir.resolve("fuzz-" + i);
            Path classes = BytecodeFixtures.compile(classDir, 17, source);
            BytecodeProgram program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());

            // 1. REFERENCE vs BATCHED exact exhaustive normalized outcome sets must match.
            BytecodeExplorer.Result reference =
                    new BytecodeExplorer(program, BytecodeScheduler.Mode.REFERENCE).explore(BUDGET);
            BytecodeExplorer.Result batched =
                    new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED).explore(BUDGET);
            assertTrue(reference.exhaustive(), "REFERENCE traversal was not exhaustive: " + context);
            assertTrue(batched.exhaustive(), "BATCHED traversal was not exhaustive: " + context);
            Set<BytecodeExplorer.Outcome> refOutcomes = outcomesOf(reference);
            Set<BytecodeExplorer.Outcome> batOutcomes = outcomesOf(batched);
            assertEquals(refOutcomes, batOutcomes, "REFERENCE vs BATCHED mismatch for " + context);

            // 2. Direct DPOR outcome comparison against exhaustive REFERENCE.
            BytecodeDporAnalysis.Decision decision = BytecodeDporAnalysis.analyze(program);
            BytecodeExplorer.Result dporExact = new BytecodeExplorer(
                            program,
                            BytecodeScheduler.Mode.BATCHED,
                            null,
                            false,
                            null,
                            decision.admitted() ? decision : null)
                    .explore(BUDGET);
            assertTrue(dporExact.exhaustive(), "DPOR traversal was not exhaustive: " + context);
            assertEquals(refOutcomes, outcomesOf(dporExact), "REFERENCE vs DPOR outcome mismatch: " + context);

            // 3. Public DFS and DPOR verdicts must match the exhaustive reference outcomes.
            boolean expectedViolation = refOutcomes.stream()
                    .anyMatch(o -> o.kind() == BytecodeExplorer.Kind.CHECK_FALSE
                            || o.kind() == BytecodeExplorer.Kind.UNCAUGHT_EXCEPTION);
            boolean expectedDeadlock = refOutcomes.stream().anyMatch(o -> o.kind() == BytecodeExplorer.Kind.DEADLOCK);
            TestResult dfsResult = InterleaveRunner.builder()
                    .strategy(Strategy.DFS)
                    .maxStates(50_000)
                    .build()
                    .runBytecode(program);
            TestResult dporResult = InterleaveRunner.builder()
                    .strategy(Strategy.DPOR)
                    .maxStates(50_000)
                    .build()
                    .runBytecode(program);
            assertEquals(expectedViolation, dfsResult.hasViolation(), "DFS violation vs reference: " + context);
            assertEquals(expectedViolation, dporResult.hasViolation(), "DPOR violation vs reference: " + context);
            assertEquals(
                    expectedDeadlock, !dfsResult.deadlockedTraces().isEmpty(), "DFS deadlock vs reference: " + context);
            assertEquals(
                    expectedDeadlock,
                    !dporResult.deadlockedTraces().isEmpty(),
                    "DPOR deadlock vs reference: " + context);

            // 4. Bitstate must never report an irreproducible violation/deadlock; replay every witness.
            TestResult bitstateResult = InterleaveRunner.builder()
                    .strategy(Strategy.DFS)
                    .bytecodeBitstate(1_000_003, 4)
                    .maxStates(50_000)
                    .build()
                    .runBytecode(program);
            if (bitstateResult.hasViolation()) {
                observedViolations++;
                assertTrue(expectedViolation, "Irreproducible BITSTATE violation: " + context);
                for (TraceRecord record : bitstateResult.failingTraces()) {
                    assertNotNull(new TraceReplayer().replayBytecode(program, TraceRecord.fromJson(record.toJson())));
                }
            }
            if (!bitstateResult.deadlockedTraces().isEmpty()) {
                assertTrue(expectedDeadlock, "Irreproducible BITSTATE deadlock: " + context);
                for (TraceRecord record : bitstateResult.deadlockedTraces()) {
                    assertNotNull(new TraceReplayer().replayBytecode(program, TraceRecord.fromJson(record.toJson())));
                }
            }
        }
        // When running a full batch, ensure at least one generated check actually violated and exercised replay.
        if (count >= 4) {
            assertTrue(observedViolations > 0, "Expected at least one violating fixture in seed=" + seed);
        }
    }

    /**
     * Strictly parses a base-10 {@code long} system property, returning {@code defaultValue} only
     * when the property is absent. Rejects blank, octal, malformed, or overflowing values.
     *
     * @param name system property name
     * @param defaultValue fallback used strictly when the property is unset
     * @return parsed base-10 value
     */
    static long parseLongProperty(String name, long defaultValue) {
        String raw = System.getProperty(name);
        if (raw == null) {
            return defaultValue;
        }
        return Long.parseLong(raw.trim());
    }

    /**
     * Strictly parses a base-10 {@code int} system property, returning {@code defaultValue} only
     * when the property is absent. Rejects blank, octal, malformed, or overflowing values.
     *
     * @param name system property name
     * @param defaultValue fallback used strictly when the property is unset
     * @return parsed base-10 value
     */
    static int parseIntProperty(String name, int defaultValue) {
        String raw = System.getProperty(name);
        if (raw == null) {
            return defaultValue;
        }
        return Integer.parseInt(raw.trim());
    }

    /**
     * Extracts the set of normalized terminal outcomes from an exploration result, ignoring
     * schedule differences and intermediate states.
     *
     * @param result completed exploration result
     * @return distinct normalized outcomes observed
     */
    private static Set<BytecodeExplorer.Outcome> outcomesOf(BytecodeExplorer.Result result) {
        Set<BytecodeExplorer.Outcome> set = new HashSet<>();
        for (BytecodeExplorer.Witness witness : result.witnesses()) {
            set.add(witness.outcome());
        }
        return set;
    }

    /**
     * Generates one self-contained Java 17 {@code @Model} fixture source string.
     *
     * <p>Index {@code 0} emits an explicit two-actor lost-update fixture checking {@code x == 2}
     * (guaranteed violation exposing {@code x == 1}). Remaining even indices stay lock-free to
     * exercise admitted DPOR; odd indices may include nested {@code synchronized} blocks. Consumes
     * randomness deterministically from {@code rng}.
     *
     * @param className public class name (must match the compiled filename)
     * @param rng seeded randomness source mutated per generated branch
     * @param index fixture index within the current fuzz batch
     * @return Java source text (without package declaration)
     */
    private static String generateFixture(String className, Random rng, int index) {
        if (index == 0) {
            return "@Model\n"
                    + "public final class " + className + " {\n"
                    + "    public int x;\n"
                    + "    public " + className + "() {}\n"
                    + "    @Actor(id = 0) public void actor0() { x = x + 1; }\n"
                    + "    @Actor(id = 1) public void actor1() { x = x + 1; }\n"
                    + "    @Check public boolean invariant() { return x == 2; }\n"
                    + "}\n";
        }
        // Keep ~half of programs lock-free/forward-only so admitted DPOR is exercised directly.
        boolean useMonitors = (index % 2 == 1) && rng.nextBoolean();
        int actors = (index % 3 == 0 && !useMonitors) ? 3 : 2;
        int targetSum = actors + rng.nextInt(2);

        StringBuilder sb = new StringBuilder();
        sb.append("@Model\n");
        sb.append("public final class ").append(className).append(" {\n");
        sb.append("    public int x;\n");
        sb.append("    public int y;\n");
        if (useMonitors) {
            sb.append("    private final Object lockA = new Object();\n");
            sb.append("    private final Object lockB = new Object();\n");
        }
        sb.append("    public ").append(className).append("() {}\n");

        for (int a = 0; a < actors; a++) {
            sb.append("    @Actor(id = ").append(a).append(")\n");
            sb.append("    public void actor").append(a).append("() {\n");
            if (useMonitors) {
                boolean reverseOrder = (a % 2 == 1) && rng.nextBoolean();
                String outer = reverseOrder ? "lockB" : "lockA";
                String inner = reverseOrder ? "lockA" : "lockB";
                sb.append("        synchronized (").append(outer).append(") {\n");
                sb.append("            x = x + 1;\n");
                if (rng.nextBoolean()) {
                    sb.append("            synchronized (").append(inner).append(") {\n");
                    sb.append("                y = y + x;\n");
                    sb.append("            }\n");
                }
                sb.append("        }\n");
            } else {
                int r = rng.nextInt(3);
                if (r == 0) {
                    sb.append("        x = x + 1;\n");
                } else if (r == 1) {
                    sb.append("        int tmp = x;\n");
                    sb.append("        x = tmp + 1;\n");
                } else {
                    sb.append("        if (y == 0) {\n");
                    sb.append("            x = x + 1;\n");
                    sb.append("        } else {\n");
                    sb.append("            y = y + 1;\n");
                    sb.append("        }\n");
                }
            }
            sb.append("    }\n");
        }

        sb.append("    @Check\n");
        sb.append("    public boolean invariant() {\n");
        sb.append("        return x >= 0 && x <= ").append(targetSum).append(";\n");
        sb.append("    }\n");
        sb.append("}\n");
        return sb.toString();
    }
}
