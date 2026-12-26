<!-- Spec100 implementation evidence: distinguish local feedback from fresh remote acceptance. -->
# Spec100 — narrow sequentially consistent atomics

## Baseline and scope

Implementation base: remote main `ca91f60868dbdc49b240f4a563074b793d1b36f6`, PR #157's merged
Spec99 implementation. Work uses an isolated `interleave-bytecode-atomics` worktree; the canonical
checkout's uncommitted work is preserved. Spec102's adopted fresh paired CI supplies the complete
base/candidate acceptance census. Local scoped feedback is not that census.

The new behavior is the exact AtomicInteger/AtomicBoolean/AtomicReference constructors, get, set
and strong compareAndSet specified in [Spec100](../specs/archive/05-bytecode-profile/100-bytecode-atomics.md). No host
target execution, weak-memory behavior, wider atomic API, new search strategy or new resource limit
is introduced. Spec101 remains unstarted.

## Owned integration and state

`BytecodeAtomics` owns the finite descriptor registry and payload semantics. Trusted java.base
metadata resolves hierarchy, access and dispatch; metadata alone never admits a method body.
The common intrinsic executor supplies one invoke plus one intrinsic fuel unit, completely
preflighted before execution. Each operation commits indivisibly. Failed CAS still costs two units
and observes the current payload; strong CAS has no spurious failure. Reference CAS compares `Ref`
identity (including null), never interpreted or host `equals`. Primitive CAS compares narrowed values.

Each atomic allocates normally with one header and one typed synthetic payload field. An application
subclass adds its inherited application fields to these two cells. Constructor/get/set/CAS do not
allocate extra target objects. Namespace/sequence identities and permanent allocation/cell charges
use the existing owned heap; publication does not rename or recharge an object. There is no GC.

The payload is an ordinary `FieldId`/`Value` entry, so canonical encoding, deep copies, snapshots,
reference traversal and strict replay retain its type, identity and aliases through existing paths.
An executed reference-payload change triggers sharing closure before observation. Primitive atomic writes do not trigger reference publication. Successful reference
replacement promotes transitively when the receiver is shared. A failed CAS makes no replacement
edge and triggers no publication traversal merely for its attempted replacement. Historical sharing
remains irreversible. Pure observers admit only atomic get; allocation and mutation still reject.

The library allocation-flow analysis preserves origins through AtomicReference constructor/set/CAS
and get, including inherited declarations. It conservatively treats a possible CAS replacement as
escaping for static admission even if runtime comparison could fail. This can reject a locally used
builder transported through an atomic. That deliberate restriction preserves Spec97's builder/clone
proof, rather than pretending such references lost their origin. Runtime failed CAS still does not
publish its replacement.

## Batching and reduction preservation

Every selected atomic invocation is an observable boundary in both execution modes. Its only
committed operation is the indivisible modeled body after full two-unit fuel preflight; preparation
and probing do not commit payload, counters or sharing. Argument computation may batch only under
the existing local-computation rules. The next visible operation, check-relevant change and terminal
delivery remain boundaries. An omitted call leaves operands and payload intact; exact-limit normal
return still succeeds. A null receiver follows the existing fault/unwind protocol after paying the
executed faulting call's fuel. Pending faults and cutoffs still yield before terminal delivery.

Consequently coalescing local preparation cannot hide a payload observation or move another actor
across a get/set/CAS body. Changes to shared reference edges close sharing before ALWAYS observations;
failed CAS changes only its boolean result and local continuation. Existing local batching preserves
the observer's readable heap between these boundaries. Instruction-reference and independently
scheduled/encoded oracle comparisons exercise failed/successful CAS, early checks and omitted calls
against a competing violation. These tests support this argument; they do not replace it.

