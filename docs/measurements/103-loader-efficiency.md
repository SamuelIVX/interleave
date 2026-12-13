<!-- Complete loader measurements, diagnostic attribution and mutation-workload evidence. -->
# Loader efficiency

## Scope and pre-change target

Baseline: `7a5316bb900af804862df3d9349ba343c8e17547`. The approved implementation
plan requires separate loader, diagnostic and PIT observations, followed by a stop
after publication of this first PR. CLI work and mutation hardening remain later PRs.
The canonical dirty checkout is untouched. `CONTEXT.md` remains the domain vocabulary owner.

**Target recorded before editing production logic:** at least 10% lower median
complete-load time for arithmetic and dispatch in at least four of five alternating
baseline/candidate process pairs, with lower allocation and no unexplained regression
in other families. A failure to distinguish improvement from process variation is
inconclusive, not an optimization success. Do not retain the candidate without evidence.

The removable work is the repeated frozen hierarchy construction after the discovery
fixed point: two snapshots per reachable method for monitor/access validation, snapshots
for JDK metadata callbacks, and two for program construction. The candidate replaces
these with one snapshot without changing recursive discovery snapshots. Discovery work
dominates the repeated-reference family, and interpreted setup dominates large setup;
neither justifies promising a uniform 10% improvement across all families.

## Preliminary baseline

Five fresh processes per family, each with one first load, ten warmups and thirty
recorded complete loads. Every call performs admission and interpreted setup afresh.
Compilation/materialization occurs once before timing. Artifact SHA-256, class/method/
opcode counts and expected outcomes are retained in `corpus/manifest.csv`.

| Family | Median of process medians (ms) | Process median range (ms) | Median allocated bytes |
|---|---:|---:|---:|
| Arithmetic |0.650|0.641–0.656|111576|
| Repeated references |2.223|2.062–2.365|3359896|
| Dispatch/protected access |1.970|1.964–2.208|1019312|
| Monitors/handlers |0.992|0.880–1.097|212392|
| Builders |1.604|1.382–1.891|622832|
| Clone/aliases/publication |1.219|1.139–1.292|263984|
| Large setup |2.303|2.208–2.483|3567376|
| Unsupported |0.306|0.290–0.324|34960|
| Inaccessible |0.447|0.432–0.486|64136|
| Malformed |0.106|0.104–0.108|12056|

Ten warmups do **not** establish steady state: first-ten/last-ten recorded medians
range from about 1.06 to 1.63 by family. All samples are retained; none are selected
away. Fresh-JVM first-load times are separate CSV rows, not cold-filesystem claims.

Separate JFR runs use 300 recorded loads per family in the exploratory profiler. They show hierarchy map copying,
ancestor collection, declaration flag lookup, library analysis and state copying among
the costs. Samples are sparse (1–30 execution samples per process), allocation samples
are weighted estimates including JVM bootstrap, and cannot support precise phase
percentages. Frozen hierarchy allocation appears in accepted families; discovery
snapshots remain substantial. Large setup also spends time in opcode/state copying.
Profile runs never supply uninstrumented timing results.

Raw local evidence: sibling `interleave-103-evidence`; failed fixture/launch attempts
are retained separately and excluded from completed measurement series. Preliminary
timings use JDK26.0.2.1, macOS ARM64, fixed 512 MiB heap, SerialGC. Conditions files retain
actual JVM flags, OS, CPU count and start load average; this shared machine is not
an isolated performance host. Allocation uses the current thread's HotSpot counter;
GC counters cover the JVM and are sampled outside the timed complete-load call.

## Reproduction

Compile and materialize using the opt-in init script:

```sh
./gradlew --max-workers=1 -PpitestThreads=1 \
  -I docs/measurements/103-loader-measurement.gradle loaderMeasure \
  '-PloaderArgs=prepare|/absolute/evidence/corpus' \
  -PloaderLaunch=/absolute/evidence/launch.txt
python3 -B docs/measurements/103-loader-series.py baseline /absolute/evidence \
  --baseline-launch /absolute/evidence/launch.txt
python3 -B docs/measurements/103-loader-series.py profile /absolute/evidence \
  --baseline-launch /absolute/evidence/launch.txt
```

