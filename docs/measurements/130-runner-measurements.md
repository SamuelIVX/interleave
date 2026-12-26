<!-- Scoped mutation evidence for the runner follow-up. -->
# Runner heap measurements and cutoff history

[Spec 130](../specs/archive/06-bytecode-hardening/130-runner-measurements.md) revisits the 17
[open runner cases](128-runner-evidence.md#unresolved-cases). Run on
merged #193 (`7343134cde6a08852f11b2aaba3e7b35a6b9f2b4`) and the candidate
with the same operators and covering-test policy.

```sh
python3 -B tools/mutation.py local --classes 'dev.samhb.interleave.InterleaveRunner*'
```

| Scope | Killed | Survived | Uncovered | Total |
| --- | ---: | ---: | ---: | ---: |
| Parent | 263 | 19 | 1 | 283 |
| Candidate | 275 | 2 | 1 | 278 |

The two survivors and one uncovered operation retain the
[Spec 128 equivalence arguments](128-runner-evidence.md#equivalent-cases).
The unreachable strategy default moves from index 183 to 179 in the new
overload. The visitor constructor and deadline message remain unchanged.

## Heap readings

Production supplies the same runtime collection request and total and
free memory readings through a package-private overload. No callback is
stored on the runner. The explicit serial version matches the parent
value reported by `serialver`.

On completion and state-limit interruption, the test starts at 300 used
bytes (1,000 total, 700 free). Ending at 650 (1,200 total, 550 free)
reports 350. Ending at 100 (900 total, 800 free) reports zero.
The test checks that collection was requested before sampling.

The [inventory](mutation-hardening-inventory.csv) preserves original
coordinates and records the successor descriptor, index and block.
Each of the 14 moved operations has a killed successor. The original
identities receive no kill credit.

| Operation in execution order | Parent indexes | Candidate indexes |
| --- | --- | --- |
| Collection request | 24 | 20 |
| Initial total, free, subtraction | 28, 30, 31 | 24, 26, 27 |
| Interrupted total, free, subtraction, difference, clamp | 198, 200, 201, 215, 216 | 194, 196, 197, 211, 212 |
| Completed total, free, subtraction, difference, clamp | 304, 306, 307, 321, 322 | 301, 303, 304, 318, 319 |

## Cutoff history

Two threads hit distinct zero-iteration loop limits in successive
approximate passes. A deadline stops the third pass at its root.
The first pass records thread 0’s loop, a blocked switch to thread 1,
then thread 1’s loop from the root. The next pass permits the switch,
so thread 1 first reaches the same loop after thread 0’s write.
Replacing the earliest witness with the latest changes the expected
empty prefix to `[0]`. A local substitution of `put` confirmed this failure.
The final merge already suppresses duplicates, so this assertion alone
cannot prove bounded retention. The insertion-ordered map keeps one
record per immutable cutoff key and preserves the first witness with
`putIfAbsent`. The three surviving predicate mutations are retired.

## Reconciliation

- Outside the run overloads, trace callback and removed predicate, all
  198 coordinates keep their outcomes.
- The run overloads go from 56 to 59 mutations. The two delegation
  mutations and the map values call add three kills. The 14 heap
  successors bring the kill count from 41 to 58.
- The callback keeps 19 kills and replaces four killed list operations with two killed map
  operations. Index 101 changes from `noneMatch` to `putIfAbsent` despite
  matching coordinates. Removing the predicate also removes three kills
  and three survivors. No retained detection becomes a non-kill.

Local evidence in `interleave-130-evidence` includes the paired XML,
isolated controls and assertion failures for the 14 heap successors,
two delegation mutations, map values, key and insertion. Four additional
iterator probes are absent from scoped PIT and excluded from the counts.
Full affected verification remains with CI.
