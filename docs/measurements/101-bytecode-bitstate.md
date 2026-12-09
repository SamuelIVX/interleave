<!-- Spec101 local implementation evidence; complete fresh remote acceptance remains a separate gate. -->
# Spec101 — bytecode bitstate products and selected-scope integration

## Baseline and acceptance status

Base: PR #158 merge `0dda70874b3654ecd3f6da4c0bd33fb1cf7599eb`, verified against remote main.
The isolated `interleave-bytecode-bitstate` worktree preserves the dirty canonical checkout. The
first public CLI regression failed because the prior release rejected bitstate; production edits
followed that red observation. The deferred PR158 observer test is corrected here as requested.

**Implemented locally; fresh complete remote acceptance and Sam's review/merge remain pending.**
The adopted Spec102 fresh pinned-base/candidate CI supplies full builds/Javadoc/tests and separate
default/affected mutation acceptance. Local focused scores are not substitutes or whole-project
baselines. No earlier mutation count or JPF compatibility assumption is reused as fresh evidence.

This stage adds storage and consumers, not language or reduction semantics. SC5/SC6 profiles, model
limits, exact DFS reference, CBS rules and conservative DPOR admission remain unchanged. Static POR,
symmetry, weak memory, collections, dynamic actors, executable application initializers and the
deferred research ideas remain unsupported. Selected #12 is not marked fully accepted by this PR.

## Owned storage and interfaces

`BytecodeMembership` owns either exact canonical buckets or one `BitstateFilter`, the same primitive
used by existing bitstate storage. In approximate mode the exact-map field is null: no canonical
visited map, cost-dominance table or exact sleep-context shadow is allocated. Active DFS frames,
concrete witnesses and public snapshots remain ordinary execution/evidence data, not alternate
membership. Exact maps retain full byte equality after hash filtering.

`InterleaveRunner.Builder.bytecodeBitstate(bits, hashFunctions)` accepts positive settings and owns
fresh membership per run and CBS iteration. Ordinary `run(Program)`, arbitrary properties/store
factories and symmetry reject before callbacks execute. Default bytecode selection stays DFS/EXACT.
The CLI accepts explicit `--store bitstate --bitstate-size N --bitstate-k K`; invalid, duplicate,
missing or incompatible flags reject. The harness supports explicit strategy/store sets; null
filters retain the old default rather than silently widening it.

Filter backing rounds to64-bit words. The existing separate checker membership safety allowance
preflights that backing and one temporary probe-index array before allocation. Insufficient space
ends traversal honestly with KEY_BYTES/INCOMPLETE, not a modeled actor cutoff. Maximum-int settings
are checked with independent payload arithmetic; bounded small-budget execution tests detect removal
of preflight without asking mutation runs to allocate enormous arrays. Retained-byte metrics count
the backing only; probe scratch and all JVM headers/heap/stack/witness memory are distinct.

Each run discards prior storage before preflight, including an early root abort, so reused explorers
cannot expose stale occupancy. The owning runner has immutable settings and allocates independent
explorers for concurrent calls. No mutable filter or model state escapes through library APIs.

## Complete strategy products and preservation argument

Canonical model state already encodes every typed primitive/raw floating value, alias and allocation
identity, heap/static field, frame/stack/BCI, monitor depth/owner, sharedness history and resource
counter. No language semantics, executor, batching boundary or snapshot codec changes here.

Approximate membership appends search context to those complete bytes:

| Domain tag | Additional fields after canonical model bytes |
|---|---|
| DFS:0 | None; the selected program/limits are immutable and storage is run-owned |
| CBS:1 | Selected bound, previous actor and exact accumulated cost, each int32 |
| DPOR:2 | Sleeping-actor mask, int32; complete actor continuations already occur in canonical state |

