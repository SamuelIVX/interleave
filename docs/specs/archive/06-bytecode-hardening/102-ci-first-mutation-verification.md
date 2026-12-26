<!-- Calibrated sharded acceptance and failure diagnostics proposed for reviewed adoption. -->
# Spec 102: CI-first mutation verification

## Objective

Reduce local testing load and feedback time while preserving Interleave's mutation-testing capability
and acceptance requirements. Move complete affected mutation analyses to CI, introduce calibrated
class sharding, and retain focused local verification.

**Type: delta/refactor. Historical adoption status: implementation merged; paired acceptance and
two exact calibration trials verified for that profile.** See the
[implementation ledger](../../../measurements/102-ci-first-mutation-verification.md) and
[final calibration audit](../../../measurements/102-final-calibration-audit.md).
This is a separately selected infrastructure workstream. At original authoring Spec 97 remained
incomplete; Specs 94A–101 are now merged through PR #159. Changed-protocol calibration remains
incomplete; the F02 delta below addresses repeated oracle compilation, not a new bytecode capability. A specification
merge alone does not enable the new gate or establish a speedup.

## Scope

- Package/module: Interleave verification tooling and GitHub Actions.
- Create during implementation: `tools/mutation.py`, `tools/test_mutation.py`,
  the shared `tools/mutation_evidence.py` and `tools/mutation-inputs.init.gradle` adapters,
  `.github/workflows/affected-mutation.yml` and
  `docs/measurements/102-ci-first-mutation-verification.md`.
- Modify during implementation: `build.gradle.kts`, `AGENTS.md`, `.github/workflows/build.yml`,
  the affected workflow/tooling above and verification/status references introduced by this spec.
- Migrate reusable comparison logic from `docs/measurements/94C-compare-mutations.py`; preserve its
  documented invocation and historical-report reproduction. Do not create a competing comparator.
- Specification publication: this file, `docs/plans/ci-first-mutation-review.md`,
  `docs/plans/future-work.md`, `docs/plans/bytecode-contract.md`, and prospective verification
  references in Specs 97–101. Preserve completed milestone evidence.
- Off-limits: production interpreter, search, storage and consumer semantics owned by Specs 94A–101;
  existing regression assertions and the mutation accounting/floors owned by
  [Spec 12.06](../02-hardening-and-debt/12-mutation-hardening/06-mutation-ratchet.md). Existing `CONTEXT.md` owns the domain
  vocabulary; no additional domain document is introduced.

## Non-Goals

Whole-repository mutation expansion; PIT/Gradle/JUnit upgrades; incremental-history acceptance;
cached mutation verdicts; compilation caching beyond the explicit bounded test-only allowance below;
commercial accelerators or paid runners;
automatic removal of slow tests; production optimization; changed model-checking bounds; retroactive
correction of process deviations. Faster behavioral tests and fixture-input caching require later
measured, separately reviewable changes, retaining the original integration/oracle cases.

## Invariants

1. Every existing eligible covering test and configured mutation operator remains available.
2. Existing build, strict Javadoc, browser and default mutation gates remain enforced.
3. Only `KILLED` earns an assertion-backed kill. `SURVIVED` and `NO_COVERAGE` remain visible non-kills.
   The new affected gate accepts only those three statuses. The existing default ratchet retains
   Spec 12.06's status policy, including its adjudicated `EQUIVALENT` allow-list; an allowed equivalent
   still earns no assertion-backed kill. This spec adds no default-gate exception or policy change.
4. Scoped results identify their population and never substitute for a larger population's totals.
5. Every accepted report identifies immutable source revisions and its actual analysis protocol.
6. Independent JVM, generated-program, shrinking, replay and consumer tests retain their contracts.
7. Every local Gradle invocation includes `--max-workers=1 -PpitestThreads=1`. CI parallelism remains
   independently configured; do not put local serialization defaults into `gradle.properties`.

## Requirements

1. **R1 — Local feedback.** WHEN a developer requests local mutation feedback, THE SYSTEM SHALL accept
   explicit class selectors, retain the complete eligible test filter and operators, and label the
   result as scoped feedback. Empty selectors SHALL fail before Gradle starts.
2. **R2 — Local load.** WHEN the supported local mutation entry point runs, THE SYSTEM SHALL permit
   one cooperating Interleave PIT invocation across its worktrees, using one Gradle worker and one
   PIT minion. A competing invocation SHALL fail with an actionable message.
3. **R3 — Automatic acceptance.** WHEN a PR changes production/test Java, the mutation harness,
   Gradle configuration or verification tooling/workflows, THE SYSTEM SHALL run the affected remote
   mutation gate. Unrelated documentation-only changes SHALL not launch the affected census.
4. **R4 — Fresh pairs.** WHEN remote acceptance begins, THE SYSTEM SHALL run fresh baseline and
   candidate full build, strict Javadoc, tests, default PIT and affected PIT checks under one recorded
   analysis protocol. Candidate-only evidence SHALL not replace baseline checks. Restored PIT history
   or verdict reports SHALL not satisfy either run.
5. **R5 — Complete partitioning.** WHEN sharding is enabled, THE SYSTEM SHALL assign every in-scope
   compiled class to exactly one of four deterministic class-family shards, retaining nested-class
   grouping and identical eligible tests/operators across shards.
6. **R6 — Evidence validation.** WHEN reports are collected, THE SYSTEM SHALL require every planned
   analysis job to complete successfully and SHALL validate scope, provenance, report structure,
   engine totals and semantic mutant identities before aggregation.
7. **R7 — Honest comparison.** WHEN baseline and candidate results are compared, THE SYSTEM SHALL
   preserve inherited kills in unchanged compiled methods and separately report changed/moved
   methods, surviving identities and uncovered identities. Changed-method review remains a human
   acceptance obligation, recorded with dispositions in the implementation ledger and linked PR
   description before acceptance. An automated green comparison does not close unresolved review
   obligations or prove all inherited kills survive.
8. **R8 — Calibration.** WHEN sharding is proposed for acceptance, THE SYSTEM SHALL demonstrate
   equality against an unsharded reference on the same revision before enabling it. Measurements
   SHALL report actual elapsed time, runner consumption, memory and variability without invented
   speedup targets.
