<!-- Fresh metadata-discovery census, diagnostic context and compiled semantic mutation controls. -->
# Metadata discovery and admission diagnostics

## Scope and distinguishing controls

Baseline main is `d12aa8de9669e919847f9b9fb9f9a64bc383a562` (merged PR173).
Work is isolated in `interleave-mutation-metadata-discovery`; the dirty canonical checkout
is untouched. Five new metadata tests and one admission-suite parser test exercise the
public loader. Existing regression cases remain intact.

Ten compiled semantic mutations fail assertions: the peeled-array primitive guard and
recursive component discovery, missing-method identity formatting and diagnostic construction,
catch-type presence and diagnostic construction, check-location construction, reachable
Code-presence validation, and parser-explanation extraction and diagnostic construction.
Correct-loader controls pass all six affected test methods.

Array fixtures admit primitive/trusted Object arrays and application component arrays
when metadata exists, then reject missing component bytes across one and two dimensions.
Constructor fixtures distinguish `()V` from `(I)V`. Class-File API fixtures forge a
non-Throwable catch table and remove the ordinary actor's Code attribute. The parser case
reuses the existing header-search helper, pointing this_class at its UTF8 name entry
instead of a Class entry. The valid original loads before its bytes are corrupted.

Assertions check the intended diagnostic categories and explanations, including the
exact synchronized-check location. They distinguish another rejection of
the same malformed input from the intended failure. No target program executes on the host.

Prospective source and standalone assertion runners initially lived outside the worktree,
preserving baseline eligible classes. External compiled-class overlays preserve production
outputs; these are regression probes, not PIT/CI acceptance. `MetadataMutation.java`,
`MetadataProbe.java`, `run-probes.py`, `probe-results.json`, prospective sources and red/green
logs remain in sibling `interleave-110-evidence`.

## Verification and inventory

Fresh baseline PIT completed with the same 1,052 identities and statuses as merged
PR173: 904 killed, 119 surviving and 29 uncovered, with zero timeout/error statuses.
Baseline source and compiled maps remained unchanged. The prospective sources are now
integrated. `build javadoc` passed with 2,389 JUnit tests, zero failures/errors and all
104 Python checks. All production/harness hashes match baseline. Only the existing
BytecodeAdmissionTest class changes, and BytecodeMetadataDiscoveryTest is the sole added
test class; every other inherited test class is unchanged. CodeRabbit 0.9.9 completed
its four-file review with zero findings. Both Java source hashes and all compiled maps
match the frozen `candidate-inputs.json` snapshot after PIT completion.

The complete candidate has the same **1,052 identities: 914 killed, 114 surviving and
24 uncovered**, with zero timeout/error statuses. All 904 baseline kills remain killed.
Five survivors and five uncovered mutations are now assertion-killed; all ten observed
status changes are kills. No identity moved or disappeared.

The inventory retains all 209 original outstanding identities: 71 are now killed
(61 prior plus ten here), one is proven equivalent, and 137 remain unresolved. The
equivalent remains one of the 114 observed survivors without exclusion or kill credit.
Evidence includes `baseline-loader.xml`, `candidate-loader.xml`, `metadata-status-changes.json`
and `inventory-comparison.json`. Both final Java source hashes and all compiled input
maps match the measured snapshot. Independent document and connected-code reviews found
no remaining issue.

Baseline and candidate builds finished in 14m 10s and 13m 42s respectively. These are
local status-feedback runs, not a controlled speed comparison or final calibration.
This completes the selected metadata contracts, not the broader loader/input package.

Clean baseline compiled maps match the preceding candidate's production, test and harness
classes. JDK26.0.2.1 uses the restored user-local installation; every local Gradle call
retains both one-worker flags.

Browser checks are skipped for this test-only change because producer/consumer behavior
is unchanged. Fresh paired CI has not run. Full-reference runtime/calibration remain
outstanding; the 150-minute goal and 180-minute cap are unchanged.
