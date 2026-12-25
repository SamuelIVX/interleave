/** Independent schedule-prefix enumeration checks dynamic persistent/sleep coverage and observations. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The oracle has neither visited coverage nor a reduction relation. */
class BytecodeDporOracleTest {
    /** Compare normalized sets, including dependent reads, branch alternatives and early checks.
     * @param directory compiler workspace
     * @throws Exception for compiler failures */
    @Test
    void dynamicSleepProductsMatchExactEnumeration(@TempDir Path directory) throws Exception {
        var cases = List.of(
                "public int x,y;@Actor(id=0)public void a(){x=1;}@Actor(id=1)public void b(){y=2;}",
                "public int x;@Actor(id=0)public void a(){x++;}@Actor(id=1)public void b(){x++;}",
                "public int x,y;@Actor(id=0)public void a(){if(y==0)x=1;else x=2;}@Actor(id=1)public void b(){y=1;}",
                "public int x,y;@Actor(id=0)public void a(){x=1;}@Actor(id=1)public void b(){y=2;}@Check(when=Check.When.ALWAYS)public boolean ok(){return x==0;}",
                "public int x,y;@Actor(id=0)public void a(){x=1;}@Actor(id=1)public void b(){y=2;}@Check public boolean ok(){return x+y==0;}",
                "public int x,y;@Actor(id=0)public void a(){x=1;}@Actor(id=1)public void b(){y=x;}@Actor(id=2)public void c(){y=2;}");
        for (int n = 0; n < cases.size(); n++) {
            var classes = BytecodeFixtures.compile(
                    directory.resolve("case" + n),
                    26,
                    "@Model public class Fixture {public Fixture(){}" + cases.get(n) + "}");
            var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
            var certificate = BytecodeDporAnalysis.analyze(program);
            assertTrue(certificate.admitted(), certificate.reason());
            for (var mode : n == 0
                    ? BytecodeScheduler.Mode.values()
                    : new BytecodeScheduler.Mode[] {BytecodeScheduler.Mode.BATCHED}) {
                var expected = new HashSet<BytecodeExplorer.Outcome>();
                enumerate(program, new BytecodeScheduler(program, mode), program.initialState(), expected, new int[1]);
                var actual = new BytecodeExplorer(program, mode, null, false, null, certificate).explore(100000);
                assertTrue(actual.exhaustive());
                assertEquals(expected, outcomes(actual), "case" + n + "/" + mode);
                assertTrue(
                        actual.witnesses().stream()
                                .noneMatch(w -> w.outcome().kind() == BytecodeExplorer.Kind.DEADLOCK),
                        "All-asleep is not deadlock");
            }
        }
    }

    /** Fixed-seed write/read pairs exercise values without using the reducer to build expectations.
     * @param directory compiler workspace
     * @throws Exception for compiler failures */
    @Test
    void seededProgramsMatchExhaustiveSchedules(@TempDir Path directory) throws Exception {
        var random = new Random(9902026);
        for (int seed = 0; seed < 6; seed++) {
            int a = random.nextInt(7), b = random.nextInt(7);
            String body = "@Model public class Fixture {public int x,y;public Fixture(){}@Actor(id=0)public void a(){x="
                    + a + ";}@Actor(id=1)public void b(){y=x+" + b + ";}}";
            var program = BytecodeLoader.load(
                    BytecodeFixtures.compile(directory.resolve("seed" + seed), 26, body),
                    "Fixture",
                    BytecodeLimits.defaults());
            var values = new HashSet<BytecodeExplorer.Outcome>();
            enumerate(
                    program,
                    new BytecodeScheduler(program, BytecodeScheduler.Mode.BATCHED),
                    program.initialState(),
                    values,
                    new int[1]);
            assertEquals(
                    values,
                    outcomes(new BytecodeExplorer(
                                    program,
                                    BytecodeScheduler.Mode.BATCHED,
                                    null,
                                    false,
                                    null,
                                    BytecodeDporAnalysis.analyze(program))
                            .explore(100000)),
                    body);
        }
    }

    /** Extracts observations rather than requiring identical schedules or local snapshots.
     * @param result actual traversal
     * @return normalized outcome set */
    private static Set<BytecodeExplorer.Outcome> outcomes(BytecodeExplorer.Result result) {
        var set = new HashSet<BytecodeExplorer.Outcome>();
        result.witnesses().forEach(w -> set.add(w.outcome()));
        return set;
    }

    /** Enumerates every finite tiny-fixture prefix independently of sleep/persistent/membership logic.
     * @param program frozen fixture
     * @param scheduler common opcode semantics at the selected granularity
     * @param state owned state
     * @param outcomes independently observed results
     * @param prefixes test-only finite work guard */
    private static void enumerate(
            BytecodeProgram program,
            BytecodeScheduler scheduler,
            BytecodeState state,
            Set<BytecodeExplorer.Outcome> outcomes,
            int[] prefixes) {
        assertTrue(++prefixes[0] < 1000000, "Finite oracle fixture grew beyond its reviewable schedule budget");
        var observed = BytecodeObservations.evaluate(program, state).outcome();
        if (observed != null) {
            outcomes.add(observed);
            return;
        }
        for (int actor : scheduler.choices(state))
            enumerate(program, scheduler, scheduler.advance(state, actor).state(), outcomes, prefixes);
    }
}