9. **R9 — Adoption.** WHEN this specification is implemented and calibrated, THE SYSTEM SHALL
   distinguish focused local feedback from complete remote acceptance and replace prospective
   archive-before-edit timing requirements with fresh, reproducible, SHA-pinned CI baselines.

## Failure Modes & Edge Cases

1. WHEN a planned job is missing, cancelled, timed out or unsuccessful, THE SYSTEM SHALL fail the
   affected gate; an `always()` collection job SHALL not turn failed dependencies into success.
2. WHEN XML is truncated, stale, malformed, unsupported or inconsistent with PIT's completed totals,
   THE SYSTEM SHALL reject it. A nonzero file size is not a completed report.
3. WHEN assignments overlap or mutant identities repeat, THE SYSTEM SHALL reject aggregation rather
   than deduplicate silently or select a favorable result.
4. WHEN provenance differs unexpectedly, THE SYSTEM SHALL reject comparison. Expected differences
   between baseline/candidate production and test inputs SHALL remain explicit.
5. WHEN a planned shard has no compiled target classes, THE SYSTEM SHALL record an explicit empty
   result. Missing mutation rows alone SHALL not establish an empty shard. A nonempty assignment
   yielding no mutations SHALL retain PIT's failing diagnostic, not fabricate a successful report.
6. WHEN calibration differs in identities or statuses, THE SYSTEM SHALL keep sharded acceptance
   disabled and retain complete unsharded remote verification.
7. WHEN the specified PR candidate is unavailable or conflicted, THE SYSTEM SHALL report the gate
   as blocked/failing rather than silently analyze a different revision.
8. WHEN the local wrapper is interrupted, THE SYSTEM SHALL terminate or account for its owned child
   before releasing its execution lock. Unexpected orphan-process evidence SHALL require diagnosis,
   not automatic lock removal and a second launch.
9. WHEN baseline and candidate protocols are incompatible, THE SYSTEM SHALL stop with their
   differences; no silent version downgrade, test-filter change or baseline source replacement.
10. WHEN any test input or runtime dependency changes, THE SYSTEM SHALL require a complete new affected
    population at that input revision before acceptance. A focused class rerun SHALL not mask a lost
    kill in another class by retaining its older test-revision result.

## Acceptance Criteria

- **AC1 (R1/R2):** Local execution preserves configured tests/operators, applies both required Gradle
  flags, rejects empty selections and a second cooperating invocation, and handles cancellation.
- **AC2 (R3/R4):** Relevant PRs launch fresh immutable pairs including full build/strict Javadoc/tests
  and separate default/affected PIT at each revision; unrelated documentation-only changes do not.
  Manual dispatch rejects unsupported revision relationships.
- **AC3 (R5/R6):** Planned class assignments are complete/disjoint; every job is accounted for;
  malformed, stale, overlapping, incomplete and inconsistent evidence fixtures fail validation.
- **AC4 (R7):** An intentionally lost unchanged-method kill fails comparison. Changed methods and
  whole-class replacement reports remain separately identified.
- **AC5 (R8):** One unsharded reference and two independently executed four-shard runs on the same
  revision contain identical semantic mutant identities and statuses. Record all runs, including
  discrepancies; do not retry until a favorable set can be selected.
- **AC6 (R8):** The measurement ledger contains actual resource/performance observations, conditions,
  raw evidence links and limitations. Investigate regressions before enabling sharded mode.
- **AC7 (R9):** Agent guidance and active bytecode clauses consistently describe the adopted gate;
  historical evidence and the Spec 97 timing deviation remain unchanged.
- **AC8:** Existing default mutation, build/Javadoc and browser checks remain operational. The
  infrastructure PR's draft status makes pending remote calibration explicit.

## Refactor Baseline & Rollback

- Pre-change baseline: verify remote main and record its exact SHA before implementation. Authoring
  observed `cccd74197530689df6cd58a2883d90b1b90af983`; this is not a future fresh baseline.
- Historical observations: completed local Spec 97 affected runs took approximately 89 and 96
  minutes. These are run observations, not controlled optimization measurements or CI baselines.
- Preserved invariants: mutation populations/operators/test eligibility, assertion-backed accounting,
  production semantics, consumer checks and historical command compatibility.
- Call-site migration: local agent commands, CI execution/collection, existing comparator invocation,
  measurement guidance and prospective verification clauses in Specs 97–101.
- Rollback criteria: omitted population coverage, unexplained status differences, provenance failures,
  resource errors, invalid aggregation or an uninvestigated performance/resource regression.
- Rollback behavior: retain/set the affected workflow's default mode to `full`, requiring complete
  unsharded remote analyses; preserve the existing default gate. Failed sharded calibration remains
  visible. Later fallback requires a separate fresh successful full analysis and an explicit reason;
  cancellation or partial reports do not satisfy it.

R9 changes prospective policy after adoption. It does not claim that Spec 97 met its original timing
requirement or replace its historical evidence. The dirty Spec 97 worktree and original checkout
remain untouched while this infrastructure is authored and implemented separately.

## Design

### Tooling and local execution

`tools/mutation.py` is verification-only, using Python's standard library:

- `local --classes <comma-separated selectors>`: scoped feedback with locking and both Gradle flags.
- `plan --base <sha> --candidate <sha> --base-classes <directory> --candidate-classes <directory>
  --base-record <baseline-build/record.json> --candidate-record <candidate-build/record.json>
  --output <manifest>`: plan assignments from separately compiled revision inventories and the
  records produced by their corresponding successful build preflights.
- `validate --manifest <file> --reports <directory> --output <directory>`: validate execution evidence and aggregate it.
- `compare --baseline <directory> --candidate <directory> --output <file>`: compare validated populations/keys.

Use an OS-backed lock under the canonical Git common directory, shared by the repository's
worktrees. This serializes cooperating wrapper invocations; it is not a system-wide scheduler and
does not claim to intercept arbitrary direct Gradle launches. Keep existing Gradle commands valid;
document the wrapper as the supported routine local workflow. Pass arguments as an argument vector,
not shell-evaluated selector text. No production Java/library/CLI/evidence API changes.

### Revision and protocol selection

Automatic PR checks use the event's immutable target-branch SHA as baseline and its corresponding
immutable PR merge revision as candidate. Record the PR head SHA separately and verify the merge
revision's relationship to the recorded base/head. Label results as merge-candidate evidence, not
branch-head evidence. A changed base/head requires a new pair; older runs cannot attest a new pair.

