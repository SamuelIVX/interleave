<!-- Public admission witnesses, explicit equivalence proofs and paired population accounting. -->
# Loader admission invariants

## Scope and evidence boundary

Baseline main is `5931a5d1fa1f515a0285aaf5d0e1dfabd7263a06` (merged PR177).
Work is isolated in `interleave-mutation-admission-invariants` under
`~/Developer/repos/worktrees`; the dirty canonical checkout is untouched.
Nine public-boundary tests cover the contracts in [Spec114](../specs/archive/06-bytecode-hardening/114-admission-invariants.md).
Production, every inherited test and the harness are unchanged.

Sibling `interleave-114-evidence` retains baseline/candidate XML, frozen input maps,
exact PIT bindings, assertion-failing probes, correct-loader controls, trusted metadata
facts and proof identities. The external `ExactPitMutation.java` uses pinned PIT1.30.0
and matches method, descriptor, mutator, complete indexes and blocks before writing
verified mutant bytes. These probes are regression evidence, not an acceptance aggregate.

## Proof domain and identity notation

The following arguments cover all inputs to the public loader under its supported
immutable single-directory profile and the pinned, intact JDK26.0.2.1 java.base image,
including malformed application metadata and earlier rejection paths. They do not
claim identical elapsed time or behavior under resource exhaustion, a corrupted JDK
image or concurrent mutation of inputs. Those are not supported semantic inputs.
No application code executes on the host. Trusted metadata can be initialized earlier
by some mutants: on this fixed image it is available and valid, never reads application
bytes and changes only private bootstrap-cache timing. This is not a claim that arbitrary
I/O is pure. All successful loads already force that same bootstrap hierarchy.

Every identity below is in `BytecodeLoader`. N denotes `NonVoidMethodCallMutator`,
V `VoidMethodCallMutator`, B `ConditionalsBoundaryMutator`, M `MathMutator` and
C `NegateConditionalsMutator`. Coordinates are indexes/blocks, not source positions.
The inventory and `equivalence-proof.json` retain full class, method descriptor,
operator name, indexes, blocks and raw status. Dependency hashes bind loader,
hierarchy, platform, intrinsic consumers and all 42 trusted metadata resources.
Revisit a proof when any cited dependency, admitted type set or JDK image changes.

## Self access

`access`, N[17]/[4], removes `caller.equals(owner)`. When the names differ the removed
predicate was false. When equal, public members still pass the first arm; nonprivate
members pass same-package access; private members pass equality of their validated
nest hosts. The caller is an interpreted application method, never a trusted JDK
method. Its nest metadata was validated by the initial hierarchy check before root
work, or by call validation before a new target was queued. Removing the shortcut
therefore introduces only repeated, immutable, valid nest lookups for private self
access. It grants no new access, changes no diagnostic and reads no new class bytes.

## Package boundary

`packageName`, B[9]/[1], changes `slash<0` to `slash<=0`. Only `slash==0` differs.
The original `substring(0,0)` and mutated literal are both the empty string. For
negative or positive indices both branches are unchanged. This holds for every
nonnull String, even a leading-slash name; it needs no name-validity assumption.
The same lastIndexOf evaluation and null failure remain.

## Primitive array leaf

`fieldType`, N[25]/[7], replaces the peeled leaf's `isPrimitive()` with false.
For a primitive array it adds one recursive `fieldType(primitiveLeaf)` call. The
unchanged scalar primitive guard immediately returns; the leaf descriptor is valid
and cannot be void for a ClassDesc array. Reference leaves already take that call.
No metadata read, retained state or instruction-fuel budget changes. Array peeling
still terminates, and there is at most one extra call, not recursive array growth.

## Trusted Object shortcuts

Seven removals affect special handling of the fixed `java/lang/Object`:

