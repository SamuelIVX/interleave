/** Independent scheduling-cost enumeration and end-to-end bytecode CBS contracts. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.*;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** CBS must retain unexecuted omissions as well as actual failures. */
class BytecodeCbsOracleTest {
    /** Public selection exposes replayable zero-bound prefixes without executing the omitted choice.
     * @param directory compiler workspace
     * @throws Exception for compiler failures */
    @Test
    void preemptionCutoffOmitsUnexecutedChoice(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {public int x;public Fixture(){}
              @Actor(id=0)public void first(){x++;} @Actor(id=1)public void second(){x++;}}
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var result = InterleaveRunner.builder()
                .strategy(Strategy.CONTEXT_BOUNDED)
                .maxPreemptions(0)
                .build()
                .runBytecode(program);
        assertEquals(Strategy.CONTEXT_BOUNDED, result.strategy());
        assertTrue(result.hasIncomplete());
        assertFalse(result.limitExceeded());
        assertFalse(result.completedTraces().isEmpty());
        var prefix = result.incompleteTraces().stream()
                .filter(t -> t.bytecodeEvidence().terminal().cutoff() != null
                        && t.bytecodeEvidence().terminal().cutoff().reason().equals("PREEMPTION_BOUND"))
                .findFirst()
                .orElseThrow();
        var replay = BytecodeRuntime.replay(program, prefix);
        assertEquals(
                prefix.bytecodeEvidence().terminal(), replay.bytecodeEvidence().replayObservation());
        var data = prefix.bytecodeEvidence();
        var end = data.terminal();
        var cutoff = end.cutoff();
        var at = cutoff.location();
        var wrongLocation = new dev.samhb.interleave.core.BytecodeEvidence.Cutoff(
                cutoff.reason(),
                new BytecodeLocation(at.owner(), at.name(), at.descriptor(), at.bci() + 1),
                cutoff.limit(),
                cutoff.required(),
                cutoff.remaining(),
                cutoff.budgetOwner());
        var badEnd = new dev.samhb.interleave.core.BytecodeEvidence.Terminal(
                "CUTOFF", end.actor(), null, wrongLocation, null, List.of(), null);
        var badData = new dev.samhb.interleave.core.BytecodeEvidence(
                4, data.identity(), data.transitions(), data.snapshots(), badEnd, null);
        var forged = new TraceRecord(
                prefix.threadIds(),
                prefix.outcomes(),
                prefix.outcome(),
                prefix.programHash(),
                prefix.states(),
                null,
                badData);
        assertThrows(
                dev.samhb.interleave.search.CorruptedTraceException.class,
                () -> BytecodeRuntime.replay(program, forged));
        for (var invalid : List.of(
                new dev.samhb.interleave.core.BytecodeEvidence.Cutoff(
                        cutoff.reason(), at, 1, 1, 0, cutoff.budgetOwner()),
                new dev.samhb.interleave.core.BytecodeEvidence.Cutoff(
                        cutoff.reason(), at, 0, 1, 0, 1 - cutoff.budgetOwner()))) {
            var terminal = new dev.samhb.interleave.core.BytecodeEvidence.Terminal(
                    "CUTOFF", end.actor(), null, invalid, null, List.of(), null);
            assertThrows(
                    IllegalArgumentException.class,
                    () -> new dev.samhb.interleave.core.BytecodeEvidence(
                            4, data.identity(), data.transitions(), data.snapshots(), terminal, null));
        }
        var bytes = new java.io.ByteArrayOutputStream();
        try (var out = new java.io.ObjectOutputStream(bytes)) {
            out.writeObject(prefix);
        }
        try (var in = new java.io.ObjectInputStream(new java.io.ByteArrayInputStream(bytes.toByteArray()))) {
            assertEquals(
                    prefix.states(),
                    BytecodeRuntime.replay(program, (TraceRecord) in.readObject())
                            .states());
        }
    }