The tag precedes canonical bytes. Requested DPOR with effective DFS uses the DFS membership domain;
the requested/effective identity and fallback reason still belong to evidence/report metadata.
CBS and optimized DPOR are distinct selections, never one combined product. Exact runs retain their
historical isolated-map key layout and byte-budget accounting: canonical bytes alone, plus prior
actor/cost for CBS or sleep mask for DPOR. Their strategy/bound is immutable per fresh map. This
preserves existing exact budget fixtures and semantics while explicitly separating filter domains.

For admitted DPOR, a mask denotes unchanged continuations only: runtime certificate/action checks
still run before membership. The Spec99 preservation argument and resource bounds remain required;
this change admits no new optimized program and appends no cutoff sentinel. Possible exhaustion,
unknown effects, atomics and cycles retain their existing exhaustive fallback.

The filter replaces only the membership decision. A negative admits the actual state; a positive
may omit a branch. It never creates a transition, observer result, deadlock or terminal event.
Therefore approximation can lose behavior but cannot manufacture a concrete witness. State/context
encoding still matters: it defines the actual universe queried, including fuel and cost distinctions.
`Result.exhaustive()` cannot become true merely because an approximate worklist finished.

Approximate iterative search cannot infer bound sufficiency from the absence of observed preemption
omissions: filtering may have hidden them. It continues to the requested maximum unless a real
failure or external traversal stop ends it. Exact search retains its proven no-omission early exit.

Each CBS bound gets one fresh filter; previous filters are not retained as membership. Widening a
bound can change collisions. Actual modeled cutoffs/observer errors found at an earlier bound are
therefore retained as concrete evidence even if the final filter misses them. A real lower-bound
prefix remains valid under a higher bound: only its bound identity is rebound; the recorded choices,
operations, snapshots and terminal remain unchanged and must pass strict replay. Superseded
PREEMPTION_BOUND omissions are not carried forward. Positive failures stop widening as before.
This evidence collection is a terminal-witness list, not an exact visited/context shadow.

The eight-bit regression exposed this necessity: K0 found an instruction-fuel cutoff, while a fresh
K1 filter could omit that path. The fix retains it and verifies replay. The test sweeps logical
capacities2–128 and requires actual observed cases, avoiding a vacuous assertion.

## Independent finite-universe certificate

`BytecodeBitstateProductTest.independentZeroCollisionUniverseMatchesExact` enumerates the finite
two-actor disjoint-write fixture using opcode/event stepping and the existing independent structural
string key, not production scheduling, reduction or membership. Its49 instruction states include
all production batched boundaries. It independently writes strategy bytes through DataOutputStream:
one DFS context, nine CBS contexts (bounds0/1, all prior actors and costs) and four DPOR sleep subsets
per state. The conservative686-key universe deliberately includes unreachable combinations.
The test shares the existing canonical codec and opcode executor; it independently enumerates and
deduplicates states, encodes strategy products, derives probes and proves the finite-universe property.
It is not an independent reimplementation of the entire bytecode interpreter.

For1,000,003 bits and4 probes, the independent counter counts distinct key owners at each bit. Every
key has at least one probe touched by no other key in the entire universe. Thus, for any key u and
any insertion subset/order not containing u, its private probe is unset and contains(u) is false.
This constructive argument covers cross-domain interference and every ordering, not merely the
observed search's insertion sequence. Exact and approximate BytecodeExplorer runs then agree on normalized
DFS/CBS/admitted-DPOR observations for this fixture. The oracle key selects the finite universe;
this test does not compare search outcomes against independent oracle observations. Trace counts
are not the comparison target.

An independent Python calculation over the exported686 keys confirmed zero counterfactual false
positives. It uses unsigned32-bit arithmetic plus explicit signed conversion, separately from the
Java filter. The raw universe SHA256 is
`846a7413f0af71b24601258abfb90c0d2386cd606ebb72a1894480ab0a0b9aad`.
Backing is125,008 bytes:15,625 whole words plus one partial word, independently cross-checked by
rounding the125,001-byte ceiling to an eight-byte word. No arbitrary efficiency percentage is asserted.

