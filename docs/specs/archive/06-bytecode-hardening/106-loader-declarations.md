<!-- Focused loader declaration metadata hardening under the approved loader/input work package. -->
# Loader declaration metadata

This continues the approved loader/input hardening package after
[Spec 105](105-loader-input-diagnostics.md). `CONTEXT.md` retains domain ownership.
This slice tests existing admission rules; it does not expand supported bytecode.

## Contract

Through the public `BytecodeProgramLoader.load` seam:

- Protocol roles `Model`, `Actor` and `Check` on fields or support-class methods
  are rejected with `DECLARATION`, identifying the misplaced role. Merely loading a
  support class through a fixture field must validate its declarations too.
- Protocol roles use CLASS retention. Forged runtime-visible roles are rejected
  with a CLASS-retention diagnostic even on their otherwise correct fixture class,
  actor method or check method. Unrelated runtime-visible annotations remain legal.
- An application `<clinit>` containing only `return` is admitted. Extra executable
  instructions and a single backward `goto` are rejected as `UNSUPPORTED` at their
  real initializer location. Target initializers are never executed on the host.
- An initializer missing its Code attribute is `MALFORMED`, with a useful diagnostic
  and no invented application bytecode position.

Use real compiled fixtures and the JDK Class-File API to forge metadata Java source
cannot express. Verify executable initializer fixtures as valid bytecode before
checking the narrower profile. Keep existing regression cases unchanged and add no
production seam, dependency or new fixture abstraction.

## Evidence and acceptance

Measure fresh merged main before adding the prospective tests to its eligible class
population. Preserve each original mutant identity, all configured operators and all
eligible covering tests. Demonstrate distinguishing assertions against actual compiled
semantic mutations, then verify the correct loader and the complete same scoped census.

Update the [shared inventory](../../../measurements/mutation-hardening-inventory.csv),
preserving prior dispositions and keeping unresolved cases visible. Require exact
unchanged identities and retained inherited kills. No timeout, threshold, exclusion,
operator, eligibility or harness-policy changes belong in this slice.

The [measurement ledger](../../../measurements/106-loader-declarations.md) owns actual
counts, failures and verification. Local feedback does not replace fresh paired CI.
The original full-reference runtime goal and calibration obligations remain open.
