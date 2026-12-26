<!-- Group 6 identity reconciliation and PR 189 review evidence. -->
# Modeled library boundaries

[Spec 126](../specs/archive/06-bytecode-hardening/126-modeled-libraries.md) covers all 170
historical Group 6 identities in one comparison. The six target sources
are unchanged between the original `7a5316b` census and merged PR #189
at `72eb3ef6c00d13c1b74932d0d1fabf2d746baeb2`.

## Paired scoped PIT

```sh
python3 -B tools/mutation.py local --classes 'dev.samhb.interleave.bytecode.BytecodeArrays*,dev.samhb.interleave.bytecode.BytecodeBuilders*,dev.samhb.interleave.bytecode.BytecodeIntrinsics*,dev.samhb.interleave.bytecode.BytecodeStrings*,dev.samhb.interleave.bytecode.BytecodeThrowables*,dev.samhb.interleave.bytecode.BytecodeWrappers*'
```

| Report | Killed | Survived | Uncovered | Total |
| --- | ---: | ---: | ---: | ---: |
| Merged main | 1179 | 138 | 28 | 1345 |
| Candidate | 1333 | 8 | 4 | 1345 |

The reports match by class, method, descriptor, mutator, ordered
indexes and blocks. All 1,179 previous kills held. New tests caught
130 survivors and 24 uncovered mutations. Four of the original 170
were already caught on merged main. The sparse-local fixture in PR #188
caught three string identity mutations. The handler-stack test in PR #189
caught the remaining materialization mutation.

| Historical family | Already caught | Newly caught | Equivalent |
| --- | ---: | ---: | ---: |
| Arrays | 0 | 5 | 1 |
| Builders | 0 | 9 | 1 |
| Intrinsics | 0 | 54 | 2 |
| Strings | 3 | 39 | 0 |
| Throwables | 1 | 30 | 3 |
| Wrappers | 0 | 17 | 5 |
| Total | 4 | 154 | 12 |

The [inventory](mutation-hardening-inventory.csv) appends the original
170 rows with their current PIT outcomes, including the raw statuses
of equivalents. Across six groups it accounts for 773 kills and 94
equivalents. These are historical dispositions. Full affected verification
and end-to-end calibration remain separate.

## Evidence

Local artifacts in `interleave-126-evidence` include base.xml,
candidate.xml, input hashes, combined.log, verified.json and individual
assertion logs. The paired inputs have identical production and harness
class hashes. Only the three new test classes and the rethrow test class
differ. The unchanged controls passed, and each claimed historical kill
failed by assertion in an isolated JVM with the exact PIT mutation and
the existing mutation agent.

The first candidate is archived separately under first. The reviewed
array test now observes the first string and boolean values before
clearing them. Independently omitting the non-null reference store or
the zero store passed the earlier test and failed the revised one.
The table uses the final candidate against the same clean baseline.

For BytecodeBuilders.execute index 335 the harness requires four payload
write sites when the class first loads. The mutation removes one site.
The isolated probe therefore loaded the original class and then applied
the mutation through class redefinition, as PIT does. The test expected
five builder fields and observed three. The earlier class-loading failure
received no credit.

## Distinguishing observations

- **Text and builders.** A three-unit String copy needs five cells including
  its header. With four cells, the allocated receiver stays uninitialized.
  Concatenating four and three units under a four-unit ceiling reports
  seven required units even if the heap would also reject the result.
  Each invocation costs one instruction plus at least one body unit.
  The initializer tests also check its boolean result directly because
  the interpreter uses the cutoff phase to decide whether to advance.
- **Arrays and wrappers.** A three-element array and its clone cost eight
  cells in total. Seven cells preserve the original array and its four
  cells. The integer cache has 256 entries at two cells each. Including
  the fixture and class monitor gives 514 setup cells. Equal high and low
  bit changes can preserve a double's hash without preserving its value.
  The identity hash literals were computed independently with FNV-1a
  over a one-byte tag, four-byte owner and eight-byte sequence in big-endian
  order. For example, the first cached integer uses tag 2, owner 2 and
  sequence zero, yielding 94837583.
- **Private dispatch.** Removing the subclass override leaves two competing
  interface defaults. The independent JVM still returns the private base
  method's value of one. Mutating either planner to perform virtual lookup
  instead produces a conflicting-defaults error.
- **Throwables.** Test writable stack traces independently from suppression.
  A nonempty suppression snapshot holds the receiver monitor until the
  release event. Self-suppression and null suppression produce different
  messages and causes. An implicit arithmetic exception needs six cells.
  With five available, the diagnostic must point back to the division.

## Rethrow review follow-up

PR #189 checked only method names. In the compiled fixture, javap shows
NEW at offset 0, DUP at 3, INVOKESPECIAL at 4 and ATHROW at 7 in fail.
The expected stack is `fail@7` followed by `actor@1`, where the actor
calls fail. The later rethrow at `actor@9` must not replace either frame.
Two isolated controls shifted just the reported fault offset from 7 to 8
or just the caller offset from 1 to 2. Both passed the old test and
failed the revised test. The unchanged interpreter passed. Neither control
contributes PIT credit.

## Equivalent mutations

The indexes below refer to the inventory's original PIT coordinates.

- BytecodeBuilders.result 49 replaces the return for a non-constructor,
  non-append operation. execute returns early for length and toString.
  All remaining admitted operations construct or append. Recheck on
  changes to builder operations or direct callers.
- BytecodeIntrinsics.execute 919 changes diagnostic formatting after all
  registered cases. The registry restricts strings to constructors,
  valueOf, length, isEmpty, charAt, equals, hashCode, toString and concat.
  Non-string families return through their own branches first.
- BytecodeIntrinsics.plan 383 removes the null receiver test for builders.
  On null, length takes the minimum cost. append and toString inspect the
  receiver first and the caught Trap restores the same minimum. Verified
  constructors require an uninitialized object. The actual invocation
  still raises the null fault before executing a body.
- BytecodeArrays.execute 105 and BytecodeWrappers.hash 5 remove implicit
  switch null checks. The array instruction is guarded by the allocation
  type tests. The wrapper argument is an installed, typed primitive payload.
- BytecodeWrappers.box 92 and install 27 change `namespace >= 0` to
  `namespace > 0`. The only namespaces are 2 through 7 and minus one.
  At box 91 and install 26 only the guard changes to `0 >= 0`.
  The identity calculation still uses the original namespace. Positive
  caches already passed the guard. Float and Double now pass it too,
  but their ranges run from zero to minus one. No value qualifies.
  Installation adds zero cells and executes no iterations. Setup has
  already passed its heap checks. Revisit if cache ranges change.
- BytecodeThrowables.body 520 and 521 affect diagnostic formatting only
  after the admitted constructors, getters and suppression calls have
  all been handled. Revisit if the registry expands.
- BytecodeThrowables.plan 17 removes the early return for Object.
  The frozen hierarchy always includes Object metadata. Its constructor
  resolves directly to Object, which is outside the Throwable hierarchy.
  Other admitted Object calls have already passed linkage checks.
  The concrete Object equality and hash implementations take precedence
  over interface defaults, so the extra lookup cannot encounter competing
  defaults. Neither signature is a registered throwable operation, even
  for a throwable receiver. The planner still returns no throwable call.
  Recheck if registry signatures or resolution rules change.