This is a fixture-specific certificate, not a claim that a large production filter never collides.
A separate one-bit test deliberately loses a real violation. It reports APPROXIMATE_PASS with no
invented completion, retains identity and occupancy, and produces repeatable isolated runs. Found
positive witnesses under ordinary settings still replay; positive-witness consumer tests do not
assert whole exact/approximate outcome-set equality for uncertified fixtures.

## Evidence, results and compatibility

`TestResult.BytecodeStorage` binds immutable artifact/strategy identity, logical bits/probes and actual
occupancy. It exists even when filtering retains no terminal witness. Binding cannot later replace
that storage or upgrade approximate precision through reporting helpers. Density and idealized
probe-coincidence estimates are not calibrated exploration coverage. In iterative CBS the settings
and occupancy describe the final selected filter; state/time work remains whole-run accounting.

No-failure results are APPROXIMATE_PASS or genuine INCOMPLETE, never exact PASS. Actual violations
and deadlocks remain concrete. Exact-only attestation excludes approximate rows from absence/agreement
claims, but replays every found witness for both stores. An empty approximate witness list is honest
and requires explicit validated run/storage identity; an empty exact run still fails attestation.

Strict replay authenticates a concrete schedule independently of membership: it never reruns the
filter to justify absence. Existing trace schemas3/4/5 and SC5/SC6 semantics are unchanged. Result JSON
adds storage metadata and preserves legacy exact JSON without that field. Native TestResult streams
remain writer-build-specific; new fields intentionally change their inferred serialization identity.
Standalone trace JSON lacks originating storage metadata, so the viewer says UNRECORDED for that
path rather than inventing an exact run. Result/report wrappers retain original run precision.

The consumer matrix emits fresh real producers for DFS/CBS/DPOR, exact/bitstate, admitted/fallback,
lost-update/deadlock/cutoff cases and wide/raw floating values. Native results round-trip; JSON witness
replay remains strict. The browser handles empty approximate results without fabricated snapshots,
and rejects exact precision upgrades, invalid occupancy and missing approximate storage metadata.
Its CI filtered producer list includes the new tests; unchanged source/JSON/symmetry browser cases
remain part of the same suite.

## Compiler and JPF evidence

The Java17/21/26 matrix executes string switches, array clone, nestmates and try-with-resources;
enums, assertions and records remain rejected by the selected Interleave profile. Non-preview pattern
switches are unavailable at17 and rejected by this profile at21/26. Class-file release acceptance is
not a promise of unrestricted compiler-generated library support.

[The pinned JPF experiment](101-jpf-compatibility.md) records actual setup/probes, source and class
digests, commands and normalized common observations. Its committed harness performs no downloads
or global installation, verifies its supplied pin/toolchains, bounds subprocesses and records
accepted/blocked/failed honestly. Ten Python normalization/provenance/stream/acceptance tests are included in ordinary
Gradle check discovery. JPF's wider supported construct probes do not widen Interleave's profile.
The finite common lost-update/deadlock comparison passes; a final candidate rerun remains a separate
record from the initial/base comparison. No whole-language, JMM or performance equivalence is claimed.

## Verification and review ledger

All local Gradle commands include `--max-workers=1 -PpitestThreads=1`; only one heavy local job runs
at a time. JDK26 builds Interleave; the externally pinned JPF build uses its verified isolated JDK17.
Raw logs and generated comparison records remain in sibling `interleave-101-evidence`, not Git.

