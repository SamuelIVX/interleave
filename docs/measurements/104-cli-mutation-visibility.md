<!-- CLI timeout investigation, direct mutation visibility and measured limitations. -->
# CLI mutation visibility

## Baseline and diagnosis

Baseline is main `7553c702f8870e396cc22b9e2544c50a956f52c9`. The isolated worktrees
leave the dirty canonical checkout untouched. Raw local evidence is retained in sibling
`interleave-103-evidence/timeout-diagnosis`, including `INVESTIGATION.md`.

CI run `49135838802` timed out three mutants in baseline affected shard zero. The
PR167 merge candidate (`fc542633c1216d8cdd3d8e3bc2335f27bdc5bea7`,
summary-tool fixes only, preceding this CLI implementation)
shard completed the same 2,511 identities, with those three surviving and
all 2,222 inherited kills unchanged. The affected production class bytes matched.
A timeout's XML test-count zero is PIT's unfinished-result placeholder, not evidence
that the first listed test hung.

A local unchanged three-class population (`ReportWriter`, `BytecodeMethod`,
`BytecodeEvidence$Identity`) completed with 453 mutants: 408 killed, 44 surviving,
one uncovered. All three CI timeout identities survived locally. Coverage took 61s
and mutation analysis 263s; whole-command elapsed time was 332.37s, including setup.
This did not reproduce the CI stall.

Separate JFR profiling aligned samples to the slow mutant windows and found repeated
CLI subprocess launches in bytecode bitstate/DPOR release tests. Those child JVMs run
original class files rather than PIT's in-memory mutations. Whole-unit compiler samples
were not present in these particular windows. Local GC pauses were below 42ms;
neither GC nor compilation is established as the cause of the CI timeout.

Two external diagnostic JVM experiments were rejected: a 1GiB initial heap reduced
mutation time only from 263s to 257s, below its predeclared 15% target, with increased
memory use; C1-only compilation took 277s. Neither setting is adopted. Their raw logs,
reports, flags and predeclared targets remain in the evidence directory.

Fresh scoped baseline CLI PIT produced 492 mutants: 33 killed and 459 uncovered,
zero survivors or timeouts (`cli-baseline.log`, `cli-baseline.xml`). Process-based CLI
tests did not make parsing/execution visible to PIT.

## Unchanged-population comparison

The three affected class files are byte-identical across baseline and candidate
(`cli-class-hashes.json`). Both reports contain exactly the same 453 semantic identities
and statuses: 408 killed, 44 surviving, one uncovered; no inherited kills were lost.
All three original CI timeout identities still survive locally, with no timeout.

| Phase | Baseline | CLI candidate |
|---|---:|---:|
| Coverage/dependency analysis | 61s | 53s |
| Mutation analysis | 263s | 187s |
| Whole command | 332.37s | 245.44s |

Mutation analysis fell by 28.9% in this first comparison. This is one sequential local
comparison on a shared machine, not a repeated controlled speedup estimate or CI
acceptance. Whole-command timing also includes setup/compilation differences; the
mutation phase is the narrower comparison. `/usr/bin/time -l` reported maximum resident
set sizes of 913,211,392 and 892,370,944 bytes respectively; this process accounting does
not prove simultaneous whole-family memory consumption.

Evidence: `baseline-focused.log/.xml`, `cli-candidate-focused.log/.xml`, and
`cli-focused-comparison.json`. Profiling runs and the rejected JVM trials are excluded
from this timing comparison. This timing was measured before the conditional CLI work guard described below;
final guarded measurements are recorded separately below. The CLI census separately
accounts for additional work introduced by newly covered code.

## Implementation and checks

The package-private runner in [`Main.java`](../../src/main/java/dev/samhb/interleave/cli/Main.java)
retains parsing and error boundaries, returning a status instead of exiting.
[`MainTest`](../../src/test/java/dev/samhb/interleave/cli/MainTest.java) and the shared
[`BytecodeReleaseTest.cli`](../../src/test/java/dev/samhb/interleave/bytecode/BytecodeReleaseTest.java)
helper call it through the test-only `CliTestSupport` bridge.
Separate process checks retain actual exit status, working-directory behavior and JAR
execution. No timeout, operator, test-selection or JVM policy changes are adopted.

