# Spec: Wider SC Atomics (`F11` Stage 1 — Read-Modify-Write Helpers)

## Objective

Extend `BytecodeAtomics` with the common sequentially consistent read-modify-write convenience operations on `AtomicInteger`, `AtomicBoolean`, and `AtomicReference`: `getAndSet`, plus `AtomicInteger`'s `getAndAdd`, `addAndGet`, `getAndIncrement`, `incrementAndGet`, `getAndDecrement`, and `decrementAndGet`. All operations remain single SC indivisible intrinsic steps with exact `2`-fuel accounting, existing publication tracking for `AtomicReference.getAndSet`, and explicit DPOR admission/fallback rules.

## Scope

- Package / Module: `interleave` / `src/main/java/dev/samhb/interleave/bytecode/`
- Modifies (Stage 1):
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodeAtomics.java`
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodeIntrinsics.java` (if any dispatch/purity helper needs updating)
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodeLibraryAnalysis.java` (ensure `AtomicReference.getAndSet` marks arg escaped + returns prior payload origins)
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodeDporAnalysis.java` (summarize `AtomicInteger`/`AtomicBoolean` RMW ops as writes, or explicitly fall back)
  - `src/test/java/dev/samhb/interleave/bytecode/BytecodeAtomicTest.java` (update any assertion expecting `r.getAndSet` or `i.getAndIncrement` to be rejected)
  - `src/test/java/dev/samhb/interleave/bytecode/BytecodeWiderAtomicsTest.java` (new)
  - `docs/guides/bytecode-authoring.md`
  - `docs/plans/bytecode-contract.md`
  - `docs/specs/active/144-wider-sc-atomics.md` (new)
- Off-limits:
  - Weak/ordered memory variants (`lazySet`, `getAcquire`, `setRelease`, `getOpaque`, `getPlain`, `weakCompareAndSet*`, `compareAndExchange` — owned by `F13`/`F14`).
  - Functional/callback atomics (`updateAndGet`, `getAndUpdate`, `accumulateAndGet`, `getAndAccumulate` — deferred to a later stage if requested).

## Non-Goals

- Ordering variants (`acquire`, `release`, `opaque`, `plain`, `lazySet`).
- Callback-based atomic updates (`IntUnaryOperator`, `UnaryOperator`, `IntBinaryOperator`).
- `AtomicLong` / `AtomicReferenceArray` / `LongAdder` (separate future specs if desired).

## Invariants

1. **Single SC indivisible step:** Every admitted RMW method reads the current payload, computes the new value (with Java 32-bit wrap-around semantics for `AtomicInteger`), writes it back, and returns the old or new value in one atomic step.
2. **Exact fuel & cell accounting:** All admitted ops keep cost `2` (`1` base + `1` additional), zero new allocations, and zero extra heap cells.
3. **Reference publication soundness:** `AtomicReference.getAndSet(newValue)` promotes `newValue` (and its reachable graph) to `shared` and propagates prior payload origins to the return value in `BytecodeLibraryAnalysis`.
4. **Fail-closed unsupported variants:** All ordering variants and callback-based updates stay rejected at load time with `BC-UNSUPPORTED-PLATFORM-OP`.

## Requirements