| Gate | Status / actual evidence |
|---|---|
| Initial public red | Prior CLI rejects bitstate; deferred retained-parent observer test passes |
| Products / collisions | Independent686-key certificate and Python cross-check pass; one-bit missed violation remains approximate |
| Exact compatibility | Exact state-budget fixtures, existing CBS and restricted DPOR tests pass |
| Consumers | Public strategy/store/profile matrix, native/JSON replay and CLI cases pass |
| Historical pre-repair integrated build | Before the PR159 repair: full build/strict Javadoc pass; Java XML:2,326 entries, zero failures/errors/skips;63 Python checks pass. Later verification below supersedes these totals |
| Historical pre-repair browser |545 checks pass with zero console errors; exact CI producer selection exercised after removing stale new artifacts. This consumer evidence was not repeated for harness/Python/docs-only repairs |
| Compiler matrix | Supported/rejected17/21/26 cases pass |
| Pinned JPF | Post-review candidate harness accepted:26 probes and both common comparisons pass; unchanged checker/JPF input hashes verified, actual provenance retained |
| Local scoped mutation feedback | Final98/98 KILLED:79 BytecodeMembership +19 BytecodeStorage; zero SURVIVED/NO_COVERAGE/error statuses. This is not whole-project acceptance |
| Fresh complete paired remote acceptance | Pending implementation PR CI, including final test inputs |
| Fresh reader / connected-code review / actual CodeRabbit CLI | Fresh reader confirmed four documentation corrections. Two actual CodeRabbit CLI reviews emitted review_completed; dispositions below |

The deferred PR158 comment4812009574 was valid: the public snapshot precedes the initial ALWAYS
observation. `atomicObserverFuelIsIndependent` now retains a parent, calls BytecodeChecks.evaluate,
asserts the actual observer LIMIT/work and checks that parent's actor count afterward; it also keeps
the separate public evidence/replay checks. No claim that the old assertion proved isolation remains.

## Completed review and mutation feedback

The first actual CodeRabbit CLI0.8.1 review completed with five findings. The bounded follow-up
completed with two conditional findings. Raw NDJSON files are `coderabbit.ndjson` and
`coderabbit-followup.ndjson` in the external evidence directory. No ordinary review substitutes for
those completed invocations.

| Review finding | Disposition and actual check |
|---|---|
| Major: approximate iterative search stopped when no preemption omission survived filtering | Fixed: only exact membership can infer sufficiency from no omissions. One-bit regression advances through bounds0/1/2, selects2 and admits three roots; original exact exits remain covered |
| Minor: result strategy could conflict with requested identity | Fixed: require requested strategy, allowing requested DPOR/effective DFS fallback. Negative and valid-fallback regressions pass |
| Minor: inline Javadoc block tags were not recognized | Corrected tags/descriptions in external Java fixtures/adapters/probes. Recompiled/reprobed actual inputs; revised class/source digests are recorded rather than reusing pre-formatting hashes |
| Major, conditional: checker inputs could change during probes | Inputs must remain immutable. Added final checker-classpath and JPF-jar hash checks; detected changes cannot receive accepted status. A real temporary-file change regression passes. Replacement-and-restoration races remain outside the immutable-input contract |
| Minor: stderr diagnostics corrupted adapter JSON parsing | Fixed: both streams remain in diagnostic logs, only stdout is parsed as JSON. Real-process JSON/stdout plus stderr regression passes |
| Follow-up major, conditional: approximate report row might say EXACT/PASS | Existing constructor uses bound storage metadata and writer preserves run JSON; typed rows, CLI, normalization and browser cases verify BITSTATE/APPROXIMATE_PASS. No production change needed |
| Follow-up major, conditional: JPF might stop after first error | Owned comparison.jpf sets search.multiple_errors=true and is supplied to every invocation. Completed zero-constraint raw searches include multiple deadlock error paths; no first-error exhaustion claim is used. No change needed |

First scoped mutation feedback covered102 mutants:97 KILLED and5 SURVIVED, with zero uncovered/error
statuses. Two survivors exposed duplicate exact-map clears; removed the redundant reset. A test-only
key wrapper was removed so the independent oracle checks the actual store encoder. Literal exact
DPOR/filter-domain vectors and mandatory-identity validation now kill the remaining gaps. The revised
population contains98 mutants, all KILLED; changed population sizes are not presented as a fixed-list
kill-count comparison. Other affected production classes still require the complete fresh remote census.

