<!-- Spec99 implementation, preservation obligations and actual evidence; no later-phase claims. -->
# Spec99: restricted exact bytecode DPOR

## Baseline and ownership

Implementation starts from remote main `75b686d0f8938843930f41599b091f4ab39c1a1a` (Spec98/PR156
merged), in isolated worktree interleave-bytecode-dpor. The canonical dirty checkout is untouched.
The adopted Spec102 fresh pinned baseline/candidate CI gate supplies full acceptance; local scoped
feedback is not complete mutation acceptance. No timeout, mutator, test population or floor changes.

BytecodeDporAnalysis owns metadata admission, resource certificates and dynamic remaining effects.
BytecodeExplorer owns the exact canonical-state/sleep-context product. The existing opcode executor,
scheduler, sharedness, observations, source future-list DPOR and CBS cost product remain separate.
CONTEXT.md continues owning domain vocabulary. No target code executes during analysis or through a
host fallback. Successful setup is the loader's already interpreted immutable snapshot.

## Admission certificate and conservative exclusions

The first certificate proves a narrow subset of the supported interpreter, rather than claiming
optimization for every supported acyclic program. Failure to prove an obligation selects exact DFS;
it does not reject an otherwise supported model. Requested DPOR, effective DFS and the deterministic
reason are retained in every consumer and strict replay identity.

Admitted declarations are the fixture constructor, actor entries and checks. Their reachable control
edges must strictly increase BCI, and the conservative reachable call graph must be acyclic. The graph
includes every loaded virtual/interface alternative matching name and descriptor, even alternatives
that a more precise receiver analysis could exclude. Backward edges conservatively fall back even if
a more precise graph could prove them acyclic. Exception-handler and synchronized declarations fall
back. Other application helpers or dispatch fall back, including apparently pure helpers.

A token transfer over every reachable forward opcode proves that reference operands are exactly the
fixture receiver. Locals can hold integers; slot0 cannot be overwritten. Supported arithmetic is total
int arithmetic, comparisons, shifts, conversions to byte/char/short, constants, forward branches and
switches, DUP/POP, local operations, int/boolean fields/statics and returns. Field identities resolve
through metadata to physical declarations. All instance receivers are the one fixture object;
statics use declared slot identity. Distinct fields therefore cannot alias. Volatile flags are preserved
and have the interpreter's existing sequentially consistent semantics.

The sole admitted call/intrinsic is setup's Object.<init>()V: it costs two units (invocation and finite
intrinsic body) and creates no application frame. No allocation, publication, arrays, Strings/wrappers,
mutable library payload, monitors, unwind machinery, division/remainder, arbitrary reference transport
or user callback is admitted. Their potential errors, implicit actions, allocator charges after escape
and payload-growth costs are unproved, so these cases use exhaustive traversal. This exclusion is the
resource/error argument for those operations; they are not silently assigned zero cost.

Every application opcode is counted, including both branch alternatives. Forward-only control means
an opcode executes at most once in its invocation, so this sum conservatively bounds each actor's
entire fuel and each independent check invocation. Constructor demand includes the Object intrinsic.
Arithmetic saturates rather than overflowing. Exact equality with a limit is permitted. No admitted
actor/check allocates or grows payloads; allocation/cell demand is zero and application call depth is
one. Setup's initial fixture/tables/constants are already bounded by successful interpreted loading;
its recorded setup charges are checked again. Setup has its own allowance. The constructor allocates
nothing beyond that snapshot. No GC, identity renumbering or budget sharing is introduced.

ALWAYS observers may observe intermediate shared values. Their presence makes every actor choice
dependent, preserving their existing property boundaries. FINAL observers execute only after all
actors return; their complete call graph must be in the same pure, total, bounded subset. Their value
can vary with actor order, which is retained whenever field dependencies exist. Pure observer work has
its existing separate per-invocation budget, not actor fuel.

