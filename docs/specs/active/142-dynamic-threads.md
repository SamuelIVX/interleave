# Spec: Bounded Dynamic Threads (`F09` — `Thread.start()` / `Thread.join()`)

## Objective

Extend `interleave`'s sequentially consistent bytecode interpreter to support bounded dynamic thread creation and joining via `java/lang/Thread(Runnable)`, `Thread.start()`, and `Thread.join()` without host-JVM threads or blocking. Stage 1 keeps the existing `0..7` actor ID ceiling, maps spawned threads cleanly onto `BytecodeState.executions`, preserves byte-for-byte canonical state compatibility for static-actor programs, and falls back DPOR to DFS when dynamic thread operations are present.

## Scope

- Package / Module: `interleave` / `src/main/java/dev/samhb/interleave/bytecode/`
- Modifies (Stage 1):
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodePlatform.java`
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodeState.java`
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodeIntrinsics.java`
  - `src/main/java/dev/samhb/interleave/bytecode/OpcodeExecutor.java`
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodeScheduler.java`
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodeObservations.java`
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodeLoader.java`
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodeDporAnalysis.java`
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodeDiagnostics.java`
  - `src/test/java/dev/samhb/interleave/bytecode/BytecodeDynamicThreadsTest.java` (new)
  - `docs/guides/bytecode-authoring.md`
  - `docs/plans/bytecode-contract.md`
  - `docs/diagnostics.md`
  - `docs/specs/active/142-dynamic-threads.md` (new)
- Off-limits:
  - `docs/specs/active/141-wait-notify.md` (`F08` monitor wait-set semantics; `join()` must not break `wait()`/`notify()`).
  - Weak-memory ordering (`F13`) and atomic ordering variants (`F14`).
  - Reflection / I/O (`F15`).

## Non-Goals

- Exceeding the existing 8-actor (`0..7`) ceiling in `BytecodeEvidence` and `docs/visualizer.js`.
- Timed `join(long)` / `join(long, int)`, `Thread.sleep`, `Thread.yield`, `Thread.interrupt`, `Thread.isInterrupted`, `Thread.currentThread`, `ThreadGroup`, `ThreadLocal`, daemon flags, or priorities.
- DPOR partial-order summaries for `start()`/`join()` in Stage 1 (Stage 1 falls back explicitly to `DFS` with reason `DYNAMIC_THREADS`).
- `Thread` subclasses overriding `start()` / `join()` (rejected fail-closed with `UNSUPPORTED`).

## Invariants

1. **No host-JVM threads:** Spawned threads execute strictly as modeled `BytecodeState.Execution` entries inside `BytecodeState` / `OpcodeExecutor`.
2. **Existing static-actor compatibility:** Programs that do not call `Thread.start()`/`Thread.join()` preserve identical `canonicalBytes()`, `artifactDigest()`, actor IDs (`0..program.actors.size()-1`), and DPOR eligibility.
3. **Bounded execution ceiling:** Total actors (static `@Actor`s plus dynamically spawned threads) never exceed `8` (`0..7`), matching `BytecodeEvidence` and `docs/visualizer.js`.
4. **Monotonic thread lifecycle:** A `Thread` instance transitions strictly `NEW -> RUNNABLE/STARTED -> TERMINATED`; calling `start()` twice throws modeled `IllegalThreadStateException`.
5. **DPOR soundness:** Any program referencing `java/lang/Thread.start()` or `java/lang/Thread.join()` falls back from `DPOR` to `DFS` with an explicit fallback reason.

## Requirements