Post-review source cleanup was confined to this storage lifecycle/test seam; focused storage/exact
budget checks, the final scoped census and integrated build pass. No third CLI loop was used.


## PR159 review and CI repair

Run47581655190 failed candidate shard1 because BytecodeLibraryAnalysis.validate's final convergence
branch (NEGATE_CONDITIONALS, original index163/block48, line72) was TIMED_OUT. The aggregate gate
correctly rejected the incomplete analysis; all other shards and the ordinary build/browser/default
mutation checks passed. This is a non-assertion detection, not a mutation kill.

The existing PIT-only library progress transformer checked the value of `changed` before the
branch. Negating the branch can repeat a stable pass with `changed == false`, bypassing that guard.
The transformer now checks strict monotone growth on the branch actually taken back to the next
pass, preserving the original or mutated branch decision. Production analysis is unchanged. A
synthetic stable-pass regression failed the old guard's15-second safety watchdog and passes with
the exact logical AssertionError after the correction. The watchdog failure is not detection credit.
An initial proposed production-pass extraction was discarded after the integrated harness identified
its checkpoint dependency; it is not part of the final patch.

Four remote review findings were addressed: the finite-universe paragraph now limits the oracle
claim to enumeration; Interleave normalization requires completion at2 and false checks at1 per
trace; every required compiler probe must pass before comparison acceptance; JDK archive fields
are explicitly historical provenance rather than installation identity enforced by the harness.
The Python regressions include exchanged terminal values and a non-floor failed probe with all rows
retained for diagnostics. Follow-up verification results are recorded below after execution.

Method-scoped local PIT on `BytecodeLibraryAnalysis.validate` retained all configured operators and
eligible covering tests. It completed in1m36s:31 KILLED,2 SURVIVED, zero NO_COVERAGE/TIMED_OUT/error
statuses,33 total. Its33 mutation identities exactly match the same method in the failed CI shard:
all30 prior KILLED remain killed, the original index163/block48 NEGATE_CONDITIONALS is now KILLED
by `BytecodeIntrinsicBudgetTest.builderGrowthAndStringLengthCutoffsAreAtomic`, and the same two
survivors remain (NON_VOID_METHOD_CALLS index196; VOID_METHOD_CALLS index90). No equivalence waiver
or complete fresh paired acceptance is claimed. Local method selection used an external temporary
Gradle init script only; repository scope, test eligibility, operators, timeouts and floors are unchanged.

Actual CodeRabbit CLI0.8.1 review of the final eight-file patch completed with zero findings. An earlier
completed zero-finding review covered the discarded production-pass proposal and is not substituted
for the final patch review. No further CLI loop is needed for verification-only ledger updates.

Final integrated build/strict Javadoc passed in1m32s:2,327 Java entries, zero failures/errors/skips;
all65 Python checks passed (including nine JPF harness cases). The real stricter harness rerun in
`interleave-101-evidence/pr159-reviewed-jpf` accepted all26 probes and both comparisons with
unchanged checker/JPF input hashes. Browser checks were not repeated for this harness/Python/docs-only
patch; the initial545-check browser evidence remains historical. Fresh complete paired CI is pending.


## Refresh after the prerequisite merged

PR160 merged as `ca8079b17a98b8d54f87ada92afab4852be20e0e`; PR159 incorporates main through merge
commit31ca7a4, preserving review history. The merged main harness source and this branch's source
are identical, and all22 locally compiled mutation-harness class hashes match the prerequisite
build. This establishes local harness-byte equality; the remote preflight must still validate the
complete resolved protocol. Failed old/new-harness runs above remain failed.

The two minor review comments are addressed: the earlier2,326-Java/63-Python and545-browser table
rows are explicitly historical pre-repair evidence. Probe validation preserves explicit empty-list
and missing-floor diagnostics, then classifies a rejected common-release VersionProbe as
`blocked`/exit2 before checking other required probes (`failed`/exit1). A deterministic regression
runs real main/report orchestration with only external command IO simulated, verifies both cases'
exit code and saved/printed status, and retains all26 probe diagnostics. The floor case reproduced
exit1 before the correction; all ten JPF unit tests pass afterward. Synthetic responses remain unit
fixtures, not a new JPF compatibility experiment.

