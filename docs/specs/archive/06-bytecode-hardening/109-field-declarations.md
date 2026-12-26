<!-- Focused field declaration and visibility diagnostic hardening under the approved loader/input package. -->
# Field declarations and member diagnostics

Continue the approved loader/input package after [Spec 108](108-entry-declarations.md).
`CONTEXT.md` retains domain ownership. Use existing public loading, execution and evidence
interfaces, preserving production semantics and the full mutation policy.

## Contract

- A ConstantValue attribute on a non-static field does not initialize that instance
  field. A field without a constructor assignment retains zero in public execution
  evidence, consistent with an independent JVM control.
- Static String ConstantValue metadata is admitted for a String field. The same String
  tag on an Object field is `UNSUPPORTED`, with a useful constant-type diagnostic.
- Field identity includes its name and descriptor. Equal names with distinct descriptors
  are admitted; an exact name/descriptor duplicate is `MALFORMED` with a duplicate-field
  explanation before setup.
- A void field descriptor is `UNSUPPORTED` as an invalid computation type, without a
  raw host metadata exception or invented application location.
- A signature-only support class cannot claim the selected fixture's Model role.
  It is a `DECLARATION` failure even if no support-class method is executed.
- Conflicting visibility flags retain the affected fixture/member name in their
  `MALFORMED` diagnostic. Preserve all existing flag combinations and declaration cases.

Add five field tests and strengthen the existing visibility test. Observe initialized
state through `InterleaveRunner.runBytecode` and public trace evidence; do not inspect
private loader state. Reuse real compiler/Class-File API fixtures and the existing
visibility fixture helper. Share only the repeated field ConstantValue transformation.
Add no production seam, dependency, harness or selection-policy change.

## Evidence and acceptance

Measure fresh merged main before altering its eligible compiled test population.
Distinguish actual compiled semantic mutations, confirm correct-loader controls, and
repeat the same complete scoped population. Preserve exact identities, inherited kills,
the [single inventory](../../../measurements/mutation-hardening-inventory.csv) and the prior
equivalent survivor without exclusion or kill credit.

The [ledger](../../../measurements/109-field-declarations.md) owns actual counts and evidence.
Unresolved cases remain visible. Paired CI and full-reference runtime calibration are
separate obligations; this does not complete the broader package or prove a speedup.