No new independence theorem is claimed. Cycle detection runs first, including CAS retry loops.
Acyclic programs with reachable atomic intrinsics explicitly fall back with
`UNSUMMARIZED_ATOMIC_EFFECTS`. Cycles retain `CYCLIC_OR_BACKWARD_CONTROL_FLOW` (or the existing call
cycle reason). Requested DPOR/effective DFS and the reason are retained in evidence and consumers.
Spec99's admitted non-atomic certificate domain is unchanged; no cutoff sentinel is appended.
DFS/CBS still explore bounded retries, including both normal completion and prefix-ending cutoffs.

## Saved generated counterexample

The fixed seed `0x1002026` generates six small sequential atomic programs across Java17/21/26,
compares an independent JVM result and independently scheduled/encoded reference against both modes,
and uses the existing deletion shrinker/save path. Case5 exposed an unnecessary production sharing
refresh on primitive atomic payload writes: it could promote an unrelated orphan, producing different
shared observations from the reference. The minimized two-AtomicInteger program is saved under
`src/test/resources/bytecode/foundation/regressions/atomic-sharing/Fixture.java`. Notification now
tracks changed reference edges only. The generated suite and saved three-release regression pass.
No oracle was weakened to remove the mismatch.

## Compatibility and consumers

Programs with reachable atomic intrinsics select `BYTECODE-SC-6`; programs without them retain
`BYTECODE-SC-5`, including their existing artifact digests. The selected semantic profile is bound
into the frozen artifact digest and strict replay identity. Payload shapes and canonical encoding
are unchanged, so current evidence schemas3/4/5 (DFS/CBS/DPOR) admit SC5 or SC6 without a wire/native
shape migration. Previous consumers reject the unknown SC6 profile. Existing legacy import rules
remain intact; selecting a mismatched artifact/profile for replay still rejects.

Fresh `BytecodeAtomicReleaseTest` producers cover library, CLI, report, viewer and JSON/native replay,
DFS/CBS and explicit DPOR fallback, plus an actual fuel-cutoff artifact. The browser CI's filtered
producer selection includes that test. Replay tampering cases change recorded payload identity,
an expected reference operand and the stored CAS result together with their display projection;
strict replay must reject all three. These are corruptions of real witnesses, not synthetic witnesses.

`examples/bytecode/AtomicCounter.java` demonstrates two fixed actors with a CAS retry helper. Its Java17 compilation and public CLI smoke run pass with requested DPOR, effective DFS and `CYCLIC_OR_BACKWARD_CONTROL_FLOW`. The isolated worktree produces a jar named after its directory; the smoke command resolves that actual basename rather than assuming the canonical checkout's jar name.
Unsupported overloads, weak CAS, lazy/acquire/release/opaque operations and callback updates reject
before exploration. Volatile metadata is not a claim of Java Memory Model coverage.

## Verification record

Local environment: JDK26; every local Gradle command uses `--max-workers=1 -PpitestThreads=1`.
Raw local outputs are kept outside the repository in the sibling `interleave-100-evidence` directory.
The first regression's independent JVM oracle printed true; the unmodified interpreter then rejected
AtomicInteger metadata, establishing the red regression before production edits. An initial sandbox
socket error was rerun through approved host execution; it was not counted as a behavioral test.

