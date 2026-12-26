<!-- Final dispositions for the library admission group. -->
# Library joins and analysis progress

[Spec 123](../specs/archive/06-bytecode-hardening/123-library-joins.md) follows merged PR #186 at
`b0e6982711ae7cbbafa6a52ff836b83e719c5141`. Six tests cover the six open
cases from [Spec 122](122-library-admission.md) and a seventh case previously
classified as equivalent. The correction concerns a JVM-valid check the
current loader rejects. Production behavior is unchanged.

## Paired verification

```sh
python3 -B tools/mutation.py local --classes 'dev.samhb.interleave.bytecode.BytecodeLibraryAnalysis*'
```

| Revision | Killed | Survived | Uncovered | Total |
| --- | ---: | ---: | ---: | ---: |
| Merged main | 472 | 7 | 2 | 481 |
| Six new tests | 479 | 2 | 0 | 481 |

The clean baseline matched the previous candidate exactly. Both reports
contain the same identities by class, method, descriptor, operator, ordered
indexes and ordered blocks. All 472 inherited kills held. The new tests
killed five survivors and both uncovered cases. The only remaining survivors
are call 205 and method 270, documented in Spec 122. The original 85 cases
now total 83 kills and two equivalents. The [inventory](mutation-hardening-inventory.csv)
changes seven rows and totals 521 kills and 73 equivalents across four groups.

The six public loader controls each passed in three fresh JVMs. The exact
seven replacements each failed assertions three times under the existing
agent. Production, harness and all 393 inherited test class hashes matched.
Only BytecodeLibraryJoinTest was added. Local evidence in
`interleave-123-evidence` includes base.xml, candidate.xml, both input
manifests, final-check.log, fixture disassemblies and vary.log. This is
scoped verification. Full-reference calibration remains separate.

## Repeated arguments and progress

The same helper stores both null and a later builder in a field. The loader
must reject publication at the allocation in actor at bytecode offset 6.
Removing List.copyOf in add 64 breaks the argument summary. Removing Map.put
in add 65 makes the next pass rediscover the same origin indefinitely.

The earlier standalone probe omitted the project's mutation agent. With the
existing agent enabled, LibraryWorkBudget.outer compares the accumulated
facts before and after a pass. A repeat without growth fails the assertion
“Library analysis made no monotone progress”. Three isolated JVMs reproduced
that assertion. No timeout receives credit. No budget or agent changed.

## Arrival order at the array store

For method 268, suppressing boxing writes the increment summary under a
null key. The key is never loaded, but it adds a fact at a join. A new
queue entry revisits the store while the destination still lacks a known
origin. The analysis then marks the builder as published. The unchanged
loader accepts this model.

For method 358 and 385 the two source arrays have different primitive or
reference component types. Both arms use the same clone instruction.
The clone origins have the same owner, method and offset. Their descriptors
keep them distinct. The second origin changes the local holding the copy,
which revisits a pending store. The analysis sees the builder before the
private destination is known and rejects at offset 0. Removing the component
descriptor collapses the origins, suppresses that revisit and admits the
model. Each mutation affects only its corresponding array fixture.

These tests characterize conservative admission. The selected switch arm
actually stores null in a private array. An independent JVM verified and ran
all three actors. In separate clone controls, shortening the value and array
arms by one NOP made all versions reject. Lengthening both by one made all
versions accept. This sensitivity follows from treating an unknown destination
as publication and retaining that decision as facts arrive. A future change
to traversal order should revisit the policy and the tests together.

## Discarded slots and the corrected check-root classification

A return can discard two JVM slots supplied as one long or two ints. The
explicit stack map at offset 14 records two unusable TOP entries. Both
fixtures passed the JDK class-file verifier and ran with `-Xverify:all`.
The analysis stores one list element per logical operand. When the pair
arrives first, merge tries to read the second element of the one-long
input. Equal slot counts do not guarantee equal list sizes.

- With Math.abs and no builder or array clone, the loader skips library
  analysis and accepts the actor. Forcing lambda$validate$0 index 20 true
  runs the extra walk and rejects it as MALFORMED. This is a functional
  difference independent of timing.
- With a builder in the actor, analysis runs. The same join in a pure
  boolean check leaves the two slots below its return value. The current
  loader reports MALFORMED without an application location. Omitting the
  check root at validate 90 admits the model. The earlier argument about
  purity overlooked failure during traversal itself.

The check test records a **current loader limitation**. The bytecode is
valid. A separate fix for library frame merging should revisit this
expectation. This change preserves production acceptance and diagnostics.