A new direct-runner regression first failed compilation because the approved seam did
not yet exist. Focused CLI/release tests then passed. Before adding the guard, integrated `check javadoc` passed
on JDK26.0.2.1, with `--max-workers=1 -PpitestThreads=1`, including Python verification.
The JUnit report contains 2,358 tests, zero failures and zero errors.

The independent document reader found no substantive contradiction and requested clearer
revision, check and evidence references; those references are now explicit.
The pre-guard CodeRabbit CLI pass completed with zero findings across all six changed Java
files. Browser normalization and real Chromium tests passed against fresh Java artifacts
(321 browser assertions). The final results and authorized CI profile-transition integration are recorded below.
No full-reference or calibration acceptance is
claimed by these local checks.

## Reproduced CLI argument cycles

The first candidate CLI census completed with 497 identities: 331 assertion kills,
67 survivors, 93 uncovered and **six timeouts**, so its strict R6 gate failed.
PIT's headline count includes timeout detections; the XML assertion-only count above
retains that distinction. `cli-candidate-census.log/.xml` preserves this failed attempt.
The six reversed-increment mutations are `handleGenerate` indexes 163/201 and `run`
indexes 258/487/551/622 (all `IncrementsMutator`).

The `run` index551 mutation reverses the `--max-preemptions` increment from +2 to -2.
With `--store exact --max-preemptions 0`, parsing alternates between the first and
third arguments forever. An independent child using the exact mutated class bytes
failed to terminate within 3s and was killed/reaped; see
`exact-cli-loop-reproduction.json`. This reproduces a new CLI mutant, not the original
three CI timeout identities.

Only after that reproduction, the existing PIT-only agent gained `CliWorkBudget`.
It charges each argument-array element read against an invocation-local long counter
of `3*N+2`, where N is the argument-array length: correct parsing consumes at least one argument per iteration and reads at
most three elements per consumed argument, plus one initial mode-selection read and one terminal unknown-name diagnostic read.
Static method descriptors/layouts and the original 16/8/3 argument-read checkpoints in `run`/`handleGenerate`/`handleBytecode`
are validated; drift rejects class definition visibly. The check has no production
hook, elapsed-time policy or application-runtime dependency. It throws a specific
assertion on excess work. The isolated regression verifies the exact reversed
increment against that assertion, and preserves normal validation with/without the
agent. Harness probe tests remain outside PIT's application-test selection; watchdog
expiration cannot earn application mutation kills.

The new guard regression first failed compilation because `CliWorkBudget` did not
exist. The completed guarded census and post-feedback integrated checks are recorded below.

The first guarded CLI census completed all 497 identities: 337 killed, 67 surviving,
93 uncovered, no timeout/error/memory/nonviable result. Its six former timeouts became
assertion kills. Coverage took 55s and mutation analysis 75s. This preliminary result
used the initial bound and is retained as `cli-guarded-census.log/.xml`.

Final CodeRabbit review completed across all 12 implementation/test/specification files.
It found two major issues: the initial bound omitted the final unknown-name diagnostic
read, and probe suffix assertions hard-coded LF. The new agent-enabled unknown-name
regression failed against that bound, confirming the first finding. The corrected
`3*N+2` bound includes that terminal read, and assertions use the platform line separator.
The completed post-feedback checks and final reports below retain both preliminary
attempts separately; no preliminary report is substituted for final evidence.

## CLI instruction lineage

`cli-lineage.json` retains every original identity and its current source-operation
mapping/status, without claiming mutation equivalence across moved or changed code.
The original 492 identities reconcile as follows:

| Original disposition | Count | Current treatment |
|---|---:|---|
| Exact unchanged identity | 38 | Includes all 33 inherited kills and five `findProgram` mutations |
| Source operation moved | 407 | Main body moves to `run`; stream helpers gain explicit parameters |
| Dispatch-call mutator replaced | 2 | Void generation/bytecode calls become int-returning calls; no equivalence credit |
| Exit call retired | 45 | 29 main, 15 generation, one bytecode exit; no kill credit |

There are 50 new operations: 47 primitive-return mutations and three process-adapter
mutations. Thus `492 - 45 + 50 = 497`; the two dispatch-call replacements map existing
source calls rather than adding identities to this arithmetic. The tiny adapter's
three mutations remain uncovered. All 33 inherited assertion kills remain killed within this local CLI scope.
No retired/moved operation is credited as a kill merely because its old identity vanished.
Unresolved current survivors and uncovered cases remain visible in the scoped census
for later behavioral hardening; this seam does not disposition them as equivalent.