| Gate | Actual evidence / status |
|---|---|
| Sequential semantics | Strong value/reference CAS, no-change/failure/null cases, constructors/get/set and independent JVM oracle pass; Java17/21/26 vectors included in the integrated suite |
| Resource/publication | Exact two-unit call preflight, exact-limit return, omitted calls, two-cell allocation, null receiver, success-only transitive publication and permanent allocator charging pass |
| Closed admission | Pure get versus impure checks, unsupported methods and atomic transport of builders/concurrently written arrays covered |
| Concurrent exact search | Bounded two-actor CAS retries complete or cutoff honestly; CBS witnesses replay; requested DPOR explicitly falls back |
| Reference batching | Independent scheduling/encoding oracle agrees with both production granularities on atomic/early-check/cutoff fixtures |
| Consumers | Fresh DFS/CBS/DPOR library, CLI/report, JSON/native replay and corruption regressions pass |
| Integrated build / strict Javadoc | Initial integrated build/Javadoc passed 2,312 Java entries. Final integrated build and strict Javadoc after regression fixes pass 2,315 Java entries with zero failures/errors/skips; Python verification also passes |
| Browser / filtered producer / workflow validation | Final browser run passed 449 checks with zero console errors against regenerated producer artifacts; exact CI filtered producer selection was exercised. actionlint and changed Markdown local-link targets pass |
| Local scoped PIT | First BytecodeAtomics-only census: 67 total, 64 KILLED / 2 SURVIVED / 1 NO_COVERAGE. Constructor initialization assertions added; redundant unreachable internal null guard removed (outer registry already checks null). Final BytecodeAtomics-only census: 65 total, all65 KILLED, zero SURVIVED/NO_COVERAGE/error statuses; no whole-project score claimed |
| Fresh paired remote base/candidate acceptance | Pending implementation PR CI; no cached or scoped substitute |
| Reader / local review / actual CodeRabbit CLI | Fresh reader review identified four documentation ambiguities; all corrected and reader-confirmed. Connected-code review tightened the expected-CAS-operand corruption test. Two CLI0.8.1 attempts failed authentication without stored findings; the first browser callback timed out. Fresh supported browser login succeeded; actual authenticated CLI review completed with four findings (three major conditional checks and one trivial test issue), dispositioned below |

No atomic performance benchmark, bytecode DPOR reduction for atomic programs or JPF compatibility
result is claimed. The earlier measured Spec99 reduction applies to its admitted non-atomic fixtures.
The complete compiler/JPF compatibility experiment and approximate storage remain owned by101.

## Completed-change review dispositions

Actual CodeRabbit CLI0.8.1 emitted `review_completed` after reviewing all changed production, test,
configuration and documentation files. Raw NDJSON is archived as `coderabbit-authenticated.ndjson`
in the external evidence directory; earlier authentication failures remain preserved separately.

| Severity / finding | Verified disposition |
|---|---|
| Trivial: unknown-profile test also changed only the outer identity | Fixed: all trace identities and the outer identity now use SC7 coherently, with unchanged SC6 positive controls. Normalization checks pass |
| Major, conditional: successful reference CAS/set must publish downstream | Existing `OpcodeExecutor.step` detects changed reference payloads; `BytecodeScheduler.advance` refreshes sharing before observation. Success/set, failure, local receiver and transitive-child cases pass. No production change required |
| Major, conditional: separate atomic get/set must remain schedulable | Existing `OpcodeExecutor.probe` makes every intrinsic invocation observable; the scheduler stops before the next observable call. Added two-actor get-plus-set increment: independent instruction oracle agrees, and both completion and real lost-update violation occur. No production change required |
| Major, conditional: inherited reference calls must use the allocation's payload key | Metadata method resolution/dispatch returns the AtomicReference declaration, matching allocation's canonical atomic base. Added an AtomicReference subclass publication case; both descendants promote. No production change required |

The final follow-up changes only test assertions/fixtures and review documentation, with focused
AtomicTest/CasLoopTest and normalization checks passing. Production code is unchanged from the
completed review and 65/65 scoped mutation census; no redundant CLI/PIT/full-build rerun was used
for these small review follow-ups. Complete fresh remote CI acceptance still applies to the final
production and test inputs.

## PR158 minor review follow-up

CodeRabbit comment4808620597 correctly identified that `atomicObserverFuelIsIndependent` inspected a
fresh `program.initialState()` instead of the returned execution. The assertion now checks the typed
actor0 instruction counter in the returned trace's final evidence snapshot and expects INT0. The
focused test passes with both required local Gradle limits; `git diff --check` passes. No production
behavior changed. This small assertion correction skips repeat CLI/PIT/full-build runs under Sam's
minor-feedback policy; the completed implementation review above remains the actual CodeRabbit
evidence, and fresh paired remote acceptance still applies to the changed test inputs.
