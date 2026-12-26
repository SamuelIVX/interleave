<!-- Spec 137: conservative static-initializer (<clinit>) allowlist (Gap-Closure E1 / F06 stage 1). -->
# Spec 137: Bounded Static-Initializer (`<clinit>`) Allowlist

- **Status:** Draft specification (no production change in this PR)
- **Roadmap / plan reference:** Gap-Closure Plan `E1` / `docs/plans/bytecode-follow-ups.md` `F06` (first stage)
- **Baseline:** `main` at `8ed9228` (post-PR #208)

## Objective

Admit the most common real-Java static initialization idioms — such as `static final Object LOCK = new Object();`, primitive static arrays, and straight-line constant static fields — without executing arbitrary `<clinit>` code, branching, or cross-class initialization order effects.

## Scope & Non-Goals

**In scope:**
- Straight-line, side-effect-free application `<clinit>` methods belonging to loaded application classes.
- Executing admitted `<clinit>` bodies deterministically during interpreted setup (using setup instruction/allocation/heap budgets).
- Rejecting every non-admitted `<clinit>` with the existing `BC-UNSUPPORTED-CLINIT` diagnostic and remedy.

**Explicit non-goals:**
- Enums (`$VALUES`, `values()`, `valueOf()`).
- Java `assert` (`$assertionsDisabled` synthetic initialization).
- General `<clinit>` control flow (branches, loops, exception handlers, `invokedynamic`).
- Method calls other than `java/lang/Object.<init>()V` on a freshly allocated plain `Object`.
- Cross-class static field reads (`GETSTATIC` of another class) or arbitrary constructors.
- Changing any existing actor/observer semantics, DPOR independence rules, or weak-memory assumptions.

## Invariants

1. **No host-JVM target execution:** admitted `<clinit>` instructions run strictly through the owned interpreter (`OpcodeExecutor`) during setup.
2. **Order independence:** because admitted `<clinit>` bodies contain no cross-class reads, no branches, no loops, no handlers, and no observable side effects outside their own class's static fields, every permutation of admitted class initializers produces the same logical heap/field state modulo allocation IDs.
3. **Deterministic allocation identity:** admitted `<clinit>` bodies run in ascending lexicographical order of binary class internal name (e.g., `a/Foo` before `b/Bar`), prior to the fixture constructor `<init>()V`.
4. **Permanent setup accounting:** allocations and cells created by `<clinit>` charge the **setup** budget (`BytecodeLimits.setupInstructions`, `setupAllocations`, `setupHeapCells`). Setup exhaustion fails `BytecodeLoader.load` with a `SETUP` diagnostic before search begins.
5. **Fail-closed admission:** any instruction, operand, handler, or target outside the allowlist below rejects at load time with `BC-UNSUPPORTED-CLINIT`.

## Exact Admitted `<clinit>` Subset

A class `<clinit>` method is admitted if and only if **all** of the following hold:
1. `exceptionHandlers` is empty.
2. Control flow is strictly straight-line and terminates with `RETURN` (no branches, switches, jumps, `ATHROW`, or `MONITORENTER`/`MONITOREXIT`).
3. Every instruction is one of:
   - **Constants & stack manipulation:** `NOP`, `ACONST_NULL`, `ICONST_*`, `BIPUSH`, `SIPUSH`, `LCONST_*`, `FCONST_*`, `DCONST_*`, `LDC`/`LDC_W`/`LDC2_W` (primitive or `String` constants only), `DUP`, `DUP_X1`, `DUP_X2`, `DUP2`, `POP`, `POP2`.
   - **Plain `Object` allocation:** `NEW java/lang/Object` followed by `DUP` and `INVOKESPECIAL java/lang/Object.<init>()V` (no subclass constructors, no arbitrary platform constructors).
   - **Primitive arrays (1D only):** `NEWARRAY` with constant non-negative length `<= BytecodeLimits.maxArrayLength`, plus primitive array stores (`BASTORE`, `CASTORE`, `SASTORE`, `IASTORE`, `LASTORE`, `FASTORE`, `DASTORE`) into the freshly allocated array.
   - **Own-class static field writes:** `PUTSTATIC` targeting a static field declared **on the same class** (no writes to other classes, no `GETSTATIC` reads from other classes).
   - **Exit:** single trailing `RETURN`.

Empty `<clinit>` methods (a lone `RETURN` with no handlers) retain their existing accepted behavior.

## State Key, Profile Versioning & Replay

- **Profile identity:** check whether admitting executable `<clinit>` requires bumping the canonical bytecode profile label (e.g., `SC6` → `SC7` only when an admitted non-empty `<clinit>` is reachable) so older non-`<clinit>` artifacts preserve their exact fingerprints and strict replay rejects cross-profile records.
- **Replay:** initial setup state (including `<clinit>`-allocated objects and static field values) is part of the frozen `BytecodeProgram` snapshot. Replay uses the exact loaded artifact digest and requires no change to per-actor scheduling records.
- **DPOR compatibility:** static `final` references initialized during `<clinit>` (such as `LOCK`) behave identically to setup-initialized fixture fields; non-final static fields initialized by `<clinit>` still follow existing DPOR admission rules (admitted only where `BytecodeDporAnalysis` proves safety).

## Edge Cases & Adversarial Corpus

Implementation must add tests for:
1. `static final Object LOCK = new Object();` used in `synchronized (LOCK)` across two actors (deadlock + serialized pass).
2. `static final int[] TABLE = {1, 2, 3};` read during actor execution.
3. Setup instruction/allocation/heap-cell exhaustion inside `<clinit>` (must fail load with `SETUP`, never return `INCOMPLETE`).
4. Rejected `<clinit>` variants (must fail load with `BC-UNSUPPORTED-CLINIT`):
   - Branch (`if`) or loop inside `<clinit>`.
   - Cross-class `GETSTATIC` or `PUTSTATIC`.
   - Helper method call (`INVOKESTATIC`) or arbitrary constructor (`new Foo()`).
   - `try`/`catch` handler inside `<clinit>`.
   - Enum initializer and Java `assert`.
   - `NEWARRAY` with length exceeding `maxArrayLength` or negative length.
5. Deterministic order check across two classes with admitted `<clinit>` bodies (reversing source compilation order yields identical setup state and allocation IDs).

## Implementation & Verification Plan

1. **Pure admission helper:** add package-private `BytecodeClinit` (keeps `BytecodeLoader` edits minimal because `BytecodeWorkBudget` pins `BytecodeLoader`'s shape).
2. **Load-time wiring:** call `BytecodeClinit` from `BytecodeLoader` and execute admitted bodies via `OpcodeExecutor` during setup.
3. **Harness compatibility check:** verify `BytecodeWorkBudgetTest` and `mutationToolTests` pass; if `BytecodeLoader` instrumentation requires an adjustment, record an explicit Spec 102 harness transition.
4. **Gates:** `spotlessCheck`, strict `javadoc`, full JUnit suite (including `BytecodeDiagnosticsTest` and `BytecodeDifferentialFuzzTest`), `scripts/smoke.sh`, and CodeRabbit CLI review.

## Rollback

Revert the implementation commit/PR. Because existing non-`<clinit>` programs keep their exact profile/fingerprints, rollback is self-contained with zero schema migration.