## Final local verification and net cost

After the two review fixes, `check javadoc` passed with 2,362 JUnit tests, zero failures
or errors, Python verification, and strict harness/public Javadoc. Browser normalization
and all 321 Chromium assertions passed again on the regenerated producer artifacts.

The final corrected-guard CLI census (`cli-final-census.log/.xml`) contains 497 identities:
337 assertion kills, 67 survivors and 93 uncovered. Its only six changes from the failed
first census are `TIMED_OUT` to `KILLED`; no prior assertion kill was lost. The unchanged
33 original kills remain killed. The three process-adapter mutations remain uncovered.
Coverage took 58s; mutation analysis 75s; the whole command took 140.86s. The fresh
baseline CLI scope took 62s coverage, 12s analysis and 78.17s whole-command time.
Newly visible code therefore adds execution work; this is not a uniform whole-PIT speedup.

The final corrected-guard three-class run (`cli-final-focused.log/.xml`) preserves all
453 exact identities/statuses: 408 killed, 44 surviving, one uncovered, zero timeouts.
Coverage took 54s, mutation analysis 200s and the whole command 259.08s. Compared with
baseline analysis 263s, this is a 24.0% reduction for the sampled unchanged workload.
The earlier 187s candidate result is retained as pre-guard evidence, not selected as the
shipping result. These sequential observations on a shared Mac are not repeated controlled
estimates or a CI/full-reference acceptance claim. The net full-population effect is unmeasured.

## Authorized CI integration

The added harness changes its protocol fingerprint. Ordinary paired planning correctly
rejects differing harness bytes before PIT. Sam explicitly authorized a separate transition
path; no source or harness is overlaid onto the immutable baseline.

The base-bound declaration opts this PR into candidate-only affected validation. Both
revisions still need successful build/Javadoc/tests and full default-ratchet preflights.
Only harness bytes may differ between profiles; all other settings and the one-thread
policy remain equal. The transition requires four fresh candidate assignments covering the complete affected scope.
The resulting purpose-tagged aggregate cannot be used by the ordinary comparison command.
Its separately named decision says paired acceptance, inherited-kill preservation and full
calibration are not established. Subsequent PRs do not inherit an unchanged declaration.

Transition tests exercise real Git merge selection and checked-in workflow shell commands,
complete evidence, missing shards/preflights, forbidden profile differences, error statuses,
forged stronger claims and refusal to compare transition aggregates. The actual baseline/candidate Gradle metadata exports also differ only in the harness
profile field (`cli-baseline-resolved.json`, `cli-candidate-resolved.json` and
`cli-protocol-comparison.json`). These metadata exports do not claim mutation acceptance.

The CI CodeRabbit pass completed across all 20 changed files. Its major finding exposed
that the workflow caller still uploaded/enforced publication only for the ordinary
`passed` verdict. A regression executing the actual final shell step failed for skipped
or failed transition uploads, then passed after extending the caller to
`transition-validated`. Candidate-only summary support was already present and required
no relaxation. Both verdicts now require successful diagnostic and validated publication.

Final `check javadoc` passed after this fix: 2,362 JUnit tests remain green and all
102 Python verification checks pass. The earlier 321 browser assertions also passed;
no Java or browser behavior changed in the subsequent CI-only fixes. Both workflow YAML files
parse, and tests execute the actual planning and final-enforcement shell steps. Native
GitHub execution and the 150-minute full-reference goal remain unverified.


## Integration with merged PR 167

The current CI baseline is `5549c650de2e22ac8777f08218c95b59a9adf635`, which includes
PR167's loader-summary fixes. That revision was merged into this branch cleanly and
the profile-transition declaration now names it. The original `7553c70` measurements
above remain historical observations; they are not relabeled or reused as fresh CI evidence.

The intervening main change touches only the loader-summary Python implementation,
its two regressions and its ledger. Git comparison confirms no Java production/test,
harness or Gradle changes. Integrated `check javadoc` passed after merging: all 104
Python checks passed, while unchanged Java tests and strict Javadoc were up to date.
The declaration was checked against the exact current main SHA. Scoped PIT and browser
runs were not repeated for this Python/configuration-only integration. Fresh CI is
required for the updated PR revision. This small merge/baseline update received direct
diff review; the earlier completed CodeRabbit reviews remain recorded, without a new
CLI invocation under the selective review policy.
