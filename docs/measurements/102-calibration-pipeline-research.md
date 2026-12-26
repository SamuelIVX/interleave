<!-- F02 pipeline research: observations and experimental options, not accepted calibration evidence. -->
# F02 mutation-calibration pipeline research

## Scope and evidence boundary

Inspected main `a58aba28fd896ac53649049c0b150550709d5b2e` and available artifacts from
[run48355964366](https://github.com/SamuelIVX/interleave/actions/runs/48355964366).
This note investigates the final outstanding bytecode calibration step. It does not activate the
future capability/optimization queue, change production/configuration, or establish successful
calibration. The initial pipeline/source pass launched no heavy job; the subsequent focused local
profiling experiment is recorded below. No new CI job was dispatched.

Both full-reference jobs reached the existing180-minute cap. At this inspection six completed
shard artifacts were available; later jobs may add evidence. Partial full-reference logs are
diagnostic observations, not complete mutation censuses. Raw evidence lives outside Git in sibling
`interleave-101-evidence/calibration48355964366`.

The [Spec102 contract](../specs/archive/06-bytecode-hardening/102-ci-first-mutation-verification.md) requires a fresh
unsharded reference and two fresh four-shard trials on the same revision/protocol. Tests, mutation
operators and honest non-kill accounting must remain intact. Removing the reference or accepting
partial logs would change the question instead of solving it.

## What source and current artifacts establish

| Observation | Evidence | Meaning |
|---|---|---|
| Every affected assignment explicitly uses one PIT thread | `tools/mutation.py`: `ci_run`, `completed_rows`, provenance checks | Full-reference mutant execution is serial; shard parallelism does not make the unsharded run parallel |
| One-GiB minion heap | Completed shard `resolved.json`: childArgs `-Xmx1024m` | A configured heap cap, not observed resident memory or evidence of GC pressure |
| Four concurrent matrix jobs | `affected-mutation.yml`: `analysis.strategy.max-parallel` | Separate runners execute assignments; this is distinct from PIT threads within one assignment |
| Preparation took about29minutes | Run job timestamps; baseline checks13m56s, candidate checks13m42s | Useful end-to-end overhead, but outside the full-reference analysis jobs' three-hour timers |
| Full-reference coverage took121/129seconds | Baseline/candidate `run.log` | Cold coverage is measurable but cannot explain the subsequent three-hour mutation workload |
| Full logs are large | Baseline154.51MiB; candidate148.97MiB; candidate66,972 lines | `verbose.set(true)` emits extensive mutation descriptions; no measured logging speedup yet |
| Logging is redirected to local files during execution | `ci_run` passes stdout to `run.log` | GitHub console log-stream throttling is not the direct explanation for these files' size |
| Successful shard elapsed times vary | Available records:3070.726–4208.398seconds | Real workload/runner variability; compiled-byte balance is not measured runtime balance |

Streaming the available logs gives these completed timer rows:

| Assignment | Timed rows | Sum of mutation-processing timers | Sum of class-replacement timers | Coverage |
|---|---:|---:|---:|---:|
| Baseline full, incomplete |8335|8869.327s|771.43s|121s|
| Candidate full, incomplete |8059|8954.832s|798.49s|129s|
| Candidate trial1 shard0 |2457|1785.54s|174.68s|132s|
| Candidate trial1 shard1 |1950|2647.32s|238.56s|175s|
| Candidate trial1 shard2 |2548|3253.51s|209.08s|134s|
| Candidate trial1 shard3 |2282|2227.30s|256.90s|177s|

These are summed completed log timers, not elapsed job durations or complete mutant populations.
Class replacement occurs inside mutation processing: do not add its timer again. Trial1 processing
totals about9913.68seconds; its four elapsed record times total14703seconds. Neither sum predicts a
fresh unsharded duration: JVM lifetime, coverage repetition, runner differences and log completeness
differ. Full-reference timeout alone does not identify where all unaccounted wall time went.

## PIT worker lifetime and why compiler reuse is not global

Official tagged PIT1.30.0 source establishes the following:

- [`DefaultGrouper`](https://github.com/hcoles/pitest/blob/1.30.0/pitest-entry/src/main/java/org/pitest/mutationtest/build/DefaultGrouper.java)
  groups mutations by class. A positive mutation-unit size splits each class's group; unlimited
  size does not merge different classes.
- [`MutationTestUnit`](https://github.com/hcoles/pitest/blob/1.30.0/pitest-entry/src/main/java/org/pitest/mutationtest/build/MutationTestUnit.java)
  creates a child process for its remaining mutation range and waits for that process to exit.
  Abnormal termination can require another child for remaining work.
- [`MutationTestWorker`](https://github.com/hcoles/pitest/blob/1.30.0/pitest/src/main/java/org/pitest/mutationtest/execute/MutationTestWorker.java)
  loops through that range and hot-swaps the mutated class within the child.

Thus PR161's classloader-local compiler templates can survive multiple mutants within one unit,
but a new class-unit JVM starts cold. The candidate full log created92 mutation-test units and
records27 agent installations before cancellation. Making units smaller can increase cold starts
and cache repopulation. It is not an obvious serial-runtime improvement.

## Candidate options and tradeoffs

The execution priority is stated in the final recommendation after the focused profile; the option
numbers below identify alternatives, not their implementation order.

### 1. Evaluate a guarded two-thread CI execution profile

This directly attacks the serial critical path, unlike rearranging matrix jobs. It remains an
experiment, not an approved flag change or promised two-times speedup. Keep the local single-thread
rule; CI-only parallelism must use a deliberately reviewed, resource-bounded profile.

Before enabling it, audit shared outputs and timeout/order sensitivity. The same test can execute
concurrently in different minion processes. Many release/CLI tests write fixed `build/*.json` paths
and generated failures write `build/bytecode-regressions/...`. Examples include
`BytecodeReleaseTest.bytecodeViewerUsesFreshProducerArtifacts`,
`BytecodeBitstateReleaseTest.strategyStorageAndProfileConsumersStayHonest` and CLI cutoff artifacts.
Inspected assertions mostly read in-memory results and only publish these files, so this is a
concrete output-isolation hazard, not a reproduced assertion race. `@TempDir` fixture/oracle files
are already separately owned. Ordinary browser producers must retain their expected artifact paths.

Compare identities/statuses and all non-assertion statuses in controlled one-/two-thread probes,
then complete same-profile full-reference/shard calibration. Recheck real timing-sensitive tests;
unchanged outputs under one sample do not prove parallel execution deterministic. Preserve all
eligible tests/operators and existing timeout/cap policies. Change validator hardcoded-thread
assumptions coherently rather than bypassing them. Peak RSS/CPU/GC must be measured, not inferred
from the heap flag. Stop if assertion outcomes or errors change.

### 2. Profile avoidable mutation-time work, not just cold setup

Capture CPU/allocation/GC and test/process attribution in a small representative survivor-heavy
scope before choosing a test/harness refactor. Existing partial logs show substantial processing
work after cold coverage. Potential targets are repeated independent-oracle wrapper compilation,
child-JVM startups and PIT-only transformer/class verification costs. Retain real oracle execution,
assertions, shrinking and isolated fixtures; do not cache verdicts or weaken bounded-progress checks.

The lower-policy-risk candidate is successful **oracle-wrapper compilation output reuse**, if the
profile identifies javac as material. `BytecodeFixtures.oracle` still invokes javac for every wrapper
even when source repeats in the same class-unit JVM. Reuse only immutable emitted bytes, with fresh
caller outputs, while launching the real oracle every time. Its key must bind the exact wrapper
source, release26/options/current JDK, immutable annotation/runtime roots and the actual target fixture
classpath bytes: directory names alone or fixture source alone cannot detect deliberately transformed
class files or inlined constants. Bound retained payload/entries, retain compiler-failure behavior,
and use real compilation when provenance/outputs are unsuitable. This would extend the existing pure
artifact reuse technique; it does not enable PIT history or cache oracle answers. Keep original JVM
differential and integration cases and require fresh test-input-revision acceptance. No speedup for
this candidate has yet been measured. The completed focused JFR probe below supports advancing
this candidate to a controlled A/B experiment; it does not establish its eventual speedup.

The replacement timer is only a subset of the total. Optimizing it alone cannot be claimed to
remove the entire timeout. Larger heap/changed GC settings require measured pressure and compatible
profile evidence; raising limits without diagnosis is not the proposed fix.

### 3. Quiet routine mutation logging while preserving summaries/diagnostics

The [official PIT options](https://pitest.org/quickstart/maven/) define verbose logging as optional
and expose thread/unit/JVM controls. A quiet run can avoid expensive diagnostic string construction
and large log files while retaining complete XML and ordinary engine summaries. Benchmark on the
same small population and compare statuses. Keep a deliberate diagnostic mode for failures and
profiling. Do not promise a large speedup from file size alone: current files are local and written
over hours; artifact upload happens after mutation processing. HTML report suppression would mostly
affect completion, not the work before these timeouts.

### 4. Overlap independent manual preflight checks

Baseline and candidate use separate checkouts and are currently executed sequentially in `prepare`.
Their fresh build/Javadoc/tests/default PIT can be separate concurrent jobs before a binding job
validates both records. The observed13m42s candidate step is an overlappable interval, not an
established speedup. Preserve fresh results at both labels, immutable provenance and failure artifact
collection. Routine PR candidate evidence already supports exact validated reuse; do not count that
optimization as missing or replace baseline results with candidate results even at equal SHAs.

This can shorten end-to-end preparation but cannot make an individual full-reference job finish
before its own cap. Runner-slot impact must remain explicit.

### 5. Improve scheduling with measured costs if it still matters

Dynamic compiled-byte LPT balances a proxy, not runtime. Once complete compatible evidence exists,
actual per-class processing costs could inform longest-first job/unit scheduling without changing
the population. Unknown/new classes still need deterministic safe treatment and plan binding.
Do not reintroduce an unmaintained static weight table. Changing four-shard assignments requires
fresh calibration; scheduling can reduce stragglers but not the total serial full-reference work.

## Provenance and acceptance implications

Current `mutation-inputs.init.gradle` captures JVM args, features, selected settings and toolchain,
but its settings list omits verbosity and mutation-unit size. Thread count is a top-level execution
field enforced as one by validators, not part of `protocol`. Experiments changing any of these must
record the actual effective values and compare the appropriate profile at full-reference and shard
executions. Current protocol equality alone cannot certify those omitted settings equal.

Do not combine a two-thread reference with one-thread trials and claim same-profile calibration
without an explicit reviewed contract. No cached PIT history/results, dropped tests/operators,
limited mutant population, replacement of full references by their shards or changed kill accounting.
Independent one-/two-thread comparisons are experimental preservation evidence, not a substitute
for accepted full-profile calibration.

Not checked here: completed later shard jobs, whole-population status equality, whole-run GC/peak RSS,
two-thread behavior or benchmarked quiet/preflight scheduling gains. Those are required experiments,
not results implied by this source inspection.


## Survivor workload and focused local profile

The candidate full prefix contains8059 completed processing timers totaling8954.832seconds.
Its878 surviving-mutant timers consume7449.005seconds, about83.2% of that recorded processing.
Baseline's928 survivor timers consume7425.582 of8869.327seconds, about83.7%. These are partial
prefixes, not complete populations, elapsed-job shares or evidence of an equivalence waiver.

The four complete first-trial XML reports contain8227KILLED,1012SURVIVED,706NO_COVERAGE
(total9945), with no error statuses. Their numberOfTestsRun values total47188 for killed mutants
and63267 for survivors. BytecodeLoader alone accounts for149survivors and22584 reported test runs
on them. These are one completed trial's observations, not accepted calibration: both required full
references are incomplete. Each surviving common-path mutant can repeatedly execute a broad test set.

One local diagnostic used the established41-mutant method selection (BytecodeLoader.internal and
BytecodeLocation constructor) on maina58aba2, all operators and eligible covering tests, and both
required local limits. An external init script added JDK26 Flight Recorder to PIT minions. This is
instrumented profiling, not a fresh uninstrumented speed comparison or remote acceptance result.
The exact init script/logs/recordings are outside Git under the raw-evidence profile directory.

The first setup attempt failed before producing a valid census: PIT split a comma-containing JVM
argument, making settings=profile look like a main class. The corrected run used the single filename
option and the JDK default recording configuration. A short Java invocation verified exit dumping;
PIT minions did not flush their own recordings at exit, so an owned live minion was explicitly dumped.
The failed setup is retained separately and is not mutation evidence.

The saved live mutation recording20912 spans about13.5seconds, with205 child-process starts:
187 attributable to BytecodeFixtures.oracle,13 to BytecodeReleaseTest.cli, and5 to other probes.
Of253 main-thread execution/native samples,56 include javac, one includes fixture compilation and
one includes BytecodeState.copy. Samples are not equally weighted elapsed costs; stacks can truncate
and inclusive labels overlap. The recording contains about0.284seconds of recorded GC-event duration;
this does not establish whole-run GC pressure or total memory demand. Thresholded waits and child
JVM execution costs are not complete wall-time accounting.

This supports measuring oracle-wrapper compilation reuse before a production interpreter refactor.
It does not establish that javac is83% of runtime, that child starts can be eliminated, or that wrapper
reuse will make the complete reference finish under180minutes. Every independent JVM execution
must remain real. CPU/allocation evidence from this one local window cannot predict GitHub speedup.

The recommended first experiment is bounded pure oracle-compilation reuse, followed by a separate
verbosity A/B. A two-thread CI profile is the next architectural candidate if serial work remains too
large; it requires the explicit execution-policy/provenance and output-isolation work above. Parallel
preflight can be evaluated separately as a latency improvement, not a replacement for those fixes.
No future-table interpreter optimization or broader Java capability is activated by this report.


The corrected profiled sample completed successfully in4m11s. All41 raw identities (including full
index/block lists) and statuses match the prior final-module sample:31KILLED,9SURVIVED,1NO_COVERAGE.
This corroborates that the diagnostic did not change this sample's observed outcomes; it is not an
uninstrumented speedup result or whole-population preservation proof. No production/configuration
or test source was changed. No additional local heavy job or CI dispatch was started.

Independent evidence review checked the timing/XML summaries and the live JFR event counts. Its
three report-consistency findings were corrected: option priority, completed-profile status and
short-window GC versus unmeasured whole-run GC/peak RSS. Local links/whitespace and secret checks
pass. This remains local research, not a published acceptance record or production change.