| Method | Identity | Extra operation when Object is encountered |
|---|---|---|
| `fieldType` | N[72]/[23] | trusted `read(Object)` |
| `typeAccess` | N[23]/[7] | `classAccess` on public Object |
| `validateReference` | N[200]/[61] | trusted read, construction and kind checks |
| `read` | N[356]/[89] | trusted read of the superclass |
| `validateHierarchy` | N[63]/[15] | one Object path node before its null parent |
| `validateHierarchy` | N[97]/[25] | class access and sealed-edge checks |
| `validateHierarchy` | N[115]/[30] | Object superclass flags check |

Each removed equality yields false, so other names take identical paths. Object is
explicitly admitted, public, concrete, constructible, neither interface nor final,
and has no PermittedSubclasses attribute. Its parent is null by the hierarchy's
explicit rule, and its internal name cannot repeat in the superclass cycle loop:
that loop terminates immediately after Object. Application cycles reject before
reaching it. Application model names in the trusted namespace reject before work.
The extra reads return trusted metadata without inserting application classes,
declarations, bytes or fields or changing total/validated byte counts. The other
checks therefore succeed without new state or failures. The bootstrap-cache domain
qualification above explicitly covers the possibility of earlier initialization.

## Inherited flag guards

Four identities only change skipping of declarations that cannot satisfy the later
final-instance-override predicate:

| Identity in `validateHierarchy` | Difference | Why the later rejection cannot change |
|---|---|---|
| B[328]/[99] | skip inherited flags zero | zero has no FINAL bit |
| M[341]/[104] | interface-mask AND becomes OR | affected skip still requires inherited STATIC |
| C[342]/[104] | reverse interface-kind test | affected skip still requires inherited STATIC |
| N[339]/[103] | replace ancestor flags with zero | affected skip still requires inherited STATIC |

The eventual test requires `(inheritedFlags & (STATIC|FINAL))==FINAL`; any STATIC
member fails it, even malformed STATIC|FINAL members. Zero also fails. The unchanged
missing/private guards still run. Intervening package and metadata lookups operate
on the already closed, decoded immutable hierarchy, cannot read files or reject,
and do not mutate state. The conclusion includes malformed flags, not only javac
outputs. M[345]/[105] and C[346]/[105] affect the STATIC predicate itself and are
deliberately excluded: the new final-interface regression distinguishes them.

## Work ownership and descriptor dominance

`method`, N[6]/[1], removes `read(id.owner())`. Initial constructor lookup follows
the completed read of the selected fixture. Root actor/check IDs come from that
same fixture. Every subsequent Work comes from `admitTarget`: trusted intrinsics
return without queueing, other trusted targets reject, and application targets have
already resolved in the hierarchy assembled after reading their symbolic owner and
its recursive ancestors. Dispatch and special selection return declarations from
that hierarchy. Rescanning repeats those same immutable IDs. Thus every owner here
is already in classes, and the removed read is a cached get with an ignored result.

`load`, V[441]/[133], removes the repeated `signature` check during Work processing.
Roots have only `()V` or `()Z` descriptors, which read no application types. Every
nonroot Work follows `validateCall.signature(call.typeSymbol())` before target
admission. Method resolution, dispatch and special selection retain the full name
and exact descriptor, including overload and return types. Array intrinsic and
Object-constructor early paths do not queue application Work. Recursive signatures
are therefore already admitted before the repeated check, and fixed-point rescans
cannot introduce a new descriptor. The removed calls return from cached reads;
they cannot add bytes, consume limits, change validation priority or fail.

## Inherited role scan

Five identities in `validateHierarchy` affect the inherited annotation scan:
N[397]/[118] and C[398]/[119] change the outer `name.equals(model)` guard;
N[423]/[128] and C[424]/[129] change the Object skip;
N[462]/[144] removes construction of its rejection exception.

