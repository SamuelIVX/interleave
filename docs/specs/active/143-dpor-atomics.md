# Spec: Summarized SC Atomic Effects in Bytecode DPOR (`F10` Stage 1)

## Objective

Expand `BytecodeDporAnalysis` so acyclic models using `final` fixture fields of `AtomicInteger` or `AtomicBoolean` (`get`, `set`, `compareAndSet`) are admitted to exact bytecode `DPOR` instead of falling back unconditionally with `UNSUMMARIZED_ATOMIC_EFFECTS`. Stage 1 tracks per-slot read/write dependencies soundly over distinct scalar atomic fields, keeps `AtomicReference` and aliased/non-final atomics failing back to `DFS`, and preserves byte-for-byte identical verdicts with exhaustive `DFS`.

## Scope

- Package / Module: `interleave` / `src/main/java/dev/samhb/interleave/bytecode/`
- Modifies (Stage 1):
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodeDporAnalysis.java`
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodeDporExplorer.java` (if conflict key requires atomic slot distinction)
  - `src/test/java/dev/samhb/interleave/bytecode/BytecodeDporAtomicsTest.java` (new)
  - `src/test/java/dev/samhb/interleave/bytecode/BytecodeDporAdmissionTest.java` (update if any test asserts blanket `UNSUMMARIZED_ATOMIC_EFFECTS` for scalar atomics)
  - `docs/specs/active/143-dpor-atomics.md` (new)
- Off-limits:
  - `docs/specs/active/142-dynamic-threads.md` (`F09` — dynamic threads continue falling back with `DYNAMIC_THREADS`).
  - Weak-memory orderings (`F13`/`F14`).
  - Cyclic/backward control flow and recursive call graphs (future `F10` stages).

## Non-Goals

- `AtomicReference` DPOR admission in Stage 1 (reference publication/sharedness stays on `UNSUMMARIZED_ATOMIC_EFFECTS` fallback to `DFS`).
- Non-final, static, or aliased `AtomicInteger`/`AtomicBoolean` fields (when the receiver cannot be proven to be `this.<final-atomic-field>`, fall back with `UNSUMMARIZED_ATOMIC_EFFECTS`).
- Broader control-flow graphs (loops, recursion, monitors, exception handlers) — remain on their existing fallback reasons.
- New atomic operations (owned by `F11`).

## Invariants

1. **Exact verdict preservation:** Every admitted model produces the exact same normalized outcomes, witnesses, and property verdicts under `DPOR` as under exhaustive `DFS`.
2. **Fail-closed fallback:** Any atomic call whose receiver is not statically proven to be a `final` instance field of `this` of exact type `AtomicInteger` or `AtomicBoolean`, or any `AtomicReference` call, falls back to `DFS` with reason `UNSUMMARIZED_ATOMIC_EFFECTS`.
3. **Existing fallback priority:** `DYNAMIC_THREADS`, `ANALYSIS_WORK_LIMIT`, `CYCLIC_OR_BACKWARD_CONTROL_FLOW`, and `CYCLIC_CALL_GRAPH` keep their existing precedence.
4. **No runtime mutation or host execution:** Analysis remains strictly metadata-only and deterministic.

## Requirements

1. WHEN an acyclic, exception-free, monitor-free model contains `final AtomicInteger` or `final AtomicBoolean` instance fields initialized in `<init>` and accessed via `get()`, `set(...)`, or `compareAndSet(..., ...)` on `this.<field>`, THE SYSTEM SHALL admit the model to `DPOR` (`effectiveStrategy == "DPOR"`, `fallbackReason == null`).
2. WHEN summarizing `get()`, THE SYSTEM SHALL record a **read** `Access(field, write = false)` at the call's BCI with exact upper-bound fuel cost.
3. WHEN summarizing `set(...)` or `compareAndSet(..., ...)`, THE SYSTEM SHALL record a **write** `Access(field, write = true)` at the call's BCI with exact upper-bound fuel cost.
4. WHEN two actors operate on **distinct** `final` scalar atomic fields (e.g., `a.set(1)` and `b.set(2)`), THE SYSTEM SHALL treat their transitions as independent and explore strictly fewer states/transitions than exhaustive `DFS`.
5. WHEN two actors operate on the **same** scalar atomic field and at least one operation is `set` or `compareAndSet`, THE SYSTEM SHALL treat them as dependent and preserve all interleaving outcomes (e.g., CAS race winners and lost updates).
6. WHEN a model uses `AtomicReference`, non-`final` atomic fields, static atomic fields, or aliased atomic receivers (e.g., stored in a local before calling `set` after branch join), THE SYSTEM SHALL fall back to `DFS` with reason `UNSUMMARIZED_ATOMIC_EFFECTS`.