Manual dispatch uses the workflow on main and full base/candidate SHAs reachable from refs in this
repository. The base must be reachable from main and an ancestor of the candidate. Callers cannot
supply an alternate executable, workflow or arbitrary repository. Automatic fork PRs retain ordinary
`pull_request` isolation and their recorded head repository/ref; manual dispatch is same-repository.

A common controller runs outside the separate source checkouts and passes supported overrides to
each build. Never copy candidate production/test sources or build scripts over the baseline. Record
resolved task configuration at execution, not just requested command arguments. Both revisions must
use matching JDK/PIT/plugin/operator/test-selection/harness policy, while their source/test and
compiled hashes remain revision-specific. Calibration is required when analysis policy changes.

Each revision requires a fresh full build, strict Javadoc, test suite and separate default PIT report,
in addition to affected PIT. Run build/Javadoc/tests/default PIT once per revision, not once per shard.
The existing Build workflow calls the affected workflow as a reusable workflow after its candidate
build/default jobs. Those jobs export completion/provenance artifacts for reuse only when their
candidate SHA, inputs, protocol and required checks match exactly; otherwise run the missing checks.
Manual dispatch performs both revisions' checks itself. Always run baseline checks against its own
sources/tests; prior milestone counts or candidate-only checks are insufficient.

Test-only fixture compilation may reuse bounded immutable javac output bytes within one compiler
owner bound to the current JDK and immutable classpath. Keys must include complete source, release
and debug selection. Materialize fresh files only into empty writable native outputs; other outputs,
failed compiles and over-budget templates follow the real compiler path. Cache no interpreted state,
oracle execution, PIT outcome/history or cross-process baseline result. All assertions and independent
JVM oracles still execute. Demonstrate file isolation, input separation, bounded fallback and identical
scoped mutant identities/statuses. Changed test inputs still require fresh complete remote acceptance;
scoped speed measurements do not establish full-reference calibration or relax its existing cap.

### Oracle compilation reuse — F02 delta

This extends the compilation-only allowance above to the independent oracle wrapper. It does not
cache execution or answers. The owner is bound to its fixed JDK/options and immutable dependency
contents; target files remain immutable during each call, but may change between calls.

1. WHEN compiling an oracle, THE SYSTEM SHALL use exact generated source and sorted relative target
   names/full byte equality for reuse. A normal HashMap may hash keys, but collisions SHALL compare
   actual bytes. Paths/timestamps alone are not identity.
2. WHEN inputs/output are eligible, THE SYSTEM SHALL retain only successful diagnostic-free output
   and materialize fresh owned files. Every oracle call SHALL still execute its independent JVM.
   All emitted regular files, including auxiliary classes, belong to the template.
3. WHEN compilation prints diagnostics, THE SYSTEM SHALL forward them without unbounded buffering
   and decline retention. Errors, required source/materialization failures and subprocess behavior
   retain their existing failure semantics. Optional inspection/snapshot failure SHALL decline reuse,
   not reject otherwise valid compilation or conceal partial materialization.
4. WHEN retention/traversal limits or unsupported filesystem/classpath inputs prevent reuse,
   THE SYSTEM SHALL compile normally. Initial owner limits are1024 templates,16MiB logical retained
   source/key/name/output payload and256 visited entries per tree, including directories. These
   exclude JVM/container overhead. No eviction, persistence, shared mutable files or global reset.
5. WHEN concurrent calls compile, THE SYSTEM SHALL serialize compiler ownership but release its
   lock before subprocess launch/wait. Callers own distinct workspaces. Processor-discoverable roots,
   source-bearing dependency directories/JARs, nonclass target inputs, symlinks and
   populated/unwritable/non-native outputs decline reuse. Fixed-root metadata inspection is bounded
   to4096entries per root, separately from the256-entry target/output snapshots; inability to prove
   source-free roots falls back to javac. This retains implicit source/class timestamp selection.

**Acceptance:** real javac/JVM regressions cover changed constants/transformed bytes, hash collisions,
source separation, diagnostics/errors, all output files, bounded fallback, file/concurrent isolation
and fresh execution/static state on hits. Real suite workloads must show hits, not only synthetic
inputs. Aggregate counters distinguish misses/bypasses/retention declines without per-call logging.

**Baseline and rollback:** record fresh merged main and method-scoped PIT before edits; preserve
all operators/eligible tests and compare complete raw identities/statuses after edits. Measure two
fresh forks with three alternating paired12-call workloads (four inputs repeated three times),
plus cold unique inputs. Require six warm-pair wins and positive per-fork median savings, disclose
cold cost/payload, and require lower scoped PIT wall time. If PIT timing alone is inconclusive,
one reverse pair is allowed; assess both pairs together. Unclear benefit or any correctness loss
stops default enablement/publication of the cache, rather than triggering repeated full CI runs.
No whole-project score, remote speedup or calibration success follows from this diagnostic.

The interface migration is confined to BytecodeFixtures.oracle compilation and a test-only owned
compiler; its existing execution block and production/helper fixture compiler stay unchanged.
Fresh paired remote acceptance remains required. After merge and authorization, calibration uses
the merged revision for both roles with full references and both fresh shard trials. Logging,
two-worker CI and preflight changes require separate measured/reviewed work; current policy stands.

Use ordinary read-only permissions, pinned actions and standard hosted runners; no privileged
`pull_request_target` execution, new secrets, paid runners or permission changes. These checks establish
reproducible provenance under the reviewed CI workflow; they are not cryptographic attestation against
a malicious workflow author.

### Scope and scheduling

Freeze this named `bytecode-consumers` selector population for the initial affected gate:

```text
dev.samhb.interleave.bytecode.*
dev.samhb.interleave.BytecodeTraceJson*
dev.samhb.interleave.ResultJson*
dev.samhb.interleave.core.BytecodeEvidence*
dev.samhb.interleave.InterleaveRunner*
dev.samhb.interleave.TestResult*
dev.samhb.interleave.TraceRecord*
dev.samhb.interleave.search.TraceReplayer*
dev.samhb.interleave.report.BenchmarkHarness*
dev.samhb.interleave.report.BenchmarkResult*
dev.samhb.interleave.report.ReportWriter*
dev.samhb.interleave.report.SoundnessAttestation*
dev.samhb.interleave.cli.Main*
```