1. WHEN a class constructs `new Thread(Runnable)` (including lambdas from Spec 139 Stage 4b), THE SYSTEM SHALL allocate a modeled `java/lang/Thread` object storing the `Runnable` target, `threadActorId = -1`, and lifecycle state `NEW` (without spawning an execution yet).
2. WHEN an actor calls `thread.start()` on a `NEW` thread and fewer than `8` total actor slots exist, THE SYSTEM SHALL assign the next contiguous actor ID (`nextActorId`), record a `BytecodeState.Execution` frame invoking `target.run()V` on `threadActorId`, transition the thread to `STARTED`, and return normally.
3. WHEN a spawned thread runs, THE SYSTEM SHALL schedule it via `BytecodeScheduler` alongside static `@Actor`s, observe its completion in `BytecodeObservations`, and allow it to synchronize, call `wait()`/`notify()`/`notifyAll()`, and mutate shared state under the existing SC semantics.
4. WHEN an actor calls `thread.join()` on a `STARTED` thread whose `Execution.phase != TERMINATED`, THE SYSTEM SHALL block the caller (`OpcodeExecutor.Kind.BLOCKED`) with `execution.joining = targetRef` until the target's `Execution.phase == TERMINATED`.
5. WHEN a `join()` target reaches `TERMINATED`, THE SYSTEM SHALL unblock all actors waiting on `joining == targetRef` and advance their `frame.bci` past `join()`.
6. WHEN all remaining unfinished actors are blocked (on `MONITORENTER`, `wait()`, or `join()`), THE SYSTEM SHALL report `DEADLOCK` through `BytecodeExplorer`.
7. WHEN a program references `Thread.start()` or `Thread.join()` and requests `DPOR`, THE SYSTEM SHALL fall back to `DFS` with fallback reason `DYNAMIC_THREADS`.
8. WHEN a class calls `Thread.start()` on a thread that is already `STARTED` or `TERMINATED`, THE SYSTEM SHALL throw modeled `java/lang/IllegalThreadStateException`.
9. WHEN a class calls `thread.join()` on a `NEW` (never started) thread, THE SYSTEM SHALL return immediately (matching JVM `Thread.join()` semantics).

## Failure Modes & Edge Cases

1. WHEN `thread.start()` is called while `8` actor slots are already occupied, THE SYSTEM SHALL terminate the calling actor with `CUTOFF` reason `MAX_THREADS` (fail-closed, never overwriting an existing slot or exceeding `0..7`).
2. WHEN `new Thread((Runnable) null)` is started, THE SYSTEM SHALL transition cleanly to `TERMINATED` (matching JVM no-op `Thread.run()`).
3. WHEN `start()` or `join()` is called on `null`, THE SYSTEM SHALL throw modeled `java/lang/NullPointerException`.
4. WHEN `join()` is called on a `STARTED`, non-terminated thread inside a fixture constructor (`SETUP`), THE SYSTEM SHALL reject with `SETUP`. When `start()` or `join()` is called inside `@Check`, THE SYSTEM SHALL reject with `PURITY`.
5. WHEN a class invokes timed `join(long)` / `join(long, int)`, `sleep`, `yield`, `interrupt`, or overrides `Thread.start()`/`Thread.join()`, THE SYSTEM SHALL reject at load time with `UNSUPPORTED`.
6. WHEN two actors race to call `t.start()` on the same `Thread` instance, exactly one succeeds and the other throws modeled `IllegalThreadStateException`.
7. WHEN a thread calls `t.join()` on itself after `start()`, THE SYSTEM SHALL detect `DEADLOCK`.

## Acceptance Criteria

- `BytecodeDynamicThreadsTest` verifies:
  - Spawning a `Thread(Runnable)` (including a lambda), starting it, joining it, and observing its writes across all interleavings.
  - Joining a `NEW` (unstarted) thread returns immediately without blocking.
  - Double-`start()` (sequential and racing across two actors) throws modeled `IllegalThreadStateException` for the loser.
  - `new Thread((Runnable) null).start()` completes cleanly.
  - Self-`join()` and circular `join()` detect `DEADLOCK`.
  - Spawning beyond 8 total actors produces `CUTOFF` with reason `MAX_THREADS`.
  - Unsupported methods (`join(long)`, `sleep`, `interrupt`) and `Thread` subclasses overriding `start()`/`join()` reject fail-closed with `UNSUPPORTED`; `@Check` rejects with `PURITY`.
  - DPOR request falls back cleanly to `DFS` with fallback reason `DYNAMIC_THREADS`.
  - Full `InterleaveRunner` -> `TraceRecord.toJson()` / `fromJson()` -> `TraceReplayer.replayBytecode()` round-trip passes for a dynamic-thread run.
- `spotlessCheck`, strict `javadoc`, `BytecodeDynamicThreadsTest`, `BytecodeWaitNotifyTest`, `BytecodeConcurrencyTest`, `BytecodeDiagnosticsTest`, and `BytecodeReplayTest` pass on JDK 26.

## Design