Analysis first caps metadata opcodes at100000 and caps control/dispatch expansion work at100000. Before operand transfer it rejects method opcode-count bounds above the applicable fuel allowance. An analysis-wide100000 copied-operand-slot budget is charged before copying; processed BCI snapshots are released immediately, and duplicate incoming merges do not allocate another snapshot. Deep stacks therefore cannot create an unbounded quadratic snapshot population before fallback.
These internal deterministic limits cause ANALYSIS_WORK_LIMIT fallback, not a target cutoff or a new
public execution limit. Summaries use deterministic method ordering so fallback reasons survive a new
JVM process. Categories distinguish cyclic/backward control, cyclic calls, unsummarized effects and
unproved resource bounds; the latter include method identity and resource kind where applicable.

## Preservation argument

The relation below is restricted to admitted artifacts, fixed execution mode and identical limits.
Testing supplements this argument; passing fixtures do not prove its premises for broader Java.

1. **Complete state and actions.** The interpreter's canonical payload includes heap aliases, statics,
   frames/BCIs/operand stacks/locals, pending events, sharedness history, permanent identities and all
   resource counters. An action identifies original actor, phase, complete current frames and values,
   pending location/return value, instruction/storage charges and allocation sequence. No source Step,
   scheduling ordinal, future list or synthetic cutoff represents a continuation. The admitted domain
   has no hidden intrinsic, exception or monitor continuation.
2. **Remaining dependency.** At a committed continuation, analysis includes every field effect at or
   after its BCI, including untaken forward branch alternatives. Two different actors are independent
   only if their entire remaining effects have no write/read or write/write overlap and no ALWAYS
   observer exists. Read/read overlap is safe. Neither actor can block, publish, allocate, throw, exhaust
   modeled resources or alter the other's enabledness under the certificate. Local state/fuel belongs
   to its actor, but that fact alone never proves independence: the bounded total-behavior certificate
   and complete future effect/observer proof are both prerequisites.
3. **Commutation.** Independent actors read the same values regardless of interleaving, perform the same
   local computation and disjoint writes, and reach the same complete model state after swapping their
   steps. Sharedness has no dynamic publication in this domain. Permanent counters/identities remain
   identical. Termination is finite and normal; moving another actor's work across a normal return or
   termination changes no check/error/cutoff observation. FINAL check values and final shared fields
   agree. ALWAYS observers disable this commutation rule entirely.
4. **Persistent choices.** At each runtime state take the smallest enabled actor and the transitive
   conflict component under remaining dependencies. Every outside actor's entire remaining continuation
   commutes with every component member's entire remaining continuation. A schedule starting outside
   can therefore move its first component action to the front without changing relevant terminal
   outcomes. If none occurs, finiteness and normal enabled actors contradict maximality. This gives a
   representative beginning in the selected component. Forward control and bounded finite actors rule
   out ignoring an enabled actor forever; no cyclic proviso is assumed for general Java. The component
   is recomputed from actual continuations, not a static POR selection or source lookahead scan.
5. **Sleep coverage.** After exploring an actor choice, its complete unchanged action may sleep in
   later sibling branches. A child keeps it only if the selected actor's whole remaining continuation
   is independent. Thus an earlier explored ordering covers the omitted independent permutation.
   Dependence wakes it. An all-asleep node is a covered permutation, not a model deadlock. Persistent
   selection remains valid with sleeping actions because outside choices commute with the entire
   component, including its sleeping actions; the preceding explored branch covers their permutations.
   A worked three-actor case is a:x=1, b:y=x, c:y=2. Initially all three belong to the
   component through b, although a and c commute. After the a-first branch has been explored, a may
   sleep in the c-first sibling. Selecting b wakes a because b still reads x; selecting more c work
   preserves a's sleep. If the current component contains only sleeping a, that node returns as covered
   by the earlier a-first ordering. It records no deadlock. The transitive oracle fixture exercises this
   distinction rather than assuming all independent actors form one component.
6. **Exact membership.** A visited key is complete canonical state plus the incoming sleep actor mask.
   Before using the mask, every sleep action must equal that actor's actual current complete action.
   Consequently the full state reconstructs its action and the mask specifies exactly the sleeping
   set. Equal keys have equal enabled choices, remaining summaries, observers and future pruning.
   Different sleep masks remain distinct; there is no subset dominance or heap-only merging. Full
   bytes are compared inside hash buckets. Four extra key bytes belong to search, not evidence snapshots.
