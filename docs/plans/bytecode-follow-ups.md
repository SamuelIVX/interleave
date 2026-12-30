<!-- Consolidated post-bytecode follow-up sequence; planning does not change the released profile. -->
# Bytecode follow-ups: verification, efficiency and broader execution

## Purpose, authority and current state

This is the consolidated follow-up plan selected by Sam after the bytecode implementation through
Spec 101. It combines the test/performance audit with the subsequently selected broader workstreams.
It owns their ordering and planning status. The [bytecode contract](bytecode-contract.md) and approved
milestone specifications still own current execution semantics; [CONTEXT.md](../../CONTEXT.md) owns
domain vocabulary. This document is a planning inventory, not an executable specification for every
future capability.

**Baseline:** remote `main` at `927417b` (through [PR #231](https://github.com/SamuelIVX/interleave/pull/231), `F03` cost baseline & `F04` copy-once scratch). Historical planning baseline was `16c39c6` / PR #161. Verify remote `main`, PR state and current source before resuming any row.

**Sequence:** PR #161 (`F01`), `F03`, and `F04`–`F12` are merged/complete (`F04` in [PR #231](https://github.com/SamuelIVX/interleave/pull/231); `F05`–`F12` through [PR #230](https://github.com/SamuelIVX/interleave/pull/230), `v0.2.0`). `F02` unsharded single-threaded calibration is closed as superseded by the adopted 4-shard CI acceptance; `F03` cost baseline and contract/responsibility audit are complete; `F13`–`F16` dispositions are recorded below. Publish each PR, report its link and stop for Sam's review/CI/merge updates.

The wider workstreams are now **queued for planning**. This supersedes older statements that they
are unselected for future consideration, including roadmap #11, but does not silently enable them
in the released interpreter. Unrelated parked roadmap tasks remain parked. Each expansion needs its
own approved specification and compatibility/proof gates before implementation. Research rows can
conclude that an approach is unsuitable; selection does not promise that a feature is feasible.

## Evidence and audit conclusions

| Evidence | Established result | Limit |
|---|---|---|
| Implementation | Bytecode milestones 94A–101 are merged through PR #159 | Merge is not proof of the outstanding changed-protocol calibration |
| Saved PR #161 build | 2,338 Java tests across 197 suites; 342 tests in 48 bytecode-package suites; integrated build 1m17s | Existing candidate results, not a fresh main baseline; CLI/report/harness tests outside that package also protect bytecode |
| Pinned JPF experiment | 26 probes and both common lost-update/deadlock comparisons accepted | Finite compatibility, not whole-language/JMM equivalence or a performance benchmark |
| Compiler matrix | JDK 26 javac targets releases 17/21/26, with supported and intentionally rejected constructs | Three target releases, not three independently installed compiler implementations |
| Restricted DPOR | Written preservation argument and eligible-fixture reduction recorded | Conservative admission/fallback remains intentional |
| Calibration run 47980590442 | Eight shard trials passed; both full references exceeded the existing 180-minute cap | Calibration incomplete; no complete reference acceptance inferred |
| PR #161 scoped PIT | Same 41 identities/statuses: 31 KILLED, 9 SURVIVED, 1 NO_COVERAGE; local wall time 5m07s to 4m02s | One sequential scoped pair; no full-reference runtime guarantee |
| Larger heap/sharedness costs | Small heap fixtures measured | Larger-graph scaling and proposed runtime speedups remain unmeasured |

Primary records: [101 integration](../measurements/101-bytecode-bitstate.md),
[JPF compatibility](../measurements/101-jpf-compatibility.md),
[102 verification](../measurements/102-ci-first-mutation-verification.md),
[95 heap measurements](../measurements/95-bytecode-heap.md), and
[99 DPOR preservation](../measurements/99-bytecode-dpor.md). PR #161 contains its newer compiler-reuse
evidence; do not treat the base branch's ledger as already containing that unmerged patch.

### Test count is not the optimization target

A test supplies a bounded program; the checker explores its schedules. There is no requirement for
one JUnit test per interleaving. Conversely, a green suite does not prove every Java interleaving
correct: admitted semantics, bounds, independent comparisons and preservation arguments matter.

No whole bytecode test was proven redundant by the audit. Similar fixtures protect different contracts:

| Test family | Responsibility to preserve |
|---|---|
| `BytecodeBatchingOracleTest` | Reference/batched normalized outcomes, terminal competition and sharing histories |
| `BytecodeCbsOracleTest` | Independently computed preemption costs, bounds and omitted choices |
| `BytecodeDporOracleTest` | Independent exhaustive enumeration versus admitted reduction |
| `BytecodeBitstateProductTest` | Complete strategy products, forced collisions and honest approximation |
| Release suites | Library/CLI, packaged JAR, serialization, strict replay and browser artifacts |
| Literal and generated JVM cases | Exact edge expectations plus independently executed broader behavior |
| Compiler matrix | Different emitted class-file/construct compatibility across target releases |

One tiny confirmed overlap is actor-fuel rejection at 0 and 4097 in
`BytecodeLimitsTest.defaultsAndInclusiveCeilings` and `eachComponentHasItsOwnHardCeiling`.
The first method also has unique assertions. Deleting the whole method loses coverage; removing
just those two assertions provides negligible savings and does not justify a standalone PR.
Expensive measurement warmup/GC loops live in opt-in `main` methods, not ordinary benchmark test runs.

Do not impose a test-count ceiling, hide cases in loops to lower the displayed count, remove compiler
targets or combine independent oracles into production helpers. Parameterization may reduce source
duplication while preserving invocations; it does not inherently make those invocations faster.
PIT automatically selects covering tests, so repeated setup and survivor execution cost matter more
than the raw suite count; see the [PIT FAQ](https://pitest.org/faq/).

## Ordered follow-up table

IDs below are local plan IDs, not specification numbers. Verify numbering availability when authoring
each specification. Complete rows sequentially; a conditional optimization can close as
**measured, not warranted** rather than requiring artificial implementation.

| Order / ID | Workstream | Entry dependency | Delivery and exit gate | Status / size / risk |
|---|---|---|---|---|
| 1 / F01 | Finish compiler reuse | Current PR #161 | Review, applicable CI and merge; preserve independent oracle execution and fresh caller files | **Merged** |
| 2 / F02 | Calibration and current-status closure | F01 merged | Fresh complete references plus shard trials; evidence/status PR with honest disposition | **Closed (superseded)** — single-threaded full-reference calibration retired in favor of the adopted 4-shard CI acceptance (`mode: sharded`, proven equivalent on pre-101 run `45942608351`; post-101 full-reference runs `47980590442` and `48483560372` timed out at 180m and remain historical records) |
| 3 / F03 | Cost and test-responsibility baseline | F02 disposition recorded | Reproducible measurements and contract inventory; identify justified changes without weakening coverage | **Complete** (JDK 26 baseline + 90-suite responsibility audit in [f03-cost-baseline.md](../measurements/f03-cost-baseline.md); no redundant whole suites found) |
| 4 / F04 | Reduce repeated state copies | F03 shows material copy/allocation cost | One focused owned-execution change, reference equivalence and measured allocation benefit | **Merged** ([PR #231](https://github.com/SamuelIVX/interleave/pull/231): `OpcodeExecutor.stepOwned` + copy-once in `BytecodeScheduler.advance` & `BytecodeChecks.evaluate` + stream-free `requirePrefixActive`; -79.0% JFR sampled allocations) |
| 5 / F05 | Bound loader-analysis growth | F03; F04 disposition recorded | Constrained-process investigation, then a separate hardening spec if justified | **Merged** (PR #212; plus `E1` #210, `D2` #211, shared CI #214) |
| 6 / F06 | Initializers, bootstraps and compiler constructs | F05 disposition; stable verification baseline | Staged admission/initialization specifications, then complete vertical behavior PRs | **Merged** — Spec 139 (`#213`, `#215`–`#217`, `#219`) |
| 7 / F07 | Collections | F06 disposition; specify required admitted constructs | Bounded descriptor-level subset with aliases, mutation, accounting and consumers | **Merged** — Spec 140 (`#221`–`#223`) |
| 8 / F08 | wait/notify | Prior row disposition; monitor/exception contracts | Wait-set lifecycle, release/reacquisition and wakeup specification plus complete consumers | **Merged** — Spec 141 Stage 1 (`#224`) |
| 9 / F09 | Dynamic threads | Prior row disposition; fixed-actor contract revision | Bounded creation, identities, lifecycle, scheduling and resource contracts | **Merged** — Spec 142 Stage 1 (`#225`) |
| 10 / F10 | Broader optimized DPOR | Prior row disposition; exact references for admitted profile | Atomic effects first; further control/call graphs and cyclic execution separately proved | **Merged** (Stage 1) — Spec 143 (`#226`, `final` scalar atomics) |
| 11 / F11 | Wider SC atomics | F10 disposition; exact SC baseline | Explicit additional SC operations, callbacks and accounting as individually specified | **Merged** (Stage 1) — Spec 144 (`#227`, `getAndSet` + `AtomicInteger` RMW helpers) |
| 12 / F12 | Bytecode symmetry and static POR | F11 disposition; current identities/search products | Separate eligibility, preservation and original-witness contracts for each reduction | **Merged** — Spec 145 (`#228`, `#230`, `v0.2.0`; public `Strategy.STATIC_POR` & symmetry eligibility) |
| 13 / F13 | Weak-memory roadmap #11 | F12 disposition; separate scope/model decision | Explicit memory model, state/events, search, evidence and replay specifications | **Deferred** behind a memory-model decision gate (no model/bound selected yet; partial weak memory would violate honesty; SC boundary is already stated) |
| 14 / F14 | Atomic ordering variants | F13 selects and establishes required memory semantics | Explicit acquire/release/opaque/lazy/fence/weak-CAS semantics as selected | **Closed, deferred pending `F13`** (acquire/release/opaque/fences are vacuous under SC beyond admission; `weakCompareAndSet` spurious failure *is* observable under SC and could be decided independently) |
| 15 / F15 | Reflection, I/O and broader platform execution | Prior row dispositions; environment/trust model | Feasibility first; staged controlled capabilities only after explicit scope decisions | **Closed out of scope** for arbitrary host execution/reflection (stated adoption boundary; a future bounded, modeled data-in/data-out environment remains compatible with no-delegation guarantees) |
| 16 / F16 | Frozen exhaustion and fuel-free cycle detection | Earlier semantic decisions recorded; bounded reference retained | Separate research arguments and counterexamples; implementation only if separately approved | **Split:** (a) fuel-free cycle detection **closed** (canonical keys include each actor's monotonic `instructions` counter, so loops terminate at `INSTRUCTION_FUEL`, not by repeating keys; unbounded non-repeating state growth is undecidable, so fuel/`MAX_STATES` remain the sound approximation); (b) frozen exhaustion retained as a **separate small research note** on prefix-ending semantics |

Sizes are relative planning estimates, not durations or promised PR totals. "Disposition" means
accepted completion, justified no-change conclusion, or an explicitly approved deferral; it does not
mean bypass a failed gate. A blocked predecessor is recorded for Sam to decide before advancing.
F02 failure keeps the runtime investigation active; an evidence PR reporting failure does not count
as successful calibration. F10 cannot silently expand to behavior enabled later: new atomics or other
language features need new summaries or exhaustive fallback when they arrive.

## Near-term execution briefs

### F01/F02 — prerequisite merged; calibration remains pending

PR #161 (`F01`) is merged. Before closing `F02`, run the same required immutable revision and
protocol across the fresh full references and both shard trials. Preserve the existing cap, full
eligible covering tests, operators, status accounting and acceptance rules. Diagnose actual failed
jobs before retrying or proposing a change; no automatic cap increase or reused partial reference.

After accepted evidence, one documentation PR reconciles current status in the roadmap, shared
contract and Spec 101, preserving historical pending/failed checkpoints. Record implementation
merged, finite JPF evidence established and calibration result separately. If calibration fails,
record the failure and investigate; do not claim closure. No new production feature is required just
to publish accepted evidence. This consolidated-plan update is separate from that future closure PR.

### F03 — measure recurring costs and audit responsibilities

Reuse `BytecodeMeasurementTest`, `BytecodeHeapMeasurementTest`, ordinary XML and PIT evidence.
Record actual JDK, artifact/source identity, limits, heap/GC settings, warmups, fork/repetition order
and variability. Separate loading/setup, search, checks, evidence capture and test/oracle setup.

Cover local arithmetic, checks over larger heaps, bounded graph/alias publication, arrays, monitors,
intrinsic-heavy programs, eligible/fallback DPOR and exact/bitstate strategy products. Before reporting
performance, verify normalized outcomes against reference execution; approximate storage must retain
its precision caveat. Measure state/object/frame copies, allocation, encoding, snapshot work,
sharedness traversal/objects/edges and fixture/oracle compiler/process work. Counters must not enter
canonical state or modeled fuel. Keep instrumented diagnostic timings distinct from normal timings.

For each consolidation candidate record contract, input, assertions, regression provenance, external
consumers and replacement coverage. Mutation preservation is necessary, not sufficient evidence of
redundancy. Preserve distinct negative cases and independently constructed expectations. Do not
optimize the reported count by hiding generated cases or dropping seeds/shrinking/saved regressions.

Deliver a ranked cost report and responsibility inventory, including considered/rejected changes.
Avoid a framework or permanent per-test catalog that duplicates readily discoverable source without
maintenance value. Saved timing XML is a lead; establish fresh measurements before implementation.

### F04 — copy once for an owned batch/check, if justified

**Merged ([PR #231](https://github.com/SamuelIVX/interleave/pull/231)).** Historically, `OpcodeExecutor.step` called `BytecodeState.copy` on every
opcode inside `BytecodeScheduler.advance` batches and `BytecodeChecks.evaluate` private observer
scratch. Fresh `F03` profiling ([f03-cost-baseline.md](../measurements/f03-cost-baseline.md)) measured
`STATE_COPY` at 72.8% of JFR sampled allocations (`5.63 GB` / `7.74 GB`). Both callers now use
`OpcodeExecutor.stepOwned` (copying once per batch/observer invocation, with `BytecodeScheduler.advance`
capturing pre-operation `phase` and `instructions` before mutation and `requirePrefixActive` using a
plain loop instead of a `Stream`), while `OpcodeExecutor.step` remains the copy-isolating reference
seam. Total JFR sampled allocations fell 79.0% (`7.74 GB` → `1.62 GB`); `BytecodeWorkBudgetTest`
now recognizes both `step` and `stepOwned` checkpoints.

### F05 — investigate abstract-analysis growth before choosing limits

`BytecodeLibraryAnalysis.validate` repeatedly transports allocation origins, with frame copies in
`Frame.copy`, `merge` and `method`. It has no explicit analysis-work budget like
`BytecodeDporAnalysis.AnalysisBudget`. Runtime fuel and class-file byte caps do not directly bound
retained abstract-frame slots. This is a structural concern, not an observed out-of-memory failure.

Generate valid deep-stack/many-local, large-origin and cyclic-summary inputs in subprocesses with
fixed heap/deadline and reliable cleanup. Separate class verification from allocation-flow analysis.
Report observed work, memory and termination. Either justify no production change or author a
hardening specification defining pre-allocation accounting, measured internal limits, compatibility
effects and stable diagnostics. Ordinary builder/clone fixtures must remain admitted; escape and
racy-clone rejections must remain effective. Exhaustion rejects uncertainty; it cannot skip the
proof or borrow DPOR's exhaustive fallback to admit unsupported programs.

### Conditional cost candidates, not additional automatic PRs

- `OpcodeExecutor.probe`, `work`, `step` and invoke execution repeatedly plan intrinsics; observations
  and choice enumeration also repeat probes. If dominant, prepare one short-lived pure selected
  operation bound to the exact state/actor continuation. Never reuse state-dependent plans globally.
- `BytecodeFixtures.oracle` recompiles its wrapper and launches a child JVM per invocation. Investigate
  setup amortization only if still material after F01. Preserve actual independent execution,
  isolation, compiler targets, failure/shrinking diagnostics, timeouts and process reaping. Never
  cache oracle answers. Protocol changes require fresh compatible verification evidence.
- `BytecodeDporAnalysis.future` rescans positioned accesses per independence query. Immutable suffix
  summaries may help within its admitted domain; prove read/write joins and observation dependence
  unchanged, and measure before adding representation complexity.
- `BytecodeSharing.refresh` revisits roots and aliases. Measure larger graphs first; root loss,
  orphan promotion and irreversible history make incremental sharing a high-risk first optimization.

## Broader capability briefs and specification gates

Every row F06–F16 begins with current-source inspection and a separate spec/research artifact. Group
one behavior with its implementation, callers, tests, examples, evidence and consumers. The initial
scope and rejection rules below are design obligations, not claims of implemented support.

- **F06 — initialization/compiler coverage:** define first-use triggers, ordering, synchronization,
  recursion, failure and initialization state in keys/replay. Inventory supported/rejected constructs
  across compiler targets. Reachable bridges/records and new bootstraps require verified admission,
  not just removal of rejection checks. Stage constructs independently where their proof differs.
- **F07 — collections:** choose concrete types and descriptors; define bounded payload/capacity,
  aliasing, iteration/order, mutation, errors, callbacks and permanent accounting. Interpret admitted
  callbacks. Unknown methods reject; do not claim general `java.util` support from a small subset.
- **F08 — wait/notify:** define wait-set identity, ownership checks, complete reentrant release and
  restoration, notification selection, permitted spurious wakeups, interruption and timed-wait policy.
  Unsupported timing/interrupt variants reject explicitly. Distinguish deadlock, waiting/quiescence
  and external interruption in search, evidence and replay.
- **F09 — dynamic threads:** replace the fixed-actor assumptions explicitly. Specify deterministic
  creation identities, bounds, publication/start/join/termination, budget ownership, enabledness and
  strategy products. Audit actor masks, deadlock detection, replay/report/viewer and reduction
  eligibility. Reuse of a thread identity or silent overflow of eight-actor assumptions is forbidden.
- **F10 — broader DPOR:** first specify complete atomic read/write/CAS summaries under SC. Then stage
  helpers/dispatch, monitors, arrays, publication and cyclic control/call graphs according to their
  separate proof obligations. Include setup, errors, intrinsic/observer work, exhaustion, enabledness
  and observations. Retain fallback until admitted. Require written preservation and genuine measured
  reduction, not only a DPOR label. Never append cutoff sentinels or infer independence from local fuel.
- **F11 — wider SC atomics:** select exact descriptors and linearization points, retry/failure and
  identity behavior, callbacks and accounting. Separate operations supportable under the established
  SC contract from F14 ordering variants. Every new unsummarized operation retains DPOR fallback.
- **F12 — symmetry/static POR:** write separate eligibility and preservation contracts. Symmetry must
  transport actor/allocation identities, monitors, resources and search context while returning
  original-identity witnesses. Static POR must account for complete dependencies and observations.
  No heap renumbering or broad strategy composition is implied; new representation/composition
  requires an explicit decision, profile compatibility policy and its own argument.
- **F13 — weak memory:** roadmap #11 is now queued as a separate workstream. Select an explicit memory
  model and bounded semantics before designing execution events, state, reads-from/coherence/order
  relations and replay. Define supported races/volatile/final-field behavior and outcome oracles.
  Keep current bounded SC behavior selectable and honest; do not claim full JMM coverage by default.
- **F14 — memory-ordering atomics:** specify each selected lazy/acquire/release/opaque operation,
  fence and weak-CAS behavior against F13's chosen semantics. Decide spurious failure and progress
  bounds explicitly. New events/dependencies must reach search, consumers and strict replay together.
- **F15 — reflection/I/O/platform:** investigate separately staged capabilities, metadata authority,
  environment inputs, reproducible effects, exceptions and bounds. Broadening platform support is
  not permission to execute target code through a host-JVM fallback. Truly unrestricted platform
  execution conflicts with the controlled profile and needs an explicit architecture/scope decision;
  a feasibility result may retain that limit instead of promising arbitrary Java support.
- **F16 — exhaustion/cycles research:** frozen exhausted actors change prefix-ending semantics;
  fuel-free cycle detection changes state-equivalence/progress reasoning. Treat them as separate
  research questions with explicit observations/liveness assumptions and adversarial counterexamples.
  Preserve current resource-sensitive reference behavior unless a separately approved profile changes
  it. Do not delete fuel, sharing history, heap identities or resource state to manufacture cycles.

## Workflow, verification and completion policy

Use **diagnosing-bugs** for measured failures/performance, **codebase-design** for ownership seams,
**ponytail-review** for connected change review, and **receiving-code-review/autofix** for feedback.
Use **doc-coauthoring** with fresh-reader testing for substantial specifications, **domain-modeling**
when domain decisions change, and actual **code-review** CodeRabbit CLI for substantial/specification/
correctness-critical work under the selective gate. Record actual review or justified skip through
`agent-setup review-record`; ordinary review cannot substitute for required CLI evidence. Rate/quota
failures must be recorded honestly. Do not repeatedly rerun CLI for minor feedback.

Before implementing a row, write its decision-complete spec using the repository template, checking
numbering availability. Define interface changes, admitted/rejected behavior, state/resource/fault
semantics, dependencies, compatibility/profile versioning, proofs, measurements and acceptance cases.
For measurement-only rows, a focused experiment protocol suffices. No blanket public API changes,
new spec numbers or total implementation PR count are assigned here.

Measure fresh baselines on actual main. Use focused checks while editing and one integrated final
verification; broaden only for new changes/failures. Every local Gradle invocation includes
`--max-workers=1 -PpitestThreads=1`; run one heavy local job at a time. Preserve strict Javadoc,
mutation operators/floors, all eligible covering tests and required consumer/browser checks. Count
only KILLED as a kill; scoped populations and NO_COVERAGE are reported honestly. Fresh paired remote
acceptance remains distinct from local feedback. Follow Spec 102's compatible-protocol prerequisite
workflow if test-harness semantics change. No unilateral timeout/cap/thread increase to hide costs.

Preserve source/JSON behavior, old evidence handling, strict artifact/profile/limits replay and
lossless snapshots. Existing no-target-host-execution, permanent allocation identity/accounting,
no-GC and irreversible-sharing contracts stand until explicitly revised by an approved specification.
Unknown behavior rejects or conservatively falls back as the owning contract requires. Tests alone
do not establish reduction/batching/cycle preservation.

Use sequential PRs into main; include `Co-authored-by: Codex <noreply@openai.com>`. Separate coherent
behaviors and correctness arguments, while avoiding standalone tiny callers/tests PRs. After each
publication, report the link and stop; no watcher, next implementation or calibration starts
automatically. Sam supplies review comments, CI results, merge status and continuation direction.

## Review record and audit limits

The preceding audit used current source, existing XML/ledgers and independent read-only passes for
tests, runtime design and deferred work. It did not establish redundancy across all project tests,
reproduce loader exhaustion or measure the proposed runtime optimizations. No new speedup or
correctness claim is inferred from that inspection. Future measurements belong to their rows.

Fresh-reader testing answered all seven sequencing, coverage, evidence, research and execution-scope
questions correctly. Its dependency clarification was incorporated: F03 requires accepted calibration
and the merged status-closure PR, not merely a record of failed calibration. Local Markdown link,
ordered F01–F16 inventory, whitespace and staged-secret checks pass. No Gradle/PIT/browser/JPF rerun
is needed for this documentation-only change. Authoring review is recorded through agent-setup;
it does not replace implementation or calibration evidence required by the rows above.

CodeRabbit CLI 0.8.1 completed review of all three documents with two minor findings. Current
roadmap #11/#12 selection and Spec 101 status summaries were corrected; historical implementation
and calibration ledgers remain unchanged. The later edits clarify reader/review findings and Sam's
direct-main documentation authorization; no production, test or workflow files changed.
