# Spec: Real-Java Compiler Constructs (`F06`, Unified Spec)

## Objective

Expand `interleave`'s bytecode admission profile (`BYTECODE-SC-7`+) to cover the common `javac`-emitted language constructs identified in Follow-Up `F06` — `assert` statements, simple enums, records, lambdas (`LambdaMetafactory`), and pattern switches (`SwitchBootstraps.typeSwitch`) — without host-JVM target execution. This single spec owns the shared invariants and stage boundaries; implementation proceeds in small, independently revertible staged PRs.

## Scope

- Package / Module: `interleave` / `src/main/java/dev/samhb/interleave/bytecode/`
- Modifies (Stage 1 — `assert` statements, merged in PR #213):
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodePlatform.java`
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodeClinit.java`
  - `src/test/java/dev/samhb/interleave/bytecode/BytecodeClinitTest.java`
  - `docs/guides/bytecode-authoring.md`
  - `docs/diagnostics.md`
  - `docs/README.md`
  - `docs/specs/README.md`
- Modifies (future stages — separate PRs):
- Stage 2 (Simple enums — merged in PR #215): `BytecodeEnum`, `BytecodeLoader`, `BytecodePlatform`, `BytecodeClinit`, `BytecodeIntrinsics`, `BytecodeEnumTest`
- Stage 3 (Records — merged in PR #216): `BytecodePlatform`, `BytecodeInput`, `BytecodeIntrinsics`, `BytecodeRecordTest`, `BytecodeCompilerMatrixTest`, `BytecodeAnnotationInputTest`
- Stage 4a (Pattern switch `SwitchBootstraps.typeSwitch` — merged in PR #217): `BytecodeTypeSwitch`, `BytecodeLoader`, `BytecodeAccessVerifier`, `OpcodeExecutor`, `BytecodeTypeSwitchTest`
- Stage 4b (Lambdas `LambdaMetafactory.metafactory` — current PR): `BytecodeLambda`, `BytecodeLoader`, `BytecodeProgram`, `OpcodeExecutor`, `BytecodeLambdaTest`
- Off-limits:
  - Host-JVM execution of target classes (`Class.forName`, reflection, `desiredAssertionStatus()` calls on host JVM).
  - `BytecodeLimits` public schema and `LibraryWorkBudget` pinned descriptors (`BytecodeLibraryAnalysis.validate`/`merge`).
  - Weak-memory semantics (`F13`) and ordering atomics (`F14`).

## Non-Goals

- Executing arbitrary `<clinit>` code, `invokedynamic` bootstraps, or JDK classes outside the closed allowlist.
- Supporting `-da` (disabled assertions) toggle flags in Stage 1; assertions execute deterministically enabled (`-ea`).
- Supporting enums with abstract constant-specific bodies or custom `<clinit>` logic in Stage 2.
- Supporting arbitrary Java 26 preview features.

## Invariants

1. **No host-JVM target execution:** every construct is admitted via class-file metadata inspection and interpreted strictly by `OpcodeExecutor` / `BytecodeClinit`.
2. **Deterministic setup:** compiler-generated synthetic setup (such as `$assertionsDisabled`) initializes deterministically in ascending lexicographical class-name order before `<init>()V`.
3. **Fail-closed admission:** any variant outside the exact admitted pattern rejects at load time with its stable `BC-UNSUPPORTED-*` code.
4. **Profile compatibility:** existing non-`<clinit>` artifacts preserve `BYTECODE-SC-5`/`BYTECODE-SC-6`; artifacts with admitted `<clinit>` use `BYTECODE-SC-7`.

## Requirements

### Stage 1 — `assert` statements (merged in PR #213)

1. WHEN a class declares a synthetic `static final boolean $assertionsDisabled` field initialized by the exact `javac` 7-instruction assertion-status `<clinit>` prefix (`LDC <own Class>`, `INVOKEVIRTUAL java/lang/Class.desiredAssertionStatus()Z`, `IFNE L1`, `ICONST_1`, `GOTO L2`, `L1: ICONST_0`, `L2: PUTSTATIC <own>.$assertionsDisabled:Z`), THE SYSTEM SHALL admit that prefix and initialize `$assertionsDisabled` to `0` (`false`, i.e., assertions enabled) without executing `Class.desiredAssertionStatus()` on the host JVM.
2. WHEN an admitted assertion-status prefix is followed by `RETURN` or by Spec 137 straight-line `<clinit>` instructions, THE SYSTEM SHALL validate and execute the remaining instructions normally under `BytecodeState.SETUP` budgets.
3. WHEN an actor executes `assert cond;` and `cond` evaluates to `false`, THE SYSTEM SHALL construct and throw a modeled `java/lang/AssertionError` (via `BytecodePlatform.ADMITTED`).
4. WHEN an actor executes `assert cond;` and `cond` evaluates to `true`, THE SYSTEM SHALL continue execution normally with zero fault.

### Stage 2 — Simple enums (merged in PR #215)

5. WHEN an enum class declares only simple constants (no abstract methods, constant-specific subclasses, custom constructors, field initializers, or user constructor arguments), THE SYSTEM SHALL admit `ACC_ENUM | ACC_FINAL`, `java/lang/Enum` metadata (`ordinal()`, `name()`), and compiler-generated `$VALUES` (including collision-adjusted `$VALUES$`) / `values()`. `valueOf(String)` is deferred until `LDC <Class>` lookup is specified.

### Stage 3 — Records (merged in PR #216)

6. WHEN a `record` class uses only admitted field types and constructors, THE SYSTEM SHALL admit the `Record` attribute and compiler-generated component accessors, with `ObjectMethods.bootstrap` explicitly modeled or rejected fail-closed.

### Stage 4a — Pattern switch `SwitchBootstraps.typeSwitch` (merged in PR #217)

7. WHEN a class uses `SwitchBootstraps.typeSwitch` with `Class`, `String`, or `Integer` labels (including `case null` and guarded `restartIndex` resumption), THE SYSTEM SHALL admit and evaluate it without host-JVM bootstrap linkage, failing closed on unsupported labels and `MatchException`-backed forms (record deconstruction, exhaustive sealed switches without explicit `default`).

### Stage 4b — Lambdas `LambdaMetafactory.metafactory` (current PR)

8. WHEN a class uses non-adapted `LambdaMetafactory.metafactory` (`samMethodType == instantiatedMethodType`) with `STATIC`, `VIRTUAL`, `SPECIAL`, or `INTERFACE_VIRTUAL` target handles, THE SYSTEM SHALL synthesize a closed verifiable closure class implementing the functional interface, allocate its captures on the modeled heap, and interpret calls without host-JVM linkage. `altMetafactory`, constructor refs, and boxing/generic adaptation reject fail-closed with `UNSUPPORTED`.

## Failure Modes & Edge Cases

1. WHEN `<clinit>` calls `Class.desiredAssertionStatus()` on a different class or writes a field other than own-class `static final boolean $assertionsDisabled`, THE SYSTEM SHALL reject with `BC-UNSUPPORTED-CLINIT`.
2. WHEN `<clinit>` has an assertion-status prefix followed by disallowed code (branches, helper calls, handlers), THE SYSTEM SHALL reject with `BC-UNSUPPORTED-CLINIT` at the offending BCI.
3. WHEN `assert cond : nonStringObj;` invokes `AssertionError.<init>(Ljava/lang/Object;)V` (outside the admitted `Throwable` constructor descriptors), THE SYSTEM SHALL reject cleanly at load time with `BC-UNSUPPORTED-PLATFORM-OP` rather than crashing at runtime.
4. WHEN an actor hits an uncaught `AssertionError` inside `synchronized`, THE SYSTEM SHALL unwind monitors normally and report the uncaught exception.

## Acceptance Criteria

- Stage 4b:
  - `BytecodeLambda.isLambdaMetafactory` / `validate` / `synthesize` / `allocate` enforce exact non-adapted `LambdaMetafactory.metafactory` recipes, `MAX_CLASSES`, `PURITY` in `@Check`, and original-caller access verification on `implMethod`.
  - `BytecodeLambdaTest` verifies non-capturing & capturing lambdas (`17`/`21`/`26` vs JVM oracle), wide `long` + `String` captures, concurrent instance-capturing private lambdas across 2 actors, static/bound method references, fail-closed `UNSUPPORTED` for constructor refs & generic/adapted signatures, and `PURITY` rejection in `@Check`.
  - `spotlessCheck`, strict `javadoc`, `BytecodeDiagnosticsTest`, and the `bytecode.*` targeted suite pass on JDK 26.

## Refactor Baseline & Rollback

- Pre-Change Baseline: `main` at `1dab131` (post-PR #212). Previously `assert` rejected with `BC-UNSUPPORTED-CLINIT` and `java/lang/AssertionError` was absent from `BytecodePlatform.ADMITTED`.
- Preserved Invariants: All Spec 137 straight-line `<clinit>` rules, all `BytecodeProgram` digests for non-`<clinit>` artifacts, and all existing `BytecodeThrowables` contracts.
- Call-Site Migration: Internal only (`BytecodePlatform.ADMITTED` and `BytecodeClinit`).
- Rollback Criteria: Revert this commit/PR if any existing `bytecode.*` test fails or any non-assertion `<clinit>` becomes newly admitted.

## Design

- **Stage 1 (`BytecodeClinit`):**
  - Add `private static int assertionPrefixEnd(BytecodeMethod code, Map<BytecodeProgram.FieldId, BytecodeProgram.Field> fields)` returning the index immediately after the exact 7-instruction `javac` assertion-status prefix (or `0` when absent).
  - Verify all 7 opcodes and targets strictly:
    - `ops[0]`: `LDC` / `LDC_W` with `ClassDesc` equal to `code.id.owner()`.
    - `ops[1]`: `INVOKEVIRTUAL java/lang/Class.desiredAssertionStatus()Z`.
    - `ops[2]`: `IFNE` targeting `ops[5].bci()`.
    - `ops[3]`: `ICONST_1`.
    - `ops[4]`: `GOTO` targeting `ops[6].bci()`.
    - `ops[5]`: `ICONST_0`.
    - `ops[6]`: `PUTSTATIC` targeting own-class `static final boolean $assertionsDisabled` (`ACC_STATIC | ACC_FINAL`, descriptor `Z`).
  - In `validate(...)`, start the straight-line loop at `startIndex = assertionPrefixEnd(code, fields)`.
  - In `execute(...)`, when `startIndex == 7`, write `state.statics.put(assertFieldId, new BytecodeState.Int(0))`, start the frame at `ops.get(7).bci()`, and step the remaining instructions (including the terminal `RETURN`) through `OpcodeExecutor` under the setup budget.
  - `validate(...)` forbids any subsequent `PUTSTATIC` targeting `$assertionsDisabled` after the recognized prefix, and requires `ACC_STATIC | ACC_FINAL | ACC_SYNTHETIC` on `$assertionsDisabled` while accepting `LDC` of the owning class or any enclosing class prefix (`Outer` for `Outer$Inner`).
- **Stage 1 (`BytecodePlatform`):**
  - Add `"java/lang/AssertionError"` to `ADMITTED`. `BytecodePlatform.constructible` and `throwableIntrinsic` automatically admit `AssertionError.<init>()V`, `<init>(Ljava/lang/String;)V`, etc.

## Current State

- Spec 137 (`BYTECODE-SC-7` straight-line `<clinit>`) is merged in PR #210. `[verified]`
- `javac --release 17` emits the exact 7-instruction assertion-status prefix for `assert`. `[verified]`
- `BytecodePlatform.ADMITTED` includes `java/lang/Error`, `java/lang/Throwable`, and (as of this PR) `java/lang/AssertionError`. `[verified]`
- `BytecodeThrowables.baseCells` and `throwableIntrinsic` automatically recognize any `Throwable` subtype added to `ADMITTED`. `[verified]`

## Tests

- `admitsAssertStatementWhenTrueAndThrowsAssertionErrorWhenFalse (R1, R3, R4)` — verifies both passing and failing `assert` assertions.
- `admitsAssertCombinedWithStaticFinalObjectLock (R2, R3)` — verifies assertion-status prefix followed by straight-line `static final Object LOCK = new Object();`.
- `rejectsSpoofedDesiredAssertionStatusClinit (R1, Failure Mode 1)` — verifies `desiredAssertionStatus()` writing another field or referencing another class rejects with `BC-UNSUPPORTED-CLINIT`.

## Constraints

- Dependencies: Spec 137 (`docs/specs/archive/06-bytecode-hardening/137-bytecode-clinit-allowlist.md`), Spec 138 (`docs/specs/active/138-library-analysis-budget.md`).
- Backward compatibility: Non-assertion artifacts retain identical behavior and digests.
- Oracle Contract: `assert` execution matches `javac --release 17` semantics under `-ea`.