7. **Terminal and failure cases.** A real modeled resource cutoff remains a prefix-ending runtime event
   in exhaustive fallback, conservatively dependent with competing choices; no sentinel is appended.
   Runtime states inconsistent with the certificate, or an unexpected modeled error/deadlock/observer
   limit, stop reduced traversal with INCOMPLETE DPOR_CERTIFICATE_CONTRADICTION. Already recorded genuine
   findings remain. This is an analysis-error safety net, not permission to trust an unsound certificate.
   External time/state/storage/cancellation stops remain honest incomplete prefixes. Replays authenticate
   the concrete prefix, not a proof that omitted schedules were covered.

The batching argument is unchanged: this milestone adds no executor opcode, intrinsic, reference
sharedness rule or scheduling boundary. Both REFERENCE and BATCHED share the executor and can use this
certificate. Production selection uses the existing BATCHED mode. Source DPOR and source forward
continuation validation are untouched; bytecode loops and CAS-style future retries use exhaustive
fallback until a separately reviewed cyclic preservation argument exists.

## Evidence and consumers

Schema5 is reserved for requested bytecode DPOR, whether admitted or falling back. SC5 execution
semantics remain unchanged. DFS keeps schema3 and CBS schema4, and legacy schema1/2 compatibility stays
explicit. Identity permits DPOR→DPOR without a fallback reason or DPOR→DFS with a nonblank reason.
The new analysis-error interruption is valid only for admitted DPOR. CBS bounds remain CBS-only.
Native serialization retains the established producer-build compatibility contract; portable JSON is
versioned. Long/floating snapshots retain their existing lossless representations.

Strict replay recomputes deterministic admission and rejects changed artifact/profile/limits,
requested/effective strategy or fallback reason before validating actual operations, enabled selections,
checks, snapshots and terminal evidence. Search sleep sets are not replay inputs. Altering metadata
cannot relabel an exhaustive witness as optimized. CLI, library, reports and viewer expose both
strategies and the reason; the viewer validates transport shape and renders evidence, not Java replay.
Fresh current-jar producers are included in the visualizer CI filtered test selection.

## Local measurements

The tiny acyclic fixture has two actors: a writes x=1 then x=2; b writes y=1 then y=2. Same artifact,
BATCHED mode, default limits, exact owned storage, no checks, no wall-time stop,100000 state allowance.
Measured on Sam's macOS host with OpenJDK26.0.2.1, Gradle restricted to one worker/PIT thread.
Internal runs omit evidence capture on both sides. Public runs capture evidence on both sides.
Admission time is measured separately; public DPOR elapsed time includes admission. Four public timing samples alternate DFS-first and DPOR-first and record the order and heap deltas. Timings include JVM warm-up and no forced-GC retained-memory claim is made.

| Counter | Exact DFS | Admitted DPOR |
|---|---:|---:|
| Unique search positions | 36 | 11 |
| Executed scheduling transitions | 60 | 10 |
| Executed opcodes/instruction charges | 84 | 14 |
| Canonical encoding calls | 61 | 11 |
| Generated canonical bytes | 30029 | 5274 |
| Retained key payload bytes | 17724 | 5318 |
| Sharing traversals / objects / edges | 1 / 4 / 0 | 1 / 4 / 0 |

Independent arithmetic check: each actor has five BATCHED advances and six positions. The unrestricted
product has6×6=36 positions and2×5×6=60 edges. A serial representative contains1+5+5=11 positions and10
edges. The test asserts literal values rather than reconstructing the implementation's calculation.
Normalized final shared observations match and each public reduced witness strictly replays.

Final unmutated timing samples are retained with the verification record below. They are not acceptance thresholds. These functional
fixtures establish real reduction, not throughput or a general memory claim. Retained payload bytes
exclude JVM/container overhead. Elapsed/heap-delta samples are noisy and never acceptance thresholds.
Sharedness history is retained; this milestone does not replace or reinterpret the94B cost study.

## Verification and remaining gate

- Red/green: public DPOR reduction test first failed because selection was unsupported; it then passed.
- Admission: exact-limit return, implicit Object constructor cost, separate observer fuel, cyclic calls,
  loops, unsupported allocation/division/library effects, saturating resource arithmetic and test-only
  false-certificate runtime abort.
