<!-- Final original two-class loader-cohort witnesses and comparator reachability proof. -->
# Original loader cohort closeout

Continue the approved loader/input work after [Spec114](114-admission-invariants.md).
Keep `CONTEXT.md` vocabulary ownership and the agreed public loader boundary. Preserve
production behavior, existing tests, operators, covering tests, harness, thresholds
and timeouts. Use an isolated Developer worktree; leave the canonical checkout untouched.

## Contracts

Add two tests in `BytecodeLoaderCloseoutTest`:

- A malformed constructor body retains its verifier diagnostic. Constructor declarations
  do not override inherited constructor declarations, even with malformed FINAL flags;
  a spurious final-member linkage diagnostic must not preempt MALFORMED.
- Aggregate byte admission reads only enough to establish the cap. Use real class files,
  attributes and secure directory handles, with fault injection solely at external NIO
  reads. Distinguish faults beyond the decisive extra byte from genuine in-budget IO
  failures. Include an accepted exact-cap control. Derive literal byte sizes externally
  and cross-check actual manifest sizes; do not recompute expected caps in Java.

Document the two descriptor-getter removals separately from the earlier constant-return
proof. Establish unique Check origins/names and prove the extractor unreachable across
all comparison sites in the pinned TimSort and property-selected legacyMergeSort paths.
Bind the argument to exact production identities and JDK source/class hashes. Limited
passing controls cannot replace that supported-domain reasoning.

## Acceptance and limits

Measure fresh merged main before adding eligible compiled tests. Preserve the complete
same `BytecodeLoader` + `BytecodeLoadException` population and every inherited kill.
Require assertion failures against exact pinned-PIT mutations for both regressions,
then complete candidate PIT, integrated build/tests, strict Javadoc and applicable review.
Freeze all source/compiled inputs; preserve the 30 earlier equivalence owners and raw
observations. Update the [single inventory](../../../measurements/mutation-hardening-inventory.csv)
and [proof/measurement ledger](../../../measurements/115-loader-closeout.md).

Closing this original 209-row cohort does not close the plan's broader historical
loader/input allocation or the nine hardening groups. Fresh paired CI and final
full-reference/four-shard calibration remain separate. Claim no runtime improvement.
