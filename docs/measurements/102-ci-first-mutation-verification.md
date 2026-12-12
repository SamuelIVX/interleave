<!-- Spec102 implementation and final CI evidence; full mode remains active pending reviewed adoption. -->
# 102 — CI-first mutation verification

## Status and baseline

The implementation starts from freshly verified remote main
`555517730eb1877de57c2d9d1de740e591d6272c` (merged specification PR #144). It lives in isolated
`interleave-ci-first-mutation`, branch `feat/ci-first-mutation`. The original dirty checkout and
unfinished Spec 97 worktree remain untouched. No interpreter, search, storage or consumer production
Java source changes in this bundle.

PR #145 merged as `e3a9afeea7b4898acd77545af61e43e3be6dd8ea`. Local tooling/configuration
checks and final remote paired acceptance pass. The [final calibration audit](102-final-calibration-audit.md)
records both exact successful trials, complete counts, manual bootstrap/constant dispositions,
observed timing imbalance and limitations. Earlier failed calibration remains historical evidence.
Acceptance still uses full mode; sharding and prospective baseline-policy adoption await Sam's review.
No memory saving or delivered PR speedup is claimed.

## Delivery and gate ownership

- `tools/mutation.py` owns the supported local/controller interface. `mutation_evidence.py` owns the
  shared XML identity and conservative method-comparison implementation; the historical 94C command
  imports it rather than retaining a competing parser.
- `mutation-inputs.init.gradle` exports resolved task options and classpaths from either revision.
  The common controller does not overlay candidate build scripts or production/test sources onto
  the baseline. Build/Javadoc/tests/default PIT run once per revision, not per shard.
- Existing Build, visualizer and default mutation gates remain. The Build workflow exports exact
  candidate build/default evidence; the reusable affected workflow validates that reuse or reruns
  missing/incompatible checks, retaining rejected diagnostics separately.
- Automatic analysis uses the immutable PR base and merge candidate, recording the head/repository
  separately. Manual dispatch uses main's controller and same-repository reachable/ancestral SHAs.
- The affected population is the Spec 102 frozen bytecode/consumer set; default state/CBS remains a
  distinct population. All eligible tests and mutation operators remain available.
- Main's pre-merge gate uses full affected acceptance. This PR uses sharded acceptance: four fresh
  baseline and four fresh candidate affected assignments, with max four concurrent jobs and one
  minion per affected job. Build/Javadoc/tests/default PIT remain fresh once per revision.
  Routine PRs use `calibrate: false`; explicit manual calibration forces full references and two
  four-shard trials. A failed or missing requested trial cannot disappear into reference success.

## Test evidence and regression intent

The initial publication passed31 Python tests; PR145 feedback expands this to38 passing tests, using actual files, private Git repositories,
fixture subprocesses and independently compiled javac/javap cases. It does not mock the checker or
claim to run PIT. Tests cover:

- Semantic identities/statuses, duplicates, truncation, missing coordinates and forbidden declarations.
  A red regression demonstrated that UTF-16 declarations bypassed a byte-pattern guard. The parser
  now accepts the pinned UTF-8 format and rejects alternative/NUL encodings before declaration checks.
- Duplicate JSON keys, nonfinite numbers, nonobject manifests and unsupported record versions.
- Operand-only pool normalization preserving `"#12"` versus `"#34"`, real added-method inventories,
  changed `synchronized` declarations and conservative unmatched bootstrap/NaN data. The latter two
  cases were observed red before correction. Javap text alone cannot prove raw NaN payload equality.
- Real immutable Git merge relationships, documentation-only decisions and manual ancestry rejection.
- Full input consistency, completed engine totals/process status, baseline check ownership, candidate
  reuse identity, raw-count aggregation and lost matched kills. Test edits invalidate the complete
  candidate population; a stale other-class kill cannot fill it.
- Complete/disjoint partitions, explicit empty jobs, full versus sharded identities, missing trials
  and mismatching calibration. Synthetic counts are fixtures, not Interleave measurement results.
- An actual local wrapper process with a fixture executable: both serialization flags, the shared
  worktree lock, selector injection rejection and cancellation/child cleanup, including a detached
  daemon ignoring TERM after its launcher exits. The fixture never runs PIT. The wrapper observes
  descendant identities across process groups and retains a live-process marker on cleanup failure.
  Direct expert Gradle launches are outside the cooperating wrapper's lock contract.
- Artifact-copy failure after a fixture Gradle exit0 leaves `complete:false`, even with copied XML.
  A skipped Javadoc task cannot establish full checks. Effective feature changes, ordered classpaths,
  coordinator JDK mismatches and changed logical runtime-JAR payloads invalidate provenance.
- Independently compiled moved line tables and trailing-space Strings remain unresolved rather than
  producing false inherited-kill matches. Raw same-revision calibration identities remain unchanged.

Shard-vector expectation uses OpenSSL's independent SHA-256 of `example.A`:
`031c99d5aa6360412786a42186f5220a0107d7bb6e7d2a0fc3aea47608aed740`.
The first eight bytes end in hexadecimal41; their unsigned value modulo4 is literal1. Nested names
use the same family. Aggregate expectations are literal two affected kills and one separate default
row in the bounded file fixture, not percentages averaged across populations.

## Local execution and reproduction

Python 3.10+, Git and JDK26 are required. Ordinary Gradle `check` includes Python tool tests, with
JDK26 selected for their independent compiler fixtures. Local Gradle commands always include both
required serialization flags.

```sh
python3 -B -m unittest discover -s tools -p 'test_*.py'
python3 -B tools/mutation.py local --classes dev.samhb.interleave.bytecode.BytecodeFrame
./gradlew --max-workers=1 -PpitestThreads=1 build javadoc
```

The wrapper's local command launches a real scoped PIT run; do not run that command just to test the
wrapper. The unit suite uses its bounded fixture executable instead. `ci-run` is restricted to
GitHub Actions to prevent accidentally starting unrestricted remote-style work on the Mac.

Two meaningful exporter checks compiled/resolved inputs without executing PIT. The first attempt
used the shell's JDK27 launcher, which the Groovy init parser rejected with class-file major71.
Selecting the required JDK26 launcher fixed it. The resolved exporter then passed, including actual
mutable paths, PIT classpath directories, plugin/engine jar digests, broad tests and disabled history.
This is configuration compatibility evidence, not mutation or performance evidence.

Raw local evidence lives in sibling `interleave-102-evidence`: `metadata-smoke*`, `metadata-final*`,
verification logs and saved CodeRabbit output. Actionlint1.7.12 was downloaded from its official
release and verified against published archive SHA256
`aba9ced2dee8d27fecca3dc7feb1a7f9a52caefa1eb46f3271ea66b6e0e6953f` before use. Both workflow files
pass its syntax/expression checks. No project dependency or review configuration was changed.

Integrated build and strict Javadoc passed. The first integrated execution ran all2171 Java tests
with zero failures/errors/skips (55seconds). The review-fix run passed31 Python tests and reused
unchanged Java/Javadoc outputs, completing in6seconds. Actionlint passes both workflow files.
No local PIT ran. The actual Gradle-to-Python pre-PIT guard passed an exporter-only invocation.

The short Gradle `help` process trace observed a single-use daemon leaving the launcher's process
group. It is process-lifecycle evidence, not mutation performance evidence. A declared NO-SOURCE
directory exposed a real exporter failure during review-fix validation; ordered classpath export now
retains its empty directory role instead of attempting to digest it as a JAR.

## CodeRabbit review dispositions

The first CLI attempt failed with a closed WebSocket (exit1, no completed review); doctor then passed
9/9 checks. After Sam explicitly requested a new run, CodeRabbit0.8.1 completed the15-file review:
13 findings, comprising11 major and2 minor. Raw output: `coderabbit-implementation.ndjson` in the
external evidence directory. This is completed review evidence, not a clean-review claim.

| Finding | Disposition |
|---|---|
| Manual workflow dispatch from a feature ref | Valid; reject before controller checkout and in revision selection; summary checks dependencies before checkout. |
| Manual sharding before calibration | Already prevented; workflow hardcodes full mode and exposes no mode selector. Diagnostic CLI sharding cannot activate workflow acceptance. |
| Rename escaping watched paths | Valid; use `git diff --no-renames`; real Git fixture enables rename detection and moves a watched file out of the tree. |
| Gradle success before artifact completion | Valid; independent completion commit after all artifact/provenance checks; failed-copy regression. |
| Effective PIT features absent | Valid; export and compare ordered configured plus additional features. |
| Debug-sensitive raw mutation indexes | Valid; separate body normalization from coordinate proof; changed class bytes remain unresolved. |
| Lossy javap String rendering | Valid; preserve available literal whitespace and require exact class bytes for automated coordinate matching. |
| Partially written fixture arguments | Valid minor; atomically rename the complete fixture JSON. |
| Launcher exits before descendants | Valid; supervise observed descendant identities across groups, clean on exit/cancellation, retain orphan marker. |
| Requested tasks versus executed checks | Valid; record observed outcomes and reject skipped/no-source/missing/failed checks. |
| Coordinator JDK versus minion JDK | Valid; probe and require JDK26 for both actual executables. |
| Classpath order lost | Valid; preserve ordered files/directories and bind directory contents, including empty declared paths. |
| Unresolved normalization reasons | Valid minor; explicit unresolved bootstrap/constant, coordinate and inventory reasons. |

Independent review also found generated agent/release JARs were not bound through the ordinary test
classpath. Their actual logical ZIP entries are now fingerprinted, rejecting duplicate entries and
ignoring only ZIP timestamps/order.
The bounded final CLI follow-up was invoked on the corrected15-file set, but the session ended
before a completion event. Its saved output stops at reviewing heartbeats; the process/session no
longer exists. This is an interrupted attempt, not a second completed or clean review. No duplicate
was launched on resumption. The completed first review supplies required CLI evidence; all valid
findings above received local regression/configuration verification. Final tool tests pass31/31.
The actual pre-PIT CLI also rejects changed effective features and reordered otherwise identical
classpath entries (exit1, mismatched protocol/inputs), without invoking PIT.

Final source AST checks,80 relative documentation links and `git diff --check` pass. Context validation
has zero errors and one pre-existing unrelated portability warning. Applicable review evidence is
recorded through agent-setup. Independent review used sequential passes; no additional agents were
spawned for implementation or review. Browser and local mutation reruns were omitted because no Java
or viewer source changed, and complete mutation evidence was then pending CI; see the final audit above.

## PR145 feedback correction

Reviewed all9 current inline threads and the1 outside-diff review-body comment against the actual
callers, default ratchet and [PIT Gradle plugin1.19.0 implementation](https://github.com/szpak/gradle-pitest-plugin/blob/release/1.19.0/src/main/groovy/info/solidsoft/gradle/pitest/PitestTask.groovy).
All10 are valid. No unrelated worktree or production Java source changed.

| Review finding | Correction and evidence |
|---|---|
| Do not fail the94C diagnostic on unproved mutant matches | Shared comparison defaults to unverified protocol; historical invocation stays valid and reports unresolved obligations. Only CI's verified caller enables raw matching. A real legacy CLI fixture accepts unverified differences and leaves raw reports unchanged. |
| Reject repeated scalar fields in PIT rows | Require exactly one class/method/descriptor/mutator element; otherwise-valid one-row engine totals cannot rescue duplicate method identities. Regression observed red before correction. |
| Distinguish constructors from methods with the same name | Identify constructor declarations without a return type. Independently compiled `A()` and `void A()` retain separate entries, including a zero-mutant added method. Regression observed red. |
| Validate the effective PIT test selector | Nonempty `overriddenTargetTests` precedes configured tests. Real exporter cases verify broad/empty fallback and narrowed override; Python rejects the narrowed selection before PIT. |
| Bind the effective coordinator JVM arguments | Export ordered nonempty `mainProcessJvmArgs`, falling back to JavaExec arguments. Real exporter cases verify both branches and protocol rejection of changed arguments. |
| Require evidence that the full default ratchet passed | Require its explicit full-scope `RESULT: PASS`; exact default target globs plus a scoped log fail. Existing equivalent statuses still receive no assertion-backed credit. Regression observed red. |
| Protect the Gradle launch before accepting cancellation | Install TERM/INT handlers before Popen; handlers set a flag without unwinding launch or initial ownership recording. A paused external-process snapshot reproduced exit-15, then verifies exit130, child cleanup and an empty lock. Ordinary successful launch also passes. |
| Use valid inputs in the order regression test | Begin with a valid passing full-input pair, reverse only the same features or classpath entries, and assert the specific protocol/input mismatch. |
| Calibration test passes on a row-count error | Keep the changed one-row report's generated count at1, then assert the exact trial-equality failure. |
| Include the required arguments in controller examples (outside diff) | Document both successful build-preflight records and output arguments. Existing real plan/validate roundtrip exercises those arguments. |

One integrated local invocation passed build/strict Javadoc and all38 tool tests in11seconds; unchanged
Java tests/Javadoc were up-to-date, not represented as a newly executed2171-test run. The exporter
integration checks invoked only metadata actions under the real plugin; no PIT task ran. Narrowed
selection and both coordinator-argument variants fail their corresponding metadata/provenance guards.
Raw results: `pr145-fixes-integrated.log`, `pr145-*.json` and
`pr145-config-and-regression-validation.json` in the external evidence directory.

Three bounded fault injections into disposable copies of the Python tools confirm the strengthened
tests detect omitted feature comparison, omitted input comparison and omitted calibration-status
equality. These are tool-test checks, not PIT results or fresh mutation acceptance. Full remote
mutation/calibration evidence was pending at that feedback checkpoint; the final audit above records
the subsequent successful run. Full mode and all existing gates remain in force.

The targeted actual CodeRabbit0.8.1 feedback review completed all7 changed files with1 major finding:
coordinator extra arguments alone omit Gradle-managed JVM settings. This was valid. The exporter now
uses the public [JavaForkOptions API](https://docs.gradle.org/current/javadoc/org/gradle/process/JavaForkOptions.html)
to copy PIT fork options into a disabled, nonexecuted scratch task, apply the plugin's main/fallback
selection there and capture `allJvmArgs`. It does not mutate the real PIT task or launch a coordinator.

A real managed-heap regression failed before correction (`pr145-managed-red.log`). After correction,
all38 tool tests and build/Javadoc passed; a metadata-fixture assertion incorrectly expected Gradle
to remove an earlier managed heap argument when an explicit extra heap argument followed. The actual
API retains both in order. Correcting that fixture expectation made the final exporter-only check
pass, preserving the complete vector and verifying that the real PIT task's heap setting is unchanged.
Managed heap/property changes now produce a protocol mismatch while identical effective settings
pass. Main/fallback selection is also exercised with managed settings present. Evidence:
`pr145-managed-final.log`, `pr145-managed-export-final.log` and
`pr145-managed-provenance-validation.json`. No second CLI loop was needed for this localized
configuration correction; the completed review's finding and its verification are recorded explicitly.

## Integration after prerequisite PR #146

Sam merged [PR #146](https://github.com/SamuelIVX/interleave/pull/146) into main as
`b12c888190c098170971993d7b0ca98f4832945f`. The Spec 102 branch incorporates that main revision
without changing its harness or child-JVM probes. The single spec conflict retained both the local
implementation evidence and the failed first-run evidence; no executable conflict required resolution.

The [prerequisite record](bytecode-mutation-progress.md) preserves the failed old-profile calibration
and timing-sensitive inherited kill, including raw counts and the preservation argument. These are
not acceptance under the corrected profile. This integration required fresh complete baseline/candidate
checks with identical corrected harness bytes. Its push requested normal paired full acceptance
and two calibration trials. They subsequently passed as recorded in the final audit;
full mode remains active pending reviewed adoption.

Integration verification: the single final build/Javadoc check passed in58seconds, with2176 Java
tests (zero failures/errors/skips),38 Python tests and strict private harness doclint; public Javadoc
was up-to-date. The initial sandbox launch failed before build startup because Gradle could not open
its file-lock socket; the permitted host run passed. Evidence: external
`interleave-102-evidence/pr145-post146-integrated.log`. The earlier actual CodeRabbit reviews remain
recorded above and in the prerequisite record. This integration adds no new executable
logic; the mechanical merge and evidence update receive ordinary review, without another CLI run.
No local PIT or browser rerun is used, and no CI watcher follows publication.

## Remote acceptance and calibration

Historical bootstrap publication required fresh full baseline/candidate build/Javadoc/tests/default
PIT and full affected reports, plus two candidate shard trials; the successful corrected calibration
is recorded below. Routine acceptance for this PR instead requires fresh build/Javadoc/tests/default
PIT on both revisions and four complete affected shards per revision, without calibration trials.
Logs, resolved protocol, compiled class snapshots and input fingerprints are uploaded even on failure;
uploading is not success. Collection rejects missing/failed jobs, wrong revisions/controllers, inconsistent inputs,
changed protocol, duplicate identities and raw/engine-total disagreement.

The default population retains the existing ratchet, including its adjudicated equivalent allow-list.
Only KILLED earns assertion-backed credit. The new affected population accepts only KILLED, SURVIVED
and NO_COVERAGE. Whole-class replacement is allowed for acceptance only under identical full inputs;
focused test-edit follow-ups are diagnostic until the complete revised population runs.

Comparison preserves proved matched unchanged-method kills. Candidate-only/removed/changed/unproven methods,
including zero-mutant cases, remain in the comparison and require human dispositions here and in the
PR. Bootstrap/constant-dynamic behavior or NaN payloads unresolved by javap remain unmatched. A green
automated comparison alone does not close those obligations.

The comparison adapter retains declaration modifiers and does not globally erase `#digits` inside
resolved constants. Historical 94C invocation and derived output field names remain available, with
added-method reporting. Its mixed-input reconstruction remains explicitly historical/diagnostic and
cannot feed the new acceptance aggregate. Raw historical reports/statuses are unchanged.

The written coordinate argument is deliberately narrow: identical defining class bytes and an
identical PIT protocol preserve ClassReader input, ASM node order, mutation generators and raw
coordinates. A normalized executable body alone proves none of that node ordering. Changed class
bytes therefore cannot establish an automated lost/preserved kill; they produce a visible human
obligation. The automated comparator leaves bootstrap/NaN behavior unresolved even for identical
class bytes; the final audit records the independent human disposition for this specific pair. The comparison
includes reported mutant methods omitted from a disassembly inventory so omissions cannot hide kills.

CI records elapsed seconds per execution and retains coverage/timing logs. `peakRssBytes` is explicitly
null: the collector does not measure simultaneous process-tree resident memory. A heap cap is not
that measurement. After CI, record actual counts, matched kills, unmatched dispositions, calibration
identity/status equality, raw run links, elapsed/aggregate runner time, coverage cost, shard imbalance
and unavailable resource metrics. No invented savings or percentage target is used.

Enable sharded acceptance only after Sam reviews all calibration evidence: change the reviewed
workflow plan mode to `sharded` and disable repeated bootstrap calibration. Until then `full` remains
the gate. A mismatch keeps full mode and visible failure; later fallback requires its own fresh
successful full run and explicit reason. The new baseline-timing policy is not retroactive: Spec 97's
original deviation remains recorded, and prospective adoption awaits Sam's review.

After publishing this draft implementation PR, report its link and stop. Sam supplies CI/review/merge
results. No CI watcher, Spec 97 resumption or later milestone starts automatically.


## LPT adoption and failure diagnostics — reviewed proposal

Sam selected a separate CI PR using the existing four-shard implementation. Main and the calibration
inputs were freshly verified at `c59bf2b61df9fd10c19910b62785506d1f9d084b`; #152 remains a separate
feature branch. Work is isolated in `interleave-ci-shard-adoption`, branch `fix/ci-shard-adoption`.
No production Java, test eligibility, operators, timeout limits, heap settings or PIT harness changed.

[Calibration run 46478776294](https://github.com/SamuelIVX/interleave/actions/runs/46478776294) was
dispatched once from main with identical pinned base/candidate and `calibrate=true`. The existing
workflow requests two full acceptance assignments and two independent four-shard candidate trials,
limited to four analysis jobs concurrently and one minion/job. No watcher or favorable retry is used.
At local checkpoint 8f9febd its outcome had not been inspected or reported by Sam; no equality,
speedup, resource result or adoption approval was claimed. The finished failed run is recorded below. Keep both workflow defaults and the full-only planner guard unchanged
until the fresh calibration and Sam's review satisfy Spec 102. Do not publish an adoption PR early.

The implementation prepares explicit workflow mode selection and calibration-to-full resolution;
the existing CLI default remains full. The intended reviewed default is sharded: four baseline and
four candidate assignments with max-parallel four, while full build/Javadoc/tests/default PIT remain
once per revision. The current code remains full. Fresh main calibration does not accept #152.

### Failure and evidence preservation

The old summary failed its first dependency guard, skipped downloads/validation, then attempted to
upload nonexistent `validated/` and `reports/plan.json`. The `punycode` deprecation warning was unrelated.
The replacement captures context before network actions, collects available evidence, records
validation/comparison outcomes, uploads diagnostics and only then enforces a verdict. A cancelled
analysis stays a failed gate and is the primary reason; missing validation files are not mislabeled
as the execution cause. A failed diagnostic or validated-evidence upload also leaves the job failing.
A documentation-only skip requires successful preparation and an explicit false selection.

Preparation artifacts live under `reports/prepared`; analysis artifacts retain their own names under
`reports/analysis`. Before aggregation, each expected artifact must exist with exactly one matching
execution record. Separate directories prevent collisions from silently erasing duplicates. Existing
revision/input/protocol, assignment, XML/status/engine-total and inherited-kill validation remains.
Nonempty affected records must report one effective minion. Planned empty assignments check their
real checkout/controller identities and clean tracked inputs; they produce no XML or invented runtime
measurements. All selected classes remain assigned exactly once before report rows are considered;
classes with no eligible mutants are distinct from empty class assignments.

### Local evidence and remaining gates

Evidence lives in sibling `interleave-ci-shard-evidence`. Regression runs `summary-red.log`,
`artifact-red.log`, `empty-red.log` and `threads-red.log` establish missing behavior before its fix.
Their green counterparts pass. The initial full suite exposed two old synthetic records without
thread counts; those fixtures now supply the real-policy literal one, retaining their original
malformed-report/count checks. Sandbox denial of `ps` also prevented lifecycle fixtures from running;
the host run resolves that environment limitation rather than weakening the tests.

The corrected complete Python suite passes 54 tests in 8.775s (`tooling-green.log`). A subsequent
regression executes the actual YAML bootstrap script under a cancelled-analysis context and passes
(`summary-workflow-green.log`). The final integrated tooling suite passes 56 tests in 8.432s (`tooling-final.log`); a later six-test
summary run also covers Java-setup failure reporting (`summary-final.log`). Fresh-reader review found
and corrected the stale routine-calibration sentence in gate ownership; it verified that explicit
sharded requests still fail the planner guard. Ordinary source review and actual CodeRabbit CLI review are complete. The CLI reviewed all seven
changed files with zero findings (`coderabbit.ndjson`). A subsequent minor wording correction labels
the pre-upload result as a validation decision and announces gate success only during final
enforcement; phase failures explicitly distinguish artifact downloads from analysis execution.
No second CLI invocation is needed for those display-only corrections. The complete post-review
Python suite passes all 56 tests in 8.317s (`tooling-reviewed.log`), and actionlint remains clean.
Official actionlint 1.7.12 was downloaded outside the repository, checked against its published
SHA256 and passes the affected workflow. No local full PIT or redundant Gradle run is invoked.

Remaining gates: resolve the failed-baseline blocker recorded below, fresh successful calibration
and Sam's review, then the guarded default/admission change,
its applicable final verification and PR publication.
Full fresh CI acceptance is still required for the CI PR and subsequently for #152 after integration.
No fixture compilation/oracle caching, sharded acceptance, baseline verdict reuse or historical
completion rewrite is claimed at this checkpoint.


### Finished run 46478776294: failed baseline, no adoption

Sam supplied the completed-run failure. Inspection confirms preparation, the candidate full reference
and all eight shard trials succeeded. Baseline full acceptance failed after 9,604.790 seconds (about
2h 40m), below the unchanged 180-minute job cap. This is a per-mutant timeout, not job cancellation.
Its XML has 5,933 KILLED, 781 SURVIVED, 603 NO_COVERAGE and one TIMED_OUT; the worker record correctly
has exit=1 and complete=false. These are diagnostic counts, not an accepted baseline aggregate.
The affected gate rejected failed dependencies, then its old upload step produced the secondary
missing-validated-artifact error. This run used main's old summary, not this unpublished patch.

The failing identity is BytecodeExplorer.lambda$visit$0, descriptor ([B[B)Z, FALSE_RETURNS implementation
BooleanFalseReturnValsMutator, instruction index6/block1 (source line224 diagnostic). It changes exact
bucket equality to false. Baseline minion logs show exactDfsFindsBothIncrementOutcomes first in the
selected covering-test order and an abnormal timeout about five seconds after mutation installation.
The successful runs kill the same identity with hashCollisionsStillCompareCompletePayloads or
exactDfsFindsBothIncrementOutcomes. This establishes status variability; it does not prove a general
compiler/cache/runner cause or justify extending PIT's timeout.

The successful candidate reference contains 7,318 identities: 5,934 KILLED, 781 SURVIVED and 603
NO_COVERAGE. Both independent shard unions contain precisely those identities and statuses, with zero
differences. Their completed-record/XML totals, copied class hashes and revision/input/protocol
provenance were checked. Baseline diagnostic XML differs from that reference only on the timed-out
identity. It is never converted to KILLED or substituted with candidate evidence.

| Assignment | Execution seconds |
|---|---:|
| Candidate full reference | 9225.609 |
| Trial1 shard0 / shard1 / shard2 / shard3 | 1366.475 / 2870.508 / 2143.208 / 1544.459 |
| Trial2 shard0 / shard1 / shard2 / shard3 | 1751.606 / 3276.157 / 2522.506 / 2186.284 |

Times in the table are worker-record execution durations. The 12 jobs' summed start-to-completion
duration is 38,165 seconds (about 10h 36m), while first-job start to final-job completion spans
11,447 seconds (3h 10m 47s). These are observed job durations, not GitHub billing figures or CPU
seconds; neither measures peak RSS. Trial execution sums are 7,924.650 and 9,736.553 seconds,
showing why reduced longest-assignment time alone must not be called reduced runner consumption.
Raw records/XML/logs and the manifest are archived outside the repository in interleave-ci-shard-evidence
under calibration-failed-baseline, calibration-candidate and calibration-prepared; the diagnostic
comparison is calibration-diagnostic-comparison.json. Original run evidence remains linked above.
No job was rerun and no favorable trial was selected.

**Adoption remains blocked.** Keep the full-only planner guard and workflow defaults. The next
investigation is an early assertion-backed detection of broken exact deduplication before large
integration exploration, preserving existing integration tests and all timeout/budget policies.
No such Java/harness correction has been implemented in this CI worktree. Any corrective test or
protocol change requires fresh complete calibration; this failed run remains part of the record.


### Successful corrected calibration 46558862949 and adoption proposal

[Run 46558862949](https://github.com/SamuelIVX/interleave/actions/runs/46558862949) completed all
12 jobs successfully after PR154 merged. Base, candidate and controller are identically pinned to
9443125d3a47b50c0010554a8cd2025ed521d179; no test inputs from the failed run are reused. Both fresh
full affected populations contain 7,318 identical semantic mutant identities/statuses: 5,934 KILLED,
781 SURVIVED and 603 NO_COVERAGE, with no non-assertion errors. Both four-shard candidate trial
unions equal that full reference exactly. Default checks and full build/strict Javadoc/tests pass
on both revisions. Downloaded records were independently revalidated locally with validate_plan,
including provenance, assignment, complete XML, engine totals and both exact calibration comparisons.

| Fresh execution | Recorded elapsed seconds |
|---|---:|
| Baseline full affected | 8239.769 |
| Candidate full affected | 7375.488 |
| Trial1 shard0 / shard1 / shard2 / shard3 | 1443.451 / 3890.097 / 2373.232 / 1466.337 |
| Trial2 shard0 / shard1 / shard2 / shard3 | 1490.578 / 3864.435 / 2737.069 / 1521.235 |
| Baseline build / default PIT | 159.407 / 663.603 |
| Candidate build / default PIT | 172.424 / 580.835 |

Conditions: ubuntu-latest runners, Eclipse Adoptium Java 26.0.2.1+1, one affected PIT minion per
assignment, max-parallel four and unchanged 180-minute job limits. Shards take about 24–65 minutes;
byte-size LPT balances compiled bytes rather than test execution cost, so shard1 still dominates.
These are assignment elapsed times, not billing or isolated mutation-engine times. Peak RSS is
unavailable (null); heap caps are not RSS measurements. PIT logs report initial coverage in 128s
for baseline full and 88s for candidate full; trial1 shards report 114/149/113/97s and trial2 report
123/151/159/123s. This repeated coverage work remains included in each fresh assignment rather than
cached. Across all twelve jobs, summed job elapsed time is 36,220s versus a 10,866s job span
(including preparation and final gate), not billing or peak concurrency measurements. No general
speedup or fixed future runtime is promised.
The full calibration workflow also includes both references and two trials; its duration is not the
routine eight-assignment acceptance duration.

Raw evidence is archived outside the repository in interleave-ci-shard-evidence/calibration-success;
calibration-success-summary.json records the independently validated counts and execution times.
The failed run46478776294 above remains failed, with no timeout credited as a kill. These fresh
results resolve its calibration blocker; they do not accept the unmerged97B implementation (#152).

This PR proposes adoption on merge after Sam reviews the evidence: remove the temporary full-only
planner guard and default both workflow entry points to sharded. The direct CLI remains full by
default; explicit full workflow fallback remains available, and calibration forces full references.
Four disjoint fresh baseline plus four candidate assignments replace routine full affected jobs.
Build/Javadoc/tests/default PIT remain fresh once per revision. No baseline verdict caching, test
pruning, operator reduction, mutation-score policy change, timeout increase or CI watcher is added.
Earlier statements above describe their historical checkpoints; this section supersedes only their
pending calibration/admission status.

The final tooling suite passes 56 tests in 7.990s, including the new complete-pair admission test,
empty assignment validation, cancellation/missing evidence and collision cases. The first sandboxed
suite attempt was invalid for process tests because ps was denied; the new admission test also
failed against the old guard as intended. A corrected host run exposed a test expectation that
incorrectly included the separate default population; the literal now names only affected classes.
The final host suite is green. Official checksum-verified actionlint1.7.12 passes the changed workflow.
No Java production/build configuration changes are present; no redundant Gradle or local full PIT
run is needed for this Python/workflow-only follow-up. The new collector also validates the downloaded real calibration artifacts. A fresh-reader review
found one stale spec sentence asking for a repeat of the already-completed correction/calibration;
it now identifies PR154/run46558862949 as satisfying that prerequisite. Actual final CodeRabbit CLI review completed on all eight changed files with zero findings
(adoption-coderabbit.ndjson). Ordinary source review, local Markdown links and secret scanning also
pass. Fresh paired CI acceptance for this adoption PR remains pending.

## Bounded fixture compilation reuse after cancelled calibration

Status: local implementation and scoped measurement; complete remote acceptance and successful
full-reference calibration remain required. This work starts from merged main16c39c6 in isolated
interleave-calibration-reference-runtime. It also carries deferred PR159 comment4847871639:
the Spec101 ledger now labels its earlier calibration paragraph historical dispatch status.

### Actual cancelled work

Calibration47980590442's eight shard jobs passed, but both full references exceeded the unchanged
180-minute cap and produced no complete reference report. Preserved logs show105s/116s coverage
collection followed by mutation execution until cancellation. Completed per-mutation timers give:

| Partial full reference | Executed mutants | Recorded processing | Killed processing | Survivor processing |
|---|---:|---:|---:|---:|
| Baseline |7,915|9,163.656s|1,870.7s|7,293.0s|
| Candidate |8,876|8,666.003s|1,650.5s|7,015.5s|

These are incomplete populations and mutation timers, not whole-job duration. Timers include class
replacement. Other wall time cannot be attributed speculatively. Survivors consume about80% of the
recorded work because all covering assertions must run. The largest measured baseline class was
BytecodeLoader:992 completed mutants /2,673.1s. No timeout, operator, test eligibility, mutation floor
or diagnostic verbosity was changed.

A temporary count-only constructor probe found4,721 fixture compiler calls for633 distinct
(source, release, debug) inputs in one mutation JVM:4,088 repeats. Its coverage JVM was separate.
That instrumentation is removed and is not the clean timing baseline or proof of a global speedup.

### Owned bytes and fresh execution

Test-only BytecodeFixtureCompiler sits behind the unchanged BytecodeFixtures.compile interface.
One shared owner serves that test classloader, bound to its current JDK and immutable annotation/
library classpath. Exact keys contain source, release and debug selection. Successful output is
copied to private byte arrays, then written as fresh caller-owned files. Source files are still
written. No hard links, model states, checks, JVM-oracle executions, PIT outcomes/history or
cross-process baseline results are cached. Independent oracle compilation and execution are unchanged.

Only empty writable native outputs use templates. Populated, linked, non-native and unwritable
outputs use the original compiler path. Failures are never retained. Defaults bound each owner to
1,024 templates and16MiB of source/name UTF-16 plus byte-array payload; this is not total JVM heap.
Full caches and oversized entries still compile normally without retention or input rejection.
Entries are not evicted. Host compilation, cache access and materialization serialize per owner.

Small owned limits permit entry/byte-bound tests without large stress fixtures or global resets.
Checks cover nested-output corruption, equality to separate real compilation, source/release17/21/26/
debug separation, immutable classpath ownership through inlined constants, populated outputs,
compiler failures, non-native paths, bounded fallback and concurrent callers. No public library
interface, CLI option or dependency is added.

### Scoped measurement and limits

Clean main and the initial prototype used the same external init script selecting BytecodeLocation's
constructor and BytecodeLoader.internal, retaining every configured operator and broad covering-test
eligibility. BytecodeLoader's private no-op constructor contributes no mutant. Conditions:
Darwin arm64, JDK26.0.2.1, one PIT minion and both local Gradle limits. The command was:

~~~sh
./gradlew --max-workers=1 -PpitestThreads=1 \
  -I /private/tmp/interleave-calibration-sample.gradle pitest \
  -PpitestTargetOverride=dev.samhb.interleave.bytecode.BytecodeLoader,dev.samhb.interleave.bytecode.BytecodeLocation
~~~

The init script excludes every other method name in those classes, generated from compiled_methods
in tools/mutation_evidence.py. Its exact contents and new XML reports are preserved with raw evidence.
Each run starts fresh mutation JVMs; no PIT history is restored.

| Stage | Gradle wall time | Recorded mutation processing | Identities/statuses |
|---|---:|---:|---|
| Clean uncached main |5m07s|181.8s|41:31 KILLED /9 SURVIVED /1 NO_COVERAGE|
| Initial cache prototype |4m04s|133.2s|Same41 identities and every status unchanged|
| Final owned module |4m02s|131.255s|Same41 identities and every status unchanged|

This is one sequential local pair, not a confidence interval, remote prediction or full-reference
completion. OS/JIT variability is uncontrolled beyond these conditions. The final owned module passed the same identity/status comparison; its input provenance is below. There is no percentage target or promise that the full reference fits
the cap. Raw logs, timing summaries, probe evidence, XML and the init script are outside Git in
sibling interleave-101-evidence/calibration47980590442.

Production, the PIT agent and workflow/controller code are unchanged. Changed test inputs require
fresh complete paired acceptance; the cancelled calibration remains incomplete. After this
prerequisite merges, new full references and both shard trials must use the same immutable revision
and protocol. No calibration dispatch or watcher is started by this patch.


### Final verification and review

The final input is main16c39c6 plus the three test-source files in this patch. Their exact SHA256
values are recorded here and in the external sample-final-inputs.json; documentation changes do not
alter these compiled test inputs:

| Test source | SHA256 |
|---|---|
|BytecodeFixtures.java|270df39799fc0d8f8062cc7d7e0f8818f9cd9ba5c490a80f201056bfa98e6ae6|
|BytecodeFixtureCompiler.java|2a8b073a070f9e771b184bab7ea5e72cb14cfa4db4bb7660792d991f2a8b0493|
|BytecodeFixtureCacheTest.java|2d4eb085f43c51d974b14f483c3569f9f15234e8a61b5edf00780ebf27d776f7|

Final integrated build/strict Javadoc passes in1m17s:2,338 Java tests with zero failures/errors/skips,
and66 Python checks actually rerun/passed. Javadoc tasks were UP-TO-DATE. The later change to the
fixture facade only removed an unused import and clarified classloader ownership; the final PIT run
compiled those exact sources. All41 raw mutation identities (including complete index/block lists)
and statuses match the clean baseline. The1 uncovered mutant remains a non-kill; no error/timeout
status earns credit. This is scoped preservation evidence, not a whole-project mutation score.

CodeRabbit CLI0.8.1 completed review of all six files with one minor ledger finding: distinguish the
final module's evidence from its prototype. The final row, source hashes and this checkpoint address
it. Only measurement/review documentation changed afterward; a second CLI loop is unnecessary.
Ordinary connected-code review, diff/local-link validation and secret checks apply before publication.
Production and the mutation agent remain unchanged; library artifacts exclude the test compiler.
Browser and JPF runs are skipped because their code/semantics are unchanged. Fresh complete paired
CI and full-reference calibration are pending, with the existing cap and acceptance rules intact.


## F02 — bounded oracle compilation reuse

Baseline main: a58aba28fd896ac53649049c0b150550709d5b2e, after PR161. The preceding
[calibration investigation](102-calibration-pipeline-research.md) records why both full references
in run48355964366 exceeded180minutes. Those failed references remain incomplete. This patch changes
only test compilation/support and this evidence/specification; production, agent, workflow, eligible
tests/operators, timeouts and the one-minion affected policy are unchanged.

### Ownership and regressions

BytecodeOracleCompiler binds fixed JDK/options/immutable roots and stores exact source plus sorted
relative target names and full byte equality in a normal HashMap. Byte arrays are privately owned;
record equality explicitly compares contents. It retains all successful diagnostic-free emitted files
and writes fresh files only into eligible empty native outputs. Diagnostics stream without an
unbounded buffer; warnings/errors, unsupported inputs, processor-discoverable/transitive roots and
bounds retain real compilation. Defaults:1024templates,16MiB logical source/key/name/output payload,
256visited entries per tree including directories. JVM/container overhead is excluded. Process launch
and waiting remain outside the compiler lock. Every successful call still launches its independent
JVM; no answer, execution state, PIT history or cross-process artifact is cached.

The initial real-compiler regression failed with2compilations instead of1. It passes with reuse.
Twelve contract cases cover exact keys/collisions, changed same-path/same-timestamp constant bytes,
changed member rejection, fresh execution/static state, auxiliary/non-Oracle-prefix outputs, caller
corruption, diagnostics, populated/symlink/non-native fallback, bounds, roots and concurrent callers.
No regression/oracle/generator case is removed. BytecodeFixtureCompiler is unchanged.

### Real workload eligibility

The opt-in driver executes the existing generated arithmetic,17/21/26 compiler-matrix and built-jar
release tests twice, with separate workspaces and no global reset. First pass:36+9+1compilations;
second pass:0compilations,46hits. Both passes retain46actual oracle starts. There are no bypasses
on these workloads. Other built-jar/CLI processes remain real; the oracle start counter counts only
oracle subprocesses. It does not claim all suite calls or class units have equal hit rates.

### Paired measurements

Darwin arm64, OpenJDK26.0.2.1;512MiB measurement driver, two fresh JVM forks, one disabled four-input
warmup, then three alternating arm pairs per fork. Targets are prepared outside the timed region.
Each arm owns a fresh compiler across12calls (four distinct inputs repeated three times); disabled
retention skips fingerprinting. Every arm executes12independent JVMs, with fresh static-state checks.
Enabled arms invoke javac4times and hit8times; disabled arms invoke javac12times. Retained payload
for this tiny corpus is6193bytes. First exploratory forks predate the separate process timer and are
retained as such; the final-source rows below use the same inclusive process timer in both arms.

| Fork/pair | Disabled total ms | Enabled total ms | Paired saving ms |
|---|---:|---:|---:|
|1/0|509.237|378.036|131.201|
|1/1|449.024|377.091|71.933|
|1/2|438.695|364.947|73.748|
|2/0|489.606|384.447|105.159|
|2/1|464.094|383.522|80.572|
|2/2|451.406|366.278|85.128|

All six repeated-input pairs improve; median paired savings are73.748/85.128ms. Four-unique-input
cold totals are enabled142.605/150.869ms versus disabled139.906/151.289ms, disclosing the
extra inspection/snapshot cost. Inclusive process time remains substantial (roughly324–344ms per
12-call arm); compilation reuse does not remove that work. The timer includes start/wait/output/
cleanup, not child CPU. CSV retains compiler, inspection/materialization and process timers plus
actual launch counts. These small local workloads have OS/JIT variability and establish neither a
remote speedup nor completion under the existing cap. No percentage target or statistical claim.

Raw inputs/scripts, CSV, logs and XML live outside Git in sibling interleave-101-evidence/oracle-reuse.
The committed [measurement init script](102-oracle-measurement.gradle) supplies the test runtime
classpath, JDK26 launcher and ordinary jar property. From the repository root, choose previously
unused output directories and run each command separately (one local job at a time):

```sh
./gradlew --max-workers=1 -PpitestThreads=1 -I docs/measurements/102-oracle-measurement.gradle oracleMeasure -PoracleFork=audit -PoracleOutput="$PWD/build/oracle-evidence/audit"
./gradlew --max-workers=1 -PpitestThreads=1 -I docs/measurements/102-oracle-measurement.gradle oracleMeasure -PoracleFork=1 -PoracleOutput="$PWD/build/oracle-evidence/fork1"
./gradlew --max-workers=1 -PpitestThreads=1 -I docs/measurements/102-oracle-measurement.gradle oracleMeasure -PoracleFork=2 -PoracleOutput="$PWD/build/oracle-evidence/fork2"
```

The driver rejects existing output directories to preserve evidence; use a new root for another run.
The original external script remains archived with its measurements. This opt-in script registers
no task in ordinary builds/CI unless explicitly supplied with `-I`.

### Baseline, final inputs and remaining gates

Fresh unmodified main source passed the existing method-scoped PIT diagnostic in4m55s. Both selected
classes retain all operators and eligible covering tests; the external sample.gradle excludes other
methods and is archived. Baseline XML:41raw identities,31KILLED/9SURVIVED/1NO_COVERAGE;40completed
processing timers total170.424s. This is not an affected/default/whole-project aggregate.

Implementation checkpoint bcf2563 test-source SHA256 values (basea58aba2 plus these files; later
review patches are recorded separately below):

| Source | SHA256 |
|---|---|
|BytecodeFixtures.java|ebd18d22045aeebc254eba0a4824d6e894cad41c487d54d8f4d2c660aa721c4b|
|BytecodeOracleCompiler.java|1cc06eb46f2c358698680476e8ed4047549588612453efd25f5f779e788d8446|
|BytecodeOracleCacheTest.java|0183fea0a07f8efa181a7675a9b22b54abfb6d2da14430b2a7f7b6a1deafcb94|
|BytecodeOracleMeasurement.java|fa120faafb6f06542c557fbe22d77936c288fb757cdb8fa348f58c9d539ce7e8|

The integrated build/strict Javadoc passed in1m16s:2350Java tests, zero failures/errors/skips,
and66Python checks passed. Two later observational subprocess-counter/timer additions are exercised
by both final benchmark forks and the final scoped PIT run; production semantics are unchanged.
The first candidate PIT passed in4m07s and preserved all41 raw identities/statuses. Independent
connected-code review then exposed a test-overload mismatch: custom roots compiled correctly but
execution used the default roots. A real non-inlined dependency regression failed with
NoClassDefFoundError, then passed after binding execution to compiler.dependencyClasspath().
The final-source paired rows above include that correction; earlier forks remain archived.
CodeRabbit CLI0.8.1 completed its seven-file review with zero findings. The narrow dependency-root
correction and later evidence/doc wording are independently verified follow-ups; no repeated CLI
loop is required for those minor changes. Final corrected PIT/build results are recorded below. No
calibration success, remote acceptance or publication is claimed by this checkpoint.


### Final corrected-source disposition

The final corrected method-scoped run passes in4m07s versus fresh main4m55s. Every raw identity and
status matches, including full index/block lists:31KILLED,9SURVIVED,1NO_COVERAGE. Forty completed
processing timers total125.448s versus baseline170.424s. Engine mutation-analysis time is3m00s
versus3m52s; coverage is64s versus60s. Both runs record nine executed Gradle tasks; the candidate uses --rerun-tasks so its build
prerequisites execute as they did in the baseline.
This is one fresh baseline/final pair, not a whole-project score or proof of a remote speedup. The
initial pre-root-correction candidate independently had the same4m07s/41-status result and remains
separate evidence, not a selected replacement for the final run. No reverse timing pair was needed.

The final corrected-source integrated build passes all2350Java entries (zero failures/errors/skips)
and66Python checks; strict Javadoc tasks are UP-TO-DATE. Gradle reports1h17s elapsed because the
Mac repeatedly slept during the interrupted run: power-management events begin at18:18:13, and
several XML suite durations include those pauses. It is correctness evidence only, never a speed
sample. The final PIT log completed at18:16:29, before that sleep interval; its timing and the paired
workload observations remain separate. The earlier1m16s build is historical pre-correction evidence.
No additional full PIT or unaffected browser/JPF rerun is required for this test-only change.

The final-source real-suite audit repeats the same46first-pass compilations, then46hits with no
recompilation; both passes retain46actual oracle launches and no bypasses. Source hashes above
match the final measured files. Independent review, fresh-reader clarification, actual CLI completion,
local Markdown links, whitespace, staged-secret and production-JAR exclusion checks are recorded.
The original uncommitted investigation note/worktree remains untouched; its reviewed copy ships here.

The local enablement gate passes. Fresh complete paired remote acceptance is still pending. After
merge and continuation authorization, F02 requires a new full-reference/two-trial calibration at the
same merged revision/protocol. Neither prior cancelled calibration is accepted. The existing cap,
one-worker policy, all eligible tests/operators and failure accounting remain unchanged. Logging,
CI concurrency and all future-table work remain outside this PR. Publish its link and stop.


### PR162 minor review follow-up

All three review findings are valid. The optional empty-output inspection now catches lazy
UncheckedIOException, consistent with the existing snapshot fallback. Dependency directories and
JARs containing Java source decline reuse: javac's implicit source/class choice can depend on target
class timestamps even with identical target bytes. A real regression returned stale1instead of2
before the fix; it now passes for directory and JAR roots after timestamp-only target changes.
Fixed-root metadata inspection is bounded to4096entries, with unsupported/unprovable roots taking
real javac; this is separate from target/output snapshot bounds. No javac flags change.

The exact opt-in init script is now committed and linked above. Its audit and both fork commands were
executed successfully from the checkout. All13cache contract cases pass; the real-suite audit still
has46warm hits, zero recompilations/bypasses and46actual starts per pass. All six post-review repeated
workload pairs improve; median savings per fork are88.719/88.068ms per12calls.
The prior integrated/PIT measurements and hashes above explicitly belong to implementation
checkpointbcf2563, not this narrower eligibility patch. No new full-PIT or remote timing claim is
made. Focused regressions, real-workload audit, published-script execution and documentation/diff/
secret checks are appropriate for this patch; no automatic CLI/full mutation/build rerun is needed.
Original completed CodeRabbit CLI evidence is retained and the minor-review skip is recorded through
agent-setup. Fresh paired CI and full-reference calibration remain pending.

Review-patch source/script SHA256 values:

| File | SHA256 |
|---|---|
|BytecodeOracleCompiler.java|a6b660b202882172db07334dbe3fcf6ea8a7562273c7e58ef040fb8f27de0086|
|BytecodeOracleCacheTest.java|50a0aef7188c50c83dd469b818a611b7398e7ec9b92ddcd3f6677420ab9ea818|
|102-oracle-measurement.gradle|1f616151ea01f28b9543cecb63e23ca66a61ae770eea8c63b6a3f358553957fc|


## F03 — Guarded worker profile (implementation in progress)

Fresh starting main18f9eb0, isolated interleave-ci-two-thread. Calibration
[48483560372](https://github.com/SamuelIVX/interleave/actions/runs/48483560372) failed: both full
references exceeded180minutes; seven shard jobs succeeded. Shard0trial2 reports2221K/236S/53NC/
1TIMED_OUT, versus2222K/236S/53NC in trial1. All2511raw identities match; the only status change is
BytecodeIntrinsics.handles, NegateConditionals, index4/block0. Trial1's killer is
BytecodeLibraryAdmissionTest.impureObjectOverrideCannotEnterCheck. Trial2 installed the mutation
at08:05:04 and timed out at08:05:08 after291eligible tests were selected. Its child progress is not
reported, so GC/scheduling/test-order attribution remains unproven. Final comparison was skipped
because analysis failed. Raw artifacts and DIAGNOSIS.md remain in sibling
interleave-101-evidence/calibration48483560372. This run establishes neither accepted calibration
nor a whole-reference speedup from F02.

F03 isolates fixed outputs under a fresh process-owned directory in PIT while ordinary producers
keep browser paths. Source/oracle @TempDir workspaces remain independently owned. Source inspection
found no cross-minion JVM-global state sharing: globals belong to separate processes; generated
regressions and browser evidence were the fixed filesystem outputs. Existing real-process bounds,
external-timeout checks and resource-limit cases remain unchanged. A direct intrinsic registry test
adds an assertion without fixture compilation; it does not weaken the original purity integration.

Manual threads=2 is calibration-only and requires same-revision/full mode. All scopes use the bound
worker count/1024MiB minion heap. The init script applies the same output flag to both revisions;
legacy suites can participate only with one thread. Actual worker settings/isolation are part of
protocol and checked before PIT. Ordinary acceptance stays single-threaded; local runs remain
one-worker/one-thread. Matrix concurrency and timeout policies remain unchanged.

Validation/results will be recorded here before publication. Two-thread runtime, CPU, GC, peak
memory, exact preservation and full-reference completion are unmeasured pending remote experiments.
No full calibration is dispatched by the implementation PR; publish its link and stop.


The explicit `Mutation worker probe` workflow supplies controlled remote one-/two-thread observations
before a full calibration. It preserves every failure and uses the complete BytecodeIntrinsics
population with all covering tests/operators. Both runs enable identical GC logging; GNU time's CPU
and max-RSS observations cover its waited process family; detached JVMs may be incompletely
represented. Max-RSS is the largest individual process, not the concurrent sum. Comparison permits only worker-policy differences and emits probe-only evidence,
never acceptance. This population is not a BytecodeLoader or whole-project speed measurement. Remote
probe and full two-thread calibration remain pending; no speedup is claimed from local tests.


### Local verification before publication

Fresh main's method-only handles census passes22/22assertion kills in1m36s. Candidate passes the
same22raw identities/statuses in1m28s, with all operators and eligible tests retained; the external
handles.gradle excludes other methods solely for this diagnostic. The reported null-guard mutant
now dies in its first test, intrinsicRegistryDistinguishesAbsentAndSupportedMethods, versus23tests
in this fresh baseline (the earlier remote trial had12tests). No non-assertion statuses occurred.
This is a narrow preservation/attribution check, not a two-thread or whole-suite speed measurement.

One integrated build/strict Javadoc passes in1m24s:2354Java tests, zero failures/errors/skips.
The final70Python tests pass. The browser suite passes321checks using ordinary generated paths.
Real exported single-thread metadata passes validation; applying the new controller init script to
unchanged main produces the exact same protocol as the candidate. A metadata-only probe confirms
identical opt-in GC logging without starting another mutation engine. Workflow YAML parses and all
15shell blocks pass bash syntax checks. The initial sandboxed Python process-supervision failures
were permissions failures (ps denied); the host execution passes without changing tests.

Evidence is archived outside Git in sibling interleave-101-evidence/two-thread-profile, including
both XML/logs, method selector, integrated/browser/Python logs and resolved protocol files. Local
Gradle commands retained both limits. No local two-thread run, full PIT, remote probe or calibration
was performed. Resource/speed adoption gates remain pending; existing limits/operators are intact.


The existing official actionlint1.7.12 binary was reused after matching its bytes to the previously
verified release archive SHA256. Both workflows pass its schema/expression checks. A sequential
connected-code review also checked producer callers, legacy one-thread compatibility, plan-derived
worker settings, probe/acceptance separation and resource limitations. Both manual entrypoints
create minimal diagnostics before policy checks, so rejected input does not cause a missing-artifact
upload error to obscure the original failure. Production sources and packaged library remain free
of the test-only artifact helper.


### Actual CodeRabbit review disposition

CLI0.8.1 was invoked on the35-file uncommitted scope. The first attempt lost its WebSocket
connection; the identical-scope retry completed and reviewed all35files, reporting7major,2minor
and5trivial findings. Logs are archived as coderabbit.ndjson/coderabbit-retry.ndjson with the raw
severities retained. Ordinary review is not substituted for this completed CLI invocation.

| Findings | Disposition and evidence |
|---|---|
| major: two parent-directory warnings | No code change: TestArtifacts.path creates parents before returning; real child-JVM tests and producer/build/PIT checks pass. |
| major: two browser-path warnings | No code change: ordinary mode retains the original paths;321browser checks pass. |
| major: thread-policy propagation | No code change: preflights export the policy, the plan binds it and affected workers derive it; observed settings are checked before PIT. Mixed/clamped profiles are rejected. |
| major: registry contract | No code change: actual handles contract accepts Object.equals and rejects null/user owners. Java and22-mutant checks pass. |
| major: mutable JVM-argument list | No code change: actual Gradle ListProperty.add works on unchanged main and the candidate; real exported protocols match. |
| minor: malformed childArgs | Fixed: require a list of strings before inspecting arguments; adversarial cases added. |
| minor: overwrite requested default threads | Declined: the immutable plan deliberately owns affected-worker policy. The CLI default is for preflights, not an override of an assigned worker. This is documented in code; actual mismatches still fail before PIT. |
| trivial: unused candidate_reuse parameter | Fixed: remove the unused parameter; caller still validates requested policy and default/build provenance. |
| trivial: missing probe population | Fixed: an explicit CI-only pre-launch diagnostic and real command-level rejection test. |
| trivial: distinct-revision calibration rejection case | Added, retaining the same-revision success and non-calibration rejection cases. |
| trivial: probe mismatch rejection cases | Added independent protocol and record-thread mismatch cases. |
| trivial: runtime-isolation evidence | Existing marker remains an explicit compiled-helper/flag precondition, not proof of parallel correctness. Real child-JVM path evidence passes; two-thread runtime evidence remains a remote gate. Do not invent a runtime-proof boolean. |

Sequential review additionally rejects duplicate/contradictory isolation JVM properties, alongside
conflicting heap overrides. Final70Python checks and final real exporter/GC policy validation pass;
unchanged Java/PIT/browser gates are not repeated for these narrow validation follow-ups. The two
workflow files pass Actionlint after adding early failure diagnostics. Review evidence is recorded
through agent-setup. Remote probe, resource characterization and full calibration remain pending.


## F03 probe correction after run48718707027

The [first worker probe](https://github.com/SamuelIVX/interleave/actions/runs/48718707027) succeeded
in exact comparison at a49c218:411mutants,355KILLED/44SURVIVED/12NO_COVERAGE, no error statuses.
One thread318.056s; two threads488.974s. Coverage took1m48s/2m24s; mutation analysis3m02s/5m02s.
Both logs say Created1mutation test units and Running1units. The single-class probe was a design
mistake: it cannot establish parallel mutation throughput or concurrent output safety. Its results
remain valid scoped outcome observations, not speedup evidence. Different fresh runners and early
kill ordering limit timing inference; executed test counts3815/3605 do not indicate narrowed tests.

The correction starts from fresh maina49c218 in interleave-multi-unit-probe. It selects complete
BytecodeIntrinsics and BytecodeLoader populations, preserves every operator/eligible test and
requires multiple real units/classes. It samples only mutation-minion JVMs on a dedicated Ubuntu
runner, retaining bounded CPU-progress/RSS observations without command lines. PID/start-time
identity prevents reuse from inventing progress. CPU advancement in a shared sampling window is
observable process overlap, not an instruction scheduling trace. Collection errors cannot validate
parallelism. Activity files are hash-bound to records and included in probe-only comparison output.
Routine acceptance is unchanged; no local two-thread execution or full calibration is introduced.

The exact entry point is verified against the pinned upstream
[MutationTestMinion source](https://github.com/hcoles/pitest/blob/1.30.0/pitest/src/main/java/org/pitest/mutationtest/execute/MutationTestMinion.java).
The original downloaded probe evidence is preserved in sibling
interleave-101-evidence/worker-probe48718707027, including ANALYSIS.md. Replaying those actual
records through the corrected comparison rejects them: Probe requires multiple mutated classes.
Target names or a threads2label can no longer make a single-unit run a valid parallel experiment.

Validation and actual CodeRabbit review disposition will be recorded before publication. New Linux
sampler behavior is tested with real procfs-shaped filesystem inputs and real bounded child
processes on the Mac, not represented as measured Linux/parallel performance. Remote results and
full adoption/calibration gates remain pending. Publish the PR link and stop.


### Correction verification and review

Fresh unchanged-main Python baseline passes70checks (8.219s). The final correction passes78checks
(10.262s), including one-unit rejection, exact matching/report checks, changed activity, idle/missing
progress, PID reuse, forged same-PID witness rejection and collection failure. A real subprocess
success test uses two bounded child writers updating separate procfs-shaped counters atomically,
then validates a two-process progress witness through the complete run loop. These are correctness
checks, not Linux/PIT parallel measurements. Actual original probe records are independently
rejected by the corrected comparer; all older observations remain preserved.

Actual CodeRabbit CLI0.8.1 completed the seven-file review with one trivial finding: add that full
success-path subprocess test. It was addressed and the final78checks pass. Narrow follow-ups also
preserve log-derived unit counts, reject forged/error evidence, and record runner capacity. The
workflow schema/expression checks pass Actionlint; local links/whitespace/staged-secret checks pass.
Sequential connected-code review traced sampling, CPU counter identity, result/error preservation
and acceptance separation. No ordinary review substitutes for the completed CLI gate, and no
repeat CLI loop is needed for these small verified follow-ups. Agent-setup records the evidence.

Local evidence is archived in sibling interleave-101-evidence/multi-unit-worker-probe: fresh baseline
and final Python logs, completed CodeRabbit NDJSON and final source hashes. No Java source/tests or Gradle build configuration changed; only the probe population and its
observation tooling changed. Unchanged Gradle/Javadoc/full mutation/browser checks were not
repeated locally. The independent source/probe correction does not weaken required remote CI.
No local two-thread run, remote probe, full calibration or routine two-thread adoption is claimed.
After merge/continuation authorization, run the corrected probe first; publish this PR and stop.


## F03 controlled same-runner series after run48892122554

The [corrected probe](https://github.com/SamuelIVX/interleave/actions/runs/48892122554) passes all
1459identities/statuses (1198K/193S/68NC), with observed1/2progressing minions and1044overlap windows.
Execution2165.380s versus2334.150s is7.8%longer at two threads. Both runners expose4logical CPUs,
but models differ (AMD EPYC9V45 versus9V74). Coverage126/114s and mutation analysis2011/2187s are
separate phases. Approximate class-tagged mutation spans also show imbalance: Loader1759/2105s
versus Intrinsics166/290s. These are observations, not a causal estimate of thread costs or complete
unit startup accounting. No adoption/full calibration follows from a speed claim. Raw evidence and
ANALYSIS.md remain in sibling interleave-101-evidence/worker-probe48892122554.

The selected correction starts from main682aee7 in interleave-paired-probe. One hosted runner runs
four fresh detached worktrees in the predefined sequence1,2,2,1. It preserves every trial and uses
receipt/position/capacity binding so incomplete or mixed evidence cannot select favorable results.
Both orders and all four outcomes are checked, with separate rounded PIT-phase and total timings.
A shared dependency/OS cache is disclosed; fresh workspaces are not a completely cold runner.
GNU time now wraps Gradle inside each probe, rather than the outer Python command; waited-family
CPU/RSS are diagnostic observations, not directly interchangeable with the older outer-wrapper
resource figures or aggregate concurrent memory. The existing sampler/activity gates are retained.

The canceled full baseline48483560372 at18f9eb0 supplies historical selection evidence. From the
first mutation to last class-tagged outcome, Intrinsics216s, LibraryAnalysis228s, Snapshots214s and
Strings193s are close enough to motivate a balanced exploratory selection. These omit unit setup,
are older-input observations, and do not promise current balance. All four complete populations
are required in every trial; no methods/operators/eligible tests are removed. The previous loader
bottleneck remains separately recorded. Do not present a smaller/different population's elapsed
change as whole-project improvement or compare new totals against the prior1459mutant population.

Fresh unchanged-main Python baseline passes78checks (10.256s); final candidate passes87checks
(12.120s). Real owned Git-worktree integration exercises all four trials with an external executor
fixture; it does not measure native PIT throughput. Actionlint, local links, whitespace and staged
secret checks pass. Actual CodeRabbit CLI0.8.1 completed all five files with one minor finding:
isolate inherited Git repository environment variables before fixture commands. It was valid and
fixed using Git's own repository-local variable list. A sentinel regression failed before the fix
and now proves the sentinel config/index/HEAD remain untouched. Narrow follow-ups retain immediate
semantic-drift stopping, typed positions/order, explicit pair execution order and attempt-specific
artifacts. Final87checks include these changes. Agent-setup records the completed CLI evidence.

Logs, review NDJSON and final source hashes are archived in sibling
interleave-101-evidence/paired-worker-probe. No Java source/tests or Gradle build configuration
changed; unchanged Java/Javadoc/PIT/browser gates were not repeated locally. No native parallel
PIT, remote controlled series, full calibration or routine adoption has been measured by this change. Publish the implementation PR and stop; Sam provides CI/merge and continuation.
