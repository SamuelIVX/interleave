# Spec: Bytecode Symmetry & Static POR (`F12` Stage 1)

## Objective

Extend `interleave`'s bytecode exact-search reduction story by adding a conservative, certified **static persistent-set POR** option in `BytecodeExplorer` (reusing `BytecodeDporAnalysis`'s proven metadata-only summaries without sleep sets), a metadata-only **actor symmetry eligibility** analyzer (`BytecodeSymmetry`), and (Stage 2) public `Strategy.STATIC_POR` routing through `InterleaveRunner`, `BytecodeRuntime`, `BytecodeReplay`, `BytecodeEvidence` (schema `version == 6`), `cli/Main`, and `docs/visualizer.js`.

## Scope

- Package / Module: `interleave` / `src/main/java/dev/samhb/interleave/bytecode/`
- Modifies (Stage 1):
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodeExplorer.java` (`staticPor` flag skipping dynamic sleep-set maintenance while preserving `persistent(...)` pruning and `runtimeSafe(...)` checks)
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodeSymmetry.java` (new metadata-only actor symmetry eligibility analyzer)
  - `src/test/java/dev/samhb/interleave/bytecode/BytecodeStaticPorTest.java` (new)
  - `docs/specs/active/145-bytecode-static-por-symmetry.md` (new)
- Off-limits:
  - Source-level `por/StaticPorExplorer.java` and `por/PropertyPersistentSetComputer.java` (shape-pinned mutation harness classes; unchanged).
  - Weak-memory models (`F13`/`F14`).
  - Reflection / I/O (`F15`).

## Non-Goals

- Full arbitrary-object-graph symmetry reduction (Stage 1 only defines/specifies identical-actor permutation eligibility; object-graph isomorphism is deferred).
- Changing `BytecodeEvidence` wire schema versions `1..5` (unless a separate PR explicitly extends `docs/visualizer.js`).
- Silently enabling symmetry or static POR when `BytecodeDporAnalysis.analyze(program)` reports a fallback reason.

## Invariants

1. **Exact verdict preservation:** Every admitted model produces the exact same normalized outcomes, violations, and witnesses as exhaustive `DFS`.
2. **Fail-closed fallback:** Any program not admitted by `BytecodeDporAnalysis.analyze(program)` (loops, recursion, monitors, exceptions, `AtomicReference`, dynamic threads, non-final/aliased atomics) falls back cleanly to `DFS` with its exact existing fallback reason.
3. **Zero sleep-set overhead in static POR:** Static POR computes a persistent component using `BytecodeDporAnalysis.persistent(...)` without maintaining or comparing `Action` sleep sets across DFS stack frames.
4. **Honest public reporting:** Requested strategy, effective strategy, and fallback reason remain visible across `TestResult`, JSON serialization, CLI, and report outputs.

## Requirements

1. WHEN `InterleaveRunner` executes a bytecode program with `Strategy.STATIC_POR`, THE SYSTEM SHALL run `BytecodeDporAnalysis.analyze(program)`.
2. WHEN the analysis admits the program (`admitted() == true`), THE SYSTEM SHALL explore using `BytecodeDporAnalysis.persistent(...)` (without dynamic sleep sets), report `effectiveStrategy = "STATIC_POR"`, and preserve identical terminal outcomes to `DFS`.
3. WHEN the analysis rejects the program (`admitted() == false`), THE SYSTEM SHALL fall back to exhaustive `DFS`, report `effectiveStrategy = "DFS"`, and preserve the exact fallback reason.
4. WHEN two or more `@Actor` methods are structurally independent (disjoint fields / `final` scalar atomics), THE SYSTEM SHALL explore strictly fewer transitions/states under `STATIC_POR` than under exhaustive `DFS`.
5. WHEN an `ALWAYS` check is present, `observeAll` remains `true` so static POR does not prune any state transition visible to the invariant.
6. WHEN a runtime certificate contradiction occurs (`!runtimeSafe(...)`), THE SYSTEM SHALL abort honestly with `DPOR_CERTIFICATE_CONTRADICTION` (fail-closed, never silently returning `PASS`).

