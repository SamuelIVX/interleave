# Spec: Monitor Wait Sets (`F08` — `wait` / `notify` / `notifyAll`)

## Objective

Extend `interleave`'s sequentially consistent monitor model to support `Object.wait()`, `Object.notify()`, and `Object.notifyAll()` without host-JVM execution or blocking. Stage 1 (this PR) models per-monitor wait sets, complete reentrant lock release and depth restoration on reacquisition, ownership enforcement (`IllegalMonitorStateException`), canonical wait-set state encoding, and natural `DEADLOCK` detection for missed signals / unnotified waiters.

## Scope

- Package / Module: `interleave` / `src/main/java/dev/samhb/interleave/bytecode/`
- Modifies (Stage 1, this PR):
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodeState.java`
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodeIntrinsics.java`
  - `src/main/java/dev/samhb/interleave/bytecode/OpcodeExecutor.java`
  - `src/test/java/dev/samhb/interleave/bytecode/BytecodeWaitNotifyTest.java` (new)
  - `docs/guides/bytecode-authoring.md`
  - `docs/specs/active/141-wait-notify.md` (new)
  - Plus small PR #223 follow-ups in `BytecodeCollections.java`, `BytecodeLibraryAnalysis.java`, and `BytecodeCollectionsTest.java`.
- Off-limits:
  - Timed `wait(long)` / `wait(long, int)` (stay rejected fail-closed with `BC-UNSUPPORTED-PLATFORM-OP`).
  - Thread interruption (`Thread.interrupt()`, `InterruptedException` delivery — queued under `F09`).
  - Dynamic thread creation (`F09`).

## Non-Goals

- Timed waits (`wait(long)`, `wait(long, int)`) or wall-clock timeouts.
- Spurious wakeups in Stage 1 (documented as a deferred Stage 2 option).
- Non-deterministic waiter selection in `notify()` in Stage 1; Stage 1 wakes the lowest-ID waiting actor deterministically (`TreeSet.first()`). `notifyAll()` wakes every waiter.

## Invariants

1. **No host-JVM blocking:** `wait()`, `notify()`, and `notifyAll()` execute purely as modeled state transitions inside `BytecodeState` / `OpcodeExecutor`.
2. **Exact reentrant monitor conservation:** `wait()` saves `object.monitorDepth` into `execution.waitingDepth` and sets `monitorOwner = -2`, `monitorDepth = 0`; reacquisition restores the exact saved `waitingDepth` only when `execution.notified && !busy(state, waitingOn, owner)`.
3. **Complete canonical state identity:** `ObjectValue.waiters` and `Execution.{waitingOn, waitingDepth, notified}` are copied on every `BytecodeState.copy()` and encoded deterministically in `BytecodeState.canonicalBytes()`.
4. **Fail-closed unsupported variants:** timed `wait(J)V` and `wait(JI)V` reject at load time with `BC-UNSUPPORTED-PLATFORM-OP`; `wait`/`notify`/`notifyAll` inside `@Check` reject with `PURITY`.

## Requirements

1. WHEN an actor calls `monitor.wait()` without holding `monitor`'s lock (`monitorOwner != owner || monitorDepth == 0`), THE SYSTEM SHALL throw modeled `java/lang/IllegalMonitorStateException`.
2. WHEN an actor holding `monitor` at reentrant depth `d >= 1` calls `monitor.wait()`, THE SYSTEM SHALL add `owner` to `object.waiters`, save `waitingOn = monitor`, `waitingDepth = d`, `notified = false`, release all `d` holds (`monitorOwner = -2`, `monitorDepth = 0`), pop the receiver, and keep `frame.bci` parked at the `wait()` callsite.
3. WHEN an actor calls `monitor.notify()` while holding `monitor`, THE SYSTEM SHALL wake the lowest-ID waiter in `object.waiters` (if any) by removing it from `waiters` and setting `notified = true`; if no waiter exists, it SHALL be a no-op.
4. WHEN an actor calls `monitor.notifyAll()` while holding `monitor`, THE SYSTEM SHALL set `notified = true` on every waiter in `object.waiters` and clear `object.waiters`.
5. WHEN a waiting actor has `notified == true` and `monitor` is unowned (`!busy`), THE SYSTEM SHALL allow it to step, restoring `monitorOwner = owner` and `monitorDepth = waitingDepth`, clearing `waitingOn`/`waitingDepth`/`notified`, and advancing `frame.bci` past `wait()`.
6. WHEN all remaining unfinished actors are blocked on `MONITORENTER`, unnotified `wait()`, or post-`notify()` reacquisition, THE SYSTEM SHALL report `DEADLOCK` through `BytecodeExplorer`.
7. WHEN a class invokes `wait(long)` or `wait(long, int)`, THE SYSTEM SHALL reject at load time with `BC-UNSUPPORTED-PLATFORM-OP`.

