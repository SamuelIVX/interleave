<!-- Spec98 implementation, preservation argument, measured local diagnostics and acceptance limits. -->
# Exact bytecode context-bounded search

## Scope and baseline

Implementation starts from verified merged main5426b583b0093799b0d9fc5d587d703a1ce5d6df (PR152),
in isolated interleave-bytecode-cbs, branch feat/bytecode-cbs. PR155's calibrated fresh paired CI gate
is adopted. Per Spec102, fresh pinned-base/candidate CI evidence supplies full baseline/candidate
build, strict Javadoc, tests and separate default/affected mutation acceptance. No old calibration or
97B mutation count is relabeled as Spec98 acceptance. Full new-PR CI remains pending.

The first public CBS regression failed before production edits: runBytecode rejected CONTEXT_BOUNDED
(cbs-red.log). Production introduces no target language operations or host-execution fallback.
Existing source/JSON CBS continues through ContextBoundedExplorer unchanged; the narrow bytecode route
uses BytecodeExplorer's existing scheduler/executor/observation seams rather than source Configuration.
The shared domain vocabulary stays in CONTEXT.md.

## Owned search and preservation argument

CBS retains the exact product (complete canonical bytecode state, last original actor, accumulated
preemption cost). The minimum reachable cost is represented alongside higher-cost contexts. This
implementation deliberately does not discard higher-cost contexts through minimum-cost dominance:
positive-behavior dominance alone cannot establish cutoff equivalence. It needs no second walk of a
pruned region or optimistic assumption about which omission a later path would expose.

The eight context bytes are search membership only. They do not change the interpreter's canonical
model payload, source PCs, object identities, instruction fuel or public state snapshots. Exact hash
buckets still compare complete payloads, now including context for CBS. Reported CBS state counts
are admitted product positions, not unique heaps. DFS uses its original canonical membership.

For a committed state and last actor, enabledness comes from the same pure scheduler probe used for
execution. Choosing the same actor costs zero. Choosing a different actor costs one exactly when the
prior actor remains enabled; absence from enabled choices makes the switch forced and free. Pending
return/failure/fuel-cutoff events remain enabled until delivered. Initial selection costs zero.

Induction over the schedule establishes the cost invariant: the root has last=-1/cost0, and every
admitted successor adds exactly that deterministic increment and records the selected actor. Equal
full product positions therefore have identical enabled choices, future cost increments, observation
results and modeled resource behavior. Pruning only equal positions preserves their entire future
outcome set. Distinct cost/last positions remain separate, including a higher-cost prefix whose next
choice is over-bound while a lower-cost visit permits it. This establishes preservation without
assuming that lower-cost completion removes higher-cost bounded incompleteness.

Before an over-bound choice, search records a PREEMPTION_BOUND outcome at the omitted actor's real
probe method/BCI, with limitK, required1, remaining0 and that actor as budget owner. It does not call
advance, mutate target state, consume fuel, allocate or append an executed selection. The committed
prefix snapshots remain unchanged. Search continues other alternatives. Actual actor fuel cutoffs
still execute/deliver according to runtime state and end their prefix; actors are never frozen.

The opcode executor, batching boundaries and pure checks are unchanged. Thus the previously reviewed
batching preservation argument is unchanged for execution/observations. CBS costs are defined at the
selected scheduling granularity: tests compare REFERENCE with REFERENCE and BATCHED with BATCHED,
never infer context-bound equivalence between them.

Each iterative bound constructs a fresh explorer/membership store. State counts and external time
allowances cover all attempted bounds; only the selected iteration's witnesses are returned. A real
failure/deadlock stops deepening, and external interruption stops with original incomplete evidence.
The reported failure bound is observed; it is not a globally shortest schedule or an unconditional
minimum after interruption. Repeated/concurrent runs share immutable metadata but no execution state.

## Evidence and consumers

BYTECODE schema4 adds exact CONTEXT_BOUNDED identity and the actual iteration's maxPreemptions;
DFS continues producing schema3. The existing DFS Identity constructor is retained. Schema4 requires
SC5 and a CBS bound; old JSON identities omit the nullable field and retain their canonical shape.
Older readers reject schema4 rather than silently interpreting it as DFS. Native streams retain the
existing writer-build-specific compatibility contract; use the producer to export portable JSON.