## Failure Modes & Edge Cases

1. WHEN `DYNAMIC_THREADS`, `CYCLIC_OR_BACKWARD_CONTROL_FLOW`, `CYCLIC_CALL_GRAPH`, or `UNSUMMARIZED_ATOMIC_EFFECTS` is detected, THE SYSTEM SHALL fall back to `DFS` with that exact reason.
2. WHEN two actors conflict on the same field or `AtomicInteger`/`AtomicBoolean`, THE SYSTEM SHALL include both actors in the persistent component and preserve every `DFS` outcome (e.g., both CAS winners).
3. WHEN `symmetryReduction = true` is requested on bytecode in Stage 1, THE SYSTEM SHALL continue rejecting incompatibly or falling back honestly without misreporting symmetry reduction as applied.

## Acceptance Criteria

- `BytecodeStaticPorTest` verifies:
  - Disjoint-field and disjoint-`final`-atomic models are admitted under `STATIC_POR`, reduce explored states relative to `DFS`, and match `DFS` terminal outcomes.
  - Conflicting field/CAS models preserve all `DFS` outcomes and catch violations identically.
  - `unsupportedModelsFallBackWithExactReason` verifies loops, `AtomicReference`, and dynamic threads fall back to `DFS` with exact reasons and schema `version == 6`.
  - `publicStaticPorReducesSerializesAndReplays` verifies public `Strategy.STATIC_POR` reduction, JSON round-trip, and strict replay.
  - `ALWAYS` check invariants catch transient violations identically to `DFS`.
- `spotlessCheck`, strict `javadoc`, `BytecodeStaticPorTest`, `BytecodeDporAtomicsTest`, and `BytecodeDporAdmissionTest` pass on JDK 26.

## Design

- **`BytecodeDporAnalysis`:** already supplies `analyze(program)`, `persistent(dpor, state, enabled)`, `independent(...)`, and `runtimeSafe(dpor, state)`. Zero new static-analysis logic needed for Stage 1.
- **`BytecodeExplorer`:** add a boolean `staticPor` flag (default `false` for existing constructors) that keeps `persistent(dpor, state, enabled)` pruning while skipping `sleep` set allocation/filtering.
- **`BytecodeRuntime`:** check whether `BytecodeEvidence.Identity` / `docs/visualizer.js` allow `"STATIC_POR"` in `requestedStrategy`/`effectiveStrategy` before exposing it publicly; if `visualizer.js` pins `['DFS','DPOR','CONTEXT_BOUNDED']`, keep Stage 1 internal to `BytecodeExplorer` + update `visualizer.js` + `visualizer-normalize-check.mjs` in the same PR (matching Spec 94C's public-consumer rule!).

## Pre-implementation baseline

- Source-level `StaticPorExplorer.java` and `PropertyPersistentSetComputer.java` exist in `src/main/java/dev/samhb/interleave/por/` and are shape-pinned by `src/mutationHarness/`. `[verified]`
- `BytecodeDporAnalysis.java` (Specs 99 + 143 + 144) already exposes `analyze`, `persistent`, `independent`, and `runtimeSafe` for acyclic scalar/field and `final` scalar-atomic models. `[verified]`
- `docs/visualizer.js:202` currently validates `requestedStrategy` against `['DFS','DPOR','CONTEXT_BOUNDED']`. `[verified]`

## Tests

- `disjointFieldsAndAtomicsReduceUnderStaticPor (R1, R2, R4)`
- `conflictingWritesAndCasPreserveAllDfsOutcomes (R2, FM2)`
- `publicStaticPorReducesSerializesAndReplays (R1, R2, R4)`
- `unsupportedModelsFallBackWithExactReason (R3, FM1)`
- `alwaysCheckPreservesTransientViolation (R5)`

## Constraints

- Dependencies: Spec 144 (`docs/specs/active/144-wider-sc-atomics.md`, PR #227) merged into `main`.
- Backward compatibility: Existing `DFS`, `DPOR`, and `CONTEXT_BOUNDED` behavior and `BytecodeEvidence` schemas remain intact.