For comparisons, keep baseline compiled production classes immutable, then supply
separate launch files to `pairs --baseline-launch ... --candidate-launch ...`.
Both arms use identical test-runner classes and corpus. Five pairs alternate baseline/
candidate then candidate/baseline order; processes and families execute serially.
The evidence root is shared; `corpus/`, `baseline/`, `profile/` and `pairs/` are distinct child directories and each must be absent before its corresponding command. A failed process aborts the series; never overwrite
evidence or silently retry a favorable subset. Summaries include warmup trends,
first-load cost, individual process medians, allocation, GC and observable outcomes.

Ordinary JUnit and mutation coverage discovery do not execute this main-only runner.
No benchmark dependency, accepted-program cache, setup cache or rejection cache is added.

## Acceptance boundary

Loader speedups cannot establish the ≤150-minute full-reference goal. Keep all PIT
operators, covering tests, the180-minute cap and routine one-thread policy. Scoped
PIT must compare actual unchanged identities/statuses and record moved instruction
lineage without assigning kill credit to disappeared mutants. Final calibration still
requires two full references and two fresh four-shard trials on one immutable revision
and analysis profile; no unchanged three-hour experiment is authorized here.

## Frozen-hierarchy experiment: rejected

The initial five-pair trial failed the pre-change target. Arithmetic reductions were
`[2.7, -3.3, -1.5, 3.6, -1.3]%`; dispatch reductions were
`[-3.8, 17.7, 8.8, -6.8, 0.0]%`. Positive means faster. Allocation decreased, but
elapsed-time improvement was not repeatable beyond variation. **The production patch
is removed from this PR.** The exact rejected patch and compiled baseline/candidate
inventories remain in the external evidence directory as `candidate.patch` and
`*-production.json`. Original source was restored before final integrated verification.

The first runner serialized rejected locations without CSV quoting. That truncated
locations in its parsed summaries, although the raw CSV retains the complete text;
these initial rows supply exploratory timing only, not accepted outcome comparisons.
A failing parser regression reproduced the truncation, then the writer and parser
were fixed to quote outcomes and reject malformed/incomplete samples. Allocation
sampling was also tightened to exclude GC-counter instrumentation. These observations
are retained, not overwritten.

The corrected runner additionally compares artifact identity, sorted reachable
method/field identities and complete canonical setup state. Outside timing, each first
accepted load checks a literal actor result, repeats execution from an independent
initial state and verifies the initial state remains unchanged. Repeated-reference
execution reaches the existing256-opcode actor cutoff at value 25; the runner explicitly
asserts CUTOFF rather than silently increasing limits. Other actors terminate with
their specified results. This is repeated execution, not an independent strict replay
oracle; existing integration tests own strict replay.

One contract-validation attempt failed because it incorrectly expected all 40 repeated
calls to finish under 256 fuel. It is preserved as `failed-contract-pairs`; after the
assertion was corrected, **all five pairs** were run again, without selecting a subset.
The new series validates the runner and does not reopen the rejected optimization
decision. Every completed process retains one first load,10 warmups and30 recorded loads.

Corrected series (`interleave-103-evidence/final/pairs`), time reductions by pair:

| Family | Pair0 | Pair1 | Pair2 | Pair3 | Pair4 | Median allocation reduction |
|---|---:|---:|---:|---:|---:|---:|
| Arithmetic |5.2%|8.2%|-1.0%|3.6%|10.0%|20.9%|
| Repeated references |3.4%|-16.9%|-6.1%|-0.3%|0.2%|0.9%|
| Dispatch |−6.6%|−0.4%|13.4%|7.3%|−3.8%|6.8%|
| Monitors |1.4%|0.9%|15.8%|7.6%|3.6%|19.4%|
| Builders |−24.0%|−58.5%|−0.5%|4.8%|4.6%|3.5%|
| Clone/aliases |1.7%|1.7%|5.7%|3.1%|10.2%|8.2%|
| Large setup |3.6%|1.2%|15.7%|−2.2%|−1.7%|0.6%|
| Unsupported |−2.6%|−0.3%|5.9%|−4.6%|3.6%|0.0%|
| Inaccessible |−2.3%|0.4%|5.5%|−3.8%|−0.4%|0.0%|
| Malformed |0.2%|−0.5%|6.2%|1.0%|−3.0%|0.0%|

All100process outcome sets matched exactly, including rejection category/location.
The large builder regressions remain unexplained and are an additional reason to
reject adoption. Each arm observed five collections across reference processes and
five across large-setup processes; other timed families observed none. Counts cover
first/warmup/recorded loads together. Exact per-process GC milliseconds, allocation,
first-load times and early/late trends remain in `final/summary.json` and raw CSV.

No loader latency speedup or end-to-end mutation speedup is claimed. Declaration-flags
indexing and library call-target reuse have not been implemented. They remain conditional
on stronger attribution and a separately reviewable, measured candidate.


## Final diagnostic and PIT observations

A separate 3000-load JFR run per family excludes stacks outside `BytecodeLoader.load`,
so post-load assertions and formatting do not inflate loader attribution. Retained CPU
samples are still sparse for tiny inputs; counts are observations, not exact phase
percentages or elapsed durations.

| Family | Loader CPU samples | Hierarchy | Verification | Library analysis | Interpreted setup |
|---|---:|---:|---:|---:|---:|
| Arithmetic |16|2|5|0|2|
| References |237|123|13|0|2|
| Dispatch |78|25|5|0|17|
| Monitors |33|7|10|0|4|
| Builders |63|19|4|10|14|
| Clone/aliases |32|5|6|6|5|
| Large setup |124|2|6|1|104|

Remaining samples belong to input parsing, decoding and other admission work. Malformed
input had no loader CPU sample; unsupported and inaccessible inputs had seven each.
The hierarchy bucket includes member/ancestor lookup and discovery snapshots, not just
frozen construction. The failed candidate shows why that bucket cannot be treated as
entirely removable. Weighted sampled allocation is in `final/profile/attribution.json`;
exact current-thread load allocation remains in the uninstrumented CSVs. JFR recordings
and printed attribution are separate from the timing series.

Fresh-JVM complete first-load ranges across both corrected arms were arithmetic
40.0–41.6 ms, references 57.5–61.1, dispatch 49.1–52.4, monitors 42.5–45.1,
builders 49.5–50.4, clone/aliases 44.4–49.6, large setup 58.9–62.2,
unsupported 18.0–19.1, inaccessible 20.5–22.0 and malformed 2.6–2.9 ms.
Neither process launch nor a cold filesystem is implied. Early/late recorded median
ratios still range from 1.06 to 1.70 by family, confirming persistent warmup effects.
Timed GC milliseconds across both arms totaled 20 for references and 13 for large
setup, zero for the other families; these are JVM-wide counter deltas.

Representative PIT used the complete `BytecodeHierarchy` class, unchanged test sources,
all configured operators (including `NON_VOID_METHOD_CALLS`) and all eligible covering
tests. Both runs used the supported serialized wrapper with one worker/minion:

```sh
python3 -B tools/mutation.py local --classes dev.samhb.interleave.bytecode.BytecodeHierarchy
```

Baseline and rejected candidate both completed successfully: **332 identical mutant
identities/statuses: 264 KILLED, 36 SURVIVED, 32 NO_COVERAGE**, with no timeout/error status.
`read_report` performed strict XML parsing and complete dictionary equality. All 264
inherited kills remain; no mutant disappeared or received new kill credit. The mutated
class itself is byte-identical, so no instruction lineage mapping is needed within
this scoped population. Loader instructions outside this selector were not censused.
PIT elapsed analysis was 220 versus 219 seconds (Gradle 225 versus 224 seconds). One
ordered observation cannot establish a throughput improvement. No tests/operators
were removed to obtain it. Logs, completed XML and `pit-comparison.json` are retained
at the evidence root. Full loader PIT and full-reference calibration were not run.

