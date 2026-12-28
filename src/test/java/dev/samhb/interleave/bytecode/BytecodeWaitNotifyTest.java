/**
 * Spec 141 Stage 1 ({@code F08}) tests for modeled {@code Object.wait()}, {@code Object.notify()},
 * and {@code Object.notifyAll()} (predicate handoff, missed-signal deadlock, reentrant release/restore,
 * ownership/null faults, timed-wait rejection, and {@code @Check} purity).
 */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.format.BytecodeProgramLoader;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeWaitNotifyTest {
    /** Predicate-guarded wait()/notifyAll() completes cleanly with value 42 across all interleavings.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void producerConsumerWithPredicateHasNoDeadlock(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("pred"), 17, """
            @Model public class Fixture {
                public final Object lock = new Object();
                public boolean ready;
                public int value;
                public int seen;
                public Fixture() {}
                @Actor(id = 0) public void consumer() {
                    synchronized (lock) {
                        while (!ready) {
                            try { lock.wait(); } catch (InterruptedException ex) { return; }
                        }
                        seen = value;
                    }
                }
                @Actor(id = 1) public void producer() {
                    synchronized (lock) {
                        value = 42;
                        ready = true;
                        lock.notifyAll();
                    }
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

    /** Missed notify() without a predicate flag leaves the waiter permanently blocked and reports DEADLOCK.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void missedSignalWithoutPredicateDetectsDeadlock(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("missed"), 17, """
            @Model public class Fixture {
                public final Object lock = new Object();
                public boolean received;
                public Fixture() {}
                @Actor(id = 0) public void waiter() {
                    synchronized (lock) {
                        try { lock.wait(); } catch (InterruptedException ex) { return; }
                        received = true;
                    }
                }
                @Actor(id = 1) public void notifier() {
                    synchronized (lock) {
                        lock.notify();
                    }
                }
            }
            """);
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var result = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED).explore(10000);
        assertTrue(result.traversalComplete());
        boolean sawDeadlock = false;
        boolean sawCompleted = false;
        for (var witness : result.witnesses()) {
            if (witness.outcome().kind() == BytecodeExplorer.Kind.DEADLOCK) sawDeadlock = true;
            if (witness.outcome().kind() == BytecodeExplorer.Kind.COMPLETED) sawCompleted = true;
        }
        assertTrue(sawDeadlock, "Expected DEADLOCK witness when notify() fires before wait()");
        assertTrue(sawCompleted, "Expected COMPLETED witness when wait() runs before notify()");
    }

    /** Reentrant wait() releases all monitor holds and restores exact monitorDepth upon wakeup.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void reentrantWaitReleasesAndRestoresFullDepth(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("reentrant"), 17, """
            @Model public class Fixture {
                public final Object lock = new Object();
                public boolean ready;
                public boolean done;
                public Fixture() {}
                @Actor(id = 0) public void waiter() {
                    synchronized (lock) {
                        synchronized (lock) {
                            while (!ready) {
                                try { lock.wait(); } catch (InterruptedException ex) { return; }
                            }
                        }
                        done = true;
                    }
                }
                @Actor(id = 1) public void notifier() {
                    synchronized (lock) {
                        ready = true;
                        lock.notify();
                    }
                }
                @Check(when = Check.When.FINAL) public boolean valid() {
                    return done;
                }
            }
            """);
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var result = new BytecodeExplorer(program, BytecodeScheduler.Mode.BATCHED).explore(10000);
        assertTrue(result.traversalComplete());
        assertFalse(result.witnesses().isEmpty());
        for (var witness : result.witnesses()) {
            assertEquals(BytecodeExplorer.Kind.COMPLETED, witness.outcome().kind());
            assertEquals(new BytecodeState.Int(1), witness.state().fixtureField("done"));
        }
    }

    /** Calling wait/notify/notifyAll without holding the monitor throws IllegalMonitorStateException,
     * and calling on null throws NullPointerException.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void illegalMonitorStateAndNullPointerMatchJvm(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("faults"), 17, """
            @Model public class Fixture {
                public final Object lock = new Object();
                public int caught;
                public Fixture() {}
                @Actor(id = 0) public void actor() {
                    try { lock.wait(); } catch (IllegalMonitorStateException ex) { caught |= 1; } catch (InterruptedException ex) {}
                    try { lock.notify(); } catch (IllegalMonitorStateException ex) { caught |= 2; }
                    try { lock.notifyAll(); } catch (IllegalMonitorStateException ex) { caught |= 4; }
                    Object missing = null;
                    try { missing.notify(); } catch (NullPointerException ex) { caught |= 8; }
                }
            }
            """);
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var state = BytecodeFixtures.run(program, program.initialState(), 0);
        assertEquals(new BytecodeState.Int(15), state.fixtureField("caught"));
    }

    /** Timed wait variants reject with UNSUPPORTED, and wait/notify inside @Check reject with PURITY.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void timedWaitAndCheckPurityRejectFailClosed(@TempDir Path directory) throws Exception {
        for (String call : new String[] {"lock.wait(10L);", "lock.wait(10L, 5);"}) {
            var classes = BytecodeFixtures.compile(
                    directory.resolve("timed-" + call.replaceAll("[^a-zA-Z0-9]", "")),
                    17,
                    "@Model public class Fixture { public final Object lock = new Object(); public Fixture() {} "
                            + "@Actor(id = 0) public void actor() { synchronized (lock) { try { "
                            + call
                            + " } catch (InterruptedException ex) {} } } }");
            assertEquals(
                    "UNSUPPORTED",
                    assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(classes, "Fixture"))
                            .category);
        }

        var checkClasses = BytecodeFixtures.compile(directory.resolve("checkNotify"), 17, """
            @Model public class Fixture {
                public final Object lock = new Object();
                public Fixture() {}
                @Actor(id = 0) public void actor() {}
                @Check public boolean valid() {
                    lock.notify();
                    return true;
                }
            }
            """);
        assertEquals(
                "PURITY",
                assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(checkClasses, "Fixture"))
                        .category);
    }

    /** A fixture constructor calling wait() fails fast with SETUP instead of looping indefinitely.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void setupWaitRejectsWithSetupDiagnostic(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("setupWait"), 17, """
            @Model public class Fixture {
                public Fixture() {
                    synchronized (this) {
                        try { wait(); } catch (InterruptedException ex) {}
                    }
                }
                @Actor(id = 0) public void actor() {}
            }
            """);
        assertEquals(
                "SETUP",
                assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(classes, "Fixture"))
                        .category);
    }

    /** Public missed-signal DEADLOCK reports cleanly, serializes to JSON, and replays strictly.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void publicMissedSignalDeadlockSerializesAndReplays(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("pubMissed"), 17, """
            @Model public class Fixture {
                public final Object lock = new Object();
                public Fixture() {}
                @Actor(id = 0) public void waiter() {
                    synchronized (lock) {
                        try { lock.wait(); } catch (InterruptedException ex) {}
                    }
                }
                @Actor(id = 1) public void notifier() {
                    synchronized (lock) {
                        lock.notify();
                    }
                }
            }
            """);
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var result = dev.samhb.interleave.InterleaveRunner.builder().build().runBytecode(program);
        assertFalse(result.deadlockedTraces().isEmpty(), "Expected public run to report missed-signal DEADLOCK");
        var trace = result.deadlockedTraces().getFirst();
        var roundTripped = dev.samhb.interleave.TraceRecord.fromJson(trace.toJson());
        var replayed = new dev.samhb.interleave.search.TraceReplayer().replayBytecode(program, roundTripped);
        assertEquals(roundTripped.states(), replayed.states());
    }

    /** notifyAll() wakes both waiting actors; two notify() calls wake waiting actors in ascending actor-ID order.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void notifyWakesLowestIdAndNotifyAllWakesBothWaiters(@TempDir Path directory) throws Exception {
        var allClasses = BytecodeFixtures.compile(directory.resolve("multiNotifyAll"), 17, """
            @Model public class Fixture {
                public final Object lock = new Object();
                public boolean go;
                public int woke;
                public Fixture() {}
                @Actor(id = 0) public void w0() {
                    synchronized (lock) {
                        while (!go) {
                            try { lock.wait(); } catch (InterruptedException ex) { return; }
                        }
                        woke |= 1;
                    }
                }
                @Actor(id = 1) public void w1() {
                    synchronized (lock) {
                        while (!go) {
                            try { lock.wait(); } catch (InterruptedException ex) { return; }
                        }
                        woke |= 2;
                    }
                }
                @Actor(id = 2) public void notifier() {
                    synchronized (lock) {
                        go = true;
                        lock.notifyAll();
                    }
                }
            }
            """);
        var allProgram = BytecodeProgramLoader.load(allClasses, "Fixture");
        var allResult = new BytecodeExplorer(allProgram, BytecodeScheduler.Mode.BATCHED).explore(10000);
        assertTrue(allResult.traversalComplete());
        assertFalse(allResult.witnesses().isEmpty());
        for (var witness : allResult.witnesses()) {
            assertEquals(BytecodeExplorer.Kind.COMPLETED, witness.outcome().kind());
            assertEquals(new BytecodeState.Int(3), witness.state().fixtureField("woke"));
        }

        // Single notify() wakes the lowest-ID waiter (actor 0), leaving actor 1 parked in waitSet.
        var oneClasses = BytecodeFixtures.compile(directory.resolve("multiNotifyOne"), 17, """
            @Model public class Fixture {
                public final Object lock = new Object();
                public boolean go;
                public int firstWoke = -1;
                public Fixture() {}
                @Actor(id = 0) public void w0() {
                    synchronized (lock) {
                        while (!go) {
                            try { lock.wait(); } catch (InterruptedException ex) { return; }
                        }
                        firstWoke = 0;
                    }
                }
                @Actor(id = 1) public void w1() {
                    synchronized (lock) {
                        while (!go) {
                            try { lock.wait(); } catch (InterruptedException ex) { return; }
                        }
                        firstWoke = 1;
                    }
                }
                @Actor(id = 2) public void notifier() {
                    synchronized (lock) {
                        go = true;
                        lock.notify();
                    }
                }
            }
            """);
        var oneProgram = BytecodeProgramLoader.load(oneClasses, "Fixture");
        var s = oneProgram.initialState();
        // Park actor 1 FIRST, then actor 0, so LIFO/FIFO bugs can't pass by accident.
        while (s.executions.get(1).waitingOn == null)
            s = OpcodeExecutor.step(oneProgram, s, 1).state();
        while (s.executions.get(0).waitingOn == null)
            s = OpcodeExecutor.step(oneProgram, s, 0).state();
        while (s.executions.get(2).phase == BytecodeState.Phase.RUNNING)
            s = OpcodeExecutor.step(oneProgram, s, 2).state();
        assertTrue(
                s.executions.get(0).notified, "notify() must wake lowest-ID actor 0 even though actor 1 parked first");
        assertFalse(s.executions.get(1).notified, "notify() must leave actor 1 waiting");
        while (s.executions.get(0).phase == BytecodeState.Phase.RUNNING)
            s = OpcodeExecutor.step(oneProgram, s, 0).state();
        assertEquals(new BytecodeState.Int(0), s.fixtureField("firstWoke"));
    }
}