`read.annotationPlacement` examines all method annotations, including visible and
invisible forms, and forbids Actor/Check roles on every nonmodel application class
before any hierarchy validation. The trusted java.base metadata has no such roles.
The ancestry API includes the selected model itself, but the unchanged self skip
always removes that sole class permitted to contain roles. Every method examined
therefore has zero matching annotations; the rejection cannot be reached. Reversing
the outer guard scans ancestors(model) for other class iterations, not that other
class's ancestors, so the same invariant applies. Including Object adds only fixed
annotation-free trusted methods. Repeated annotation access is to attributes already
decoded by placement checks or intact trusted metadata. It cannot expose malformed
deferred annotation failures. Dropping exception construction is therefore inert,
even though its raw PIT observation remains NO_COVERAGE. Revisit if inherited roles
become admitted or placement checks move after hierarchy validation.

## Object final-member scan

`validateHierarchy`, N[305]/[92], removes the generic ancestor loop's Object skip.
Before that loop, the unchanged explicit Object guard rejects nonprivate/nonstatic
own declarations matching all six inheritable final Object signatures: getClass,
notify, notifyAll and the three wait overloads. Trusted Object's only other final
method is private wait0(J)V, which the unchanged inherited-private guard skips.
Constructors are skipped before this loop. Every other Object member fails the
generic FINAL test. Own private/static declarations fail both override guards.
Thus no declaration surviving the earlier guard acquires a new rejection. Object
metadata and package lookups are available and side-effect free in this domain.

## Trusted receiver selector

Four identities in `validateCall` change the trusted receiver filter: N[405]/[130]
and C[406]/[131] affect String equality; N[408]/[132] and C[409]/[133] affect wrapper
kind. This proof concerns observable behavior, not equality of the private intrinsic
set. It requires auditing all consumers of that set.

String is already constructible, so its equality predicate is reached only for
non-String receivers: removing it is directly redundant. Reversing it adds otherwise
filtered nonconstructible trusted receivers. Removing/reversing wrapper kind can
omit wrapper alternatives; reversal can also add other nonconstructible receivers.
The complete 42-type closure shows that these additional concrete types are only
Math, Objects, Error, LinkageError and the eight final wrappers. All other extra types
are abstract or interfaces and still skip. String and wrappers are final, so no
valid application hierarchy extends them; malformed attempts reject earlier.

Partition all reached symbolic virtual calls. An application symbolic owner cannot
be an ancestor of an existing trusted class. A String/wrapper symbolic owner has
only its own final receiver, and its permitted operation was already admitted by
the unchanged pre-loop intrinsic check. The only supported polymorphic Object
operations are equals(Object) and hashCode(); unsupported Object operations reject
before this loop. String/wrapper overrides of those two methods are exact pure
intrinsics. Added Math/Objects inherit the same Object targets already admitted.
Added Error/LinkageError inherit already admitted Object/Throwable operations and
do not override getMessage; NPE remains constructible and its impure getMessage
alternative is still examined. AutoCloseable.close has none of these extra receiver
types as implementors. Metadata-only interfaces cannot resolve another supported
executable platform declaration. Static and special calls return before the filter.
No application target, linkage decision or purity rejection changes in any partition.

The only possible new/missing intrinsic IDs are String/wrapper equals/hashCode;
all other differences are repeated additions to the same Set. These IDs are not
atomic operations, builder operations or array operations. `BytecodeProgram.profileVersion`
and `BytecodeDporAnalysis` depend only on atomics. `BytecodeStrings.identities` uses
String.valueOf(boolean), builder.toString and addSuppressed; `install` uses getSuppressed.
`BytecodeWrappers.install` uses valueOf. `BytecodeLibraryAnalysis.validate` enables
analysis only for builders/arrays; its other inputs (methods, fields and hierarchy)
stay the same. None of those consumers observes the delta IDs. Runtime intrinsic
dispatch uses the static registries and hierarchy, not membership in program.intrinsics.
Consequently public profile, digest, setup, state, exploration and evidence stay
unchanged, even when the private set differs. Revisit every consumer if that set
acquires a new use; passing mutation controls alone cannot support this conclusion.

## Verification and inventory

Fresh baseline completed with the same **1,052 identities** as the Spec113 candidate:
1,003 killed, 45 surviving and four uncovered, with no timeout/error statuses. Its complete
production/test/harness maps match that preceding candidate. The prospective test was
absent from eligible baseline sources and compiled inputs.

