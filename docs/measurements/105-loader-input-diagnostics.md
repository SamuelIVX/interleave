<!-- Fresh loader diagnostic census, distinguishing regressions and conservative mutant dispositions. -->
# Loader input diagnostics

## Scope and baseline

Baseline main: `1ac58df2048cc0f2e1dd958e2a43f17a65093a4c` (merged PR168).
Work is isolated in `interleave-mutation-loader-inputs`; the dirty canonical checkout
is untouched. This is the first diagnostic contract in the approved loader/input
hardening package, not a new loader optimization or completion of its historical 232 cases.

A fresh scoped run selected `BytecodeLoader` and `BytecodeLoadException`, retaining all
configured operators and eligible tests. Its completed 1,052 identities comprise 843
assertion kills, 151 survivors and 58 uncovered, with no timeout/error status. Coverage
analysis took 50s and mutation analysis 17m 7s at one worker. These are local feedback
counts, not the full affected population or an end-to-end speedup claim.

Raw evidence is retained in sibling `interleave-105-evidence`: `baseline-loader.log`,
`baseline-loader.xml`, `baseline-inputs.json` and the two selected baseline class files.
The input snapshot records clean main, 345 compiled production classes, test classes and
harness hashes. All local Gradle commands retain `--max-workers=1 -PpitestThreads=1`
and JDK26.0.2.1.

## Distinguishing regressions

The existing `BytecodeAdmissionTest.verifiesTypesAndMembersWithoutHostLinking` fixture
already reaches the JDK verifier-message call, but only checked the rejection category.
Removing `VerifyError.getMessage()` therefore survived. The strengthened public-loader
case now requires the real actor context in the explanation. Its neighboring linkage
case checks public category/location accessors and the actual
`BytecodeLocation("Fixture","actor","()V",2)`. The original missing-superclass case is
retained. Class-level malformed input retains a null structured location: textual verifier context
can identify a method without inventing a structured application location.

The new `missingClasspathKeepsItsDiagnosticContext` case requires the requested missing
path and category `IO`, with null location and no invented `at null` suffix. Removing
`IOException.getMessage()` previously survived too.

Before the correct-loader control, the verifier-message mutation failed the strengthened
assertion with `MALFORMED: null`; the correct implementation then passed. The I/O-message
mutation likewise failed its missing-path assertion. Separate compiled mutations for
category return, location return, nullable-location branch and location string conversion
all failed assertions; the complete correct-loader admission suite passed afterward.

External `ClassFile` mutation generation and a temporary Gradle runtime-classpath prefix
kept the original compiled production outputs intact. These probes are outside the
repository and are not used by PIT or CI. Their watchdog/process failures cannot count
as mutation kills. Evidence includes `red-*.log`, `green-*.log` and
`diagnostic-probe-results.json`. The final PIT comparison below independently confirms exact identities.

## Verification and dispositions

Integrated `build javadoc` passed: 2,363 JUnit tests with zero failures/errors and all
104 Python checks. Compiled hashes for all 345 production classes and the PIT harness
match the baseline. Independent document reader testing and CodeRabbit review completed.

The final scoped candidate run completed successfully in 17m 44s with the exact same
1,052 mutant identities: **850 killed, 146 surviving and 56 uncovered**, with zero
timeout/error statuses. All 843 inherited kills remain killed. Five previous survivors
and two uncovered accessor mutations are now assertion-killed; the additional loader
kill checks the real instruction bytecode index through `validateReference`.

The shared inventory records all 209 originally outstanding identities: seven killed
and 202 unresolved. No disappearance, equivalence or retired identity is counted as a
kill. `candidate-loader.xml`, `candidate-inputs.json`, `diagnostic-status-changes.json`
and `inventory-comparison.json` retain the complete local comparison. The final test
source and compiled input hashes match the candidate snapshot. Later slices must
refresh their own current population; this does not complete the loader/input package.
Fresh paired CI acceptance and full-reference calibration remain outstanding.

The Java source change is limited to admission regression tests and assertions. Browser producer and
consumer behavior is unchanged; browser/PIT timing or final full-reference calibration
is not inferred from the ordinary test suite. The existing 180-minute cap and 150-minute
full-reference goal remain unchanged.


CodeRabbit completed its first pass with one minor finding: check the entire requested
classpath rather than only its basename. The assertion now uses `missing.toString()`.
The in-progress comparison using the weaker assertion was stopped through the wrapper's
supervised cancellation path. Its log and any incomplete XML remain separately marked
unaccepted; they are not substituted for the final complete candidate population.

The complete-path assertion failed against the I/O-message mutation with `IO: null`.
Final integrated `build javadoc` passed after the correction; production and harness
remain byte-identical to baseline. The restarted final candidate run uses the corrected
test source, recorded in `candidate-inputs.json`. No new CodeRabbit invocation was used
for this single-assertion review correction under the selective-review policy.