Keep `targetTests=dev.samhb.interleave.*`, all current operators and the existing mutation harness.
Expand selectors against each revision's actual compiled inventory. Group binary names by the prefix
before the first `$`. The current implementation uses compiled-byte-size LPT: sum each selected
family's member sizes, sort by descending family bytes and then family name, and assign each family
to the least-loaded of four shards (lowest shard index breaks ties). Bind measured class sizes into
the plan and rederive assignments during validation. A new/missing class is explicit in its revision's
inventory. Validate inventory union/disjointness independently of report rows. Classes with no
eligible mutants need not appear in XML; absence alone proves neither omission nor completion.

Run at most four analysis jobs concurrently, initially one PIT minion per job, with a 180-minute job
timeout. Preserve existing per-test PIT timeout/error policy and the independently parallel existing
CI jobs. Support `full` and `sharded` execution modes; default to `full` until calibration passes and
its evidence is manually reviewed. Byte size is a cost proxy, not a measured runtime-balance
claim. The historical hash/static-weight calibrations do not establish the current LPT profile.
A partition-policy or analysis-protocol change requires fresh calibration.

Run the affected gate on changes under `src/main/java/`, `src/test/java/`, `src/test/resources/`,
`src/mutationHarness/`, `tools/`, `gradle/`, the Gradle wrapper/settings/properties/build files and
`.github/workflows/`. Compute the changed-path decision from the immutable PR pair. Always expose
an affected-gate summary: a documentation-only skip must state the checked revisions/reason, not
claim a completed mutation run. Do not alter repository branch protection in this workstream.

### Evidence validation and comparison

Use a version-1 JSON manifest containing source/controller revisions, mode/shard identity, planned
class lists, resolved class/test selectors, toolchain/operator/harness/dependency identities and
compiled-class fingerprints. Record completion status, PIT summary, XML and logs per job. The
controller creates the plan; validation compares worker observations with the plan and each other.
Unknown manifest versions, absent fields and unexpected revision/protocol mismatches fail closed.
Completion is committed only after artifact collection and validation succeed; a zero Gradle exit
alone cannot mark the execution complete. Build evidence records observed build/Javadoc/test task
outcomes, rejecting skipped, no-source, missing or failed checks.

Begin with an empty report directory. Require successful Gradle completion, PIT's completed summary,
the expected resolved selectors and closed XML whose generated/status totals agree with that summary.
For a nonempty successful mutation report, require a `mutations` root and at least one valid mutation
row. Preserve the pinned PIT XML shape; required fields are class, method, descriptor, mutator,
instruction indexes, blocks and status. Incompatible future shapes need an explicit reviewed adapter.
Reject XML DTD/entity declarations and duplicate identities before aggregation. These are real
execution/completeness checks, not an inference from class inventory or a file existing.

Semantic identity is `(class, method, descriptor, mutator, ordered indexes, ordered blocks)`; source
line numbers are diagnostic only. Accept only `KILLED`, `SURVIVED` and `NO_COVERAGE` for successful
affected populations. The separate default population retains Spec 12.06's status policy. Sum counts,
never percentages. Keep raw reports immutable. Acceptance aggregates require identical full production,
compiled-test, test-resource and runtime-dependency inputs within each revision, plus matching protocol.
Whole-class replacement reports may replace all rows of a class only under those identical inputs,
never selected favorable rows. A test edit requires a fresh complete affected population; focused
replacements after test edits remain diagnostic and are excluded from acceptance aggregates. Baseline
and candidate may differ in test inputs, but each must have its own internally consistent census.
Record effective PIT features in their actual order, both coordinator and minion JDK identities,
the complete effective ordered coordinator JVM arguments (including managed heap limits, system
properties and argument providers after selecting main/fallback arguments) and ordered launch/test classpaths, including
directory/file interleaving. Resolve a nonempty task-level test override before the configured test
selector; validate what PIT actually receives. Default evidence requires the full ratchet's explicit
`RESULT: PASS`, which scoped runs omit even when given the exact default target globs. Bind the actual harness
agent and release JAR's logical entry contents (including manifests), ignoring only ZIP timestamps
and entry order. Input comparison includes declared empty classpath directories.

Deepen the existing compiled-method comparison rather than copy its current parser unchanged. Retain
descriptors, executable instructions, constant values/member references and handlers; normalize only
actual constant-pool operand indexes, `ldc` widths and branch/handler BCIs to instruction positions.
Ignore debug values in method-body comparison. Never apply global `#digits` replacement to resolved string contents: `"#12"`
and `"#34"` must remain different constants. A pool-index relocation with unchanged contents must
remain comparable. Compare the union of both compiled class/method inventories, including candidate-only
classes/methods and synthetic methods. Added, changed, removed or moved methods are unmatched, reported
with their available mutation counts and require R7's human disposition, including zero-mutant methods.
Keep methods with unresolved disassembly in the review list. Independently, when both
inventories contain the method, the protocol is verified and the defining class bytes are
identical, require every inherited kill at its original coordinates. The class digest covers
bootstrap data omitted by javap. A missing identity, survivor or uncovered replacement fails
this check even when the method remains unmatched for normalized reporting. See the
[loader regression](../../../measurements/134-inherited-kills.md).

Method-body correspondence alone does not prove PIT coordinate correspondence. Raw PIT indexes can
count ASM line/frame/label nodes, so moved debug nodes can change identities without changing the
executable instructions. Establish coordinate stability separately before claiming a lost or preserved
kill. The initial adapter proves raw coordinates only for identical defining class bytes under the
same PIT protocol. Pool relocations still compare equal at the normalized body level, but without a
proved coordinate mapping their mutant correspondence remains explicitly `unresolved-coordinates`,
requiring human disposition. Do not guess correspondence by matching raw indexes across changed
classes. Javap may omit literal trailing whitespace; rendered constants alone cannot prove equality.
The shared comparator requires explicit caller-verified protocol equality before matching raw
mutants. The historical four-argument diagnostic has no such manifests, reports `unresolved-protocol`
and cannot infer lost or preserved kills. Its raw default identity/status comparison is diagnostic too.

Retain declaration modifiers such as `synchronized`, static/native flags and access changes in the
comparison. A javap NaN rendering does not expose its raw constant-pool payload; treat that method as
unmatched rather than infer equality from the rendered text.