All nine correct-loader controls pass. All 15 intended, exact pinned-PIT mutations cause
assertion failures; fixture errors receive no credit. Initial valid-join-only probes
survived the parent mutations, and an intermediate branch-containing rewrite failed
fixture construction. Those logs remain separate from the final successful branchless
negative witness. All 26 proof identities were independently reproduced and verified
against the engine descriptions and fresh baseline coordinates. The fixed-image checks
also validate the entire 42-type metadata closure, absence of entry roles, six inheritable
final Object signatures and complete concrete receiver partition. These checks support
the written arguments; none substitutes for their full-domain reasoning.

Integrated `build javadoc` passed: **2,434 JUnit tests**, zero failures/errors/skips,
all **104 Python checks** and strict Javadoc. Frozen production (345 classes), harness
(25 classes) and all 378 inherited test classes match baseline. Only
`BytecodeAdmissionInvariantTest.class` is added. Final source and all complete compiled
maps still match `candidate-inputs.json` after PIT. Loader class SHA-256 remains
`26dd00fc48aa06241539f8308a3050c1844893c10a28dfb0076cad965c7328d4`.

The candidate has the same **1,052 IDs: 1,018 killed,
30 surviving and 4 uncovered**, with no timeout/error statuses.
All 1,003 baseline kills remain killed. It adds **15 kills**;
there are 0 other status changes and no identity drift.
The original **209-row** inventory now has **175 killed,
30 proven equivalent and 4 unresolved**. This adds 26 proof
dispositions to the four retained earlier proofs; all proof cases retain their raw
SURVIVED/NO_COVERAGE observations. Earlier regression/proof ownership is preserved,
and no equivalent receives kill credit or an exclusion.

The explicitly unresolved identities are:

- `lambda$load$5`, `NonVoidMethodCallMutator`, indexes[4], blocks[0] (NO_COVERAGE).
- `lambda$load$5`, `NonVoidMethodCallMutator`, indexes[5], blocks[1] (NO_COVERAGE).
- `read`, `MathMutator`, indexes[113], blocks[31] (SURVIVED).
- `validateHierarchy`, `NonVoidMethodCallMutator`, indexes[225], blocks[67] (SURVIVED).

The bounded-read arithmetic, descriptor-getter removals and special-method skip need
separate supported-domain witnesses or complete proofs. In particular, the existing
constant descriptor-return proof does not justify removing the getter itself: it
does not establish comparator reachability or rule out a null dereference.

`input-and-report-comparison.json`, `inventory-comparison.json`,
`identity-status-changes.json`, `equivalence-proof.json`, both XML reports, exact binding
logs and frozen maps retain the accounting. Baseline and candidate PIT builds completed
in 8m 28s and 7m 5s; these local elapsed times are not controlled speed evidence.
Two independent fresh readers challenged every proof group and all intrinsic-set
consumers against source and baseline identities, finding no semantic counterexample.
The missing draft proof artifact they noted is now present and hash-bound.

CodeRabbit0.9.9 completed its four-file uncommitted review with zero findings;
`coderabbit-review.ndjson` records `review_completed` and the exact reviewed paths.
A third independent reader verified both complete reports, all 209 original inventory
anchors/statuses, all 26 new proof bindings, preservation of the four earlier proof
owners and 160 earlier killed rows, current frozen maps and source/dependency hashes,
the loader SHA and the independent JUnit/Python totals. It found no discrepancy.

The four earlier proofs remain owned by [ledger107](107-input-admission.md#identifier-advancement-equivalence)
and [ledger113](113-artifact-identity.md). Raw SURVIVED/NO_COVERAGE observations remain
visible; equivalents receive no kill credit or exclusions. These dispositions cover
the original two-class cohort, not the whole project or all nine hardening groups.
Fresh paired CI and final full-reference/four-shard calibration remain outstanding.
The 150-minute goal, 180-minute cap and all operators/tests are unchanged. Browser
checks are inapplicable to this test/documentation-only change.