Strict replay recomputes enabledness, last actor and cost before every executed transition. It rejects
an executed over-bound choice. A preemption omission is accepted only at a nonterminal prefix with
both actors enabled, a different omitted actor, exhausted context allowance, and an exact matching
owner/location/limit/required/remaining terminal. All original snapshot, artifact, check, monitor and
operation authentication remains. External interruptions authenticate their real prefix and retain
separate replay observations without upgrading the original verdict.

Runner/CLI support exact DFS or CBS with declared checks and owned storage. CLI defaults to DFS;
CBS bound defaults2. Explicit CBS-only options on DFS, invalid/negative/overflowed bounds, unsupported
strategies/stores and generic callbacks reject before loading or invocation. Reports, attestation and
viewer retain requested/effective strategy, EXACT precision, selected iteration bound and cutoff
prefixes. The viewer validates schema/shape but does not claim to execute strict replay.

## Independent tests and local measurements

BytecodeCbsOracleTest independently enumerates every tiny schedule prefix without membership or
cost dominance. It uses the common opcode/scheduler semantics but its own remaining-budget recurrence.
Bounds0/1/2 match normalized outcomes for independent writes, local work, nested/reentrant monitors,
arithmetic faults and pending terminal events. Fuel-sensitive infinite local work competes with
ALWAYS-check failure and preemption omissions; omitted actors retain zero instructions/allocations.
Fixed seed9802026 generates five small straight-line fixtures. No generated mismatch was found,
so there is no shrunk counterexample or invented saved regression from that generator.

For two empty actors, each has four phases. Separate Python enumeration of the finite phase product,
with last actor and cost, gives the following literal expectations, independently of Java encoding:

| Bound | Product states | Executed transitions |
|---|---:|---:|
| 0 | 13 | 12 |
| 1 | 29 | 30 |
| 2 | 41 | 48 |

Those tests retain incompleteness at bound2, including the distinct cost contexts reached by
B1,A1,A2 and A1,B1,A2; a lower-cost visit does not erase the higher-cost omission obligation.
The complete schedule-prefix oracle independently corroborates normalized cutoff/completion sets.

Fresh single-run BATCHED diagnostics from the test JVM:

| Fixture | Bound0 states/transitions | Bound1 states/transitions | Bound2 states/transitions |
|---|---:|---:|---:|
| Two independent write sequences | 21/20 | 69/74 | 109/144 |
| Local computation then shared write | 17/16 | 47/50 | 71/90 |
| Nested/reentrant shared monitor | 35/34 | 131/141 | 251/310 |
| Dynamic arithmetic fault | 13/12 | 40/41 | 61/76 |

Raw per-mode/bound state, transition, encoding call/byte and elapsed-nanosecond diagnostics are in
build/bytecode-cbs-measurements.json. These are tiny functional-test samples on Sam's macOS machine,
using Homebrew OpenJDK26.0.2.1, without controlled warmup or isolated load; elapsed values are not a stable performance benchmark,
a reference-versus-batching equivalence claim, a speedup target, or a DPOR measurement. Key storage
still has the existing64MiB payload safety budget. Exact product retention can cost more than a
proven minimum-dominance implementation; that optimization is unnecessary for this correctness slice.

## Verification and remaining gates

One integrated build and strict Javadoc pass in1m25s:2261 Java tests, zero failures/errors/skips,
plus56 Python tooling tests. The build includes unchanged source/JSON/CBS/symmetry contracts and
current-jar CLI/library tests. Focused red/green, oracle, iterative/resource and consumer runs pass.
Fresh Java artifacts cover zero-bound CBS, iterative violation, reports and CLI. Browser checks pass171/171 using fresh Java-produced CBS and legacy artifacts. Focused mutation
feedback and actual CodeRabbit review are pending. Fresh-reader testing found a stale README
phase-exclusion sentence, clarified preemption-cost wording, and labeled the spec-publication-only
guidance historical; all three documentary corrections are applied.

Raw local logs are in sibling interleave-98-evidence. No local full PIT, JPF compatibility experiment,
DPOR reduction measurement, weak-memory work or later phase is performed. New-PR fresh paired CI
must establish complete default/affected mutation results and inherited-kill preservation; scoped
feedback cannot supply those aggregates. After publishing the PR, report its link and stop.


## Review and scoped-feedback checkpoints