If the chosen disassembly omits behavior-relevant bootstrap/constant-dynamic data or a construct cannot
be resolved safely, classify the method as unmatched with a reason. Do not infer equality from identical
`invokedynamic` descriptors while ignoring changed bootstrap recipes. The initial adapter may conservatively
leave such methods unmatched; broader normalization is not required to enable calibrated execution.

Keep dependency caches. Never restore PIT history/verdict reports as fresh acceptance evidence.
Upload logs/manifests/XML/compiled inputs even after failures; artifact upload does not confer success.
Retain artifacts for 30 days and commit a concise measurement ledger with revision/run links, counts,
residual identities, calibration outcomes and resource/performance observations.

### Measurements and rollout

The first implementation calibration exposed a PIT-only prerequisite documented in
[bytecode mutation stability](../../../measurements/bytecode-mutation-progress.md). Its DFS assertion
must use states actually admitted at each prefix, so an unlimited caller budget cannot disable the
9S frame-work bound. Its zero-duration deadline input must expose equality deterministically while
preserving the immediate zero-state interruption and the original comparison. Production execution,
limits and timeout gates stay unchanged. Merge the harness correction into main first, then compare
fresh baseline/candidate runs under that same new harness. Failed old-profile calibration and a
timing-sensitive inherited kill remain visible; they cannot be waived as acceptance.

PR #152 exposed the corresponding prerequisite for finite-library analysis and builder payload loops;
see [library mutation progress](../../../measurements/library-mutation-progress.md). Its PIT-only assertions
require each requested analysis pass and frame enqueue to add monotone facts, and bound builder writes
by 2 + 2 times the selected String length ceiling. Validate original outcomes, each fact family, real
library definitions and the actual nonprogress/payload mutant shapes. Merge this protocol correction
into main before fresh paired 97B acceptance. Retain timeout/memory statuses as non-kills, the current
job limit and all existing production semantics; do not accept old/new-harness comparisons.

PR #159 exposed a further library progress prerequisite: negating the convergence branch can
repeat a stable pass with `changed == false`. The PIT-only progress assertion must check the
actual taken backedge rather than only a true flag. Preserve finite original behavior and require
the exact logical assertion on the stable-pass mutation. This changes the harness protocol: publish
its isolated correction to main before comparing refreshed #159 revisions, retain incompatible
old/new-harness runs as failed, and require fresh calibration before accepting sharded results under
the new protocol. No production semantics, protocol-equality check or timeout policy is relaxed.

