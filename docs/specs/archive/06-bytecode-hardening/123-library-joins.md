<!-- Public admission regressions and corrected library mutation accounting. -->
# Library joins and analysis progress

Continue [Spec 122](122-library-admission.md). Revisit the six open cases
and the equivalence claim for validate 90 in BytecodeLibraryAnalysis.
Keep the original census coordinates and raw PIT results in the
[inventory](../../../measurements/mutation-hardening-inventory.csv).

## Contracts

- Join arguments from successive calls to one target. A later builder can
  escape through the same field even if the earlier argument was null.
  Require a new fact for each repeated analysis pass under the existing
  mutation harness.
- Preserve current admission decisions for array stores with delayed
  incoming operands. Exercise the increment slot and both primitive and
  reference array descriptors at a common clone site.
- Admit an ordinary intrinsic without forcing unnecessary library analysis.
  Characterize the current check-root limitation when verified branches
  discard two slots with different operand counts. Verify the inputs on
  an independent JVM. Keep any change to accepted programs separate.

## Verification

Compare the complete scoped reports for merged main and the final test
class. Preserve all inherited kills, production classes, earlier tests,
operator selection and harness policy. Require isolated assertion failures
and public loader controls. Do not count timeouts. Record the corrected
disposition, traversal-order limitations and independent checks in the
[measurements](../../../measurements/123-library-joins.md). Run the integrated
build and strict Javadoc.
