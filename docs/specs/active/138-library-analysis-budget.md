# Spec: Bounded Library Allocation-Flow Analysis (`F05`)

## Objective
Add an explicit, fail-closed internal work and retained-slot budget to `BytecodeLibraryAnalysis` so adversarial valid class files (deep stacks, many locals, cyclic origin propagation) cannot stall loading or exhaust host heap before search begins. This closes Follow-Up `F05` after empirical measurement showed a single 64-local method takes `6,941 ms` and `+30.9 MB` heap delta during analysis.

## Scope
- Package / Module: `interleave` / `src/main/java/dev/samhb/interleave/bytecode/`
- Modifies:
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodeLibraryAnalysis.java`
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodeDiagnostics.java`
  - `docs/diagnostics.md`
  - `src/test/java/dev/samhb/interleave/bytecode/BytecodeLibraryBudgetTest.java` (new)
  - `docs/measurements/138-library-analysis-growth.md` (new)
  - `docs/README.md`
- Off-limits:
  - `BytecodeLibraryAnalysis` field declarations (`inputs`, `returns`, `fields`, `elements`, `writers`, `clones`, `escaped`, `changed`) and `validate`/`merge` method descriptors (pinned by `src/mutationHarness/java/dev/samhb/mutationharness/LibraryWorkBudget.java`).
  - `BytecodeDporAnalysis`, `BytecodeLoader`, `BytecodeClinit`, `OpcodeExecutor`, and all `BytecodeLimits` public components.

## Non-Goals
- Changing `BytecodeLimits` public schema or profile versions (`BYTECODE-SC-5`/`SC-6`/`SC-7`).
- Optimizing `BytecodeLibraryAnalysis`'s abstract domain representation (sparse frames or bitsets are deferred unless real programs hit the ceiling).
- Borrowing DPOR's exhaustive fallback to admit programs whose allocation-flow proof times out.
- Rewriting `LibraryWorkBudget` instrumentation.

## Invariants
1. `LibraryWorkBudget` field names/types and `validate(BytecodeProgram)V` / `merge(Map, ArrayDeque, int, Frame)V` descriptors must remain unchanged.
2. Ordinary builder and array-clone programs that pass today must remain admitted with identical verdicts and digests.
3. Builder-escape (`BC-UNSUPPORTED-BUILDER-ESCAPE`) and shared-writable-clone (`BC-UNSUPPORTED-CLONE-SHARED`) rejections must remain unchanged for all programs within budget.
4. Budget exhaustion must always fail closed with `LIMIT` (`BC-LIMIT-LIBRARY-ANALYSIS`); it must never silently skip allocation-flow verification.
5. No analysis-budget counter may enter `BytecodeState`, canonical bytes, or modeled instruction fuel.

## Requirements
1. WHEN `BytecodeLibraryAnalysis.validate` executes a method worklist step (popping a BCI from `queue` in `method`), THE SYSTEM SHALL decrement the remaining step allowance and reject with `LIMIT` (`BC-LIMIT-LIBRARY-ANALYSIS`) once `MAX_WORKLIST_STEPS` (`200_000`) is exceeded.
2. WHEN `BytecodeLibraryAnalysis` joins allocation origins in `join(Value, Value, Budget)` during validation, THE SYSTEM SHALL charge non-empty joined origin counts against `MAX_JOIN_ORIGINS` (`2_000_000`) and reject with `LIMIT` (`BC-LIMIT-LIBRARY-ANALYSIS`) once exceeded.
3. WHEN `BytecodeLibraryAnalysis.method` copies a frame (`before.copy()`), THE SYSTEM SHALL charge `before.locals.size() + before.stack.size()` (including primitive slots with empty origins) against `MAX_FRAME_SLOTS` (`2_000_000`) and reject with `LIMIT` (`BC-LIMIT-LIBRARY-ANALYSIS`) once exceeded.
4. WHEN an ordinary fixture (including `CoreLibrary`, `HeapPublication`, and `many-locals-64`-class fixtures below the ceiling) is validated, THE SYSTEM SHALL complete with zero change to verdicts, escape diagnostics, clone diagnostics, or artifact digests.
5. WHEN `BytecodeLibraryAnalysis` rejects due to budget exhaustion, THE SYSTEM SHALL throw `BytecodeLoadException` with category `LIMIT`, code `BC-LIMIT-LIBRARY-ANALYSIS`, and an actionable remedy in `docs/diagnostics.md`.

## Failure Modes & Edge Cases
1. WHEN a valid class with many locals and a propagating loop exceeds `MAX_WORKLIST_STEPS` or `MAX_JOIN_ORIGINS`, THE SYSTEM SHALL fail closed with `LIMIT` (`BC-LIMIT-LIBRARY-ANALYSIS`) before `OutOfMemoryError`.
2. WHEN a cyclic helper graph repeatedly widens `inputs`/`returns` summaries beyond the budget, THE SYSTEM SHALL fail closed with `LIMIT` (`BC-LIMIT-LIBRARY-ANALYSIS`).
3. WHEN `validate` is invoked on a program with no `StringBuilder` or array-clone intrinsics, THE SYSTEM SHALL return immediately without allocating a budget tracker.
4. WHEN `BytecodeLibraryAnalysis` hits budget exhaustion during a `clone()` or `StringBuilder` proof, THE SYSTEM SHALL never treat the truncated analysis as a proof of safety.