## Failure Modes & Edge Cases

1. WHEN an `AtomicInteger` or `AtomicBoolean` field is `null` or overwritten (non-`final`), THE SYSTEM SHALL fall back to `DFS` with `UNSUMMARIZED_ATOMIC_EFFECTS` (never assuming non-null or slot identity).
2. WHEN a model exceeds `actorInstructions` or `checkInstructions` fuel including the atomic intrinsic cost, THE SYSTEM SHALL fall back with `RESOURCE_BOUND_UNPROVEN:*`.
3. WHEN an `ALWAYS` check is present, `observeAll` remains `true` so no atomic write visible to the observer is pruned.
4. WHEN a DPOR runtime certificate contradiction occurs, the existing fail-closed `DPOR_CERTIFICATE_CONTRADICTION` abort remains intact.

## Acceptance Criteria

- `BytecodeDporAtomicsTest` verifies:
  - Independent `final AtomicInteger` and `final AtomicBoolean` actors are admitted (`effectiveStrategy == "DPOR"`), reduce explored states relative to `DFS`, and produce identical outcomes.
  - Conflicting `compareAndSet` / `set` / `get` pairs on the same `AtomicInteger` or `AtomicBoolean` preserve every outcome observed by exhaustive `DFS`.
  - `AtomicReference` models still fall back to `DFS` with `UNSUMMARIZED_ATOMIC_EFFECTS`.
  - Non-`final` atomic field models still fall back to `DFS` with `UNSUMMARIZED_ATOMIC_EFFECTS`.
  - `ALWAYS` check models retain `observeAll = true` and catch invariant violations identically to `DFS`.
- `spotlessCheck`, strict `javadoc`, `BytecodeDporAtomicsTest`, `BytecodeDporAdmissionTest`, `BytecodeDporReductionTest`, and `BytecodeDporOracleTest` pass on JDK 26.

## Design

- **`BytecodeDporAnalysis.Slot`:**
  - Extend `Slot` from `{THIS, INT}` with a sealed/tagged representation or `Slot.AtomicRef(FieldId field)` carrying the exact `final` fixture `FieldId` for `AtomicInteger`/`AtomicBoolean` loaded by `GETFIELD` on `THIS`.
- **`BytecodeDporAnalysis.analyze`:**
  - Remove the blanket `program.intrinsics.stream().anyMatch(BytecodeAtomics::handles)` bailout.
  - Reject `AtomicReference` directly with `UNSUMMARIZED_ATOMIC_EFFECTS`.
- **`BytecodeDporAnalysis.summarize`:**
  - Track `GETFIELD` of a `final` instance field of exact type `java/util/concurrent/atomic/AtomicInteger` or `java/util/concurrent/atomic/AtomicBoolean` on `Slot.THIS` as `Slot.AtomicRef(field)`.
  - On `INVOKEVIRTUAL` of `get`/`set`/`compareAndSet` against a `Slot.AtomicRef(field)` receiver with `INT` arguments:
    - Charge exact intrinsic cost (`BytecodeIntrinsics` cost for the operation).
    - Record `Access(field, write)` in `accesses` (`write = !name.equals("get")`).
    - Push `Slot.INT` for `get` / `compareAndSet`.
  - Any other atomic receiver or method throws `unsupported("UNSUMMARIZED_ATOMIC_EFFECTS", method.id)`.

## Pre-implementation baseline

- `BytecodeDporAnalysis.java:112-113` currently rejects all programs matching `BytecodeAtomics::handles` with `"UNSUMMARIZED_ATOMIC_EFFECTS"`. `[verified]`
- `BytecodeDporAnalysis.java:24-28` already represents per-BCI dependencies as `Access(BytecodeProgram.FieldId field, boolean write)`. `[verified]`
- `BytecodeDporAnalysis.java:17-20` currently limits `Slot` to `{THIS, INT}`. `[verified]`
- `BytecodeDynamicThreadsTest` (Spec 142, PR #225) is currently in CI; `DYNAMIC_THREADS` fallback runs before `cycles` and atomics. `[verified]`

## Tests

- `independentAtomicIntAndBooleanReduceUnderDpor (R1, R2, R3, R4)`
- `conflictingAtomicCasAndSetPreserveAllDfsOutcomes (R1, R3, R5)`
- `atomicReferenceAndNonFinalAtomicsFallBack (R6, FM1)`
- `alwaysCheckWithAtomicPreservesViolation (FM3)`

## Constraints

- Dependencies: Spec 142 (`docs/specs/active/142-dynamic-threads.md`, PR #225) merged into `main`.
- Backward compatibility: Non-atomic DPOR admissions and fallback reasons remain unchanged.
