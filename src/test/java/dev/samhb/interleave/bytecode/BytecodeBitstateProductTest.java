/** Independent finite-universe checks for bytecode DFS/CBS/DPOR products and deliberate collisions. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.*;
import dev.samhb.interleave.search.TraceReplayer;
import java.io.*;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeBitstateProductTest {
    /** Storage and strategy domains reject inconsistent selections before retaining any state. */
    @Test
    void bytecodeBitstateEncodesCompleteStrategyProducts() {
        for (int[] invalid : new int[][] {{-1, 1}, {1, -1}, {0, 1}, {1, 0}})
            assertThrows(IllegalArgumentException.class, () -> new BytecodeMembership(invalid[0], invalid[1]));
        assertThrows(
                IllegalArgumentException.class, () -> new BytecodeMembership(1, 1).encode(new byte[] {1}, 0, -1, 0, 0));
        // Literal protocol vectors, not synthetic execution evidence.
        var exact = new BytecodeMembership(0, 0);
        var approximate = new BytecodeMembership(1009, 2);
        byte[] state = {1, 2, 3};
        assertArrayEquals(new byte[] {1, 2, 3}, exact.encode(state, null, -1, 0, null));
        assertArrayEquals(new byte[] {1, 2, 3, 0, 0, 0, 0, 0, 0, 0, 1}, exact.encode(state, 1, 0, 1, null));
        assertArrayEquals(new byte[] {1, 2, 3, 0, 0, 0, 2}, exact.encode(state, null, -1, 0, 2));
        assertArrayEquals(new byte[] {0, 1, 2, 3}, approximate.encode(state, null, -1, 0, null));
        assertArrayEquals(
                new byte[] {1, 1, 2, 3, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 1}, approximate.encode(state, 1, 0, 1, null));
        assertArrayEquals(new byte[] {2, 1, 2, 3, 0, 0, 0, 2}, approximate.encode(state, null, -1, 0, 2));
    }

    /** The complete conservative context universe has a private probe per key even after all others.
     * Thus no ordering or cross-domain subset can produce a false-positive decision on this fixture.
     * @param directory compiler workspace
     * @throws Exception for fixture/independent encoding failures */
    @Test
    void independentZeroCollisionUniverseMatchesExact(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 17, """
            @Model public class Fixture {public int x,y;public Fixture(){}
              @Actor(id=0)public void first(){x=1;}@Actor(id=1)public void second(){y=2;}}
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var certificate = BytecodeDporAnalysis.analyze(program);
        assertTrue(certificate.admitted());
        var states = states(program);
        var keys = new LinkedHashMap<String, byte[]>();
        for (var state : states) {
            byte[] canonical = state.canonicalBytes();
            add(keys, canonical, null, -1, 0, null);
            for (int bound = 0; bound <= 1; bound++)
                for (int last = -1; last < 2; last++)
                    for (int cost = 0; cost <= bound; cost++) add(keys, canonical, bound, last, cost, null);
            for (int mask = 0; mask < 4; mask++) add(keys, canonical, null, -1, 0, mask);
        }
        int bits = 1_000_003, hashes = 4;
        int[] owners = new int[bits];
        var probes = new ArrayList<Set<Integer>>();
        for (byte[] key : keys.values()) {
            var positions = positions(key, bits, hashes);
            probes.add(positions);
            for (int position : positions) owners[position]++;
        }
        int falsePositives = 0;
        for (var positions : probes)
            if (positions.stream().noneMatch(position -> owners[position] == 1)) falsePositives++;
        assertEquals(0, falsePositives, "Full other-key universe must leave a private probe for every key");
        java.nio.file.Files.createDirectories(Path.of("build"));
        java.nio.file.Files.write(
                dev.samhb.interleave.TestArtifacts.path("build/bytecode-bitstate-universe.hex"), keys.keySet());
        var store = new BytecodeMembership(bits, hashes);
        store.clear();
        for (byte[] key : keys.values()) {
            assertFalse(store.contains(key));
            store.add(key);
            assertTrue(store.contains(key));
        }
        store.clear();
        for (byte[] key : keys.values()) assertFalse(store.contains(key));
        for (int mode = 0; mode < 3; mode++) {
            Integer bound = mode == 1 ? 1 : null;
            var decision = mode == 2 ? certificate : null;
            var exact = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED, null, false, bound, decision)
                    .explore(100000);
            var approximate = new BytecodeExplorer(
                            program, BytecodeScheduler.Mode.BATCHED, null, false, bound, decision, bits, hashes)
                    .explore(100000);
            assertTrue(exact.traversalComplete());
            assertTrue(approximate.traversalComplete());
            assertFalse(approximate.exhaustive());
            assertEquals(outcomes(exact), outcomes(approximate));
            // 15,625 full 64-bit words plus one partial word = 125,008 bytes.
            // Independently: 125,001 byte ceiling, then round to an eight-byte word.
            assertEquals(125008, approximate.metrics().retainedKeyBytes());
        }
    }

    /** One bit intentionally suppresses real behavior; no concrete witness or exact PASS is invented.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void collisionsNeverInventWitnesses(@TempDir Path directory) throws Exception {
        var program =
                BytecodeLoader.load(BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {public int x;public Fixture(){}@Actor(id=0)public void actor(){x=1;}
              @Check public boolean check(){return x==0;}}
            """), "Fixture", BytecodeLimits.defaults());
        var exact = InterleaveRunner.builder().build().runBytecode(program);
        assertTrue(exact.hasViolation());
        // Synthetic metadata only: two occupied positions among eight give1/4 density; four
        // occupied ordered pairs among64 give1/16 idealized two-probe coincidence, not coverage.
        assertThrows(NullPointerException.class, () -> new TestResult.BytecodeStorage(null, 8, 2, 2));
        var statistics = new TestResult.BytecodeStorage(exact.bytecodeIdentity(), 8, 2, 2);
        assertEquals(0.25, statistics.density());
        assertEquals(0.0625, statistics.estimatedFalsePositiveRate());
        assertEquals(0.0, exact.bytecodeStorage().density());
        assertEquals(0.0, exact.bytecodeStorage().estimatedFalsePositiveRate());
        for (int[] invalid : new int[][] {{-1, 1, 0}, {1, -1, 0}, {0, 1, 0}, {1, 0, 0}, {1, 1, -1}, {1, 1, 2}})
            assertThrows(
                    IllegalArgumentException.class,
                    () -> new TestResult.BytecodeStorage(exact.bytecodeIdentity(), invalid[0], invalid[1], invalid[2]));
        for (var strategy : List.of(Strategy.DFS, Strategy.CONTEXT_BOUNDED, Strategy.DPOR)) {
            var builder = InterleaveRunner.builder().strategy(strategy).bytecodeBitstate(1, 1);
            if (strategy == Strategy.CONTEXT_BOUNDED) builder.maxPreemptions(1);
            var runner = builder.build();
            var result = runner.runBytecode(program);
            assertFalse(result.hasViolation());
            assertFalse(result.hasIncomplete());
            assertEquals(1, result.statesExplored());
            assertTrue(result.completedTraces().isEmpty());
            assertTrue(result.toJson().contains("APPROXIMATE_PASS"));
            assertEquals(1, result.bytecodeStorage().occupiedBits());
            assertEquals(1.0, result.bytecodeStorage().density());
            assertEquals(1.0, result.bytecodeStorage().estimatedFalsePositiveRate());
            assertThrows(
                    IllegalArgumentException.class,
                    () -> result.withBytecodeStorage(
                            new TestResult.BytecodeStorage(result.bytecodeIdentity(), 0, 0, 0)),
                    "Captured approximate precision cannot be upgraded");
            assertThrows(IllegalArgumentException.class, () -> result.withRunMetadata(false, null, false));
            assertEquals(result.statesExplored(), runner.runBytecode(program).statesExplored());
        }
        var approximate = InterleaveRunner.builder()
                .bytecodeBitstate(1_000_003, 4)
                .build()
                .runBytecode(program);
        assertTrue(approximate.hasViolation());
        for (var trace : approximate.failingTraces())
            assertEquals(
                    trace.states(),
                    new TraceReplayer().replayBytecode(program, trace).states());
        var iterative = InterleaveRunner.builder()
                .strategy(Strategy.CONTEXT_BOUNDED)
                .maxPreemptions(2)
                .iterativeDeepening(true)
                .bytecodeBitstate(1, 1)
                .build()
                .runBytecode(program);
        assertEquals(2, iterative.bytecodeIdentity().maxPreemptions());
        assertEquals(3, iterative.statesExplored());
    }

    /** Resource stops preflight filter allocation and retain concrete incomplete prefixes.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void filterBudgetAndExternalStopsStayIncomplete(@TempDir Path directory) throws Exception {
        var program = BytecodeLoader.load(
                BytecodeFixtures.compile(
                        directory,
                        21,
                        "@Model public class Fixture {public Fixture(){}@Actor(id=0)public void actor(){}}"),
                "Fixture",
                BytecodeLimits.defaults());
        var explorer =
                new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED, null, true, null, null, 1_000_003, 4);
        assertTrue(explorer.explore(100).traversalComplete());
        assertTrue(explorer.occupiedBits() > 0);
        int previous = explorer.occupiedBits();
        assertThrows(NullPointerException.class, () -> explorer.explore((BytecodeExplorer.Budget) null));
        assertEquals(previous, explorer.occupiedBits(), "A rejected budget must leave the last run intact");
        var stopped = explorer.explore(new BytecodeExplorer.Budget(100, 0));
        assertFalse(stopped.traversalComplete());
        assertEquals(0, explorer.occupiedBits());
        assertEquals("KEY_BYTES", stopped.witnesses().getFirst().outcome().interruption());
        // Independent word/byte arithmetic, cross-checked outside Java; never allocate huge arrays
        // in a mutation test whose purpose is to detect removal of that very preflight.
        assertEquals(268435460L, new BytecodeMembership(Integer.MAX_VALUE, 1).requiredBytes());
        assertEquals(8589934596L, new BytecodeMembership(1, Integer.MAX_VALUE).requiredBytes());
        // One eight-byte filter word and one four-byte scratch index fit exactly.
        var exact = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED, null, true, null, null, 64, 1);
        assertTrue(exact.explore(new BytecodeExplorer.Budget(100, 12)).traversalComplete());
        assertTrue(exact.occupiedBits() > 0);
        var scratchLimited =
                new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED, null, true, null, null, 1, 8);
        var scratchStop = scratchLimited.explore(new BytecodeExplorer.Budget(100, 16));
        assertFalse(scratchStop.traversalComplete());
        assertEquals(0, scratchLimited.occupiedBits());
        assertEquals("KEY_BYTES", scratchStop.witnesses().getFirst().outcome().interruption());
        var timed = InterleaveRunner.builder()
                .bytecodeBitstate(1009, 2)
                .maxTime(java.time.Duration.ZERO)
                .build()
                .runBytecode(program);
        assertTrue(timed.hasIncomplete());
        assertTrue(timed.limitExceeded());
        assertEquals(
                timed.incompleteTraces().getFirst().states(),
                new TraceReplayer()
                        .replayBytecode(program, timed.incompleteTraces().getFirst())
                        .states());
    }

    /** A later filter collision cannot erase a modeled cutoff already found at a lower bound.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void iterativeApproximationRetainsObservedCutoffs(@TempDir Path directory) throws Exception {
        var limits = new BytecodeLimits(8, 128, 8192, 32, 64, 256, 4096, 128, 8192, 1024);
        var program = BytecodeLoader.load(
                BytecodeFixtures.compile(
                        directory,
                        17,
                        "@Model public class Fixture {public Fixture(){}@Actor(id=0)public void first(){}@Actor(id=1)public void second(){while(true){}}}"),
                "Fixture",
                limits);
        int observedCases = 0;
        for (int bits = 2; bits <= 128; bits++) {
            var lower = InterleaveRunner.builder()
                    .strategy(Strategy.CONTEXT_BOUNDED)
                    .maxPreemptions(0)
                    .bytecodeBitstate(bits, 1)
                    .build()
                    .runBytecode(program);
            boolean observed = lower.incompleteTraces().stream()
                    .anyMatch(trace -> trace.bytecodeEvidence().terminal().cutoff() != null
                            && trace.bytecodeEvidence()
                                    .terminal()
                                    .cutoff()
                                    .reason()
                                    .equals("INSTRUCTION_FUEL"));
            if (!observed) continue;
            observedCases++;
            var iterative = InterleaveRunner.builder()
                    .strategy(Strategy.CONTEXT_BOUNDED)
                    .maxPreemptions(1)
                    .iterativeDeepening(true)
                    .bytecodeBitstate(bits, 1)
                    .build()
                    .runBytecode(program);
            assertTrue(
                    iterative.incompleteTraces().stream()
                            .anyMatch(
                                    trace -> trace.bytecodeEvidence().terminal().cutoff() != null
                                            && trace.bytecodeEvidence()
                                                    .terminal()
                                                    .cutoff()
                                                    .reason()
                                                    .equals("INSTRUCTION_FUEL")),
                    "Observed cutoff disappeared with filter bits=" + bits);
            for (var trace : iterative.incompleteTraces())
                assertEquals(
                        trace.states(),
                        new TraceReplayer().replayBytecode(program, trace).states());
        }
        assertTrue(observedCases > 0, "The fixture must actually exercise retained cutoffs");
    }

    /** Independently enumerates instruction states with the existing structural-string oracle key.
     * No production membership, scheduler, reducer or canonical-byte key selects this universe.
     * @param program finite two-actor fixture
     * @return every instruction/event state, a superset of production batched boundaries */
    private static List<BytecodeState> states(BytecodeProgram program) {
        var states = new ArrayList<BytecodeState>();
        var pending = new ArrayDeque<BytecodeState>();
        pending.add(program.initialState());
        var seen = new HashSet<String>();
        while (!pending.isEmpty()) {
            var state = pending.removeFirst();
            if (!seen.add(BytecodeInstructionOracle.key(state))) continue;
            assertTrue(seen.size() < 10000);
            states.add(state);
            for (int actor = 0; actor < 2; actor++)
                if (state.executions.get(actor).phase != BytecodeState.Phase.TERMINATED)
                    pending.add(OpcodeExecutor.step(program, state, actor).state());
        }
        return states;
    }

    /** Uses the documented byte-domain layout through a separate DataOutput encoder.
     * @param keys deduplicated conservative universe
     * @param canonical full value/continuation bytes, whose codec is covered by earlier milestones
     * @param bound context bound or null
     * @param last prior actor
     * @param cost consumed preemptions
     * @param mask complete actor-continuation sleep subset or null
     * @throws IOException for impossible in-memory stream failure */
    private static void add(Map<String, byte[]> keys, byte[] canonical, Integer bound, int last, int cost, Integer mask)
            throws IOException {
        var buffer = new ByteArrayOutputStream();
        var writer = new DataOutputStream(buffer);
        writer.writeByte(bound != null ? 1 : mask != null ? 2 : 0);
        writer.write(canonical);
        if (bound != null) {
            writer.writeInt(bound);
            writer.writeInt(last);
            writer.writeInt(cost);
        }
        if (mask != null) writer.writeInt(mask);
        writer.flush();
        byte[] expected = buffer.toByteArray();
        assertArrayEquals(expected, new BytecodeMembership(1_000_003, 4).encode(canonical, bound, last, cost, mask));
        keys.put(HexFormat.of().formatHex(expected), expected);
    }

    /** Derives signed Java polynomial and rotated probes independently of the filter implementation.
     * @param key independently encoded universe member
     * @param bits logical filter positions
     * @param hashes probe count
     * @return distinct positions, so a duplicate probe cannot masquerade as another key owner */
    private static Set<Integer> positions(byte[] key, int bits, int hashes) {
        int hash = 1;
        for (byte value : key) hash = 31 * hash + value;
        int second = (hash << 17) | (hash >>> 15);
        if (second == 0) second = 1;
        var positions = new HashSet<Integer>();
        for (int i = 0; i < hashes; i++) positions.add(Math.floorMod(hash + i * second, bits));
        return positions;
    }

    /** Projects only relevant terminal observations, not scheduling or local snapshot counts.
     * @param result actual search
     * @return normalized outcomes */
    private static Set<BytecodeExplorer.Outcome> outcomes(BytecodeExplorer.Result result) {
        var outcomes = new HashSet<BytecodeExplorer.Outcome>();
        result.witnesses().forEach(w -> outcomes.add(w.outcome()));
        return outcomes;
    }
}
