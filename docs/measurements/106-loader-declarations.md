<!-- Fresh loader declaration metadata census, distinguishing assertion probes and conservative dispositions. -->
# Loader declaration metadata

## Scope

Baseline main is `77f3333a2ad3c870f799ffc384450757c0607002` (merged PR169).
Work is isolated in `interleave-mutation-artifact-inputs`; the dirty canonical checkout
is untouched. This is another focused slice of the approved loader/input package.
The shared inventory's original identities remain anchored to its first measured
revision; this slice refreshes their statuses against current main.

Existing exact byte and class-count boundary tests already exercise the artifact caps.
The selected gap is declaration metadata: field/support-method roles, CLASS retention
and nonexecuting initializer admission through `BytecodeProgramLoader.load`.

## Distinguishing probes

Prospective tests and a standalone JUnit assertion runner initially lived outside the
worktree, keeping baseline source and compiled test eligibility unchanged. External
Class-File API mutations overlay the loader at runtime without altering its compiled
production outputs. These probes are regression evidence, not PIT acceptance.

Five compiled semantic mutations produce assertion failures:

- Removing field annotation-placement validation admits a forged `Model` field.
- Removing support-method placement validation admits a forged `Model` helper method.
- Removing runtime-role matching replaces the CLASS-retention diagnostic with the
  generic missing-Model diagnostic; the diagnostic assertion fails.
- Negating the initializer opcode condition incorrectly rejects the legal empty initializer.
- Removing the missing-Code condition leaks `NoSuchElementException` instead of the
  loader's `MALFORMED` diagnostic.

Correct-loader controls pass all four prospective test methods. The placement cases
exercise all three roles, and include legal unrelated `Deprecated` annotations.
The retention cases cover the fixture, actor and check owners. Initializer fixtures
cover an empty return, `nop; return`, a one-instruction loop and missing Code.
The three initializer bodies pass the JDK Class-File verifier before admission; the
missing-Code fixture deliberately violates the class-file contract. Class files and
initializer instructions are inspected; application initializers are never executed.

Raw evidence is retained in sibling `interleave-106-evidence`: `DeclarationMutation.java`,
`DeclarationProbe.java`, prospective test source, `red-*.log` and `green-*.log`.
The input snapshot records clean main, 345 production classes, baseline test classes
and harness hashes. Local Gradle retains both one-worker flags and JDK26.0.2.1.

## Verification and dispositions

Fresh baseline PIT completed with 1,052 identities: 850 killed, 146 surviving and
56 uncovered, with zero timeout/error statuses. Its complete identity/status map equals
the merged PR169 candidate report. Baseline source and all compiled input hashes were
unchanged throughout the run. The four tests are now integrated into the worktree.
Integrated `build javadoc` passed: 2,367 JUnit tests with zero failures/errors and all
104 Python checks. All 345 compiled production classes and the PIT harness match the
baseline. Document reader testing passed after clarity corrections. CodeRabbit completed
its three-file review with zero findings. Every existing compiled test class is unchanged;
the declaration test is the sole added test class. The final source and compiled input
maps match the frozen `candidate-inputs.json` snapshot after PIT completion.

The complete candidate census has the same **1,052 identities: 876 killed, 138 surviving
and 38 uncovered**, with zero timeout/error statuses. All 850 baseline kills remain killed.
Eight survivors and 18 uncovered mutations are now assertion-killed. All 26 changes are
kills; there are no moved, retired or equivalent dispositions. They cover field/support-
method placement, runtime-retention matching, and initializer shape/diagnostics.

The shared inventory retains its 209 original outstanding identities: 33 are now killed
(seven from the prior slice plus 26 here), and 176 remain unresolved. Evidence includes
`baseline-loader.xml`, `candidate-loader.xml`, `declaration-status-changes.json` and
`inventory-comparison.json`. This completes the selected declaration contract, not the
loader/input package or the full affected CI population.

The baseline build finished in 17m 50s. The candidate reports 1h 1m 22s, including host
sleep/wake interruptions confirmed by `host-power-events.txt` and large gaps in PIT log
timestamps. This is status feedback, not a controlled runtime comparison or speedup
claim. The interrupted wall clock is retained rather than rerun for a favorable time;
all identities completed normally and all compiled input hashes remain unchanged.

No production or harness change is included. Browser checks are skipped for this
test-only change: producer/consumer behavior is unchanged. Fresh paired remote CI and
full-reference runtime/calibration remain outstanding. The 150-minute goal and existing
180-minute cap are unchanged.
