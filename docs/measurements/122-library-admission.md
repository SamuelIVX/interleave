<!-- Scoped comparison and dispositions for the first library analysis bundle. -->
# Library ownership and escape evidence

[Spec 122](../specs/active/122-library-admission.md) starts from merged PR #185
at `7024afb128c0f97c14093e5b5d2188cb5943585f`. BytecodeLibraryAnalysis matches
the original census source at `7a5316bb900af804862df3d9349ba343c8e17547`.
All 71 survivors and 14 uncovered identities still had those statuses on main.
The other 396 identities in the scope were killed.

## Public witnesses

The 38 BytecodeLibraryFlowTest methods exercise BytecodeProgramLoader.load.
A rejected model must fail the intended ownership or clone rule. Tests with
null destinations and impossible casts check conservative analysis of reachable
instructions. They do not require a failing actor to execute.

| Contract | Distinguishing inputs |
| --- | --- |
| Publication | Preserve builder aliases through append, requireNonNull, helper returns, conditional joins, handler locals and shallow copies. |
| Clone ownership | Separate actor-local writes from possible writes to a shared source. Allow a shared read-only source. Keep distinct clone and suppressed-array results separate. |
| Dispatch | Compare an application method with a library namesake. Follow virtual overrides and direct private calls. Exclude abstract runtime receivers and honor the intermediate target of a super call. |
| Arrays | Distinguish allocated rows from absent leaves and a cast from a proven array allocation. Preserve distinct field identities. |
| Operand flow | Keep a pending builder below array sizes, expressions, branches, a switch and concat. Preserve wide local slots and one-slot comparison results. Clear protected operands at handler entry. |

The isolated assertions use the pinned PIT engine with each verified mutant
first on the classpath in a fresh JVM. All controls passed. Independent
javap checks on ten fixtures confirmed the builder allocation at offset 1,
the clone call at 15, the two comparison branch families, switch, private
call, partial allocation, three wide comparisons, protected division and
the ancestor symbol in the special call. All 29 rejection tests also pin the
actor method, descriptor and bytecode offset. The expected offsets come
from disassembly of the generated fixtures. In the cast case the second
builder is the stored value, so its allocation at 13 is the offending one.

## Paired verification

```sh
python3 -B tools/mutation.py local --classes 'dev.samhb.interleave.bytecode.BytecodeLibraryAnalysis*'
```

| Revision | Killed | Survived | Uncovered | Total |
| --- | ---: | ---: | ---: | ---: |
| Merged main | 396 | 71 | 14 | 481 |
| With flow tests | 472 | 7 | 2 | 481 |

The paired reports matched by class, method, descriptor, operator, ordered
indexes and ordered blocks. All 396 inherited kills held. The 76 additional
kills (66 survivors and ten uncovered) exactly matched the isolated assertion
failures. Two more operations, method 268 and 270, moved from uncovered to
surviving with no kill credit. Both uncovered cases are in add.

A preliminary run replaced a same-named test class in the worktree and was
discarded. The final run added BytecodeLibraryFlowTest alongside the original.
SHA-256 comparisons verified all 346 production, 25 harness and 392 inherited
test classes unchanged. Only one compiled test class was added.

The [inventory](mutation-hardening-inventory.csv) preserves 509 earlier rows
and adds 76 killed, three equivalent and six unresolved. Equivalence does not
change PIT statuses. Local evidence under `interleave-122-evidence` includes
base.xml, candidate.xml, verified.json, both input manifests and inspect.log.
This scoped comparison does not establish full-reference CI performance.

## Remaining cases

Indexes below are scoped to the named method. The inventory retains the
full coordinates and raw statuses. Each argument changes one operation.

### Equivalent under the current admission rules

**call 205.** BytecodeAtomics.payload supplies a synthetic field key for the
one AtomicReference payload summary. Removing the call consistently substitutes
null on reads and writes. This analysis uses a private HashMap, permits null
keys and never enumerates those keys. All ordinary field references have
already resolved to non-null declarations. Their application owners cannot
match the synthetic owner starting with @. The only payload modeled by this
branch is AtomicReference. This is therefore a one-to-one renaming of a single
slot. It cannot change the escape set, alias joins or actual runtime fields.

**method 270.** Removing the local write for IINC leaves the int value's
summary unchanged. The verified instruction requires an initialized int.
Integer parameters, constants, array and field reads, call results and
arithmetic produce width one without tracked origins. Stores transfer this
summary. An incompatible local at a join is unusable until redefined.
The numeric value itself is never represented by this analysis. Writing
ONE to the same slot again introduces no origin, width or worklist change.

**validate 90.** Omitting check roots removes read-only work. BytecodeLoader
tracks the role on each reachable application method and revisits dispatch
when the class set grows. Under CHECK, BytecodeVerifier excludes stores to
fields or arrays, allocation and monitors. Call admission excludes concat
allocation, array cloning, suppressed-array allocation and atomic writes.
Pure intrinsics cannot publish aliases. Additional platform receivers in the
analysis cannot select application overrides through their own ancestry.

A helper used by an actor and a check has separate input and return entries
because Work includes the owner. Observer work uses -4 and can read field
and element summaries but cannot add writers, escape edges, clones or
allocations. Deleting observer entries from each insertion-ordered work
snapshot preserves the relative order and discovery round of setup and
actor work. Extra passes caused solely by observer input or return growth
repeat an already stable non-observer state. This changes analysis work,
without changing admission, diagnostics or modeled execution.

### Open follow-up

**method 268.** Replacing the boxed increment slot with null adds a map entry
that no slot load reads. Its propagation can still cause an extra visit at
a join. Check whether this can change publication when an array destination
initially has no known origins and gains one on a later visit.

**method 358 and 385.** Removing the component descriptor leaves an array
prefix. Direct allocations still have distinct method, position and owner
coordinates. At a common clone site, however, distinct labels can collapse.
Check element and writer unions across repeated calls. Also check diagnostic
selection with multiple escaping builders. Origin hashes affect the iteration
of the escape set and the loader reports the first offending position.

**add 64 and 65.** Calling one helper first with null and then with a new
builder exposes a new argument origin. In isolation, suppressing List.copyOf
failed the public rejection assertion. Suppressing Map.put instead leaves
the previous summary in place while setting changed on every pass. The
isolated JVM exceeded its six-second probe bound. The second call keeps
rediscovering the same growth. The pair needs a way to check progress at
the argument-join boundary without relying on wall time. The prospective
fixture is outside the suite. Neither operation receives kill credit.

**lambda$validate$0 20.** Forcing the fast-path predicate true runs analysis
for unrelated intrinsics. The absence of builder or clone checks alone does
not prove that all additional traversal, dispatch and resource costs are
unobservable. Check admission of intrinsic-only models across the closed
dispatch domain and measure the extra work separately.
