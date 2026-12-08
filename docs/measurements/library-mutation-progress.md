<!-- PIT-only prerequisite for the new finite library checker loops; no production semantics change. -->
# Library mutation progress prerequisite

## Finding and rollout

[PR #152 run 46219080727](https://github.com/SamuelIVX/interleave/actions/runs/46219080727) has one primary
job failure and a dependent gate failure. Candidate affected PIT was cancelled at its 180-minute job
limit. The summary correctly rejected `ANALYSIS: cancelled`; its missing validated-artifact message
is secondary. Build, visualizer and default Mutation passed, and baseline affected PIT completed.
The full candidate never completed and supplies no completed, valid acceptance aggregate or mutation score.

Saved candidate artifact 15298528688 contains `run.log`, `resolved.json` and `expected.json`, but no
completed record/XML. The log records 26 abnormal `TIMED_OUT` exits and one `MEMORY_ERROR`: 25 timeouts
in BytecodeLibraryAnalysis, then one timeout and one memory failure in BytecodeBuilders payload loops.
It was still processing mutations at 06:32:31 UTC, shortly before cancellation at 06:32:43. These are
non-kills, not assertion-backed detections. Extending the job timeout alone cannot make them valid.

This change starts from main `7f62da2b86fc236f5489f6449a9c9ab99a3aeab0` in isolated
`interleave-library-mutation-progress`, branch `fix/library-mutation-progress`. PR #152 stays at `903addb`;
its tracked files and the original dirty checkout remain untouched. The existing Spec 102 rule requires
the harness correction to merge into main first, then a fresh baseline/candidate pair under the same
harness. This prerequisite changes that protocol: an old/new-harness pair is intentionally incompatible
and cannot establish acceptance for this PR or #152. No comparator or CI gate is relaxed to hide it.

The 180-minute job limit, one affected minion/job, four-job concurrency, full acceptance mode, broad
covering tests, mutation operators and status policy remain unchanged. Whether the corrected complete
candidate fits the job budget must be established by fresh CI, not an extrapolated local duration.

## Independent progress arguments

`LibraryWorkBudget` is attached only by the existing test agent. It selects the host checker classes
BytecodeLibraryAnalysis and BytecodeBuilders, never a model class. Generated assertions use JDK
operations and owned checker fields; they have no runtime dependency on agent helpers. Production
code, target instruction fuel, cutoffs, identities, replay, observers and library packaging are unchanged.

### Whole-program fixed point

Each mutable summary is a finite monotone map/set over allocation-site/root-context origins. Rank is
the total of map/set entries and origin memberships: input work entries, their argument slots/origins,
return/field/element entries and their origins, escaped origins, and writer/clone entries and set
memberships. Widths are fixed by verified computational types; they are not a growing dimension.
Ranks use long counters, widening collection sizes before addition.

An unmodified pass setting `changed=true` has added at least one such fact. The agent independently
reads the rank after `changed=false` starts a pass and asserts strict growth whenever the original
convergence read requests another pass. A removed write or corrupted equality may leave the flag true
without adding facts; that produces a plain AssertionError instead of repeated fixed-point work.
The assertion does not trust a mutable reported iteration count or impose an arbitrary pass ceiling.

### Intramethod frame queues

Before merge, the assertion reads the actual stored frame for `states[bci]`. An absent frame has
rank −1; otherwise its rank counts local/stack slots and each immutable origin membership. Every normal
enqueue either installs a new frame or strictly grows that BCI's joined facts. An assertion immediately
before each enqueue enforces that condition independently of `grew` and original map/equality calls.
Several pending entries for one BCI remain valid when distinct merges each added facts. This checks
enqueue progress rather than forbidding repeated processing of the same already-grown frame.

### Builder payloads

For selected maximum UTF-16 length L, a successful body writes two scalar fields, at most L new
capacity units and at most L result units: at most 2 + 2L payload writes. Early faults/cutoffs and
length/toString operations write fewer. An invocation-local counter checks each original
NavigableMap.put before mutation. Reversed indices/conditions cannot grow the map indefinitely or
consume the minion heap. This is a logical payload bound, not elapsed-time detection.

## Binding and verification

The transformer validates exact class/method/static signatures and summary field types. It requires
the two pass-flag stores/one convergence read, two CFG enqueue sites and four builder payload-write
sites. Initial binding drift fails visibly; a PIT redefinition may omit one original enqueue or payload
call. No new fields/methods are added, so JVM redefinition preserves schema. Unrelated classes return
unchanged. Assertions remain test-only and do not create new production bounds or frozen actors.

Trusted synthetic host-checker fixtures test every fact family growing independently, valid duplicate
pending entries, and identical finite results with/without instrumentation. Removed summary writes,
corrupt equality, reversed builder indices and reversed zero-capacity conditions must produce the exact
logical assertion. Child watchdog expiry and abnormal exits are test failures, never accepted detections.
The initial outer-loop regression failed by watchdog before the new transformer; all six current
harness tests pass. Binding tests distinguish unexpected initial shape from one allowed removed call.

An external init script tests the unchanged PR #152 classes under this agent without editing that branch.
It must place the new harness classes first on the runtime classpath: merely changing `-javaagent`
allows an older SelectorBudgetAgent on the test classpath to shadow the new entry point. That first
PIT diagnostic was stopped and is not completion evidence. A later binding check also exposed and
corrected the fixture's Map versus real NavigableMap distinction. Corrected real-library preservation
checks pass. The completed real-definition mutation diagnostic is recorded below. These cross-worktree
diagnostics are not fresh paired acceptance records.

Raw evidence is in sibling `interleave-97B-evidence`: `ci-timeout-candidate`,
`ci-timeout-mutants.json`, `harness-main-baseline.log`, `harness-baseline-main-classes.json`,
`harness-library-red.log`, `harness-library-complete.log`, `harness-real-library-preservation.log` and
`harness-real-library-pit-corrected.log`. Fresh baseline build/Javadoc passed 2,194 Java tests in 1m 21s;
its Java count comes from logged PASSED events, not a preserved baseline XML copy.

No whole-project mutation total, inherited-kill preservation, new calibration, sharded acceptance,
performance reduction or resident-memory measurement is claimed. Full paired CI remains pending.

## Completed focused diagnostic

The corrected run on unchanged PR #152 production/test sources completed in 4m 25s. It used the
new harness first on the runtime classpath, one PIT minion and the unchanged covering-test and
operator selections. Across `BytecodeLibraryAnalysis*` and `BytecodeBuilders`: **616 mutations,
520 KILLED, 80 SURVIVED, 16 NO_COVERAGE, zero TIMED_OUT/MEMORY_ERROR/RUN_ERROR**. This is a scoped
diagnostic, not a full acceptance score. Survived and uncovered mutants remain non-kills; this
prerequisite does not claim to resolve the library feature's complete mutation obligations.

By class, analysis has 358 killed / 72 survived / 14 uncovered; builders has 156 / 8 / 2;
Analysis.Frame has five killed and Analysis.Value one killed. Matching the 27 saved abnormal
CI mutation identities by class, method descriptor, instruction index and operator finds every
one KILLED in this diagnostic. This is supporting cross-environment evidence, not an identical-run
paired comparison or proof that all possible nontermination mutants are caught. It validates actual
real-library mutants in addition to the synthetic mutant-shape regression tests.

Archived XML: `harness-real-library-mutations.xml`; summaries:
`harness-real-library-pit-summary.json` and `harness-old-abnormal-comparison.json`.
Private-member harness Javadoc passes all doclint groups with warnings as errors.
Final integrated build and strict Javadoc pass in 1m 15s: **2,200 Java tests, zero failures,
errors or skips**. All 320 production class files are byte-for-byte identical to the fresh main
baseline; the library JAR contains no mutation-harness classes. The integrated summary is
`harness-integrated-summary.json`; build log is `harness-final-build.log`.

Ordinary connected-code review and a fresh documentation reader pass found no remaining issue;
reader findings clarified pending versus diagnostic evidence. Actual CodeRabbit CLI review completed
on all six changed files with two findings (`harness-coderabbit.ndjson`):

- **Minor, preservation contents:** fixed the trusted child fixture to verify final origins `{0,1,2}`
  for each summary family and scalar/unit payload contents for both builder capacities. These run
  with and without the agent, retaining the completion-marker assertion.
- **Major, conditional builder allowance concern:** inspected the real execute body. Default capacity
  16 is charged only when it fits L; `capacity > maxStringLength` returns a cutoff before any payload
  write. Nonempty result length is also preflighted. Thus capacity writes and copied units each stay
  within L; the existing `2 + 2L` bound covers initialization. No bound change or synthetic-only
  production claim is justified. The real-library preservation tests and completed mutation run
  validate the actual definition. This concern needs no code change.

The follow-up changes only fixture assertions and evidence wording. Integrated verification is
passes again in 1m 14s (2,200 Java tests; zero failures, errors or skips), recorded in
`harness-final-review-build.log`; no additional CLI review or mutation run is needed for that narrow
feedback patch.
Full fresh paired CI and inherited-kill acceptance remain pending.


## Stable-pass convergence prerequisite for PR159

This follow-up starts from main `0dda70874b3654ecd3f6da4c0bd33fb1cf7599eb` in isolated
`interleave-library-convergence-protocol`. The earlier sections retain the original PR152 evidence;
their counts and rollout status are historical. This correction carries only the PIT-only transformer
and its trusted synthetic regression fixtures from PR159 commit294b629, plus this record and the
Spec102 dependency note. It introduces no production/library/CLI changes.

### Cause and preserved failed evidence

PR159 run47581655190 candidate shard1 recorded BytecodeLibraryAnalysis.validate
NEGATE_CONDITIONALS index163/block48 (original line72) as TIMED_OUT. The original transformer checked
rank growth only when reading `changed == true`; a negated final branch can instead repeat a stable
pass with a false flag. The host checker then loops without reaching the logical assertion.

Commit294b629 corrected that assertion on the feature branch. Run47730342581 consequently stopped
before affected PIT execution with `Baseline/candidate protocols differ`; its aggregate gate then
correctly rejected failed preparation. The saved records differ only in five compiled LibraryWorkBudget
harness classes. Candidate-only local diagnostics do not satisfy that paired gate. Both failed runs
remain failures; no detection credit is given to timeouts or watchdog expiry.

### Correction and rollout boundary

Capture the independent monotone rank at the existing false-flag pass entry. At convergence, follow
the actual original or PIT-mutated conditional branch: only a taken backedge must show strict rank
growth before repeating the original target. This preserves both branch decisions and finite original
outcomes, catches a stable false-flag backedge, and keeps the existing binding checks and JVM schema.

The trusted synthetic fixture adds a stable profile that performs no new summary work. Its finite
control executes with and without the agent. Negating its actual convergence branch must produce
exactly `Library analysis made no monotone progress`. The child watchdog reaps an accidental loop;
watchdog expiry is a failed test, never a killed mutant. Existing fact-family, frame and builder cases
remain intact. Current-main production class hashes are captured before applying the correction.

This prerequisite intentionally changes analysis protocol. Its automatic paired old/new-harness
comparison is expected to fail closed; it is a separately reviewed prerequisite, not a claimed green
paired acceptance. Sam controls its publication to main. After merge, refresh PR159 against that main,
verify identical resolved protocols, and perform fresh full-reference/shard calibration under the new
protocol before relying on sharded acceptance. Neither full mode nor a rerun makes incompatible
protocols comparable. No workflow, test selector, operator, timeout, floor or comparator is changed.

### Verification record

Fresh current-main `classes` compilation passed in4s and captured343 production class hashes.
The stable-pass regression failed against that original main harness in18s because its15-second child
watchdog expired; this is failed red evidence, not detection credit. After the correction, the full
build and strict production/private-harness Javadoc pass in1m28s:2,317 Java tests, zero failures,
errors or skips, and all56 Python checks pass. All343 production class hashes remain identical to
the fresh baseline. The production library JAR excludes mutation-harness classes; the separate
mutation-harness JAR remains the intended test-only artifact.

Fresh method-scoped PIT on `BytecodeLibraryAnalysis.validate` passed in1m33s using this branch's
main-based test inputs and corrected harness:33 mutations,31 KILLED,2 SURVIVED, zero NO_COVERAGE,
TIMED_OUT, MEMORY_ERROR or RUN_ERROR. The exact NEGATE_CONDITIONALS index163/block48 is KILLED by
`BytecodeIntrinsicBudgetTest.builderGrowthAndStringLengthCutoffsAreAtomic`. Survivors remain
NON_VOID_METHOD_CALLS index196 and VOID_METHOD_CALLS index90; no equivalence waiver or whole-project
score is claimed. The temporary external init script selects only this method; every configured
operator and eligible covering test remains selected. This scoped result is not paired acceptance.
Previous PR159 results remain supporting historical evidence, not this branch's acceptance.

Actual CodeRabbit CLI0.8.1 reviewed all five changed files and completed with zero findings. Connected
source/fixture review found no remaining issue. Subsequent edits only record completed verification;
no repeat CLI or heavy check is needed for those ledger additions. Diff/local Markdown-link and
secret checks pass. Browser/JPF checks were not repeated because this prerequisite changes neither
consumer nor comparison-harness code.

Raw red/build/mutation/review logs, production hashes and scoped XML are preserved outside Git in
`interleave-101-evidence/convergence-prerequisite`. Fresh calibration and complete paired acceptance
remain unperformed and required after the owner-reviewed protocol prerequisite reaches main.