- Independent schedule oracle: no membership or reduction relation, same opcode/scheduler semantics;
  compares normalized sets for disjoint writes, lost updates, fuel-safe branch conflicts, ALWAYS/FINAL
  failures and a three-actor transitive conflict. Both modes cover the disjoint fixture. Six saved-seed
  pairs use seed9902026. Existing generated/shrinking JVM differential suites remain unchanged.
- Adversarial fallback: exhaustion competing with an ALWAYS violation, nested/reentrant cleanup with division failure, escaped publication/aliases, and null monitor fault competing with another actor match exact DFS terminal sets and strictly replay.
- Consumers: current library, CLI and built jar; strict replay and altered identity rejection; genuine
  admitted/cyclic/unknown-cost/insufficient-limit artifacts for browser checks.
- Fresh paired CI acceptance is pending publication. No JPF experiment, broader cyclic DPOR, atomics,
  bytecode static POR/symmetry or approximate storage result is claimed here.


## Review and check record

The full integrated `build javadoc` completed successfully in72s with2269 passing Java test entries,
including existing source/JSON DPOR, CBS, symmetry, replay and compiler differential tests, before the
later targeted certificate hardening. The subsequent focused `test --tests '*BytecodeDpor*' javadoc`
passed all11 cases after bounded closure, dependency aggregation and native-serialization additions.
All local Gradle invocations include `--max-workers=1 -PpitestThreads=1` and explicitly use JDK26.
The initial consumer test incorrectly expected only IllegalArgumentException for altered fallback
metadata; strict replay correctly used CorruptedTraceException. The test now accepts those two precise
validation layers. An intermediate test compile used wrong internal value/phase names; fixed before
its11-case green run. No failing assertion was removed or weakened to conceal behavior.

`npm ci --prefix docs` passed. `BYTECODE_DIR=build npm test --prefix docs` passed normalization and191
browser assertions after a sandbox local-socket denial was rerun on the host. The actual all-fixture CI environment and filtered producer were then reproduced from the workflow, with all four existing DPOR artifacts moved outside build first:83 selected Java tests passed in the fresh producer, normalization passed and415 browser assertions passed.
`actionlint .github/workflows/build.yml`, `git diff --check` and the tracked-plus-untracked Gitleaks
review-scope scan passed. No deployment was requested or performed.

Fresh-reader testing answered the admitted domain, persistent-component, sleep-context, terminal and
measurement questions correctly. Its valid findings clarified the source-only README claims, added a
worked partially/all-asleep component example and identified missing final verification records.
Connected-source ordinary review checked the loader's eight-actor ceiling, complete canonical
membership, runtime/replay identity, fallback paths and all public consumers.

Actual CodeRabbit CLI0.8.1 `review --agent --uncommitted --include-untracked` completed over24 files,
with one major and two trivial findings. Dispositions:

- Major: possible actor0/actor32 sleep-mask collision. Unreachable: BytecodeLoader.declarations rejects
  actor IDs outside0..7 and requires a dense nonempty set. Kept the four-byte mask; no capability expansion.
- Trivial: repeated future-list construction/cross product. Valid; remaining field effects now aggregate
  once per continuation, retaining any write, and compare common field keys. Existing repeated-write,
  lost-update, branch and new remaining-effect/static/switch cases compare exact outcomes.
- Trivial: fixed timing order. Valid; four timing samples now alternate order and record it, without
  changing deterministic state/transition expectations. Timing is diagnostic, not a threshold.

Initial focused PIT on BytecodeDporAnalysis produced355 mutants:272 KILLED,45 SURVIVED,32 NO_COVERAGE
and6 TIMED_OUT. This run failed; timeout and uncovered statuses earn no kill credit. Five timeouts
came from the conflict closure's convergence loop; it now performs at most one pass per enabled actor,
which suffices for a finite component of at most eight vertices. The sixth was an inconsistent Kahn
queue under a mutated integer conversion; a node-count work guard now fails closed instead of relying
on queue progress. New regression probes validate current action identity/ownership, changing remaining
effects, runtime contradiction premises, native transports, local integers, switches and primitive statics.
The next focused run passed in129s:309 KILLED,49 SURVIVED,19 NO_COVERAGE of377, with zero timeout/error statuses. A further direct repeated-access regression addresses a concrete aggregation coverage gap where identical zero values could hide incorrect independence; it passed in the12-case focused suite. The subsequent fresh12-test-input mutation run passed in136s:314 KILLED,44 SURVIVED,19 NO_COVERAGE of377, zero timeout/error statuses. The five added aggregation kills are assertion-earned. These are checkpoints before the later operand-copy budget fix; they are not final-input acceptance.

