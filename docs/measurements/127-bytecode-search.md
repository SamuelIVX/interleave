<!-- Group 7 bytecode search evidence on merged PR 190. -->
# Bytecode search boundaries

[Spec 127](../specs/archive/06-bytecode-hardening/127-bytecode-search.md) covers 138 historical
Group 7 identities. The four production sources are unchanged between
the original `7a5316b` census and merged PR #190 at
`da20d365721276fa550bba02c254fc281ef14725`.

## Paired scoped PIT

```sh
python3 -B tools/mutation.py local --classes 'dev.samhb.interleave.bytecode.BytecodeDporAnalysis*,dev.samhb.interleave.bytecode.BytecodeExplorer*,dev.samhb.interleave.bytecode.BytecodeRuntime*,dev.samhb.interleave.bytecode.BytecodeScheduler*'
```

| Report | Killed | Survived | Uncovered | Total |
| --- | ---: | ---: | ---: | ---: |
| Merged main | 906 | 110 | 28 | 1044 |
| Candidate | 988 | 47 | 9 | 1044 |

All 906 baseline kills held. The 138 historical cases account for
all outstanding baseline identities. The new tests caught
63 survivors and 19 uncovered mutations. The
[inventory](mutation-hardening-inventory.csv) records 82 killed,
34 equivalent and 22 unresolved cases for this scope.

Paired XML reports match by class, method, descriptor, mutator, ordered
indexes and blocks. Production and harness class hashes match. Local
artifacts in `interleave-127-evidence` include both reports, input
manifests and the individual mutant hashes and assertions in
`verified.json`. Each isolated test ran against unchanged classes first,
then against the matching PIT mutation in a separate JVM. The 25 focused
controls include two existing tests extended with new assertions.
Timeouts and uncaught exceptions earn no credit. This comparison covers
the four selected families only. Full affected acceptance runs in CI.

## Independent expectations

The graph scan charges five units for the constructor, two per NOP
and one for RETURN. With 49,997 NOPs the total is 100,000. In the
virtual case two load/invoke pairs with one target apiece add ten
units to 99,986 units of padding and the same constructor and return.
The second invoke reaches 100,000. Its target raises the charge to
100,001 before RETURN would bring the total to 100,002. For the earlier instruction
count, two actors with 49,995 and 49,996 NOPs each have three other
instructions, plus three in the constructor. One more NOP exceeds
100,000 before the first back edge is inspected. The independent
stack budget counts 2 × 223² slots on the ramp, 446 at the peak,
94 at depth one and two in the constructor.

Start with x and y zero and the actors in this order.

| Actor | Access steps | Completion steps |
| --- | --- | --- |
| 0, copy | Save y, then write the saved value to x and discard it | Return opcode, frame exit, termination |
| 1, left | Write 1 to x | Same three |
| 2, right | Write 1 then 2 to y | Same three |

Enumerate unique tuples of actor positions, x, y, saved value and
sleeping actors. Count each selected edge even when its target was
already visited. Start with the lowest enabled actor and include all
actors linked by conflicts on remaining accesses. Skip sleeping choices.
At the root copy links both writers. Selecting right after exploring
left puts left to sleep. Right may write again with left still asleep.
These are the two sleeping states. Choosing copy wakes left because
copy still has a conflicting x write. After the read, copy and left
are the only possible conflict. Once copy writes x, the lowest enabled
actor can finish alone.

A depth-first conflict enumeration and a breadth-first enumeration
using those explicit choices agreed. Grouping by copy position gives
six states in each of its first five positions and 34 after termination.
Copy contributes 30 edges, left 22 and right 17. The 64 states and
69 transitions preserve all three final values of x.

## Equivalent cases

Numbers below are production source lines on the paired revision.
The inventory records the exact operator and ordered instruction indexes.

- **`BytecodeDporAnalysis.add` (244) and `analyze` (97–100, 108).** At equality the saturated
  sum already equals the maximum. Every accepted actor and observer
  instruction contributes one unit. Only the setup call to Object adds
  an extra unit. The earlier method size check already enforces each
  actor and observer allowance. Successful initialization checks setup
  storage before publishing the snapshot and the analysis performs no
  allocation in that model. These later rejection paths cannot fire.
- **`BytecodeDporAnalysis.cycles` (159, 171).** At exactly 100,000 after a virtual call, the next
  instruction necessarily exceeds the budget. A valid invoke falls
  through. Only local edge insertion intervenes before the next charge,
  which precedes the next control-flow check. Both return the same
  method-independent ANALYSIS_WORK_LIMIT.
  Each graph vertex enters the ready queue once at most. Distinct edges
  contribute once to both indegree and removal. Even the last legitimate
  removal begins with a positive counter. The changed counter and guard
  cannot affect the result.
- **`BytecodeDporAnalysis.persistent` (289, 291).** Callers consume the returned actor sequence. Both empty
  results have zero choices. The outer loop ignores the unboxed value.
  Missing the membership shortcut just repeats a pure independence check
  and an idempotent insertion. Actor IDs are non-null and the selected
  set never contains null.
- **`BytecodeDporAnalysis.summarize` (193, 195, 216–218) and `pop` (237).** In admitted zero-argument instance
  methods only slot zero starts as a reference. The supported stores
  write integer locals only. A reference store, other primitive source,
  incompatible join or unsupported field fails before it can produce a
  different load. The loader verifies reachable code. A missing incoming
  stack fails before instruction analysis. Verified operands in this subset are integers or the
  fixture receiver. Every accepted instruction preserves those categories,
  so empty DUP and POP and invalid typed pops are unreachable. IRETURN
  has no successor and its private stack is discarded.
- **`BytecodeExplorer.explore` (275) and `visit` (301).** A choice is probed on the same state
  that is advanced. A batch stops before executing a blocked operation.
  An action can stay asleep only across another actor's independent
  transitions. The admitted domain excludes changes to the sleeping
  actor's phase, frames, locals and operands by another actor. Rechecking
  equality therefore cannot fail for an internally constructed sleep set.
- **`BytecodeRuntime.remainingTime` (121) and `run` (111).** At zero allowance or exactly elapsed
  allowance, the arithmetic branch also yields zero. Storage binding
  replaces the intermediate approximation flag with the actual filter
  selection before any caller observes it.
- **`BytecodeScheduler.advance` (88–89).** Successful NEW, NEWARRAY, ANEWARRAY
  and MULTIANEWARRAY grow the model heap, independently triggering
  the same single refresh. Failed allocations do not advance successfully.
  The separate reference store case can publish without growing the heap.

## Unresolved cases

These cases retain their raw outcomes. None receives equivalence or
kill credit from an unchanged isolated probe.

- `BytecodeExplorer.explore` (242) and `visit` (306) need a reliable observation of a rejected
  budget's side effects and an example where changing the sleeping actor
  bits affects membership. The exact traversal distinguishes removal of
  the whole mask but did not distinguish each encoding error.
- `BytecodeRuntime.run` (84–91) needs a lower-bound finding that disappears
  under a later filter, with distinct failure and observer outcomes.
  A repeating fault alone exercises final deduplication.
- `BytecodeRuntime.line` (238–239) needs additional line tables with duplicate or unordered
  start positions. Standard ordered entries cover only part of the lookup.
- `BytecodeRuntime.run` (72, 80, 110) and `usedHeap` (246) need a reliable way to distinguish elapsed
  clock samples and heap deltas. Host allocation and GC vary. No absolute
  timing or memory target is imposed.

The 34 runner cases remain outside this comparison. Further work also
includes CLI reconciliation and end-to-end calibration.
