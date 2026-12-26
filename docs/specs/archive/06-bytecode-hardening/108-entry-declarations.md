<!-- Focused fixture and actor/check entry declaration hardening under the approved loader/input package. -->
# Fixture and entry declarations

Continue the approved loader/input package after [Spec 107](107-input-admission.md).
`CONTEXT.md` retains domain ownership. Tests exercise existing admission and diagnostic
contracts through `BytecodeProgramLoader.load`; no supported feature or policy changes.

## Contract

- A selected fixture must be concrete and have a public no-argument constructor.
  Reject these independent failures as `DECLARATION` with the relevant explanation.
- Enum and annotation application classes are unsupported. Retain the class-kind
  diagnostic instead of masking it behind later entry discovery or metadata failures.
- Eight dense actor IDs are admitted; a ninth dense actor is a declaration error.
  The later density check must not hide a missing upper-bound guard.
- Duplicate Actor or Check annotations and mixed method roles reject with their
  role-conflict explanation before method-shape validation can obscure the cause.
- Actor metadata has exactly one integer element named `id`. Missing, misnamed,
  mistyped or additional elements are declaration errors with the integer-ID diagnostic.
- Explicit check timing accepts `Check.When.ALWAYS` and `FINAL`. Wrong enum classes,
  constants, element names, element types and extra elements retain the check-timing
  declaration diagnostic. This slice tests admission, not execution timing semantics.

Use compiler/Class-File API fixtures, retaining every original rejection case. Share
only the repeated test fixture transformation for method-role attributes; add no
production seam, dependency, harness or mutation-selection policy.

## Evidence and acceptance

Measure fresh merged main before adding the new eligible test class. Distinguish
actual compiled semantic mutations with assertions, then verify the correct loader
and the complete same scoped population. Preserve exact identities and all inherited
kills. Record the [ledger](../../../measurements/108-entry-declarations.md) and update the
[single inventory](../../../measurements/mutation-hardening-inventory.csv).

Retain the preceding equivalence proof and observed survivor without exclusions or
kill credit. Leave unresolved cases visible. Fresh paired CI and full-reference runtime
calibration remain separate; this slice neither completes the package nor proves a speedup.