## Failure Modes & Edge Cases

1. WHEN `wait()`, `notify()`, or `notifyAll()` is called on `null`, THE SYSTEM SHALL throw modeled `java/lang/NullPointerException`.
2. WHEN `wait()`, `notify()`, or `notifyAll()` is called without owning the monitor, THE SYSTEM SHALL throw modeled `java/lang/IllegalMonitorStateException`.
3. WHEN an actor holds a monitor reentrantly (`synchronized (lock) { synchronized (lock) { lock.wait(); } }`), `wait()` releases **both** holds so another actor can enter `synchronized (lock)` and call `notify()`, and after wakeup both holds are restored so both `MONITOREXIT` instructions succeed.
4. WHEN `notify()` fires **before** the waiter enters `wait()` (missed signal), the waiter blocks permanently and `BytecodeExplorer` detects `DEADLOCK`.
5. WHEN `wait()`, `notify()`, or `notifyAll()` is called inside `@Check`, THE SYSTEM SHALL reject with `PURITY`.

## Acceptance Criteria

- `BytecodeWaitNotifyTest` verifies:
  - Producer/consumer handoff (`notify()` and `notifyAll()`) completes with expected value under all interleavings where notifier runs after waiter (and detects `DEADLOCK` when notifier runs before waiter without a predicate flag).
  - Predicate-guarded `while (!ready) lock.wait();` with `ready = true; lock.notifyAll();` completes with zero deadlocks across **every** interleaving.
  - Reentrant `wait()` releases all monitor holds and restores exact `monitorDepth` on wakeup.
  - Unsynchronized `wait()`, `notify()`, and `notifyAll()` throw modeled `IllegalMonitorStateException`.
  - Null receiver throws modeled `NullPointerException`.
  - Timed `wait(10L)` and `wait(10L, 5)` reject at load time with `UNSUPPORTED`.
  - `wait()` / `notify()` inside `@Check` reject with `PURITY`.
- `spotlessCheck`, strict `javadoc`, `BytecodeWaitNotifyTest`, `BytecodeConcurrencyTest`, `BytecodeDiagnosticsTest`, and `BytecodeCollectionsTest` pass on JDK 26.

## Design

- **`BytecodeState`:**
  - `ObjectValue.waiters`: `final TreeSet<Integer> waiters = new TreeSet<>();` (copied in `copy()`, encoded in `canonicalBytes()`).
  - `Execution.waitingOn` (`Ref`), `Execution.waitingDepth` (`int`), `Execution.notified` (`boolean`) (copied in `copy()`, encoded in `canonicalBytes()`).
- **`BytecodeIntrinsics`:**
  - Adds `"wait()V"`, `"notify()V"`, `"notifyAll()V"` to `java/lang/Object` in `handles(id)`.
  - `pure(id)` returns `false` for all three.
  - `execute` handles `wait`/`notify`/`notifyAll` with ownership check (`IllegalMonitorStateException`).
- **`OpcodeExecutor`:**
  - `probe`: if `execution.waitingOn != null`, returns `BLOCKED` while `!execution.notified || busy(state, execution.waitingOn, owner)`, else `READY`.
  - `step`: if `execution.waitingOn != null`, restores `monitorOwner = owner`, `monitorDepth = execution.waitingDepth`, clears waiting state, advances `frame.bci = op.next()`, returns `ADVANCED`.
  - `execute`: when `library.method()` is `java/lang/Object.wait()V`, pops receiver and returns `false` so `frame.bci` stays parked at `wait()` until reacquisition.

## Current State

- `BytecodeState.ObjectValue` tracks `monitorOwner` and `monitorDepth` (reentrant locks) and encodes both in `canonicalBytes()`. `[verified]`
- `OpcodeExecutor` handles `MONITORENTER`/`MONITOREXIT` and throws `IllegalMonitorStateException` on mismatched release. `[verified]`
- `BytecodeExplorer` classifies all-blocked unfinished states as `DEADLOCK`. `[verified]`

## Tests

- `producerConsumerWithPredicateHasNoDeadlock (R2, R3, R4, R5)`
- `missedSignalWithoutPredicateDetectsDeadlock (R2, R3, R6, FM4)`
- `reentrantWaitReleasesAndRestoresFullDepth (R2, R5, FM3)`
- `illegalMonitorStateAndNullPointerMatchJvm (R1, FM1, FM2)`
- `timedWaitAndCheckPurityRejectFailClosed (R7, FM5)`

## Constraints

- Dependencies: Spec 140 (`docs/specs/active/140-collections-subset.md`, `F07`) merged in PRs #221–#223.
- Backward compatibility: Non-`wait`/`notify` programs preserve identical behavior and `artifactDigest()`.
