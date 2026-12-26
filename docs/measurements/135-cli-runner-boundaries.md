<!-- Exact mutation probes and independent membership enumeration. -->
# CLI and runner evidence

[Spec 135](../specs/archive/06-bytecode-hardening/135-cli-runner-boundaries.md) starts at merged
PR #198 (`39309f3`). Its [validated candidate](https://github.com/SamuelIVX/interleave/actions/runs/50973957980)
recorded 9,762 kills, 152 survivors and 36 uncovered identities. It already
caught the true return in `BytecodeRuntime.lambda$run$2` at index 21 through
`BytecodeReportTest.selectedSearches`. This is an inherited detection.

## Isolated verification before changing the runner

Use the validated candidate class files with the six changed test methods.
For each probe, bind PIT 1.30.0 to the original class, method, descriptor,
operator, instruction index and block. Verify the mutated class and run it
first on an isolated JVM classpath. The six original controls passed.
Sixteen of 18 individual substitutions failed by assertion. The table
lists those 16 by method and instruction index. The full comparison awaits CI.

| Method | Indexes | Observable difference |
| --- | --- | --- |
| Main.run | 1052, 1059, 1063 | Unsafe bound 3 runs, drops the warning or succeeds |
| Main.printUsage | 39, 103 | A section separator disappears |
| BytecodeExplorer.explore | 4 | Null budget clears prior occupancy |
| BytecodeExplorer.visit | 122, 123, 124 | The filter loses distinct search states |
| BytecodeRuntime.line | 59, 63, 67 | A tie selects line 10, an older entry wins or zero leaks through |
| BytecodeRuntime.run | 200, 224, 228 | Exact search carries old results or approximate search loses one finding |
| BytecodeRuntime.lambda$run$0 | 7, true return | The second distinct finding disappears |

## Filter capacity

Use the [copy, left and right enumeration](127-bytecode-search.md) with
64 states and 69 edges. Starting at the root, enumerate the fixture's
actor positions in breadth-first order with the batched scheduler. Left
sleeps after right's first and second writes while copy and left remain at
their initial positions. Those two keys have mask 2. The rest have mask 0.

For each key, prefix the canonical state with byte 2 and append the mask
as a big-endian 32-bit integer. Starting from 1, multiply by 31 and add
each signed byte with signed 32-bit wraparound. Reduce the hash modulo
444 for the single probe. All 64 positions differ. Changing mask 2 to 1
creates collisions at positions 301 and 139. Dropping the mask bits
creates a collision at 300. Actual search visited fewer states after
pruning those prefixes, leaving 55 and 49 occupied bits respectively.
Recheck this capacity if the state codec or fixture changes.

## Runner measurements and retention

In approximate search the final pass runs out of states at the root.
Earlier passes encounter both division by zero and observer fuel exhaustion.
Removing the early equality call (index 6) or always returning false
(index 7) still leaves one copy of each result because the final merge
checks for duplicates again. The runner now keeps the first witness
per outcome in an insertion-ordered map. The selected iteration still
takes precedence. All three mutations in the old early predicate retire,
including the true return detected above. Count none as new kills on
the revised runner.

In `wholeRunReadingsAndDeadline`, the first bound has a day available
and the second begins exactly at the deadline. Assert that work was
done and bound 1 stopped with `MAX_TIME`. The elapsed reading advances
from 9 to 26.75 ms, giving 17 whole milliseconds. Used heap falls from
1,400 − 800 to 900 − 700 bytes, giving a signed delta of −400 bytes.
The fixture needs no sleep, forced collection or host memory threshold.

## Scoped runner verification

Run the following against the combined change.

```sh
python3 -B tools/mutation.py local --classes 'dev.samhb.interleave.bytecode.BytecodeRuntime*'
```

| Runner population | Killed | Survived | Uncovered |
| --- | ---: | ---: | ---: |
| Validated #198 candidate | 292 | 21 | 0 |
| Local combined change | 304 | 4 | 0 |

The populations differ. The [inventory](mutation-hardening-inventory.csv)
preserves the historical coordinates. Of the 17 previously open runner
cases, three line lookups are killed at unchanged coordinates, eleven
have killed successors and three predicates retired. The four survivors
retain the [Spec 127](127-bytecode-search.md) arguments for the two
deadline comparisons and the two intermediate approximation flag changes
(now at run index 539).

The new run overload takes an extra trailing `BytecodeRuntime.Measurements`.
The three observer checks move to 207, 231 and 235. Removing
`putIfAbsent` at 266 also fails the retention assertion. The initial heap
sample, iteration clock, final heap sample and heap subtraction move
to 58, 143, 516 and 518. Total, free, subtraction and return move to
5, 8, 9 and 10 in `Measurements.usedHeap`. Isolated substitutions at
these sites and the three line lookups failed by assertion. The old
pruning and final merge lambdas shift from 2 and 3 to 1 and 2.
The inherited detection at index 21 follows the pruning lambda.

## Remaining limits

Iterative benchmark store lifetime remains open. CLI follow-up still
includes process exits, property forwarding, the incomplete-trace guard
and the execution exception handler. No new equivalence claim is made.