Post-merge `build javadoc` succeeds in12s. All66 Python checks actually reran and passed; unchanged
Java test/compilation and strict Javadoc tasks were UP-TO-DATE, retaining2,327 Java entries with zero
failures/errors/skips. No fresh Java rerun is claimed. No production Java or harness source changed
in these minor fixes. Browser, local PIT, actual JPF and CodeRabbit CLI repeats were skipped for this
narrow Python-status/documentation patch; completed implementation/prerequisite reviews remain
recorded. Diff/local-link/secret checks apply to the final patch.

Historical status at dispatch: calibration
[run47980590442](https://github.com/SamuelIVX/interleave/actions/runs/47980590442) started on main
with base=candidate=ca8079b, mode=full and calibrate=true. At that checkpoint neither its results nor
fresh paired PR159 acceptance were established. The later section below records eight passing shard
trials and both full references exceeding the cap; calibration remains incomplete. PR159 subsequently
merged at16c39c6 with its final PR checks passing. No successful full-reference calibration is implied.


## Inherited-kill repair after the refreshed pair

Run47980930741 passed preparation, complete protocol validation and all eight affected PIT shards.
The final inherited-kill comparison rejected one regression: BytecodeDporAnalysis.lambda$future$0,
NON_VOID_METHOD_CALLS index7/block2 (remove the right Boolean.booleanValue), changed KILLED to
SURVIVED. The other matched kills, including the default population, were preserved. Archived
baseline affected totals are8,040 KILLED/995 SURVIVED/685 NO_COVERAGE; candidate totals are8,225/
1,011/709. These different production populations are not compared as percentages. Reconstructed
validation/comparison records are in sibling `interleave-101-evidence/ci47980930741`; the failed
run remains failed, and new complete input-revision evidence is required after the test repair.

The existing repeated-access fixture could mask the removed right-hand write flag when the copied
access map visits the write first. Correct Boolean OR is order-independent, but mutant detection
was not. The new complementary fixtures are genuine admitted bytecodes: read and write blocks have
equal length and the same field-access BCIs2 and8, with their roles exchanged. Each must remain
dependent on a competing reader, and the test additionally asserts that both merge operand orders
were actually covered. Earlier fixture cases remain intact. A temporary semantic mutant ignoring
the right operand failed the new dependency assertion in2s; production source was restored exactly.
No production analysis ordering, dependency rule, harness, timeout or comparator changes are made.

Separately, calibration47980590442 is not successful: all eight shard trials passed, but both full
reference jobs exceeded the existing180-minute cap. Their annotations explicitly report the maximum
execution time. Complete calibration and acceptance remain unestablished. No cap increase or
unchanged-run retry was performed; full-reference runtime investigation remains outstanding.

The integrated build passes in1m27s:2,328 Java tests, zero failures/errors/skips, and66 Python checks
actually reran/passed. Strict Javadoc remained UP-TO-DATE. The method-scoped PIT diagnostic completes
in1m2s:6/6 KILLED, zero SURVIVED/NO_COVERAGE/error statuses. Its six mutation identities match the
same method in the failed CI evidence. The new test kills both Boolean-unboxing removals (including
index7/block2) and Boolean boxing removal; no production changes are needed. All configured operators
and eligible covering tests remain selected, using an external temporary method-selection init script.
This scoped result is not complete fresh paired acceptance.

Connected-code review and red/green/PIT verification cover this35-line test-only repair; repeated
CodeRabbit CLI, browser and actual JPF runs were skipped under the minor-feedback policy, preserving
completed implementation/prerequisite CLI evidence. Diff/local-link/secret checks apply to the final
patch. This regression repair does not turn the failed old run or cancelled calibration green.
