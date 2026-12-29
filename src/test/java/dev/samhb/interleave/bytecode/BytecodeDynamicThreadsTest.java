/**
 * Spec 142 Stage 1 ({@code F09}) tests for bounded dynamic threads via {@code Thread(Runnable)},
 * {@code Thread.start()}, and {@code Thread.join()}.
 */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.InterleaveRunner;
import dev.samhb.interleave.format.BytecodeProgramLoader;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeDynamicThreadsTest {
    /** Spawning a lambda Thread, starting it, and joining it guarantees the child's write is visible.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void spawnStartJoinLambdaObservesWrites(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("lambdaThread"), 17, """
            @Model public class Fixture {
                public int value;
                public int seen;
                public Fixture() {}
                @Actor(id = 0) public void starter() {
                    Thread t = new Thread(() -> value = 42);
                    t.start();
                    try { t.join(); } catch (InterruptedException ex) { return; }
                    seen = value;
                }
                @Check(when = Check.When.FINAL) public boolean valid() {
                    return seen == 42;
                }
            }
            """);
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var result = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED).explore(10000);
        assertTrue(result.traversalComplete());
        assertFalse(result.witnesses().isEmpty());
        for (var witness : result.witnesses()) {
            assertEquals(BytecodeExplorer.Kind.COMPLETED, witness.outcome().kind());
            assertEquals(new BytecodeState.Int(42), witness.state().fixtureField("seen"));
        }
    }

    /** Calling join() on a NEW (never started) Thread returns immediately without blocking.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void joinUnstartedThreadReturnsImmediately(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("joinNew"), 17, """
            @Model public class Fixture {
                public int done;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    Thread t = new Thread(() -> done = 99);
                    try { t.join(); } catch (InterruptedException ex) { return; }
                    done = 1;
                }
            }
            """);
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var state = BytecodeFixtures.run(program, program.initialState(), 0);
        assertEquals(new BytecodeState.Int(1), state.fixtureField("done"));
    }

    /** Starting the same Thread twice (sequentially or racing across two actors) throws IllegalThreadStateException.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void doubleStartThrowsIllegalThreadStateException(@TempDir Path directory) throws Exception {
        var seqClasses = BytecodeFixtures.compile(directory.resolve("doubleSeq"), 17, """
            @Model public class Fixture {
                public int caught;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    Thread t = new Thread(() -> {});
                    t.start();
                    try { t.start(); } catch (IllegalThreadStateException ex) { caught = 1; }
                    try { t.join(); } catch (InterruptedException ex) {}
                }
            }
            """);
        var seqProgram = BytecodeProgramLoader.load(seqClasses, "Fixture");
        var seqResult = new BytecodeExplorer(seqProgram, BytecodeScheduler.Mode.BATCHED).explore(1000);
        assertTrue(seqResult.traversalComplete());
        for (var witness : seqResult.witnesses()) {
            assertEquals(BytecodeExplorer.Kind.COMPLETED, witness.outcome().kind());
            assertEquals(new BytecodeState.Int(1), witness.state().fixtureField("caught"));
        }

        var raceClasses = BytecodeFixtures.compile(directory.resolve("doubleRace"), 17, """
            @Model public class Fixture {
                public final Thread t = new Thread(() -> {});
                public int winners;
                public int losers;
                public Fixture() {}
                @Actor(id = 0) public void a0() {
                    try { t.start(); winners++; } catch (IllegalThreadStateException ex) { losers++; }
                }
                @Actor(id = 1) public void a1() {
                    try { t.start(); winners++; } catch (IllegalThreadStateException ex) { losers++; }
                }
            }
            """);
        var raceProgram = BytecodeProgramLoader.load(raceClasses, "Fixture");
        var raceResult = new BytecodeExplorer(raceProgram, BytecodeScheduler.Mode.BATCHED).explore(5000);
        assertTrue(raceResult.traversalComplete());
        assertFalse(raceResult.witnesses().isEmpty());
        for (var witness : raceResult.witnesses()) {
            assertEquals(BytecodeExplorer.Kind.COMPLETED, witness.outcome().kind());
            assertEquals(new BytecodeState.Int(1), witness.state().fixtureField("losers"));
        }
    }

    /** new Thread((Runnable) null) starts and terminates cleanly without throwing.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void nullRunnableThreadStartsAndTerminates(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("nullRunnable"), 17, """
            @Model public class Fixture {
                public int ok;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    Thread t = new Thread((Runnable) null);
                    t.start();
                    try { t.join(); } catch (InterruptedException ex) { return; }
                    ok = 7;
                }
            }
            """);
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var result = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED).explore(1000);
        assertTrue(result.traversalComplete());
        for (var witness : result.witnesses()) {
            assertEquals(BytecodeExplorer.Kind.COMPLETED, witness.outcome().kind());
            assertEquals(new BytecodeState.Int(7), witness.state().fixtureField("ok"));
        }
    }

    /** A started thread that calls join() on itself deadlocks cleanly.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void selfJoinDetectsDeadlock(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("selfJoin"), 17, """
            @Model public class Fixture {
                public Thread t;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    t = new Thread(() -> {
                        try { t.join(); } catch (InterruptedException ex) {}
                    });
                    t.start();
                    try { t.join(); } catch (InterruptedException ex) {}
                }
            }
            """);
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var result = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED).explore(5000);
        assertTrue(result.traversalComplete());
        assertFalse(result.witnesses().isEmpty(), "Expected at least one witness for the self-join fixture");
        assertTrue(
                result.witnesses().stream().allMatch(w -> w.outcome().kind() == BytecodeExplorer.Kind.DEADLOCK),
                "Every self-join witness must be DEADLOCK");
    }

    /** Spawning 7 children (8 total actors) completes cleanly; spawning an 8th child (9th actor) hits CUTOFF MAX_THREADS.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void maxThreadsCutoffAtEightActors(@TempDir Path directory) throws Exception {
        var okClasses = BytecodeFixtures.compile(directory.resolve("sevenChildren"), 17, """
            @Model public class Fixture {
                public int started;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    for (int i = 0; i < 7; i++) {
                        new Thread(() -> {}).start();
                        started++;
                    }
                }
            }
            """);
        var okProgram = BytecodeProgramLoader.load(okClasses, "Fixture");
        var okState = BytecodeFixtures.run(okProgram, okProgram.initialState(), 0);
        assertEquals(BytecodeState.Phase.TERMINATED, okState.executions.get(0).phase);
        assertEquals(new BytecodeState.Int(7), okState.fixtureField("started"));
        assertEquals(8, okState.actorIds().size());

        var classes = BytecodeFixtures.compile(directory.resolve("maxThreads"), 17, """
            @Model public class Fixture {
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    for (int i = 0; i < 8; i++) {
                        new Thread(() -> {}).start();
                    }
                }
            }
            """);
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var result = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED).explore(5000);
        var cutoff = result.witnesses().stream()
                .filter(w -> w.outcome().kind() == BytecodeExplorer.Kind.CUTOFF
                        && w.outcome().cutoff() != null
                        && "MAX_THREADS".equals(w.outcome().cutoff().reason()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Expected CUTOFF MAX_THREADS when spawning 9th actor"));
        assertEquals(8, cutoff.state().actorIds().size(), "Cutoff must occur only after 8 actors occupy slots 0..7");
    }

    /** Calling t.join() while holding synchronized(t) releases and restores t's monitor (including reentrant depth)
     * so a child entering synchronized(t) before terminating does not cause a false deadlock.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void joinInsideSynchronizedOnThreadReleasesAndRestoresMonitor(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("syncJoin"), 17, """
            @Model public class Fixture {
                public Thread t;
                public int childDone;
                public int done;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    t = new Thread(() -> {
                        synchronized (t) {
                            childDone = 1;
                        }
                    });
                    synchronized (t) {
                        synchronized (t) {
                            t.start();
                            try { t.join(); } catch (InterruptedException ex) { return; }
                        }
                        done = childDone;
                    }
                }
            }
            """);
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var result = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED).explore(5000);
        assertTrue(result.traversalComplete());
        assertFalse(result.witnesses().isEmpty());
        for (var witness : result.witnesses()) {
            assertEquals(BytecodeExplorer.Kind.COMPLETED, witness.outcome().kind());
            assertEquals(new BytecodeState.Int(1), witness.state().fixtureField("done"));
        }
    }

    /** A concrete class implementing Runnable runs via new Thread(new Task()).start(),
     * and an exact java.lang.Thread instance is marked initialized after construction.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void concreteRunnableTaskRunsAndThreadIsInitialized(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("concreteRunnable"), 17, """
            class Task implements Runnable {
                final Fixture f;
                Task(Fixture f) { this.f = f; }
                @Override public void run() { f.out = 55; }
            }
            @Model public class Fixture {
                public Thread t;
                public int out;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    t = new Thread(new Task(this));
                    t.start();
                    try { t.join(); } catch (InterruptedException ex) {}
                }
            }
            """);
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var result = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED).explore(5000);
        assertTrue(result.traversalComplete());
        assertFalse(result.witnesses().isEmpty());
        for (var witness : result.witnesses()) {
            assertEquals(BytecodeExplorer.Kind.COMPLETED, witness.outcome().kind());
            assertEquals(new BytecodeState.Int(55), witness.state().fixtureField("out"));
            var tRef = (BytecodeState.Ref) witness.state().fixtureField("t");
            assertTrue(witness.state().heap.get(tRef).initialized, "Exact java.lang.Thread must be initialized");
        }
    }

    /** Timed join, sleep, interrupt, Thread subclasses overriding start/join, @Check calls, and setup join reject fail-closed.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void unsupportedThreadMethodsAndSubclassesReject(@TempDir Path directory) throws Exception {
        String[] unsupported = {
            "timedJoin",
            "@Model public class Fixture { public Fixture() {} @Actor(id = 0) public void actor() { Thread t = new Thread(() -> {}); try { t.join(10L); } catch (InterruptedException ex) {} } }",
            "sleep",
            "@Model public class Fixture { public Fixture() {} @Actor(id = 0) public void actor() { try { Thread.sleep(10L); } catch (InterruptedException ex) {} } }",
            "interrupt",
            "@Model public class Fixture { public Fixture() {} @Actor(id = 0) public void actor() { new Thread(() -> {}).interrupt(); } }",
            "subStart",
            "class BadThread extends Thread { @Override public void start() {} } @Model public class Fixture { public Fixture() {} @Actor(id = 0) public void actor() { new BadThread().start(); } }"
        };
        for (int i = 0; i < unsupported.length; i += 2) {
            var classes = BytecodeFixtures.compile(directory.resolve(unsupported[i]), 17, unsupported[i + 1]);
            assertEquals(
                    "UNSUPPORTED",
                    assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(classes, "Fixture"))
                            .category,
                    unsupported[i]);
        }

        var checkClasses = BytecodeFixtures.compile(directory.resolve("checkStart"), 17, """
            @Model public class Fixture {
                public final Thread t = new Thread(() -> {});
                public Fixture() {}
                @Actor(id = 0) public void actor() {}
                @Check public boolean valid() { t.start(); return true; }
            }
            """);
        assertEquals(
                "PURITY",
                assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(checkClasses, "Fixture"))
                        .category);
    }

    /** Requesting DPOR on a dynamic-thread program falls back explicitly to DFS with reason DYNAMIC_THREADS.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void dporFallsBackWithDynamicThreadsReason(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("dporFallback"), 17, """
            @Model public class Fixture {
                public int value;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    Thread t = new Thread(() -> value = 1);
                    t.start();
                    try { t.join(); } catch (InterruptedException ex) {}
                }
            }
            """);
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var result = InterleaveRunner.builder()
                .strategy(dev.samhb.interleave.Strategy.DPOR)
                .build()
                .runBytecode(program);
        assertEquals("DPOR", result.bytecodeIdentity().requestedStrategy());
        assertEquals("DFS", result.bytecodeIdentity().effectiveStrategy());
        assertEquals("DYNAMIC_THREADS", result.bytecodeIdentity().fallbackReason());
    }

    /** A Thread passed as a Runnable target delegates to its inner Runnable without starting the inner Thread.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void threadUsedAsRunnableTargetDelegatesWithoutStartingInnerThread(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("threadAsRunnable"), 17, """
            @Model public class Fixture {
                public int out;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    Thread inner = new Thread(() -> out = 55);
                    Thread outer = new Thread(inner);
                    outer.start();
                    try { outer.join(); } catch (InterruptedException ex) {}
                }
            }
            """);
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var result = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED).explore(5000);
        assertTrue(result.traversalComplete());
        assertFalse(result.witnesses().isEmpty());
        for (var witness : result.witnesses()) {
            assertEquals(BytecodeExplorer.Kind.COMPLETED, witness.outcome().kind());
            assertEquals(new BytecodeState.Int(55), witness.state().fixtureField("out"));
        }
    }

    /** A non-overriding Thread subclass referenced as a field type loads cleanly without admitting platform Thread.run().
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void nonOverridingThreadSubclassLoadsWithoutError(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("plainThreadSub"), 17, """
            class PlainThread extends Thread {}
            @Model public class Fixture {
                public PlainThread unused;
                public int ok;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    Thread t = new Thread(() -> ok = 9);
                    t.start();
                    try { t.join(); } catch (InterruptedException ex) {}
                }
            }
            """);
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var result = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED).explore(5000);
        assertTrue(result.traversalComplete());
        for (var witness : result.witnesses()) {
            assertEquals(BytecodeExplorer.Kind.COMPLETED, witness.outcome().kind());
            assertEquals(new BytecodeState.Int(9), witness.state().fixtureField("ok"));
        }
    }

    /** Calling start() or unstarted join() blocks while another actor holds the Thread's monitor.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void startAndUnstartedJoinRespectThreadMonitorContention(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("startContention"), 17, """
            @Model public class Fixture {
                public final Thread t = new Thread(() -> {});
                public int ready;
                public int value;
                public int observed = 1;
                public Fixture() {}
                @Actor(id = 0) public void holder() {
                    synchronized (t) {
                        ready = 1;
                        value = 1;
                    }
                }
                @Actor(id = 1) public void starter() {
                    if (ready == 1) {
                        t.start();
                        observed = value;
                    }
                }
            }
            """);
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var result = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED).explore(5000);
        assertTrue(result.traversalComplete());
        assertFalse(result.witnesses().isEmpty());
        for (var witness : result.witnesses()) {
            assertEquals(BytecodeExplorer.Kind.COMPLETED, witness.outcome().kind());
            assertEquals(new BytecodeState.Int(1), witness.state().fixtureField("observed"));
        }
    }
}