Local raw logs and mutation XML are retained outside the repository in sibling interleave-99-evidence;
no generated report/class files are committed. Fresh complete paired CI/default/affected populations
remain the publication acceptance gate. Scoped mutation counts are not whole-project scores or proof
of preserved inherited kills.


Residuals are not blanket-adjudicated equivalent. They include unexercised conservative analysis-work
caps/dispatch alternatives, setup bounds already guaranteed by successful loading, verifier-backed
stack guards and precision-preserving over-approximations. None is suppressed or counted killed.
The raw identity lists are retained in pit-residuals.json/pit-final.xml; fresh CI is still required
for the complete changed-production population and inherited kills, including explorer and consumers.


The CodeRabbit follow-up completed over25 files with four major, one minor and one trivial finding.
Three major findings requested DPOR harness admission, identity validation and schema5 support that
were already implemented in the reviewed tree and exercised by actual CLI/jar/JSON/native replay
fixtures. No duplicate changes were made. The minor deterministic-reason finding is valid at a mixed work-cap/cycle boundary: even fixed category strings can vary if an unordered scan reaches the cap before a backward edge in another method. Both the control scan and method-specific summary scan now use the same stable owner/name/descriptor order. Current-jar tests compare representative reasons across JVM processes. The trivial request to randomize
production report order is declined: reports keep deterministic strategy ordering; the actual timing
experiment already alternates order and records it.

The remaining major finding was valid: operand snapshot copies could grow quadratically within the
opcode cap. Analysis now charges every copied slot against an analysis-wide finite budget before
allocation, releases processed snapshots and checks cheap opcode-count bounds first. A generated valid
512-deep stack falls back with ANALYSIS_WORK_LIMIT:STACK under4096 fuel; under16 fuel it falls back
for the resource bound and records the real INSTRUCTION_FUEL omission at BCI16. A first regression
used the incorrect reason spelling INSTRUCTIONS; corrected to the existing runtime classification.
This fix is covered by the final integrated build, not an invented completed third CLI review. The two
completed CLI passes and independent connected-source review satisfy the bounded local review loop;
full fresh remote mutation evidence remains pending for these final inputs.

Unmutated illustrative timing sample (before the final copy-budget guard): admission34209ns,
canonical encoding64004ns DFS/11416ns DPOR. Alternating public samples (DFS ms,DPOR ms) were
(1,0),(0,0),(0,0),(0,0), orders DFS-first/DPOR-first/DFS-first/DPOR-first. Corresponding raw heap deltas
(DFS,DPOR) were(524288,524288),(1048576,0),(1048576,0),(1048576,524288) bytes. These coarse timing and
uncollected allocation samples cannot establish a speedup or retained JVM memory reduction; only the
stable state/transition/encoding counters establish the measured reduction claim.


Final local gate: integrated `build javadoc` passed in89s with2275 Java test entries after the
operand-copy fix, including deep-stack fallback and actual fuel cutoff. After the final deterministic
control-scan ordering correction, all13 focused DPOR tests and strict Javadoc passed in4s, including
current-jar cross-JVM admitted/fallback reason and strict replay cases. The final complete browser
fixture pass completed with415 assertions and normalization passing. No fourth local full-class PIT
rerun is claimed after the copy-budget/ordering corrections; the314/377 census is explicitly a
prior-input checkpoint. Fresh paired CI is required for final production/test inputs, default floor
and every inherited kill. Actual completed CLI evidence and dispositions were recorded using
agent-setup review-record for the active session; ordinary review did not replace that evidence.


## PR157 minor review feedback