## Acceptance Criteria
1. `docs/measurements/138-library-analysis-growth.md` records measured elapsed time, heap delta, and outcome for baseline ordinary, deep-stack, many-locals, and cyclic-origin fixtures under `-Xmx128m`.
2. `BytecodeDiagnosticsTest` passes with `BC-LIMIT-LIBRARY-ANALYSIS` documented in `docs/diagnostics.md`.
3. `BytecodeLibraryBudgetTest` passes for: (a) ordinary builder/clone acceptance, (b) escape & racy-clone rejection preservation, and (c) fail-closed `BC-LIMIT-LIBRARY-ANALYSIS` rejection on both tight step budget and tight origin budget.
4. `spotlessCheck`, strict `javadoc`, and the `bytecode.*` test suite pass on JDK 26.

## Refactor Baseline & Rollback
- Pre-Change Baseline: `main` at `53a62fe`. `F05Probe` under `-Xmx128m` measured `many-locals-64` at `6,941 ms` / `+30,913 KB` heap delta (`docs/measurements/138-library-analysis-growth.md`).
- Preserved Invariants: All `LibraryWorkBudget` structural pins, all existing `BytecodeProgram` digests, and all `BC-UNSUPPORTED-BUILDER-ESCAPE` / `BC-UNSUPPORTED-CLONE-SHARED` diagnostics.
- Call-Site Migration: Internal only — `BytecodeLibraryAnalysis.validate(BytecodeProgram)` keeps its exact signature; `method(Work)` delegates to `method(Work, Budget)`.
- Rollback Criteria: Revert this commit/PR if any existing bytecode test fails, if `LibraryWorkBudget` reports shape drift, or if any ordinary fixture hits `BC-LIMIT-LIBRARY-ANALYSIS`.

## Design
- Add a tiny private nested `final class Budget` and a `private final Budget budget` field inside `BytecodeLibraryAnalysis` (all 8 `LibraryWorkBudget`-required fields and both pinned descriptors `validate`/`merge` remain unchanged):
  - `static final int MAX_WORKLIST_STEPS = 200_000;`
  - `static final long MAX_JOIN_ORIGINS = 2_000_000L;`
  - `static final long MAX_FRAME_SLOTS = 2_000_000L;`
  - `void step()` — increments `steps` and throws `limit()` if `steps > maxSteps`.
  - `void chargeOrigins(int count)` — adds `count` to `origins` and throws `limit()` if `origins > maxOrigins`.
  - `void chargeSlots(int count)` — adds `count` to `slots` and throws `limit()` if `slots > maxSlots`.
  - `private static BytecodeLoadException limit()` — returns `BytecodeLoader.problem("LIMIT", "Library allocation-flow analysis budget exceeded", null)`.
- Keep `merge(Map, ArrayDeque, int, Frame)` descriptor untouched; call `budget.step()` and `budget.chargeSlots(before.locals.size() + before.stack.size())` before `before.copy()` in `method(Work)`, and `budget.chargeOrigins(set.size())` inside `join(Value, Value, Budget)` for non-empty unions.
- Add package-private `validate(program, maxSteps, maxOrigins)` and `validate(program, maxSteps, maxOrigins, maxSlots)` overloads solely for deterministic budget-exhaustion tests.

## Current State
- `BytecodeLibraryAnalysis.validate` has no internal work or origin-count budget. `[verified]`
- `LibraryWorkBudget` checks exact field names (`inputs`, `returns`, `fields`, `elements`, `writers`, `clones`, `escaped`, `changed`) and descriptors for `validate` and `merge`. `[verified]`
- `F05Probe` under `-Xmx128m` measured `ordinary-builder` at `37 ms / +6,144 KB`, `deep-stack-24` at `17 ms / +5,108 KB`, `cyclic-origins-8` at `8 ms / +4,096 KB`, `cyclic-origins-16` at `13 ms / +12,288 KB`, and `many-locals-64` at `6,941 ms / +30,913 KB`. `[verified]`
- `BytecodeDiagnosticsTest` enumerates all `BytecodeLoader.problem(...)` calls and requires every `LIMIT` message to match a catalog entry in `docs/diagnostics.md`. `[verified]`

## Tests
- `ordinaryBuilderAndCloneStayWithinDefaultBudget (R3)` — verifies `CoreLibrary`-style builder and read-only array clone pass under default budget.
- `escapeAndRacyCloneRejectionsRemainIntact (R3)` — verifies `BC-UNSUPPORTED-BUILDER-ESCAPE` and `BC-UNSUPPORTED-CLONE-SHARED` still reject normally.
- `stepBudgetExhaustionFailsClosed (R1, R4)` — verifies exceeding `maxSteps` throws `LIMIT` with code `BC-LIMIT-LIBRARY-ANALYSIS` (kills `>` vs `>=` / omitted check).
- `originBudgetExhaustionFailsClosed (R2, R4)` — verifies exceeding `maxOrigins` throws `LIMIT` with code `BC-LIMIT-LIBRARY-ANALYSIS` (kills omitted origin charge).
- `noIntrinsicsSkipsAnalysis (R3)` — verifies programs without builders/clones return cleanly without charging budget.

## Constraints
- Dependencies: `docs/plans/bytecode-follow-ups.md` (`F05`).
- Backward compatibility: Public API and `BytecodeLimits` unchanged; profile versions (`BYTECODE-SC-5`/`SC-6`/`SC-7`) and artifact digests unchanged.
- Oracle Contract: Preserves all existing `BytecodeLibraryAnalysis` safety proofs; exhaustion rejects rather than skipping verification.