    /** Four independent actor phases give hand/Python-enumerated context products at bounds0–2.
     * Higher-cost states are retained so an omitted choice below a dominated state remains visible.
     * @param directory compiler workspace
     * @throws Exception for compiler failures */
    @Test
    void distinctCostContextsRetainCutoffObligations(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {public Fixture(){}
              @Actor(id=0)public void first(){} @Actor(id=1)public void second(){}}
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        assertThrows(
                IllegalArgumentException.class,
                () -> new BytecodeExplorer(program, BytecodeScheduler.Mode.REFERENCE, null, false, -1));
        var timely = new BytecodeExplorer(
                        program, BytecodeScheduler.Mode.REFERENCE, java.time.Duration.ofDays(1), false, 0)
                .explore(1000);
        assertTrue(timely.traversalComplete(), "A positive one-day deadline must permit this tiny finite fixture");
        long[] states = {13, 29, 41}, transitions = {12, 30, 48};
        for (int bound = 0; bound <= 2; bound++) {
            var run = new BytecodeExplorer(program, BytecodeScheduler.Mode.REFERENCE, null, false, bound).explore(1000);
            assertEquals(states[bound], run.metrics().states());
            assertEquals(transitions[bound], run.metrics().transitions());
            assertTrue(run.traversalComplete());
            assertFalse(run.exhaustive());
            assertEquals(oracle(program, BytecodeScheduler.Mode.REFERENCE, bound), outcomes(run));
            if (bound == 0) {
                var first = run.witnesses().stream()
                        .filter(w -> w.outcome().cutoff() != null && w.outcome().actor() == 1)
                        .findFirst()
                        .orElseThrow();
                assertEquals(
                        List.of(0, 0),
                        first.schedule().stream()
                                .map(BytecodeExplorer.Selection::actor)
                                .toList(),
                        "Retain the first actual omitted-choice prefix, before actor0 publishes termination");
            }
        }
    }

    /** Exhaustive schedule-prefix enumeration has no membership/dominance pruning and independent cost arithmetic.
     * Reference and production modes are compared only to their own granularity, never to each other.
     * @param directory compiler workspace
     * @throws Exception for compiler failures */
    @Test
    void bytecodeCbsMatchesIndependentBoundedEnumeration(@TempDir Path directory) throws Exception {
        String[] bodies = {
            "public int x,y; @Actor(id=0)public void a(){x=1;x=2;} @Actor(id=1)public void b(){y=1;y=2;}",
            "public int x; @Actor(id=0)public void a(){int n=1;n+=2;x=n;} @Actor(id=1)public void b(){x=4;}",
            "public Object lock;public int x; @Actor(id=0)public void a(){synchronized(lock){synchronized(lock){x=1;}}} @Actor(id=1)public void b(){synchronized(lock){x=2;}}",
            "public int x,z; @Actor(id=0)public void a(){x=1/z;} @Actor(id=1)public void b(){x=2;}"
        };
        var measurements = new ArrayList<Map<String, Object>>();
        for (int fixture = 0; fixture < bodies.length; fixture++) {
            String constructor = fixture == 2 ? "public Fixture(){lock=new Object();}" : "public Fixture(){}";
            var classes = BytecodeFixtures.compile(
                    directory.resolve("case" + fixture),
                    26,
                    "@Model public class Fixture {" + constructor + bodies[fixture] + "}");
            var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
            for (var mode : BytecodeScheduler.Mode.values())
                for (int bound = 0; bound <= 2; bound++) {
                    long started = System.nanoTime();
                    var actual = new BytecodeExplorer(program, mode, null, false, bound).explore(100000);
                    measurements.add(Map.of(
                            "fixture",
                            fixture,
                            "mode",
                            mode.name(),
                            "bound",
                            bound,
                            "states",
                            actual.metrics().states(),
                            "transitions",
                            actual.metrics().transitions(),
                            "encodingCalls",
                            actual.metrics().encodingCalls(),
                            "encodingBytes",
                            actual.metrics().encodingBytes(),
                            "elapsedNanos",
                            System.nanoTime() - started));
                    assertTrue(actual.traversalComplete());
                    assertEquals(oracle(program, mode, bound), outcomes(actual), fixture + "/" + mode + "/" + bound);
                }
        }
        java.nio.file.Files.writeString(
                dev.samhb.interleave.TestArtifacts.path("build/bytecode-cbs-measurements.json"),
                new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(measurements));
    }

