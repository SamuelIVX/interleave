<!-- Fresh input admission census, assertion probes and a conservative Unicode boundary proof. -->
# Loader input admission

## Scope and probes

Baseline main is `e34f06c1889a736c119953aa6a43bc3f4a80e97c` (merged PR170).
Work is isolated in `interleave-mutation-input-headers`; the dirty canonical checkout
is untouched. Five prospective public-loader tests cover lexical bounds, root/provider
capabilities, unknown platform names, referenced names and major-version bytes.

The prospective tests and standalone JUnit runner initially lived outside the worktree
until the fresh baseline completed. Nine separately compiled semantic mutations fail assertions:
the two inclusive name boundaries, non-directory-root and insecure-provider diagnostics,
the `java`/`jdk` prefix guards, referenced-name validation, major-byte shift and unsigned
major-byte extraction. Correct-loader controls pass all five test methods afterward.
The normal Java17 fixture is accepted before its header is corrupted.

External Class-File API overlays preserve original compiled production outputs and
baseline compiled test eligibility. These probes are not PIT or CI acceptance. Raw
`InputMutation.java`, `InputProbe.java`, `run-probes.py`, `probe-results.json` and red/green
logs are retained in sibling `interleave-107-evidence`. All local Gradle calls retain
both one-worker flags and JDK26.0.2.1.

## Identifier-advancement equivalence

Identity: `BytecodeLoader.internal(Ljava/lang/String;)Ljava/lang/String;`,
`ConditionalsBoundaryMutator`, ordered indexes `[98]`, blocks `[24]`.
The original identity remains anchored to inventory revision `1ac58df`.

The mutation changes `cp > 0xffff ? 2 : 1` to the inclusive boundary. The comparisons
can differ only when `cp == 0xffff`. At either identifier position, the preceding guard
rejects that code point: JDK26 reports both `Character.isJavaIdentifierStart(0xffff)`
and `Character.isJavaIdentifierPart(0xffff)` false. Therefore the advancement expression
is unreachable for the only distinguishing value. For every other code point, both
versions advance identically. Splitting, bounds, rejection order, diagnostics and returned
names remain unchanged for all inputs. This is a control-flow proof, not an inference
from a surviving test suite.

`equivalence-proof.json` binds the argument to the exact identity, compiled loader hash
and checked JDK facts. `IdentifierProof.java` confirms public rejection at both the first
and later identifier positions for original and boundary-mutated compiled loaders.
Those controls support the argument; they do not replace it. Both fresh censuses
confirm `SURVIVED` as the PIT status. The inventory records a separate `equivalent`
disposition, not a kill or exclusion. Revisit the proof if the identifier guard or code-point policy changes.

## Verification and inventory

Fresh baseline PIT completed with exactly the merged PR170 identities and statuses:
1,052 mutants, 876 killed, 138 surviving and 38 uncovered; zero timeout/error statuses.
Clean source and all compiled input maps remained unchanged during baseline measurement.
Integrated `build javadoc` passed: 2,372 JUnit tests with zero failures/errors and all
104 Python checks. All 345 production classes, existing test classes and the PIT harness
match baseline hashes; the input-admission test is the sole added compiled test class.
CodeRabbit completed its three-file review with zero findings. The final test source
and compiled input maps match the frozen `candidate-inputs.json` snapshot after PIT.

The candidate has the exact same **1,052 identities: 885 killed, 131 surviving and
36 uncovered**, with zero timeout/error statuses. All 876 baseline kills remain killed.
Seven survivors and two uncovered mutations are now assertion-killed; all nine observed
status changes are kills. No identity moved or disappeared.

The shared inventory preserves its original 209 outstanding identities: 42 are now
killed (33 prior plus nine here), one is proven equivalent, and 166 remain unresolved.
The equivalent identity is among the 131 observed survivors; it remains in PIT and is
not subtracted from the report or counted as killed. Evidence includes `baseline-loader.xml`,
`candidate-loader.xml`, `input-status-changes.json` and `inventory-comparison.json`.

Baseline and candidate builds finished in 17m 31s and 16m 20s respectively. These are
local status-feedback runs, not controlled performance evidence or final calibration.
Document reader testing and sequential connected-code review found no remaining issue.
This completes the selected input-admission contracts, not the full loader/input package.
The scope is the same loader/exception population as the preceding slices. Browser checks
are skipped for this test-only change because producer/consumer behavior is unchanged.
Fresh paired CI and full-reference runtime/calibration remain outstanding. The full-reference
goal remains 150 minutes, beneath the unchanged 180-minute cap.
