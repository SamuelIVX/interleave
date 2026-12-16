<!-- Fresh paired census and public-loader reference/call admission evidence. -->
# Reference and call admission

## Scope and distinguishing controls

Baseline main is `01d5de7e94863ad15ced1e0672d41086b7b99320` (merged PR175).
Work is isolated in `interleave-mutation-reference-admission` under `~/Developer/repos/worktrees`;
the dirty canonical checkout is untouched. Sixteen tests extend `BytecodeLinkageSelectionTest`
through the public loader, reusing its compiler and method-flag helpers. Two small helpers
rewrite field flags and assert the intended reference rejection.

Forty variants cover missing fields, field staticness/final writes, allocation kind/profile,
symbolic class access, array/cast/clone leaf access, exact clone shape, Throwable callbacks,
unsupported platform calls, AutoCloseable implementations, owner kinds, missing methods,
invocation staticness/initializer names, special-target selection and descriptor discovery.
Accepted controls distinguish overrestriction. Negative controls check categories, diagnostic
explanations, complete target identities where relevant, and exact or explicitly absent BCIs.
No actor body executes on the host.

Prospective source, `ReferenceMutation.java`, `ReferenceProbe.java`, scripts and red/green
logs remain outside eligible baseline inputs in sibling `interleave-112-evidence`. Each
compiled semantic probe changes exactly one operation and passes Class-File API verification.
These distinguish regressions, not PIT acceptance.

## Verification and inventory

Fresh baseline PIT completed with 1,052 identities: 949 killed, 83 surviving and 20 uncovered,
with zero timeout/error statuses. It matches the PR175/Spec111 candidate exactly, including
complete production/test/harness compiled maps. Baseline source inputs remained unchanged.

Twenty-five verified compiled semantic mutations fail the intended JUnit assertions;
correct-loader controls pass all sixteen methods. Integrated `build javadoc` passed:
2,417 JUnit tests with zero failures/errors/skips, all 104 Python checks and strict Javadoc.
Production/harness bytes match baseline; only `BytecodeLinkageSelectionTest.class` changes.
The final source hash and all complete compiled maps still match frozen `candidate-inputs.json`.

The candidate retains the same **1,052 identities: 993 killed, 55 surviving and
4 uncovered**, with zero timeout/error statuses. All 949 baseline kills remain killed.
28 survivors and 16 uncovered mutations are now killed; all 44 status changes
are kills. No identity moved or disappeared.

The original 209-row inventory now contains **150 killed, one proven equivalent and
58 unresolved**: 44 additional kills beyond the preceding 106. The equivalent remains
an observed survivor, without exclusion or kill credit. [Ledger107](107-input-admission.md#identifier-advancement-equivalence)
and unchanged 107/108 proof artifacts retain proof ownership. These are counts for the
original two-class cohort, not full-project totals or all nine main-plan packages.

Evidence includes `baseline-loader.xml`, `candidate-loader.xml`, `reference-status-changes.json`,
`inventory-comparison.json`, `input-and-report-comparison.json`, both frozen input maps,
`probe-results.json` and red/green logs in sibling `interleave-112-evidence`.
Baseline and candidate PIT builds completed in 11m 18s and 9m 31s; these local
elapsed times are not a controlled speed comparison. CodeRabbit 0.9.9 completed its
three-file review with one minor finding about the draft's probe-total wording; it is
fixed. The document reader also requested the explicit PR175/Spec111 candidate label,
which is present. No code review finding remains; the Java source is unchanged after
the reviewed, measured freeze. An independent reader checked both XML reports, exact
identities, inherited kills, all CSV rows, summary arithmetic, frozen maps and the final
source hash without finding a remaining inconsistency.

Preserve every configured operator and eligible test, including additions. Production,
harness, floors and timeouts are unchanged. Browser checks are inapplicable to this test-only
scope. Fresh paired CI and full-reference/shard calibration remain outstanding. Local scoped
feedback is not runtime improvement; the 150-minute goal and 180-minute cap remain unchanged.