- **`BytecodePlatform`:**
  - Admit `java/lang/Thread`, `java/lang/Runnable`, and `java/lang/IllegalThreadStateException`.
  - Keep `Thread` constructors restricted to `<init>()V` and `<init>(Ljava/lang/Runnable;)V`.
- **`BytecodeState`:**
  - On `ObjectValue`: `int threadActorId = -1;`, `boolean threadStarted;`, `Ref threadTarget;`.
  - On `Execution`: `Ref joining;` (copied on `copy()`).
  - Conditional `0x54` (`'T'`) dynamic-thread trailer in `canonicalBytes()`, emitted **only** when `executions.size() > programActorCount` or any `joining != null` / `threadStarted`, preserving byte-for-byte identical canonical bytes for all existing static-actor profiles.
  - Helper `actorIds()` returning sorted actor IDs `>= 0` present in `executions`.
- **`BytecodeIntrinsics`:**
  - Handle `java/lang/Thread.<init>()V`, `<init>(Ljava/lang/Runnable;)V`, `start()V`, `join()V` (all non-pure in `pure(id)`).
  - For `start()V`: check `threadStarted` -> `IllegalThreadStateException`; check `nextActorId >= 8` -> `CUTOFF(MAX_THREADS)`; allocate `Execution` with frame targeting `threadTarget.run()V` (or immediate `TERMINATED` when `threadTarget == null`).
  - For `join()V`: if `!target.threadStarted`, return normally; else set `execution.joining = targetRef` and return `false` so `frame.bci` stays parked.
- **`OpcodeExecutor`:**
  - `probe`: if `execution.joining != null`, return `BLOCKED` while target's `threadActorId >= 0 && state.executions.get(targetActorId).phase != TERMINATED`, else `READY`.
  - `step`: if `execution.joining != null`, clear `execution.joining = null`, advance `frame.bci = op.next()`, return `ADVANCED`.
- **`BytecodeScheduler`, `BytecodeObservations`:**
  - Replace hardcoded `0 .. program.actors.size()` loops with `state.actorIds()` so dynamically spawned threads are scheduled, counted for termination, and checked for deadlock identically to static `@Actor`s. `BytecodeRuntime.identity(...)` intentionally retains static `@Actor` entries `0..program.actors.size()-1`.
- **`BytecodeDporAnalysis`:**
  - Detect any reachable invocation of `java/lang/Thread.start()V` or `java/lang/Thread.join()V` and return explicit fallback reason `DYNAMIC_THREADS`.

## Current State

- `BytecodeState.executions` is already a `Map<Integer, Execution>` supporting non-zero-based special keys (`SETUP = -1`, `OBSERVER = -4`). `[verified]`
- `BytecodeScheduler.java:71,84`, `BytecodeObservations.java:24,45,57`, and `BytecodeRuntime.java:283` currently iterate `0 .. program.actors.size()`. `[verified]`
- `BytecodeEvidence` and `docs/visualizer.js` validate actor IDs in `0..7`. `[verified]`
- `LambdaMetafactory` (Spec 139 Stage 4b, PR #219) is merged, so `new Thread(() -> ...)` produces a verifiable JVM `Runnable` closure class. `[verified]`
- `wait()` / `notify()` / `notifyAll()` (Spec 141 Stage 1, PR #224) is in CI and uses the same conditional canonical-trailer pattern (`0x57`). `[verified]`

## Tests

- `spawnStartJoinLambdaObservesWrites (R1, R2, R3, R4, R5)`
- `joinUnstartedThreadReturnsImmediately (R9)`
- `doubleStartThrowsIllegalThreadStateException (R8, FM6)`
- `nullRunnableThreadStartsAndTerminates (FM2)`
- `selfAndCircularJoinDetectDeadlock (R6, FM7)`
- `maxThreadsCutoffAtEightActors (FM1)`
- `unsupportedThreadMethodsAndSubclassesReject (FM4, FM5)`
- `dporFallsBackWithDynamicThreadsReason (R7)`
- `dynamicThreadTraceSerializesAndReplays (R2, R3, R4, R5)`

## Constraints

- Dependencies: Spec 141 (`docs/specs/active/141-wait-notify.md`, PR #224) merged into `main`.
- Backward compatibility: Static-actor programs preserve identical `canonicalBytes()`, `artifactDigest()`, and DPOR behavior.