The first complete scoped BytecodeExplorer diagnostic (one class, all configured eligible tests and
operators, one worker) ran in2m28s:154 KILLED/11 SURVIVED/2 NO_COVERAGE of167, with no error statuses.
Negative-bound rejection, a positive one-day deadline and first-omission retention assertions then
killed six additional mutants. The second scoped checkpoint ran in2m10s:160 KILLED/5 SURVIVED/
2 NO_COVERAGE of167. Raw XML/identities are archived as scoped-mutations.xml and
scoped-final-mutations.xml; summaries retain every residual. These are scoped diagnostics, not a
whole-project score or complete current-input acceptance. The later deadline/replay/consumer review
regressions change eligible tests again; fresh paired CI must analyze those final inputs.

Remaining survivors remove the explicit budget null check, loop-boundary stopReason call, defensive
BLOCKED-result access, hash prefilter, or observer-outcome kind access. Two uncovered mutations remove
loop-boundary/cancellation interrupt calls. Removing the hash prefilter preserves exact full-payload
comparison while changing performance; defensive/rare interruption paths are not assertion-covered
by this checkpoint. None is credited as killed or silently excluded. No claim of inherited-kill
preservation is made before the fresh base/candidate comparator. No third local PIT is run merely to
manufacture a final-input aggregate; that complete gate belongs to CI.

Actual CodeRabbit CLI completed22 files with three findings. Independent dispositions:

- Valid minor: subtracting elapsed time from Long.MIN_VALUE duration can overflow into a future
  allowance. The deterministic remainingTime arithmetic seam reproduced this before the correction;
  expired/nonpositive allowances now stop before subtraction and backward elapsed readings are
  clamped. Tests verify zero admitted states/choices for an expired real run without sleeps or an
  injected target/host execution fallback.
- Major CBS-selection concern: current BenchmarkHarness.runBytecode already admits CBS, including
  bound0. No restrictive production guard is removed. Explicit CLI bound0 with iterative mode both
  off/on and mixed DFS/CBS row labels are verified by focused regressions.
- Trivial randomized benchmark-order request: not adopted. The report harness emits deterministic
  rows and the recorded samples are functional diagnostics, not a controlled timing comparison.
  Adding sampling/order policy would expand scope. A mixed-selection test retains one correctly
  labeled row per supported strategy.

The report avoids a null bound label on DFS; the owned runtime rejects irrelevant explicit CBS limits
on DFS. Additional strict replay checks reject forged omission location/owner/limit and authenticate
current-producer native transport. Final integrated/browser verification and follow-up actual CLI
review remain pending at this checkpoint.


## Final local validation and publication boundary

The post-review integrated build and strict Javadoc pass in1m12s:2262 Java tests, zero failures/errors/
skips, plus56 Python tooling tests. The final browser/normalization suite passes171/171 against
fresh unmutated artifacts regenerated after PIT. Viewer import also rejects conflicting duplicated
bound metadata. No public bytecode bitstate/DPOR/symmetry or relaxed-memory selection was added.

The actual follow-up CodeRabbit CLI completed22 files with four findings (three major verification
concerns and the repeated trivial benchmark-order request). Independent dispositions:

- Main/BenchmarkHarness settings forwarding already exists: strategy, maxPreemptions and iterative
  mode reach InterleaveRunner and the selected BytecodeRuntime overload. Real CLI/report/JAR tests
  verify zero-bound CBS identity and explicit iterative use; no DFS fallback or empty report occurs.
- OpcodeExecutor.probe already handles non-RUNNING pending phases before opcode dispatch, returning
  READY with the current frame or retained event location. That branch only reads state and allocates
  host diagnostic metadata; it mutates neither fuel nor target state. The empty-actor phase-product
  counts and bound1 oracle cover those prefixes. No probe-path change is warranted.
- TraceRecord.fromJson delegates to BytecodeTraceJson's validated DTO construction, which uses the
  updated BytecodeEvidence/Identity constructors and retains maxPreemptions=0. Producer schema4 JSON
  import and strict replay already pass in BytecodeCbsReleaseTest. No parallel parser is added.
- Execution-order randomization remains declined for the documented scope reason; deterministic
  mixed-row labeling and per-strategy bound retention are tested.

