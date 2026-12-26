<!-- Exact public regressions and single-mutant arguments for the remaining package-two cohort. -->
# Resolution and handler evidence

[Spec 118](../specs/archive/06-bytecode-hardening/118-resolution.md) continues [the first dispatch group](117-interface-dispatch.md).
The baseline is merged PR #181 at `032707424cbbc936c80fa0ba2c15444e1c08842b`.
The fresh 561-identity baseline matches the entire preceding candidate by status and
by class, method, descriptor, operator, ordered indexes and ordered blocks. It has
489 kills, 60 survivors and 12 uncovered cases. Two survivors already have proofs.
The other 70 comprise 33 hierarchy, 27 platform, nine method and one field-ordering case.

## Public witnesses

All 17 tests call the public loader. Constructor checks make a wrong interpreted value
fail setup. Rejections require both a diagnostic family and a distinguishing message.
Each index below belongs to the named method in the [inventory](mutation-hardening-inventory.csv).
Where methods share an index the operator and full identity remain in the CSV.

| Behavior | Operation and witness |
| --- | --- |
| Array components | assignable 60, 63, 80. Primitive and reference arrays cannot substitute for one another. Child arrays widen to Base arrays. An int matrix is an Object array but not an Object matrix. |
| Field resolution | field 56, 58, 60, 63, 68, 70. A symbolic reference through Fixture finds the constant 7 through two interfaces before a superclass field holding zero. |
| Field identity | FieldId.compareTo 32. Rename a long field and its accesses to match an int field. Values 3 and 5 remain independent. |
| Platform policy | constructible 8 rejects explicit wrapper allocation before constructor lookup. throwableIntrinsic 112 refuses printStackTrace. |
| Class methods | method 9 resolves protected Object.clone before platform rejection. Method 84 rejects a missing child constructor instead of inheriting Object's. |
| Overrides | overrides 46, 47, 99. A package-private Base.value resolves to 1. Neither an earlier public declaration nor an empty middle class gives an out-of-package subclass access. An independent compiled JVM runner also returned 1 on the transformed classes. |
| Object identity | overrides 14. An interface redeclaring equals can dispatch to Object. Self compares equal and a fresh object does not. |
| Verification | metadata 17. An unused conversion needs an undiscovered class during JDK verification. The public failure retains the unknown-type explanation inside MALFORMED. |
| Interface ancestry | interfaceMethod 35. A forged superclass of an interface must not supply an unrelated class method as a default. |
| Default conflict | interfaceMethod 56. Removing access bits on one default and dropping the explicit override must not silently select the other default. |
| Method decoding | BytecodeMethod constructor 152. Remove the single RETURN and adjust both lengths while retaining a present Code attribute. Require the invalid-length diagnostic. |
| Handler coverage | coveringHandlers 35, 54. A local builder cannot escape through an end-exclusive range or a handler shadowed by Throwable. |
| Cleanup | metadataCleanup 10, 32, 127, 129 and predicate 20. Exchange slots zero and one between lock and token. Exact catch-all cleanup preserves message admission. The same typed handler exposes implicit messages. |
| Short handler | metadataCleanup 44. A returning finally consumes an exception and cannot count as five-instruction monitor cleanup. |

A separate diagnostic with only one zero-flag default was accepted by the current
loader. That malformed input needs a separate admission decision. The committed
test checks the two-default conflict and does not require accepting that input.

## Equivalence arguments

Each argument assumes only its named mutation is active and applies to the public
loader and programs it constructs. The profile reads application metadata recursively,
reserves java/ names and closes trusted metadata from java.base before building the
hierarchy. Missing resources or failed parsing abort before a usable hierarchy exists.
The following arguments grant no exclusions or kills.

### Arrays and ordinary types

- **assignable 5.** Removing the equality shortcut changes only identical
  operands. Object still succeeds at the next check. For ordinary names the
  closure includes its starting declaration. Even during rejection, the equal
  name must be known. Declaration walks use loaded owners, exception checks use
  modeled faults or loaded catch classes, protected access compares to the
  application caller and message checks start from a known fault. Execution
  compares heap types and validated reference components. The loader completes
  parent and interface reads before these checks, and the visited set bounds
  traversal even before cycle rejection. The only extra state is the same private
  closure cache described below. For identical arrays each recursive step removes
  one dimension from both descriptors. Primitive leaves compare equal, reference
  leaves reduce to the known-name case. Equal arrays arise from runtime type,
  store or receiver checks after verification, bounded by the JVM limit of 255
  dimensions. These metadata operations do not execute a target instruction.
- **assignable 26, 30, 35.** The marker-interface arm needs an actual array and an
  expected java/lang/Cloneable or java/io/Serializable. Neither marker is admitted
  by BytecodePlatform. Casts, type tests, array creation, symbolic array calls and
  their reference components pass through typeAccess and fieldType. A named marker
  leaf fails read before execution, including inside nested arrays. Array stores
  derive the destination component from the allocated array. Cloning preserves the
  descriptor and modeled suppression arrays contain Throwable. Ordinary invocation
  owners must also be admitted. For verifier and hierarchy queries the actual
  type is a declaration or modeled fault, except a protected receiver whose expected
  owner is the application caller. A trusted metadata ancestor alone cannot supply
  this pair. Removing either pure comparison or returning false on that arm has no
  observable effect.
- **assignable 69, 70.** At the primitive component check the two complete array
  descriptors already compared unequal. Removing one leading bracket from each
  cannot produce equal strings. The pure comparison and its return are always false.