1. WHEN an actor calls `getAndSet(newValue)` on `AtomicInteger`, `AtomicBoolean`, or `AtomicReference`, THE SYSTEM SHALL atomically replace the stored value with `newValue` and return the previous value.
2. WHEN an actor calls `getAndAdd(delta)` or `addAndGet(delta)` on `AtomicInteger`, THE SYSTEM SHALL atomically add `delta` (two's-complement 32-bit wrapping) and return the previous or updated value respectively.
3. WHEN an actor calls `getAndIncrement()`, `incrementAndGet()`, `getAndDecrement()`, or `decrementAndGet()` on `AtomicInteger`, THE SYSTEM SHALL atomically add `+1` or `-1` (two's-complement 32-bit wrapping) and return the previous or updated value respectively.
4. WHEN an actor calls `AtomicReference.getAndSet(obj)`, THE SYSTEM SHALL mark `obj` as `shared` transitively via `BytecodeSharing` and propagate prior payload origins in `BytecodeLibraryAnalysis`.
5. WHEN any admitted RMW method is called on `null`, THE SYSTEM SHALL throw modeled `java/lang/NullPointerException`.
6. WHEN any admitted RMW method is called inside `@Check`, THE SYSTEM SHALL reject at load time with `PURITY`.
7. WHEN a `final` scalar atomic field uses any of the new RMW methods under `DPOR`, THE SYSTEM SHALL treat it as a write `Access(field, write = true)` (or fall back cleanly with `UNSUMMARIZED_ATOMIC_EFFECTS`).

## Failure Modes & Edge Cases

1. WHEN `AtomicInteger` wraps across `Integer.MAX_VALUE + 1` or `Integer.MIN_VALUE - 1`, THE SYSTEM SHALL match exact JVM two's-complement wrap-around.
2. WHEN two actors concurrently call `i.getAndIncrement()`, THE SYSTEM SHALL produce distinct return values `{0, 1}` and final value `2` across every interleaving (no lost updates).
3. WHEN `lazySet`, `weakCompareAndSet*`, `compareAndExchange`, `getAcquire`, `setRelease`, `getOpaque`, `getPlain`, or `updateAndGet` are called, THE SYSTEM SHALL reject at load time with `UNSUPPORTED`.

## Acceptance Criteria

- `BytecodeWiderAtomicsTest` verifies:
  - `getAndSet` on `AtomicInteger`, `AtomicBoolean`, and `AtomicReference` matches JVM behavior including `null` and reference publication.
  - `getAndAdd`/`addAndGet`/`getAndIncrement`/`incrementAndGet`/`getAndDecrement`/`decrementAndGet` match JVM behavior including `Integer.MAX_VALUE`/`MIN_VALUE` wrap-around.
  - Concurrent `i.getAndIncrement()` across two actors yields final value `2` and distinct return values on every interleaving.
  - `AtomicReference.getAndSet` propagates shared array origins so cloning a concurrently mutated returned array rejects with `UNSUPPORTED`.
  - Null receiver throws `NullPointerException`; `@Check` rejects with `PURITY`; ordering/callback methods reject with `UNSUPPORTED`.
- `spotlessCheck`, strict `javadoc`, `BytecodeWiderAtomicsTest`, `BytecodeAtomicTest`, and `BytecodeDporAtomicsTest` pass on JDK 26.

## Design

- **`BytecodeAtomics.handles(id)`:**
  - Add `"getAndSet"` with descriptor `"(" + type + ")" + type` for all 3 types (`AtomicInteger`, `AtomicBoolean`, `AtomicReference`).
  - For `AtomicInteger` (`type.equals("I")`), add:
    - `getAndAdd(I)I`, `addAndGet(I)I`
    - `getAndIncrement()I`, `incrementAndGet()I`
    - `getAndDecrement()I`, `decrementAndGet()I`
- **`BytecodeAtomics.execute(state, call)`:**
  - `getAndSet`: read `old`, write `narrow(field.descriptor(), args.getFirst())`, return `old`.
  - `getAndAdd`/`addAndGet`: read `int old`, compute `int next = old + delta`, write `new Int(next)`, return `old` or `next`.
  - `getAndIncrement`/`incrementAndGet`/`getAndDecrement`/`decrementAndGet`: delegate to the same `delta = +1` / `-1` logic.
- **`BytecodeLibraryAnalysis.java`:**
  - On `AtomicReference.getAndSet`, both escape/join `args.getFirst()` into the payload slot AND join the prior payload slot into `result` (matching `set`/`put` in PR #223/#224!).
- **`BytecodeDporAnalysis.java`:**
  - Admit the new `AtomicInteger`/`AtomicBoolean` RMW methods in `summarize` as writes (`Access(receiver.field(), true)`) with cost `2`.

## Pre-implementation baseline

- `BytecodeAtomics.java` currently admits `<init>`, `get`, `set`, and strong `compareAndSet` for `AtomicInteger`, `AtomicBoolean`, and `AtomicReference`. `[verified]`
- `BytecodeAtomicTest.unsupportedAtomicMethodsReject` currently includes `i.getAndIncrement();` and `r.getAndSet(null);` in its rejected list. `[verified]`
- `BytecodeDporAtomicsTest` (Spec 143 Stage 1, PR #226) is currently in CI. `[verified]`

## Tests

- `getAndSetAcrossAllThreeAtomicTypes (R1, R4, FM1)`
- `integerRmwHelpersMatchJvmAndWrapAround (R2, R3, FM1)`
- `concurrentGetAndIncrementHasNoLostUpdates (R3, FM2)`
- `atomicReferenceGetAndSetPropagatesOriginsAndPublishes (R4)`
- `nullPureAndUnsupportedAtomicVariants (R5, R6, FM3)`
- `scalarRmwOpsUnderDporPreserveDfsOutcomes (R7)`

## Constraints

- Dependencies: Spec 143 (`docs/specs/active/143-dpor-atomics.md`, PR #226) merged into `main`.
- Backward compatibility: Existing `AtomicInteger`/`AtomicBoolean`/`AtomicReference` `get`/`set`/`compareAndSet` semantics and costs stay identical.