The selected follow-up repairs failure collection and proposes LPT adoption on merge. Successful
[run 46558862949](https://github.com/SamuelIVX/interleave/actions/runs/46558862949), pinned to
`9443125d3a47b50c0010554a8cd2025ed521d179`, validates both full populations and two exact shard trials
after the merged deduplication prerequisite. The earlier failed run remains failed in the ledger.
This adoption PR presents that evidence for Sam's review: merging selects four fresh baseline and
four fresh candidate assignments, with max-parallel four. Full build/Javadoc/tests/default PIT
remain fresh once per revision; the 180-minute cap and all test/operator/status rules are unchanged.
The CLI default remains full. Both workflow mode defaults become sharded, with explicit full
fallback; `calibrate=true` always resolves to a full reference regardless of requested workflow mode.

Collect preparation and analysis artifacts into separate namespaces before enforcing the final
verdict. Analysis artifact names and their one execution record must match the exact planned
label/shard/trial assignments; do not flatten downloads or overwrite colliding records. Empty
assignments validate the actual checkout, controller and planned tuple, and explicitly state that
PIT was not executed. Nonempty affected records retain one effective minion.

The summary writes dependency diagnostics before checkout/downloads, attempts available collection,
and runs validation/comparison only when their prerequisites succeeded. It publishes nonempty
`mutation-diagnostics` for failed/incomplete acceptance; `mutation-validated` is reserved for
successful population validation and inherited-kill comparison with required files present. The
final verdict still rejects failed/cancelled dependencies, missing/extra/duplicate artifacts,
failed required downloads and invalid evidence. Documentation-only success requires successful
preparation and explicit `required=false`; unknown selection is not a skip. Collection success
cannot override execution failure. Hard cancellation or runner loss permits only best-effort upload.
The earlier LPT attempt in run46478776294 exposed a baseline exact-deduplication mutant timeout;
see [the merged assertion prerequisite](../../../measurements/102-dedup-assertion-prerequisite.md).
PR154 supplemented the existing large-budget integration checks with independently enumerated
finite-state membership assertions while retaining the original tests, production bounds and all
timeout/status policies. Successful run46558862949 satisfies the required fresh calibration after
that correction; reviewed adoption on merge remains the next step. The earlier baseline is not waived.

Perform one unsharded reference and two fresh sharded executions on one exact revision using the same
protocol and no PIT history. Compare semantic identities/statuses exactly. Record elapsed time,
aggregate runner time, peak resident memory where supported, runner/JDK conditions, shard duration
imbalance, initial coverage cost and observed variability. Label unavailable metrics unavailable;
heap limits are not resident-memory measurements. Do not claim a general speedup from one population.

Only enable sharding after AC5–AC8 pass and Sam reviews the calibration evidence. Initial infrastructure
CI may collect calibration while the PR remains draft. Publish its link and stop; Sam supplies CI and
review results. Do not begin a watcher. Later test optimization must retain original regressions and
use measured expensive paths; it is not bundled into this infrastructure implementation.

## Current State

- [verified] Authoring remote main is `cccd74197530689df6cd58a2883d90b1b90af983`; 102 was available.
- [verified] Default PIT targets `state.*` and `cb.*`. The broad bytecode/consumer census is distinct.
- [verified] `pitestTargetOverride` changes mutation classes while broad eligible tests remain enabled.
- [verified] PIT 1.30.0, Gradle PIT plugin 1.19.0 and JUnit plugin 1.2.3 are configured; history is off.
- [verified] The plugin exposes existing overrides but not every engine tuning option. This design
  requires neither an invented `mutationUnitSize` property nor a version change.
- [verified] The original and Spec 97 worktrees contain uncommitted work and remain preserved.
- [verified] Existing domain vocabulary belongs to `CONTEXT.md`.
- [verified] Local implementation includes the supported controller/wrapper, common resolved-input
  exporter, shared historical/CI comparator and Python checks; workflow syntax validation passes.
- [verified] PR145's first paired CI run has identical base/candidate inputs but failed both
  calibration trials on an unlimited-budget pop-removal timeout. Its full comparison also exposes
  one timing-sensitive deadline-boundary kill. The prerequisite record above preserves that evidence.
- [verified] Final PR145 run45942608351 passes paired acceptance and both exact shard trials.
  The final audit records measured timing variability, partition imbalance and manual dispositions.
- [unverified] Whether fixture compilation or individual integration tests dominate mutant execution.
- [unverified] Delivered end-to-end PR acceleration and reduced memory consumption. Peak process-tree
  RSS is not measured; successful calibration does not itself adopt sharded acceptance.
- [deferred] Incremental-history acceptance, broader/cross-process compilation caching beyond the explicit test-only allowance, and commercial acceleration.

## Tests

Proposed names in `tools/test_mutation.py`, using standard-library `unittest`:

- `test_local_preserves_protocol_and_limits` (R1/R2).
- `test_local_lock_rejects_overlap_and_handles_interrupt` (R2).
- `test_pr_revision_and_scope_selection` (R3/R4).
- `test_partition_is_complete_disjoint_and_deterministic` (R5).
- `test_nested_classes_share_a_shard` (R5).
- `test_missing_duplicate_stale_and_truncated_reports_fail` (R6).
- `test_wrong_revision_protocol_or_engine_total_fails` (R6).
- `test_unknown_and_resource_statuses_fail` (R6).
- `test_aggregate_sums_counts_instead_of_percentages` (R6).
- `test_lost_unchanged_method_kill_fails` (R7).
- `test_changed_methods_and_class_replacements_remain_explicit` (R7).
- `test_pool_index_normalization_preserves_hash_digit_string_contents` (R7): `"#12"` versus `"#34"`
  is changed; relocating a real pool operand with unchanged contents is comparable.
- `test_candidate_only_classes_and_methods_require_disposition` (R7).
- `test_unresolved_bootstrap_data_is_unmatched` (R7).
- `test_changed_tests_cannot_reuse_another_class_old_kills` (R6/R7): two classes share a test; after a
  test edit, rerunning A cannot retain B's old kill. Reject mixed inputs and require a new full census.
- `test_baseline_checks_cannot_be_replaced_by_candidate_results` (R4).
- `test_candidate_check_reuse_requires_exact_provenance` (R4/R6).
- `test_calibration_mismatch_keeps_full_mode` (R8).

Use fixture subprocesses for wrapper lifecycle tests, not a real heavy PIT job. Small compiled-method
fixtures exercise constant-pool/BCI/debug changes and real changed instructions. High-risk defects
include omitted-job validation, duplicate acceptance, inverted status checks, summing percentages and
removed inherited-kill checks. Derive literal partition/count expectations independently, per AGENTS.md.
Python tool tests join ordinary CI; full PIT calibration is separate evidence, not mocked execution.

## Constraints

- Dependencies: Spec 12.06's ratchet and the existing comparison machinery; no dependency on completed
  Spec 97 implementation. Keep the shared bytecode verification/oracle contracts intact.
- Ordering: specification-only PR, then separate infrastructure implementation, then resume Spec 97
  after Sam's merge update. Specs 98–101 and weak-memory work remain parked.
- Compatibility: preserve existing commands, historical comparator invocation and report reproduction;
  adopt the new gate prospectively after implementation/calibration, not upon specification merge.
- Oracle contract: a fresh unsharded run is the shard-calibration reference. Synthetic malformed
  evidence tests separately validate tooling; they do not establish real PIT completeness or speed.
- Skills/workflow: use doc-coauthoring and fresh-reader testing for the spec; codebase-design,
  domain-modeling using the existing owner, ordinary review and relevant security review for tooling.
  Use meaningful behavioral tests for nontrivial logic and preserve distinct regressions.
- Review gates: run actual CodeRabbit CLI after completing this specification and for substantial
  implementation. Address valid findings and record actual completion/quota/error through
  `agent-setup review-record`; ordinary review cannot replace required CLI evidence. Do not purchase
  credits, change review configuration or fabricate a completed review.
- Specification publication: validate structure, relative links, configuration where changed and
  whitespace; record reviews/skips in the linked authoring record. No heavy Gradle/PIT runs are
  required for this documentation-only bundle.
- Implementation publication: complete appropriate tool tests, integrated build/strict Javadoc,
  default PIT and relevant compatibility checks, with remote affected/calibration status explicit.
  Local runs always use both required flags; avoid repeating unchanged gates without a cause.
- Include `Co-authored-by: Codex <noreply@openai.com>`. After each PR publication, report its link and
  stop. Sam supplies CI/review/merge updates; no watcher or next milestone starts automatically.

## Context

- [PIT coverage-driven test selection](https://pitest.org/quickstart/basic_concepts/).
- [PIT performance guidance](https://pitest.org/faq/).
- [Incremental-history dependency limitations](https://pitest.org/quickstart/incremental_analysis/).
- [Pinned Gradle plugin task implementation](https://github.com/szpak/gradle-pitest-plugin/blob/release/1.19.0/src/main/groovy/info/solidsoft/gradle/pitest/PitestTask.groovy).
- [GitHub bounded matrix execution](https://docs.github.com/en/actions/how-tos/write-workflows/choose-what-workflows-do/run-job-variations).
- [Specification authoring/review evidence](../../../plans/ci-first-mutation-review.md).

Incremental history, cheap behavioral killers, broader fixture-input caching beyond the explicit allowance and commercial acceleration
were evaluated as alternatives. History's incomplete dependency invalidation prevents fresh-gate
equivalence; the others require measured follow-up work. No alternative contributes invented savings.


## F03 — Guarded CI worker experiment after F02

**Selected follow-up:** calibration48483560372 at18f9eb0 still lost both full references to the
180-minute cap after oracle compilation reuse. One of eight shard jobs additionally produced one
TIMED_OUT instead of an assertion kill. This is incomplete evidence, not accepted calibration.
F02's source/byte reuse remains in place; F03 measures a different execution profile.

### Execution contract

1. Ordinary acceptance SHALL retain one affected PIT thread. Manual dispatch on main MAY select
   `threads=2` only with `mode=full`, `calibrate=true` and identical immutable baseline/candidate
   revisions. This does not adopt two-thread sharded acceptance or validate an older calibration.
2. All fresh preflight/default/full-reference/shard executions in that experiment SHALL resolve the
   same thread policy. The controller pins one or two threads and1024MiB per minion; existing
   Gradle memory guards remain effective. Clamping, mismatched actual settings or unsafe test roots
   SHALL fail before mutation execution. The2048MiB aggregate minion heap ceiling is not measured RSS.
3. Resolved protocol SHALL bind `workerThreads`, artifact-isolation policy and all effective child
   arguments. Workers derive their policy from the immutable plan. Reuse, comparison and calibration
   SHALL reject mixed profiles, even when production bytes match. Legacy records are one-thread
   observations; they cannot establish two-thread acceptance.
4. Every fixed-name test artifact and saved generated regression SHALL use the shared test-only
   TestArtifacts path interface. In PIT, independently created process directories below
   build/mutation-artifacts own these outputs. Ordinary test runs retain existing build/*.json
   browser-producer names. Writes/parent creation failures remain real test failures.
5. Both immutable revisions receive the same mutation-artifact JVM flag via the controller init
   script. Legacy test suites may ignore it only under the one-thread policy. Two threads require
   the compiled output-routing helper and the flag; no baseline source overlay is permitted.
6. Eligible tests, mutation operators, shrinking, independent oracle execution, assertion-backed
   status accounting, timeouts and180-minute job caps SHALL remain unchanged. The registry's direct
   null/supported/user-owner contract adds a cheap assertion route; existing integration cases stay.
7. Local Gradle runs SHALL retain --max-workers=1 -PpitestThreads=1. Two-thread execution is remote
   experimental evidence, never a local workaround for Mac load. Matrix max-parallel remains4.

### Verification and adoption gate

Use codebase-design for the shared artifact seam, diagnosing-bugs for timeout attribution,
ponytail-review for independent connected-code review, and actual CodeRabbit CLI before publication.
Keep CONTEXT.md's existing domain ownership; no new domain document is needed. Test real child JVM
path ownership and ordinary producer compatibility, invalid paths, forged/clamped worker counts,
missing isolation/heap bounds, mixed plans and attempts to use two threads outside calibration.

Before implementation measurements, preserve a fresh main one-thread method census and actual
failed calibration artifacts. Compare exact mutant identities/statuses after the added registry
assertion, reporting any newly assertion-killed survivors rather than hiding them. Scoped PIT is
feedback, not whole-project acceptance. Run one integrated build/strict Javadoc/Python suite and
ordinary browser artifacts. All local Gradle commands use the required flags.

Remote follow-up after merge requires controlled one-/two-thread measurements on the same selected
population and revision, preserving every trial and non-assertion status, then a same-profile full
reference with two fresh four-shard trials. Record elapsed time, test/mutant counts, CPU, GC and
runner memory observations with their scope and limitations. Heap caps alone never establish peak
memory. Stop on changed assertion outcomes or non-assertion errors; do not select favorable reruns.
One/two-thread comparisons are preservation evidence, not mixed-profile acceptance aggregates.

No two-thread speedup or deterministic parallel correctness is established by specification or
local single-thread tests. Do not activate routine two-thread acceptance until reviewed remote
preservation/calibration/resource evidence supports it. Revert dispatch to threads=1 to disable the
experiment. Further logging/process/oracle optimization and future feature-table work remain parked.


### Exploratory probe interface

The manual Mutation worker probe workflow remains exploratory and never supplies acceptance
artifacts. The current controlled series below supersedes the separate-runner and two-class
experimental selections; those recorded runs remain historical evidence. The single-run
worker-probe/compare-worker-probes commands remain available for independent evidence inspection.
They do not become acceptance aggregates. Actual parallel-worker and exact outcome guards apply.


### F03 correction — Require a genuinely multi-unit worker probe

Run48718707027 on a49c218 preserved all411outcomes (355K/44S/12NC), but both logs report one
mutation unit. Configured two threads therefore did not establish parallel mutation throughput.
Its318.056s/488.974s observations remain historical; never select them as parallel speed evidence.

- The initial corrected probe selected complete BytecodeIntrinsics and BytecodeLoader classes.
  The current balanced selection below supersedes that diagnostic selection, without narrowing
  eligible tests, methods or operators within any selected class. All selected populations must
  exist before launch; exact outcome and protocol/input comparison remain mandatory.
- A successful comparison SHALL require at least two actual mutation units in PIT's final unit
  summary and at least two mutated classes in the completed report. Missing/changed summary format
  is unproven evidence, not permission to assume one unit per selected name.
- On dedicated GitHub-hosted Ubuntu runners, probe-only monitoring SHALL sample procfs every
  nominal250ms while Gradle runs. Match the Java mutation-minion main class from pinned PIT1.30.0;
  exclude coverage/oracle JVMs. Do not store or print command lines. No other PIT invocation may
  share this runner; detached Gradle JVMs make inferred launcher ancestry insufficient here.
- Bind each minion's PID and kernel start time to its user/system CPU ticks. A progress window
  requires positive CPU deltas for the same live identity in consecutive samples. PID reuse,
  missing samples and idle/terminated processes cannot supply progress. Retain bounded summary
  counters and one two-minion witness with sampling-window elapsed times and before/after ticks.
- Require one progressing minion in the one-thread arm and two, with a valid overlapping witness,
  in the two-thread arm. Configuration alone is insufficient. This establishes observed process
  CPU progress within a shared sampling window, not simultaneous execution at instruction precision
  or proof of deterministic parallel correctness. Busy GC/startup is included in process CPU work.
- Hash-bind worker-activity.json to the execution record and reject stale, missing or failed
  collection. Collection failures preserve the engine result/log and explicit error; they cannot
  validate worker overlap. Routine acceptance remains on its existing subprocess path and policy.
- Report the sampled sum of minion RSS separately: it excludes Gradle/coordinator/oracle processes,
  can miss peaks between samples and double-counts shared pages. Neither it nor GNU time is a
  complete concurrent-memory census. No whole-run memory or speed guarantee follows from it.

Retain all previous probe evidence. Validate one-unit rejection against the real completed first
probe, then test procfs parsing, excluded JVMs, PID reuse, empty samples, true/idle progress, real
child completion and collector failures through filesystem/process fixtures. Use diagnosing-bugs,
codebase-design/ponytail-review and actual CodeRabbit review. No Java production behavior changes;
Python/config checks are the local gate. Existing local Gradle limits remain binding if needed.
After merge, run the corrected remote probe before considering full calibration; no automatic
adoption or follow-up dispatch in this correction PR. Actual Linux/parallel performance remains a
remote gate rather than a claim based on Mac procfs fixtures.


Preserve per-run kernel, logical CPU/CPU-model and cgroup CPU/memory limits alongside activity
observations. Runner capacity differences require interpretation before attributing elapsed changes
to worker count. Missing cgroup files are explicitly marked unavailable, not treated as unlimited.


### F03 controlled series — Same runner, both orders, balanced units

Run48892122554 proves observed one/two-worker execution and equal1459outcomes, but two threads
were7.8%slower. Different AMD CPU models and a dominant loader unit confound interpretation. Do not
repeat unchanged until favorable data appears or adopt two-thread routine acceptance from that pair.

1. The workflow SHALL run one orchestration process in one dedicated hosted-Ubuntu job, executing
   the fixed chronological sequence1,2,2,1. Use four fresh detached Git worktrees at the same full
   immutable source SHA. Every trial has a new build/report/workspace; never reuse compiled model,
   test results or mutation histories across them. The existing dependency/OS caches may remain;
   both orders expose order effects and do not establish a completely cold machine.
2. The fixed population SHALL be the complete BytecodeIntrinsics, BytecodeLibraryAnalysis,
   BytecodeSnapshots and BytecodeStrings classes. Historical measured per-class mutation spans
   motivated this selection; current balance and speed remain measurements, not guarantees. All
   four selected classes must appear in each report with at least four actual mutation units.
   Tests/operators stay complete. No new-series total may be compared with the prior1459-mutant
   population as a before/after optimization. Loader results remain a separate bottleneck diagnostic.
3. Record a series receipt using GitHub run/attempt/job plus a fresh invocation ID and fixed trial
   positions. Hash-bind the runner-capacity file. The one-job workflow and single process enforce
   placement; receipt grouping/order is not cryptographic hardware attestation. Each completed
   execution retains this receipt and its position, immutable revision/controller, full inputs,
   actual settings, XML/logs and hash-bound worker-activity evidence.
4. Reject reused workspaces/evidence, malformed/reordered/omitted trials, mixed receipts, changed
   capacity/inputs and unequal outcomes. Stop on an execution error, invalid trial evidence or the first cross-profile outcome/input drift,
   and preserve the completed prefix plus failed-execution diagnostics; do not skip to successful/favorable trials. A complete
   manifest means all four executions finished; an independently successful comparison is still
   required. All four reports must match, not just each pair independently.
5. Each trial SHALL retain one/two progressing-minion and exact-outcome guards. Before a probe
   starts, reject residual mutation minions on the dedicated runner rather than mixing observations
   across trials. Do not kill unidentified processes. Per-trial GNU time wraps the Gradle process
   family, and CPU/GC/activity evidence remains scoped and honestly limited; it is not total RSS.
6. Report both orders separately and retain chronology. Parse PIT's rounded coverage and mutation
   phase timings separately from overall execution, which includes fresh build/download preparation.
   A less-than-one-second field remains a bound, not an invented zero. First-run dependency/OS
   warmth may affect totals; no mean may conceal a regression in one order. Unexpected timing
   formats are unproven evidence and must fail validation rather than silently estimate a duration.
7. Emit only worker-series-only exploratory output. Full baseline/candidate acceptance, selected
   test/operator policy, local single-worker/thread limits, heap bounds and180-minute job limit
   remain unchanged. No automatic adoption, calibration or retries. Artifact names include the run attempt so a manual
   retry cannot overwrite earlier observations. Review both outcomes/orders,
   resource observations and variability before deciding whether full calibration is justified.

Use diagnosing-bugs and codebase-design for the experiment/executor seam, ponytail-review for the
connected validation paths and actual CodeRabbit CLI before publication. Tests use real owned Git
worktrees and literal format fixtures at the external Gradle/PIT executor boundary; do not call
those fixtures a Linux/parallel benchmark. Cover fresh paths, both orders, execution failure,
receipt/position/boolean/missing-trial tampering, cross-pair input drift, missing selected classes
and bounded/invalid timing fields. No Java behavior changes require repeating unchanged Java
build/PIT/browser gates locally; Python/config checks and the later remote study are the gates.

## Explicit harness-profile transition validation

A reviewed harness change can make ordinary paired acceptance impossible because harness
bytes are part of the analysis protocol. The ordinary pair SHALL still require identical
protocols. An explicitly declared transition is a separate candidate-only validation path,
not an exception that makes mismatched profiles comparable.

- The PR merge diff must change both `src/mutationHarness/` and
  `docs/measurements/mutation-profile-transition.json`. The declaration has exactly version1,
  kind `harness-only`, the actual immutable PR base SHA and a nonempty single-line reason.
  Stale or malformed declarations fail; unchanged historical declarations do not opt later PRs in.
- Both revisions retain fresh/validated build, strict Javadoc, tests and full default-ratchet
  preflights under their own exact inputs. Only harness bytes may differ between their
  protocols; all other settings and the ordinary one-thread policy remain equal.
- Execute the candidate's complete affected population in four fresh assignments, with all
  configured operators and covering tests. Existing provenance, assignment, complete-process,
  XML/engine-total, duplicate and non-assertion-status checks remain mandatory.
- The resulting plan and candidate aggregate carry purpose `harness-profile-transition`.
  There is no baseline affected aggregate or cross-profile inherited-kill comparison.
  The ordinary comparison command rejects transition aggregates, including a same-file pair.
- Publish a separately named `transition-validated` decision, explicitly stating that paired
  acceptance, inherited-kill preservation and full calibration are not established. Failure,
  cancellation, missing evidence or a stronger/forged transition statement cannot pass it.
- This route does not establish a full-reference runtime or accept a new calibration. The
  approved immutable-revision/profile full references and fresh shard trials remain required.
  Subsequent ordinary PRs use normal paired acceptance once the harness profile is shared.