## Reproducing both implementations

Raw samples are retained locally, not remotely archived. The entire rejected source
patch appears below so reproduction does not depend on access to that local directory.
Use a clean checkout of this PR (whose production source matches the named baseline),
a JDK 26 Gradle launcher, and a new absolute evidence directory. Preserve the same
corrected runner classes in both arms. These commands build and freeze only production
classes; ordinary test bytecode remains common to both launch configurations.

```sh
export TASK_EVIDENCE=/absolute/new-evidence
./gradlew --max-workers=1 -PpitestThreads=1 \
  -I docs/measurements/103-loader-measurement.gradle loaderMeasure \
  "-PloaderArgs=prepare|$TASK_EVIDENCE/corpus" \
  "-PloaderLaunch=$TASK_EVIDENCE/launch.txt"
cat > "$TASK_EVIDENCE/freeze.py" <<'PYTHON'
import pathlib, shutil, sys
root = pathlib.Path(sys.argv[1])
arm = sys.argv[2]
source = pathlib.Path.cwd() / 'build/classes/java/main'
target = root / (arm + '-main')
shutil.copytree(source, target)
launch = (root / 'launch.txt').read_text()
(root / (arm + '-launch.txt')).write_text(launch.replace(str(source), str(target)))
PYTHON
python3 "$TASK_EVIDENCE/freeze.py" "$TASK_EVIDENCE" baseline
python3 - "$TASK_EVIDENCE" <<'PYTHON'
import pathlib, sys
text = pathlib.Path('docs/measurements/103-loader-efficiency.md').read_text()
patch = text.split('```diff' + chr(10), 1)[1].split('```', 1)[0]
(pathlib.Path(sys.argv[1]) / 'candidate.patch').write_text(patch)
PYTHON
git apply "$TASK_EVIDENCE/candidate.patch"
./gradlew --max-workers=1 -PpitestThreads=1 compileJava
python3 "$TASK_EVIDENCE/freeze.py" "$TASK_EVIDENCE" candidate
git apply --reverse "$TASK_EVIDENCE/candidate.patch"
python3 -B docs/measurements/103-loader-series.py pairs "$TASK_EVIDENCE" \
  --baseline-launch "$TASK_EVIDENCE/baseline-launch.txt" \
  --candidate-launch "$TASK_EVIDENCE/candidate-launch.txt"
python3 -B docs/measurements/103-loader-series.py profile "$TASK_EVIDENCE" \
  --baseline-launch "$TASK_EVIDENCE/baseline-launch.txt"
```

Run each command only after the preceding one succeeds; if interrupted while the patch
is applied, reverse it before resuming normal work. The two launch files use frozen
production directories even after source restoration. Fixtures are hash-checked before
each arm. First-load timing is inside the Java process and excludes process startup;
`*-process.json` separately records inclusive process wall time and load averages.
The final profiler uses 3000 recorded loads per family. Its CPU/allocation stacks
exclude post-load assertions, execution, formatting and JVM-only bootstrap work.
Sample counts and weighted allocation remain estimates, not exact phase durations.

Exact exploratory failure locations under the local evidence root are `fixtures/`
(fixture-forging failure), `failed-launch-baseline/` (missing Java executable), and
`failed-contract-pairs/` (actor-fuel expectation). Completed exploratory observations
remain under `baseline/`, `pairs/` and `profile/`; corrected comparisons are under
`final/pairs/`. No favorable subset replaces a complete series.

## Rejected candidate patch