Both CLI invocations are real completed reviews, not ordinary-review substitutes; raw NDJSON is
coderabbit.ndjson and coderabbit-followup.ndjson. The valid overflow finding was fixed with red/green
regressions; the other findings were independently checked rather than applied blindly. The final
small viewer metadata consistency check receives ordinary review and passing browser tests without
an unbounded review loop. Fresh-reader corrections, local Markdown links, diff checks and the secret
scan pass. Existing source/JSON/replay/symmetry regressions remain enabled.

Full current-input paired CI acceptance, default/affected mutation aggregates, inherited-kill matching
and any unmatched-method dispositions remain the new PR's remote gate. Local scoped counts above
remain checkpoint diagnostics. No watcher starts after publication, no resource limit is increased,
and Spec99 or other deferred work does not start from publishing this PR.


## PR156 review and first CI correction

[Run46813990468](https://github.com/SamuelIVX/interleave/actions/runs/46813990468), head2108190 and
merge candidate7cafbefc2c1e4626bdfca81a69da358d16513742 against base5426b58, failed three checks.
The ordinary build/default mutation checks and seven of eight affected assignments passed. This
failed run establishes no complete candidate acceptance or inherited-kill preservation.

- Visualizer compatibility could not open build/bytecode-cbs-zero.json. Its filtered producer command
  omitted BytecodeCbsReleaseTest.cbsConsumersRetainLimitsAndPrecision, although local full tests had
  generated those files. Add that exact producer without removing existing selections.
- Candidate affected shard0 correctly failed R6 on one TIMED_OUT: BytecodeMethod.handler,
  descriptor(List,int,String,BytecodeHierarchy)int, ConditionalsBoundaryMutator,index27/block10.
  It changes the handler interval's exclusive end to inclusive. Diagnostic XML contains1618 KILLED,
  239 SURVIVED,481 NO_COVERAGE and1 TIMED_OUT, not an accepted score. The52m46s job was below the
  unchanged180-minute cap; this was a per-mutant timeout, not job-limit exhaustion. The log lists
  blockedAttemptsConsumeNothing first in eligible order; it reports no completed test for this mutant.
  This establishes timing-sensitive detection, not a proven infinite loop or a measured compiler cause.
- The affected gate then correctly rejected the failed analysis dependency and retained diagnostics.
  Its logic is unchanged; no missing validated-artifact workaround or favorable partial union is used.

Supplement blockedAttemptsConsumeNothing with direct half-open handler-range assertions on its real
compiled catch-all metadata before loading/execution. Test both inclusion at tryStart and exclusion at
tryEnd in each single-entry candidate list; retain all original monitor/fuel assertions. No production
interpreter or mutation harness changes are required. The actual targeted boundary-mutator diagnostic
passes in1m18s:3 KILLED/2 SURVIVED/0 NO_COVERAGE of5, no error statuses. The exact failed identity is
KILLED by blockedAttemptsConsumeNothing after5 selected tests. The temporary external init script
narrows only class/mutator diagnostics; source operators, eligible-test filter and timeouts are unchanged.
These counts are not default/affected acceptance or a final-input aggregate.

The one CodeRabbit web comment is valid: schema1 skipped the PREEMPTION_BOUND context rule. Move the
version-independent rule outside the version>=2 owner-validation branch, retaining legacy ownership
compatibility. New normalization regressions reject forged schema1 terminal and replay-observation
preemption cutoffs while valid legacy records and schema4 bound0 evidence remain accepted. The new
regression failed before the change and passes after it.

Verification uses the actual workflow producer selection and browser environment, parsed from the
workflow, with all four prior CBS artifacts moved aside first. Fresh generation passes82 selected Java tests in11s, without failures/errors/skips; all
required CBS artifacts exist, normalization passes, and real browser checks pass395/395. The isolated
handler test, actual PIT diagnostic, checksum-verified actionlint, diff and ordinary review pass.
The complete existing Spec98 CodeRabbit evidence remains; another CLI run is skipped for this minor
feedback/configuration/test patch. No redundant full local Gradle/PIT or strict Javadoc rerun is needed
for unchanged production Java. Raw evidence is feedback-* in sibling interleave-98-evidence, including
failed-candidate0, failed-diagnostics and ci-failed.log.

Fresh complete paired CI is required after these eligible-test changes. Keep the old failed run,
all non-assertion statuses and uncovered/surviving counts honest; no timeout increase, cached old
population substitution or CI watcher is introduced.