Both published comments are valid. The examples now explicitly exempt setup's Object.<init>()V from
core-library fallback. The release regression retains the custom one-instruction library limit and
adds a separate forward-only single-actor fixture with86 plain field assignments (258 opcodes plus
RETURN), exceeding default actor fuel256. This fixture reaches both CLI and the actual built jar
without adding limit flags or changing defaults. Each output asserts requested DPOR, effective DFS
and the same RESOURCE_BOUND_UNPROVEN reason as the library report. Its real incomplete prefix also
round-trips JSON/native evidence and strictly replays.

Focused BytecodeDporReleaseTest passes in2s, including all pre-existing cases plus the default-limit
case. Diff/document-link checks pass. Production, schema, browser code, CI settings and timeouts are
unchanged. No redundant full build/Javadoc/browser/PIT or new CodeRabbit CLI run for these minor
comment/test/document edits; the two completed substantive CLI reviews remain the review evidence.
Eligible tests changed, so fresh complete paired CI must validate the new inputs; earlier mutation
checkpoints cannot substitute. Review/skip is recorded through agent-setup before pushing.


## PR157 CI timeout diagnosis

Run46996595659 at head0f15471 failed baseline shard2 in50m35s and candidate shard2 in43m3s, well below
the180-minute job cap. Build, default mutation and browser checks passed. Both affected assignments
failed the assertion-only ratchet on TIMED_OUT statuses, not missing artifacts or job duration.
The assignments have different class populations and their aggregate scores are not comparable.

Baseline75b686d: OpcodeExecutor.probe NEGATE_CONDITIONALS index243, and OpcodeExecutor.step
NEGATE_CONDITIONALS indices191/416 plus NON_VOID_METHOD_CALLS index415 timed out. The fastest selected
high-level test attempted Throwable fixture construction before asserting its result. Mutating
receiver-monitor readiness/acquisition or intrinsic exit can prevent setup from making progress.
The baseline contains no Spec99 code; changing only the feature branch cannot repair its pinned tests.

Candidate merge b7f65cc: BytecodeScheduler.advance NEGATE_CONDITIONALS indices102/104 and
NON_VOID_METHOD_CALLS index100 timed out. remainingEffectsAndActionsUseRealContinuations used an
unbounded wait for x=1. A no-progress scheduler mutant returned unchanged state and empty work forever.
That test now executes exactly ALOAD/ICONST/PUTFIELD's three reference transitions, asserts one executed
operation each and then asserts x=1. This strengthens the behavioral check without increasing limits.

A direct Throwable-constructor event regression builds trusted metadata with the Class-File API rather
than calling the loader. It checks READY/monitor identity, acquisition, body fuel, exit/release and
real BCI progress after a fixed number of step calls, so the inherited mutants fail an assertion before
entering a loader loop. The same one-file regression is prepared separately on the pinned main base
in interleave-setup-progress. Main publication is not presumed authorized by feature-branch review.

Focused Event/DPOR certificate tests pass. External diagnostic init scripts restrict only classes,
methods and the two implicated operators for local diagnosis; the configured CI operators, eligible
tests, timeouts and acceptance policy remain unchanged. Actual diagnostic mutation results and main
repair disposition are recorded after verification below. No timeout receives kill credit.


Pinned-baseline diagnostic with the prepared26-line BytecodeEventTest regression passed in3m26s:
130 KILLED/11 SURVIVED of141, zero timeout/error/uncovered statuses. All four exact failed CI identities
are KILLED by throwableSetupIntrinsicProgressIsExplicit, independently checked in the completed XML.
This diagnostic changes no production code and retains every eligible test; it narrows only local
method/operator selection and is not a complete affected/default acceptance population. The repair is
prepared as2391ef7 on fix/throwable-setup-mutation-progress, based on75b686d; Sam explicitly approved pushing it directly to main and updating PR157; remote main advanced from75b686d to2391ef7 without touching the canonical dirty checkout.