    /** Iterations own membership, share external budgets, and retain only the chosen bound's witnesses.
     * @param directory compiler workspace
     * @throws Exception for fixture/compiler failures */
    @Test
    void iterativeBytecodeCbsIsIsolated(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {public int x;public Fixture(){}
              @Actor(id=0)public void first(){x++;} @Actor(id=1)public void second(){x++;}
              @Check public boolean valid(){return x==2;}}
            """);
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var zero = InterleaveRunner.builder()
                .strategy(Strategy.CONTEXT_BOUNDED)
                .maxPreemptions(0)
                .build()
                .runBytecode(program);
        var one = InterleaveRunner.builder()
                .strategy(Strategy.CONTEXT_BOUNDED)
                .maxPreemptions(1)
                .build()
                .runBytecode(program);
        var runner = InterleaveRunner.builder()
                .strategy(Strategy.CONTEXT_BOUNDED)
                .maxPreemptions(2)
                .iterativeDeepening(true)
                .build();
        var actual = runner.runBytecode(program);
        assertFalse(zero.hasViolation());
        assertTrue(one.hasViolation());
        assertTrue(actual.hasViolation());
        assertEquals(1, actual.bytecodeIdentity().maxPreemptions());
        assertEquals(zero.statesExplored() + one.statesExplored(), actual.statesExplored());
        assertEquals(terminals(one), terminals(actual));
        assertEquals(terminals(actual), terminals(runner.runBytecode(program)));
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> runner.runBytecode(program));
            var second = pool.submit(() -> runner.runBytecode(program));
            assertEquals(terminals(first.get()), terminals(second.get()));
        }
        var limited = InterleaveRunner.builder()
                .strategy(Strategy.CONTEXT_BOUNDED)
                .maxPreemptions(2)
                .iterativeDeepening(true)
                .maxStates(zero.statesExplored() + 1)
                .build()
                .runBytecode(program);
        assertTrue(limited.limitExceeded());
        assertEquals(zero.statesExplored() + 1, limited.statesExplored());
        assertEquals(1, limited.bytecodeIdentity().maxPreemptions());
        for (var trace : limited.incompleteTraces()) BytecodeRuntime.replay(program, trace);
        var instant = InterleaveRunner.builder()
                .strategy(Strategy.CONTEXT_BOUNDED)
                .maxTime(java.time.Duration.ZERO)
                .build()
                .runBytecode(program);
        assertTrue(instant.limitExceeded());
        assertEquals(0, instant.statesExplored());
        assertEquals(
                "INTERRUPTED",
                instant.incompleteTraces()
                        .getFirst()
                        .bytecodeEvidence()
                        .terminal()
                        .kind());
        BytecodeRuntime.replay(program, instant.incompleteTraces().getFirst());
        var trace = actual.failingTraces().getFirst();
        var data = trace.bytecodeEvidence();
        var id = data.identity();
        var wrong = new dev.samhb.interleave.core.BytecodeEvidence.Identity(
                id.artifactDigest(),
                id.profileVersion(),
                id.modelClass(),
                id.actors(),
                id.checks(),
                id.limits(),
                id.mode(),
                id.requestedStrategy(),
                id.effectiveStrategy(),
                null,
                0);
        var forged = new dev.samhb.interleave.core.BytecodeEvidence(
                4, wrong, data.transitions(), data.snapshots(), data.terminal(), null);
        var record = new TraceRecord(
                trace.threadIds(),
                trace.outcomes(),
                trace.outcome(),
                trace.programHash(),
                trace.states(),
                null,
                forged);
        assertThrows(
                dev.samhb.interleave.search.CorruptedTraceException.class,
                () -> BytecodeRuntime.replay(program, record));
    }

    /** Fuel exhaustion is selected runtime behavior; a forbidden switch spends no actor work.
     * @param directory compiler workspace
     * @throws Exception for compiler failures */
    @Test
    void fuelAndPreemptionOmissionsCompeteWithoutFreezingActors(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {public int x;public Fixture(){}
              @Actor(id=0)public void spin(){for(;;){}} @Actor(id=1)public void publish(){x=1;}
              @Check(when=Check.When.ALWAYS) public boolean valid(){return x==0;}}
            """);
        var program = BytecodeLoader.load(
                classes, "Fixture", new BytecodeLimits(4, 128, 8192, 32, 64, 256, 4096, 128, 8192, 1024));
        for (var mode : BytecodeScheduler.Mode.values()) {
            var run = new BytecodeExplorer(program, mode, null, false, 0).explore(10000);
            assertEquals(oracle(program, mode, 0), outcomes(run));
            assertTrue(run.witnesses().stream().anyMatch(w -> w.outcome().kind() == BytecodeExplorer.Kind.CHECK_FALSE));
            var fuel = run.witnesses().stream()
                    .filter(w -> w.outcome().cutoff() != null
                            && w.outcome().cutoff().reason().equals("INSTRUCTION_FUEL"))
                    .findFirst()
                    .orElseThrow();
            assertEquals(4, fuel.state().executions.get(0).instructions);
            var omission = run.witnesses().stream()
                    .filter(w -> w.outcome().cutoff() != null
                            && w.outcome().cutoff().reason().equals("PREEMPTION_BOUND")
                            && w.outcome().actor() == 1)
                    .findFirst()
                    .orElseThrow();
            assertEquals(0, omission.state().executions.get(1).instructions);
            assertEquals(0, omission.state().executions.get(1).allocations);
        }
    }

    /** A fixed seed varies write values; failures identify a small reproducible generated fixture.
     * @param directory compiler workspace
     * @throws Exception for compiler failures */
    @Test
    void generatedStraightLineSchedulesMatchIndependentOracle(@TempDir Path directory) throws Exception {
        var random = new Random(9802026);
        for (int sample = 0; sample < 5; sample++) {
            int a = random.nextInt(7), b = random.nextInt(7), c = random.nextInt(7);
            String body =
                    "@Model public class Fixture {public int x,y;public Fixture(){} @Actor(id=0)public void a(){x=" + a
                            + ";y=" + b + ";} @Actor(id=1)public void b(){x=" + c + ";}}";
            var program = BytecodeLoader.load(
                    BytecodeFixtures.compile(directory.resolve("seed" + sample), 26, body),
                    "Fixture",
                    BytecodeLimits.defaults());
            for (int bound = 0; bound <= 2; bound++)
                assertEquals(
                        oracle(program, BytecodeScheduler.Mode.BATCHED, bound),
                        outcomes(new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED, null, false, bound)
                                .explore(10000)),
                        body + " bound=" + bound);
        }
    }

    /** Expired allowances stay expired even at the minimum representable duration.
     * Explicit elapsed values reproduce overflow without sleeps or an injected host clock.
     * @param directory compiler workspace
     * @throws Exception for compiler failures */
    @Test
    void expiredDeadlinesCannotOverflowIntoFutureIterations(@TempDir Path directory) throws Exception {
        assertEquals(java.time.Duration.ZERO, BytecodeRuntime.remainingTime(Long.MIN_VALUE, 1));
        assertEquals(java.time.Duration.ZERO, BytecodeRuntime.remainingTime(-1L, 1));
        assertEquals(java.time.Duration.ZERO, BytecodeRuntime.remainingTime(100L, 100));
        assertEquals(java.time.Duration.ofMillis(80), BytecodeRuntime.remainingTime(100L, 20));
        assertEquals(java.time.Duration.ofMillis(100), BytecodeRuntime.remainingTime(100L, -1));
        assertNull(BytecodeRuntime.remainingTime(null, 1));
        var classes = BytecodeFixtures.compile(
                directory, 26, "@Model public class Fixture {public Fixture(){}@Actor(id=0)public void a(){}}");
        var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        var result = InterleaveRunner.builder()
                .strategy(Strategy.CONTEXT_BOUNDED)
                .maxTime(java.time.Duration.ofMillis(Long.MIN_VALUE))
                .build()
                .runBytecode(program);
        assertTrue(result.limitExceeded());
        assertEquals(0, result.statesExplored());
        assertTrue(result.incompleteTraces().getFirst().threadIds().isEmpty());
        BytecodeRuntime.replay(program, result.incompleteTraces().getFirst());
    }

    /** Records actual coarse terminal identities for repeated/iterative runs without comparing schedule choice.
     * @param result public run
     * @return normalized terminal categories */
    private static Set<dev.samhb.interleave.core.BytecodeEvidence.Terminal> terminals(TestResult result) {
        var values = new HashSet<dev.samhb.interleave.core.BytecodeEvidence.Terminal>();
        for (var bucket : List.of(
                result.failingTraces(), result.deadlockedTraces(), result.completedTraces(), result.incompleteTraces()))
            for (var trace : bucket) values.add(trace.bytecodeEvidence().terminal());
        return values;
    }

    /** Collects normalized outcomes without schedules or local intermediate snapshots.
     * @param run real CBS run
     * @return set of normalized observations */
    private static Set<BytecodeExplorer.Outcome> outcomes(BytecodeExplorer.Result run) {
        var values = new HashSet<BytecodeExplorer.Outcome>();
        for (var witness : run.witnesses()) values.add(witness.outcome());
        return values;
    }

    /** Starts an independent enumeration with a small finite test-only prefix guard.
     * @param program fixture
     * @param mode selected granularity
     * @param bound selected context bound
     * @return independently enumerated outcomes */
    private static Set<BytecodeExplorer.Outcome> oracle(
            BytecodeProgram program, BytecodeScheduler.Mode mode, int bound) {
        var values = new HashSet<BytecodeExplorer.Outcome>();
        enumerate(
                program,
                new BytecodeScheduler(program, mode),
                program.initialState(),
                -1,
                bound,
                bound,
                values,
                new int[1]);
        return values;
    }

    /** Enumerates every schedule prefix, including higher-cost duplicates; no search keys are reused.
     * @param program fixture
     * @param scheduler common opcode semantics, not the CBS implementation
     * @param state isolated committed prefix
     * @param previous last selected actor
     * @param remaining remaining preemptions
     * @param bound original allowance
     * @param values normalized outcomes
     * @param prefixes finite test-only work guard */
    private static void enumerate(
            BytecodeProgram program,
            BytecodeScheduler scheduler,
            BytecodeState state,
            int previous,
            int remaining,
            int bound,
            Set<BytecodeExplorer.Outcome> values,
            int[] prefixes) {
        assertTrue(++prefixes[0] < 500000, "Tiny oracle exceeded its finite schedule population");
        var observed = BytecodeObservations.evaluate(program, state).outcome();
        if (observed != null) {
            values.add(observed);
            return;
        }
        var enabled = scheduler.choices(state);
        for (int actor : enabled) {
            boolean free = previous < 0 || previous == actor || !enabled.contains(previous);
            if (!free && remaining == 0) {
                var omitted = new BytecodeState.Cutoff(
                        "PREEMPTION_BOUND",
                        OpcodeExecutor.probe(program, state, actor).location(),
                        bound,
                        1,
                        0,
                        actor);
                values.add(BytecodeObservations.outcome(
                        state, BytecodeExplorer.Kind.CUTOFF, actor, null, omitted, null, List.of(), null));
            } else
                enumerate(
                        program,
                        scheduler,
                        scheduler.advance(state, actor).state(),
                        actor,
                        remaining - (free ? 0 : 1),
                        bound,
                        values,
                        prefixes);
        }
    }
}
