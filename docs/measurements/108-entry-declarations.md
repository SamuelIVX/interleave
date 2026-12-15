<!-- Fresh entry-declaration census, distinguishing semantic mutation probes and conservative dispositions. -->
# Fixture and entry declarations

## Scope and toolchain

Baseline main is `38711a3e4250d7f927f52707b05225ceb52229a2` (merged PR171).
Work is isolated in `interleave-mutation-entry-declarations`; the dirty canonical checkout
is untouched. Six public-loader tests cover fixture/constructor requirements,
unsupported class kinds, dense actor limits, role conflicts and annotation element shapes.

The old Homebrew JDK26 Cellar path was no longer present. The
initial baseline stopped before Gradle because JAVA_HOME was invalid. The same
OpenJDK26.0.2.1 release was restored from the official archive after verifying its publisher
SHA-256, using a separate user-local installation. Shell defaults remain unchanged. Evidence
`toolchain-restoration.json` records source, checksum, path and version. Fresh compiled
production, existing test and harness maps are identical to the preceding candidate,
despite the restored installation. All local Gradle commands retain both one-worker flags.

## Distinguishing regressions

Prospective tests and a standalone JUnit runner initially lived outside the worktree,
keeping baseline source and eligible compiled test classes unchanged. Nine compiled
semantic mutations fail assertions: fixture flags, constructor public-bit masking,
application class-kind flags, actor upper bound, role-count addition, each role-list
size, and actor/check parameter diagnostics. Correct-loader controls pass all six methods.

The actor-bound case admits eight dense IDs and rejects nine dense IDs, independently
of the later density rule. Class-File API fixtures forge duplicate/mixed roles and element
shapes Java source cannot express. Diagnostic assertions distinguish the intended failure
from another rejection of the same malformed input. Explicit ALWAYS/FINAL timing metadata
is accepted; the test does not claim to exercise runtime observer scheduling.

A small fixture helper replaces the same method annotation attribute in three tests,
retaining all other compiler output. There is no production helper or new interface.
External mutation overlays preserve original compiled outputs; they are regression
probes, not PIT or CI acceptance. Raw `EntryMutation.java`, `EntryProbe.java`, `run-probes.py`,
`probe-results.json` and red/green logs remain in sibling `interleave-108-evidence`.

## Verification and inventory

Fresh baseline PIT completed with the same 1,052 identities and statuses as merged
PR171: 885 killed, 131 surviving and 36 uncovered, with zero timeout/error statuses.
Baseline source and compiled input maps remained unchanged throughout the run. The six
tests are integrated. `build javadoc` passed: 2,378 JUnit tests with zero failures/errors
and all 104 Python checks. All 345 production classes, 374 existing test classes and the
PIT harness match baseline hashes; the entry-declaration class is the sole added test
class. CodeRabbit 0.9.9 completed its three-file review with zero findings. The final
source and compiled maps match the frozen `candidate-inputs.json` snapshot after PIT.

The complete candidate has the same **1,052 identities: 896 killed, 124 surviving and
32 uncovered**, with zero timeout/error statuses. All 885 baseline kills remain killed.
Seven survivors and four uncovered mutations are now assertion-killed; all 11 observed
status changes are kills. No identity moved or disappeared. Newly covered diagnostic
construction paths account for the two additional kills beyond the nine targeted probes.

The shared inventory retains its original 209 outstanding identities: 53 are now killed
(42 prior plus 11 here), one is proven equivalent, and 155 remain unresolved. The equivalent
remains one of the 124 observed survivors, retained in PIT without exclusion or kill credit.
Its JDK predicate facts and public rejection controls were revalidated under the restored
JDK against original and boundary-mutated loaders; `equivalence-revalidation.json` records
that check and retains the [original proof](107-input-admission.md#identifier-advancement-equivalence).

Evidence includes `baseline-loader.xml`, `candidate-loader.xml`, `entry-status-changes.json`
and `inventory-comparison.json`. Baseline and candidate builds finished in 15m 51s and
14m 19s respectively; these are local status-feedback runs, not controlled performance
evidence or final calibration. Independent document and connected-code review found
no remaining issue. This completes the selected entry-declaration contracts, not the
broader loader/input package or full affected CI population.

Browser checks are skipped for this test-only change because producer/consumer behavior
is unchanged. Fresh paired CI
has not run. The full-reference 150-minute goal, existing 180-minute cap and final
calibration obligations remain unchanged; this is not a runtime optimization claim.
