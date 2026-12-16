<!-- Fresh paired mutation evidence for the bundled hierarchy/access admission contracts. -->
# Hierarchy and access admission

## Scope and distinguishing controls

Fresh baseline main is `876f5eb3b34f5d0e3ee5a7f6861d37f18d45b66d` (merged PR174).
Work is isolated in `interleave-mutation-hierarchy-access` beneath `~/Developer/repos/worktrees`;
the dirty canonical checkout is untouched. Twelve additional tests share the existing
`BytecodeLinkageSelectionTest` compiler helper and use the public loader. Existing
JVM differential and dispatch cases remain intact.

The bundle covers superclass cycles/kind/finality, final-method overriding and its
private/static/package exceptions, accessible direct supertypes, interface edge kinds,
sealed-interface permissions, reciprocal/same-package/nondelegating nests and field/method
visibility. Positive controls reject accidental overrestriction, while negative controls
assert the intended diagnostic rather than accepting any later verifier error. Member
failures retain the exact actor location (putfield at BCI11 or invokevirtual at BCI9);
metadata failures have no invented BCI.

Eighteen verified compiled semantic mutations fail the intended JUnit assertions.
Correct-loader controls pass all twelve methods. The four private/static non-overriding
class shapes also link in separate JVM controls without initialization or method execution.

Prospective sources, `HierarchyMutation.java`, `HierarchyProbe.java`, scripts and red/green
logs live outside the worktree in sibling `interleave-111-evidence`. Compiled-class overlays
are regression probes, not PIT acceptance evidence, and never replace repository outputs.

## Verification and inventory

The fresh `BytecodeLoader` + `BytecodeLoadException` baseline contains 1,052 identities:
914 killed, 114 surviving and 24 uncovered, with zero timeout/error statuses. It matches
the preceding candidate exactly, including complete production/test/harness compiled maps.
The baseline build completed in 14m 24s; this is local feedback, not calibration evidence.

Integrated `build javadoc` passed: 2,401 JUnit tests, zero failures/errors/skips, all
104 Python checks and strict Javadoc. Production and harness bytes match baseline;
only `BytecodeLinkageSelectionTest.class` changes. Candidate source and compiled input
maps are frozen in `candidate-inputs.json`. All configured operators and eligible tests
remain enabled, including the twelve new tests. Test inputs change; selection policy does not.
CodeRabbit 0.9.9 completed its three-file review with zero findings.

The complete candidate retains the same **1,052 identities: 949 killed,
83 surviving and 20 uncovered**, with zero timeout/error statuses.
All 914 baseline kills remain killed. 31 survivors and 4 uncovered mutations
are now killed; all 35 status changes are kills. No identity moved or disappeared.
The final source hash and all complete compiled input maps still match the frozen snapshot.

The inventory retains the original 209 outstanding identities: **106 killed,
one proven equivalent and 102 unresolved**. This adds 35 kills to the preceding
71. The equivalent remains an observed survivor, without exclusion or kill credit;
[Ledger107](107-input-admission.md#identifier-advancement-equivalence) and the unchanged
107/108 proof artifacts retain ownership of its proof.
These are counts for this original two-class cohort, not the full project or all nine
main-plan packages.

Evidence includes `baseline-loader.xml`, `candidate-loader.xml`, `hierarchy-status-changes.json`,
`inventory-comparison.json`, `input-and-report-comparison.json` and both frozen input maps
in sibling `interleave-111-evidence`. Candidate PIT completed in 11m 25s; local elapsed
times are not a controlled speed comparison. The independent document reader checked
scope, probe/PIT distinctions, final arithmetic, status changes and CSV dispositions
without finding a remaining inconsistency.

Production and harness changes are outside this test-only bundle. Keep all configured
operators and covering tests; retain the existing 150-minute full-reference goal and
180-minute cap. Local scoped feedback does not establish runtime improvement or complete
final calibration. Browser checks are inapplicable to this test-only change; fresh paired
CI remains outstanding at publication.