```diff
diff --git a/src/main/java/dev/samhb/interleave/bytecode/BytecodeLoader.java b/src/main/java/dev/samhb/interleave/bytecode/BytecodeLoader.java
index 85016f1..151ca3a 100644
--- a/src/main/java/dev/samhb/interleave/bytecode/BytecodeLoader.java
+++ b/src/main/java/dev/samhb/interleave/bytecode/BytecodeLoader.java
@@ -203,8 +203,9 @@ final class BytecodeLoader {
             if(classes.size()!=knownClasses){pending.addAll(visited);visited.clear();}
         } while(!pending.isEmpty());
         validateHierarchy();
+        var frozenHierarchy=hierarchy();
         // Parsing is not verification. Never let the default reflection resolver participate.
-        var verifier=ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(this::hierarchy));
+        var verifier=ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(descriptor->hierarchy(frozenHierarchy,descriptor)));
         for (ClassModel type : classes.values()) {
             List<VerifyError> errors=verifier.verify(type);
             if (!errors.isEmpty()) throw problem("MALFORMED",errors.getFirst().getMessage(),null);
@@ -212,12 +213,12 @@ final class BytecodeLoader {
         boolean implicitExposed=methods.values().stream().anyMatch(decoded->decoded.code.exceptionHandlers().stream()
             .anyMatch(handler->!decoded.metadataCleanup(decoded.target(handler.handler()))));
         for(var decoded:methods.values()) {
-            BytecodeVerifier.monitors(decoded,hierarchy());BytecodeAccessVerifier.validate(decoded,hierarchy(),fields,implicitExposed);
+            BytecodeVerifier.monitors(decoded,frozenHierarchy);BytecodeAccessVerifier.validate(decoded,frozenHierarchy,fields,implicitExposed);
         }
         checks.sort(Comparator.comparing((BytecodeProgram.Check c)->c.method().owner())
             .thenComparing(c->c.method().name()).thenComparing(c->c.method().descriptor()));
         var program=new BytecodeProgram(model,methods,fields,new ArrayList<>(actors.values()),checks,
-            new ArrayList<>(classes.keySet()),limits,digest(),null,hierarchy(),intrinsics);
+            new ArrayList<>(classes.keySet()),limits,digest(),null,frozenHierarchy,intrinsics);
         BytecodeLibraryAnalysis.validate(program);
         var state=BytecodeState.beforeSetup(program); state.start(BytecodeState.SETUP,methods.get(constructor),List.of(BytecodeState.FIXTURE));
         while (state.executions.get(BytecodeState.SETUP).phase!=BytecodeState.Phase.TERMINATED) {
@@ -227,7 +228,7 @@ final class BytecodeLoader {
                 throw problem("SETUP",execution.fault!=null ? execution.fault.type() : execution.cutoff.reason(),
                     execution.fault!=null ? execution.fault.location() : execution.cutoff.location());
         }
-        return new BytecodeProgram(model,methods,fields,program.actors,checks,program.classes,limits,program.artifactDigest(),state,hierarchy(),intrinsics);
+        return new BytecodeProgram(model,methods,fields,program.actors,checks,program.classes,limits,program.artifactDigest(),state,frozenHierarchy,intrinsics);
     }

     /**
@@ -674,12 +675,13 @@ final class BytecodeLoader {

     /**
      * Metadata-only hierarchy; unknown names never fall through to a reflection resolver.
+     * @param hierarchy final frozen metadata after discovery and validation
      * @param descriptor queried class type
      * @return explicit trusted/application hierarchy
      */
-    private ClassHierarchyResolver.ClassHierarchyInfo hierarchy(ClassDesc descriptor) {
+    private static ClassHierarchyResolver.ClassHierarchyInfo hierarchy(BytecodeHierarchy hierarchy,ClassDesc descriptor) {
         String name=descriptor.descriptorString();name=name.substring(1,name.length()-1);
-        var type=hierarchy().metadata(name);
+        var type=hierarchy.metadata(name);
         if((type.flags().flagsMask() & ACC_INTERFACE)!=0)return ClassHierarchyResolver.ClassHierarchyInfo.ofInterface();
         return ClassHierarchyResolver.ClassHierarchyInfo.ofClass(type.superclass().map(c->c.asSymbol()).orElse(null));
     }
```