- **assignable 86.** After the array branch, dropping the expected-array guard
  only adds a possible ancestor lookup for an ordinary type against an array.
  For a type operation, array component or array call the expected array comes
  from a validated descriptor.
  The non-array actual then comes from a heap object or a decoded component with
  closed metadata. In BytecodeAccessVerifier.knownMessage a verifier receiver can
  also supply an expected array, but the actual is then a known platform fault.
  No declaration name in that closure starts with a bracket.
  Lookup therefore returns false. The only extra state is a private memoized
  closure of the same frozen graph. It cannot affect modeled fuel or heap charges.
- **assignable 90.** The only extra traversal starts at trusted Object. Equality
  and the expected-Object shortcut have already failed. Its ancestor set contains
  only itself, so membership is false with the same memoization argument.

### Hierarchy traversal

- **parent 5, collectAncestors 36, field 11.** In each case the only changed path
  visits trusted Object. The frozen model has no superclass or interfaces, so
  parent remains null and traversal adds no work. The visited set already contains
  Object before the shortcut. The field map contains application declarations only.
  An extra Object lookup finds no field and stops at its null parent. The extra
  reads do not load application bytes, change candidate order or execute target code.
- **method 42.** The removed diagnostic construction requires revisiting a superclass.
  BytecodeLoader.validateHierarchy walks each application chain before lookup and
  rejects cycles. The first validation precedes discovery and validateCall repeats
  validation after reading the owner and signature. The byte-count guard only skips
  an unchanged class set since every successful new read adds positive bytes.
  Access verification, library analysis and execution use the validated closure.
  Trusted class chains terminate at Object. The duplicate branch therefore cannot
  run, even for a rejected cyclic application.
- **overrides 5.** Only equal full identities miss the shortcut. Dispatch has
  already found a non-static, non-private declaration. Public or protected access
  succeeds immediately. Otherwise the walk starts at the base owner, adds nothing
  and finds the candidate in the list seeded with that same base. The extra flag
  read repeats the successful lookup on immutable metadata.
- **overrides 42.** Removing the Object stop can append Object only when
  the walk has not already stopped at the resolved base. Object is then the first
  element processed in reverse. Public and protected bases already returned.
  Private and static calls bypass virtual selection. An accessible remaining
  base cannot belong to java/lang. Only application code calls these methods,
  the loader reserves java/ and access checks precede dispatch. Therefore even
  if Object declares the signature, its package differs from the only declaration
  in the inherited list. It cannot join that list or widen a subsequent override.
  Trusted Object has no parent and the extra frozen flag reads are pure. This also
  covers a non-public interface declaration outside the superclass chain.
- **packageName 9.** Only slash index zero changes branches. Both the literal
  empty string and substring(0,0) have the same contents. Callers compare by value
  and no state changes.

## Startup and cached metadata

Run each of the 70 original open mutations in a fresh JVM using the pinned PIT 1.30.0
engine, full identity and verified mutant class bytes. Each control passes on the
unmodified classes. Fifty-one exact mutations produce assertion failures, including
21 in BytecodePlatform.metadata and its lambdas.

For the 25 bootstrap identities, repeat the same individual test after one correct
load in that JVM. A local instrumentation probe installs the same mutated class
bytes after the control. All 25 warm probes pass. In particular, removing readAllBytes
at index 65 fails during a fresh load but passes after the cache has been populated.
Replacing class code leaves the static bootstrap map in place. A completed cache
normally returns before the resource loop. Index 7 instead changes the cache guard
itself and can rebuild a correct map on the warm path. The comparison demonstrates
the sensitivity to initialization order without changing the PIT harness or resetting
production state. It does not establish a specific test order in every PIT process.

Keep all 25 open. For the 21 cold failures, investigate a separately reviewed way
to test initialization under PIT while preserving shared-cache behavior. Removing
containsKey at 38 can repeat resource reads, so equal final contents do not prove
equivalence. The missing-resource and I/O diagnostics at 58 and 128 need controlled
resource failures. At 143 the first return may differ despite storing the correct
cache. Find a first caller that depends on that return.

## Complete comparison

| Scoped run | IDs | Killed | Survived | Uncovered |
| --- | ---: | ---: | ---: | ---: |
| Merged main | 561 | 489 | 60 | 12 |
| Initial 15 tests | 561 | 515 | 42 | 4 |
| Expanded 17 tests | 561 | 519 | 38 | 4 |

The initial run caught 26 cases. The expanded fixtures add interface equality,
malformed interface ancestry and an earlier declaration above the resolved base.
The complete expanded report independently retains all 489 baseline kills and all
26 initial gains. The **30 new kills** consist of 22 survivors and eight uncovered
cases. Every changed status has a failing assertion in the isolated probes. No
other status changed. There are no error or timeout statuses. All 345 production,
25 harness and 387 inherited test classes matched by path and digest. One test
class was added. No operators, test eligibility rules, thresholds or limits changed.

Of the 70 open cases this PR resolves 45, with 30 killed and 15 proven equivalent.
The 107 original package cases now include 65 killed, 17 equivalent and 25 unresolved.
Every unresolved case is in trusted platform bootstrap. The single inventory has
339 rows across the first two groups, with 265 killed, 49 equivalent and 25 open.
All 269 previously resolved rows remain intact. Equivalents retain raw observations.
Local results do not establish remote acceptance or a full-reference speedup.

The sibling directory `interleave-118-evidence` retains base.xml, candidate.xml,
the earlier comparison in first/, compiled input maps, controls.log, all.json,
warm.json, exact binding and assertion logs, oracle-check.log and the build log.
The independent fixture reader checked the test descriptions and equivalence
arguments against production, including the two expanded dispatch cases.
