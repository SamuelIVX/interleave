<!-- Fresh field declaration census, public evidence checks and distinguishing mutation probes. -->
# Field declarations and member diagnostics

## Scope and controls

Baseline main is `c14dda5a778cc3709cd04feddfea201d491588e3` (merged PR172).
Work is isolated in `interleave-mutation-field-declarations`; the dirty canonical checkout
is untouched. Five new field tests and one strengthened visibility test exercise the
public loader; the instance ConstantValue case observes state through the public runner
and trace evidence. All original visibility flag combinations/declarations are retained.

The instance field's default zero is independently cross-checked on a real JVM using
the same forged non-static ConstantValue attribute. `independent-jvm-constant.log` records
zero; `FieldConstantOracle.java` retains the independent control. The committed test
uses the literal expectation, not a production-derived calculation or repeated JVM fork.
Its check and public field snapshot both distinguish an incorrect initial value of seven.

Seven compiled semantic mutations fail assertions: instance/static flag masking,
unsupported constant-type diagnostic construction, duplicate-field diagnostic construction,
void-type diagnostic construction, support-class role placement allowance, field-name
context and method-name context. Correct-loader controls pass all six affected test
methods. The malformed diagnostic mutations leak raw exceptions; the visibility mutations
lose the fixture/member name; the initialization mutation creates a real check violation.

Class-File API fixtures admit two same-name fields with distinct descriptors, reject an
exact duplicate, admit a static String constant, reject an Object constant mismatch and
a void field, and reject Model roles on signature-only support classes. A small helper
shares the ConstantValue metadata transformation. The existing visibility helper is reused.
No production code or new public interface is added.

Prospective test sources and standalone assertion runners initially lived outside the
worktree, preserving baseline source and eligible compiled tests. External class overlays
leave production outputs unchanged and are regression probes, not PIT/CI acceptance.
`FieldMutation.java`, `FieldProbe.java`, `run-probes.py`, `probe-results.json`, the prospective
sources and red/green logs remain in sibling `interleave-109-evidence`.

## Verification and inventory

Fresh baseline PIT completed with the same 1,052 identities and statuses as merged
PR172: 896 killed, 124 surviving and 32 uncovered, with zero timeout/error statuses.
Baseline source and compiled maps remained unchanged. The prospective sources are now
integrated. `build javadoc` passed with 2,383 JUnit tests, zero failures/errors, and all
104 Python checks. All production/harness hashes match baseline. Only the existing
BytecodeAdmissionTest class changes, and BytecodeFieldDeclarationTest is the sole added
test class; every other inherited test class is unchanged. CodeRabbit 0.9.9 completed
its four-file review with zero findings. Both Java source hashes and all compiled maps
match the frozen `candidate-inputs.json` snapshot after PIT completion.

The complete candidate has the exact same **1,052 identities: 904 killed, 119 surviving
and 29 uncovered**, with zero timeout/error statuses. All 896 baseline kills remain killed.
Five survivors and three uncovered mutations are now assertion-killed; all eight observed
status changes are kills. The additional kill beyond the seven targeted probes removes
the void-descriptor comparison in `fieldType`, changing the required rejection behavior.
No identity moved or disappeared.

The inventory retains all 209 original outstanding identities: 61 are now killed
(53 prior plus eight here), one is proven equivalent, and 147 remain unresolved. The
equivalent remains one of the 119 observed survivors, without exclusion or kill credit.
Evidence includes `baseline-loader.xml`, `candidate-loader.xml`, `field-status-changes.json`
and `inventory-comparison.json`. Both Java source hashes and all compiled maps match the
candidate snapshot. Independent document and connected-code reviews found no remaining issue.

The baseline build finished in 14m 38s; the candidate build reports 1h 46m 33s. Sam
confirmed the laptop was closed during the candidate run, consistent with recorded
sleep/wake events in `host-power-events.txt`. The completed run is retained and used as
mutation evidence; its elapsed time is preserved with that pause noted, with no rerun
or substitution. No controlled speed comparison or full-reference calibration is claimed.
This completes the selected field/member contracts, not the broader loader/input package.

JDK26.0.2.1 uses the restored user-local installation recorded in Spec108. All local Gradle
commands retain both one-worker flags. Fresh baseline compiled maps match the preceding
candidate's 345 production classes, existing tests and PIT harness exactly.

Browser checks are skipped for this test-only change because producer/consumer behavior
is unchanged. Fresh paired CI has not run. Full-reference runtime/calibration
remain outstanding; the 150-minute goal and existing 180-minute cap are unchanged.