## Review fixes and verification

Actual CodeRabbit CLI 0.8.1 reviewed the six implementation/specification files and
completed with three minor findings and one trivial finding. All four were addressed:
main has a complete invocation example; the first actor's canonical state is included
in the cross-arm outcome comparison; requested row counts and indexes are validated;
and each complete sample is flushed outside timing instead of being retained until
process exit. Regression tests cover a missing final row, a quoted rejection location,
changed published state, missing/changed paired observations and profiler attribution.
An actual interrupted million-load invocation retained 22 completed rows and was rejected
as incomplete (`interrupted-smoke/result.md`). No partial run is reported as complete.

After those writer/observation changes, another complete five-pair series was run to
verify the final runner, with all 100 process outcome sets equal, including post-actor
canonical state. It is retained separately as `reviewed/pairs`, not substituted for
prior observations. The optimization decision remains rejected: arithmetic reductions
were `[1.0,11.4,-8.4,5.4,7.9]%` and dispatch reductions were
`[16.2,5.5,6.9,4.3,-8.6]%`, still failing the target. No favorable rerun was selected.
The earlier three-series observations and failed attempts remain visible.

Final integrated checks on restored production sources:

- `./gradlew --max-workers=1 -PpitestThreads=1 build javadoc`: passed 2354 Java tests,
  zero failures/errors/skips,91 Python tests and strict Javadoc. Production class-byte
  inventory matches the original baseline exactly (`integrated-result.json`).
- After review fixes, `testClasses mutationToolTests javadoc` with both required flags:
  passed compilation,92 Python tests and strict Javadoc. Ordinary tests do not execute
  the opt-in measurement main; its final behavior is checked by the full paired series
  and actual interrupted-process self-check.
- `BYTECODE_DIR=build npm test --prefix docs`: 18 normalization checks and 321 browser
  assertions pass against fresh non-PIT artifacts. The sandbox initially denied the
  local HTTP listen socket; the authorized host retry passed (`browser-checks-host.log`).
- Staged secret scan and whitespace checks pass. No standalone Python linter is configured
  or installed; syntax and evidence regressions are checked by the actual tool suite.

Both Gradle checks used a JDK 26 launcher. A default JDK 27 launcher initially failed on the
Groovy init script with unsupported class-file major 71; no build/toolchain policy was
changed. Hardware is Mac16,13, 10 logical CPUs, 16 GiB installed memory; the JVM heap is
fixed 512 MiB. Power/thermal state, CPU placement and filesystem cache are uncontrolled.
Allocation counters do not measure peak resident memory. `analysis-profile.json`
retains runner hashes and hardware limitations. Manifest SHA-256 is
`498b0a5650daf1f69a70fcb0829354404968403902e736c3bea78a22589b5fe4`.

No production hierarchy optimization, CLI seam, mutant-hardening batch, full loader
census or remote full-reference/shard calibration is completed by this PR. No claim
that 150 minutes is achievable follows from these measurements. The next sequential
work package awaits review of this measurement result.


Independent reader testing initially found incomplete freeze/reproduction instructions,
missing check results and ambiguous output-directory ownership. The embedded patch,
complete commands, local-only evidence paths and actual results above resolved those
findings; the same independent reader reported no remaining concrete contradiction.
Connected-code Ponytail review traced the opt-in task, fresh process launch, byte
manifest verification, complete-load interval, outcome comparison, profile filtering
and ordinary test discovery. No production implementation or dependency is added.

A final evidence-parser regression also covers an interrupted process with an otherwise
complete 30-row sample file. Process records now preserve requested repetitions and an
incomplete marker before launch, becoming complete only after successful exit. Twenty
additional final-runner processes (both implementations, all ten families) validated
those markers and exact outcomes (`completion-marker-smoke`). Previous completed
series retain their original process metadata; it is not rewritten. A separate final
3000-load profile is retained under `reviewed/profile`; its loader CPU sample totals
are 18 arithmetic, 213 references, 79 dispatch, 33 monitors, 77 builders, 27 clone/aliases,
120 large setup, 7 unsupported, 7 inaccessible and 2 malformed. These diagnostic observations
do not change the rejection or substitute for uninstrumented timing.


