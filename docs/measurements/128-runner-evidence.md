<!-- Paired runner measurements and dispositions for the remaining Group 7 cases. -->
# Runner evidence

[Spec 128](../specs/archive/06-bytecode-hardening/128-runner-evidence.md) covers the remaining
34 historical Group 7 identities. The comparison starts from PR #191
at `ec91409be6a75354c760078898932d8b550b1232`. The runner source is
unchanged since the original `7a5316b` census.

## Scoped PIT

```sh
python3 -B tools/mutation.py local --classes 'dev.samhb.interleave.InterleaveRunner*'
```

| Revision | Killed | Survived | Uncovered | Total |
| --- | ---: | ---: | ---: | ---: |
| Parent | 249 | 29 | 5 | 283 |
| Candidate | 263 | 19 | 1 | 283 |

Both runs used identical production and harness classes. Matching
class, method, descriptor, mutator, ordered indexes and blocks preserved
all 249 parent kills. Six new tests and an extended test caught ten
survivors and four uncovered mutations. Each detection also failed by
assertion in an isolated mutant JVM after its unchanged control passed.
The local `interleave-128-evidence` directory contains both XML reports,
input manifests and `verified.json` with the individual mutant hashes.

The [inventory](mutation-hardening-inventory.csv) records 14 killed,
three equivalent and 17 unresolved cases for this batch. Combined with
Spec 127, Group 7 has 96 killed, 37 equivalent and 39 unresolved cases.
Full affected verification remains with CI.

## Witnesses

The circular wait starts with two clear flags. Both threads must publish
intent for the two waits to block each other, giving three snapshots
including the initial state. In the symmetric model, either thread sets x
to one and disables the other's guard. In the interrupted model, DFS visits
enabled threads in index order, starting with thread zero. The first branch
deadlocks after thread zero writes one. The third visit reaches the other
branch and stops the run. The earlier trace still ends with x equal to one.

The source comparison counts transitions during both exploration and
diagnostic replay on three one-write schedules. It checks for extra work
specific to a verdict, allowing replay common to all three. Completion, a
final violation and a disabled next step all commit the same write. They
must have equal transition counts and show x moving from zero to one. The
interruption fixture checks the two-field history on the earlier completed
or failing branch independently of the active prefix. In the approximate
deepening fixture, a false guard blocks the only thread at the root. Each
bound requests a fresh store. A single store creation shows that the search
stopped after the first bound.

## Equivalent cases

Line references use the paired parent revision of `InterleaveRunner.java`.

- In `run` (192) all four strategy constants have explicit cases. A null
  selector fails before dispatch. The default string conversion cannot
  execute with the supported enum.
- In the anonymous visitor constructor (234) the compiler checks the
  enclosing runner. Only an instance method constructs the visitor and
  supplies its own non-null receiver. Removing the check leaves the
  reference stored in the visitor unchanged.
- In `onStateVisited` (267) string conversion of the non-null, immutable
  duration contributes only to the internal exception message. The
  visitor records MAX_TIME first. Explorers pass the stop back to the
  runner, which returns the recorded reason and available prefix without
  exposing the message. Deadline conversion and arithmetic still occur.

## Unresolved cases

Fourteen mutations in `run` (153–154, 196–198, 212–214) change a GC
request, heap samples or delta calculations. Independent JVMs produced
different deltas, including zero. Zero is valid after clamping. A fixed
threshold would depend on host allocation and collection. These cases
need controlled sampling before a test can distinguish them reliably.

Three mutations in `onTraceCreated` (296) allow duplicate cutoff entries
in the private history. In an isolated probe two source loops each hit
their zero iteration limit in successive approximate passes. The clock
reached its deadline at the third pass. All three mutations still yielded
two public cutoff records because the final merge checks the growing
result again. The extra retained entries can consume memory. A follow-up
must distinguish retention without relying on private list layout.