The candidate scheduler diagnostic passed in2m25s:71 KILLED/7 SURVIVED of78, zero timeout/error/uncovered statuses. All three exact failed identities were KILLED by BytecodePublicationTest.reversedAllocationsAndEscapeRetainCharges in this local test ordering. The DPOR regression now fails on empty reference work instead of waiting indefinitely, including when it is selected first as in CI; the completed XML checks the original class/method/
mutator/index identities, not merely aggregate counts. Main repair2391ef7 is merged into PR157 with
ordinary merge history, alongside the bounded DPOR regression. Production, host instrumentation,
resource defaults, configured operators/tests, job caps and shard policy are unchanged. The earlier
failed CI remains failed evidence; a fresh pinned main/candidate run is required. No new CodeRabbit
CLI for this small test-only CI repair; prior actual completed reviews are retained and the current
review/skip is recorded through agent-setup.

## Observer budget-owner coverage repair

Run47021567030 at PR head27c08c9 had one underlying failure: baseline shard0 recorded a timeout for
BytecodeEvidence.requireBudgetOwner, NON_VOID_METHOD_CALLS index27 (the first Terminal.check call).
The aggregate gate correctly rejected unsuccessful analysis. All four candidate assignments and the
other three baseline assignments passed; the same mutant SURVIVED in candidate shard0. The prior
seven executor/scheduler timeout identities did not recur. Saved artifacts identify baseline2391ef7
and merge candidate d1b8749; the exact integration test running at timeout is not established by the
PIT result, so no narrower timing attribution is claimed.

An in-memory reproduction showed the validation gap: original schema3 evidence rejects an observer
cutoff charged to actor0, whereas replacing the first check accessor with null accepts that same
payload. The repair adds BytecodeEvidenceOwnershipTest at the public container constructor, without
compiling/loading targets, searching, clocks or mocking the validator. Synthetic DTO fixtures are
explicitly not authenticated execution witnesses. It covers original/replay terminals, required
observer ownership, declared actor/setup charges, invalid owners, valid ordinary/check terminals and
schema1 absent-owner compatibility across the schema1–4 pairings supported by main.

Red/green verification temporarily changed only the built class, restored it in a finally block and
left all production source unchanged. All three owner-aware schema cases failed specifically because
the mutated validator did not throw IllegalArgumentException. After restoration,15 ownership cases
and connected replay/deadline cases passed:26 tests, zero failures/errors. Raw evidence is owner-red.xml,
owner-red.log and owner-green.log in sibling interleave-99-evidence.

One complete outer-class PIT run used the Spec102 local wrapper, one worker/thread and all configured
operators/eligible tests. It passed in86s. The saved same-main CI population and local result have the
identical115 class/method/descriptor/operator/index identities:96 KILLED/18 SURVIVED/1 TIMED_OUT became
109 KILLED/6 SURVIVED, zero timeout/error/uncovered statuses. Every previous assertion kill was retained;
12 survivors and the exact timeout identity became assertion kills. Index27 is killed by
observerCutoffsRequireObserverOwnership, schema4. These are outer-class scoped results, not default
or whole-project acceptance, and no timeout earns kill credit.

Six inherited outer-class survivors remain, without blanket equivalence adjudication or suppression:

| Method | Operator | Instruction index | Mutation |
|---|---|---:|---|
| constructor | CONDITIONALS_BOUNDARY | 33 | Changed conditional boundary |
| constructor | NON_VOID_METHOD_CALLS | 24 | Removed Objects.requireNonNull |
| constructor | NON_VOID_METHOD_CALLS | 27 | Removed Objects.requireNonNull |
| constructor | NON_VOID_METHOD_CALLS | 183 | Removed Cutoff.remaining |
| lambda$new$1 | TRUE_RETURNS | 9 | Always true |
| text | NON_VOID_METHOD_CALLS | 6 | Removed String.isEmpty |

The approved test-only repair was published to main as d4e9a8a and merged into PR157 using ordinary
merge history. Post-merge ownership/replay/current-jar DPOR release checks pass26 cases in3s. Existing
CodeRabbit substantive review evidence is retained; this small test-only CI repair uses connected-source
review and an agent-setup review/skip record, with no new CLI review claimed. No production, API/schema,
harness, CI settings, timeouts or mutation floors changed. No redundant full local build/Javadoc/browser
run was needed for unchanged production. Fresh complete paired CI must validate the final test inputs;
the failed run remains failed evidence and its aggregate comparison was never accepted.