The second actual CodeRabbit review covered all seven changed files and completed with
one major and one minor finding, both in launch-file preparation. Both were reproduced
and fixed: missing parent directories are created without pre-creating the corpus, and
launch files use exclusive creation. The nonexistent-root preparation failed before
the fix and passed afterward with an identical corpus manifest. An actual old-init
invocation overwrote an owned sentinel before failing on the existing corpus; the
fixed-init invocation rejected the request and preserved the sentinel. These bounded
Gradle regression checks are retained as `gradle-launch-{red,green}.log` and
`gradle-sentinel-{old,fixed}.log`. The two-review limit is exhausted; these final small
fixes were verified directly rather than submitted for a third external review.

Final integrated `build javadoc` after all review fixes also passed: 2354 Java tests,
92 Python checks, zero failures/errors/skips, strict Javadoc and unchanged production
class bytes (`final-integrated-result.json`, `final-integrated-build.log`).

## PR 166 feedback: failed process without samples

The [review comment](https://github.com/SamuelIVX/interleave/pull/166#discussion_r4902807275)
identified a summary-only gap: a JVM that failed before creating `samples.csv` left an
explicit incomplete process record, but CSV discovery omitted that process. An earlier
completed family could therefore make the summary command succeed with partial evidence.

Summary now scans process records independently and rejects any explicit `completed: false`
before aggregating samples. Historical records without a completion field remain supported.
A nested completed-family/failed-marker regression failed against merged `7553c70` and
passes with the fix. The real summary CLI also exits unsuccessfully without writing
`summary.json` for this case, then succeeds when given the historical record shape.

Validation: all 93 Python tool tests pass. No Java, browser, PIT or measurement rerun was
needed for this Python-only feedback fix. No new CodeRabbit CLI review was run, following
the selective policy for small existing-review corrections. Original measurement outcomes,
the rejected optimization and the incomplete full-reference calibration remain unchanged.

The [follow-up review](https://github.com/SamuelIVX/interleave/pull/167#discussion_r4905149783)
found that a family directory can itself be the summary root. Its process record is
then a sibling outside the recursive scan. The sample-associated completion check is
retained alongside the independent scan. A new regression failed before restoration;
explicit failure now rejects while completed and historical records remain accepted.
All 94 Python tool tests and the actual family-root summary CLI checks pass.

PR167 CI run `49135838802` passed default mutation after the dependency-download retry,
but baseline affected shard0 failed the strict non-assertion gate with three TIMED_OUT
mutants; the aggregate gate correctly failed downstream. Baseline and candidate shard0
have identical 2511 identities. Their only status differences are these baseline
timeouts versus candidate SURVIVED observations, with byte-identical affected classes:

| Class / method | Operator | Index / block |
|---|---|---|
| `ReportWriter.writeJson` | `MathMutator` |57 /12|
| `BytecodeMethod.metadataCleanup` | `ConditionalsBoundaryMutator` |32 /7|
| `BytecodeEvidence$Identity.<init>` | `NonVoidMethodCallMutator` |30 /9|

Both shards retain 2222 assertion-backed kills; baseline has 233 survivors, 53 uncovered
and 3 timeouts, while candidate has 236 survivors and 53 uncovered. The timeout root cause
is not established by available resource telemetry. These observations do not validate
the failed baseline or count timeouts as kills. Raw logs/XML and diagnostic comparison
are retained under `interleave-103-evidence/pr167-{baseline0-failure,candidate0-pass}`
and `pr167-timeout-comparison.json`. No timeout/operator/test policy is changed, and
no favorable retry replaces the failed results. The review-fix push requires fresh CI.
