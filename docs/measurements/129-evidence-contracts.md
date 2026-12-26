<!-- Paired PIT results for the record validation portion of Group 8. -->
# Bytecode evidence contracts

[Spec 129](../specs/archive/06-bytecode-hardening/129-evidence-contracts.md) covers the 63
location and evidence record cases from the original `7a5316b` census.
The two production sources are unchanged on merged PR #192 at `6e1e9ee`.

## Scoped PIT

```sh
python3 -B tools/mutation.py local --classes 'dev.samhb.interleave.core.BytecodeEvidence*,dev.samhb.interleave.bytecode.BytecodeLocation'
```

| Revision | Killed | Survived | Uncovered | Total |
| --- | ---: | ---: | ---: | ---: |
| Merged main | 296 | 57 | 6 | 359 |
| Candidate | 356 | 3 | 0 | 359 |

Matching class, method, descriptor, mutator, ordered indexes and blocks
preserved all 296 parent kills. The 13 tests caught 54 survivors and
six uncovered cases. Production and harness class hashes matched.
Only the new test class changed among compiled tests.

The [inventory](mutation-hardening-inventory.csv) retains the original
statuses alongside these results. Local `interleave-129-evidence`
artifacts include the paired XML reports, class manifests and
`verified.json` with individual mutation hashes. Each new detection
failed by assertion in its own JVM after its unchanged control passed.
Full affected verification remains with CI.

## Distinguishing cases

The full actor fixture uses IDs zero through seven. A gap or repeated ID fails the positional check. The last actor
can also appear in an operation sequence, a fault or either side of a
monitor wait. The tests supply missing record components along with an
invalid sibling field where validation order distinguishes a missing
reference from a malformed value.

The largest accepted work demand is 9,007,199,254,740,991, one below
2 to the power of 53. Its successor fails. A cutoff can name an observer
(-4), setup (-1) or an actor (0 through 7). A context-bound cutoff
must exhaust its allowance. A DPOR analysis abort requires both requested
and effective strategies to be DPOR. A fallback to DFS fails that test
even when the requested strategy is correct.

## Equivalent under the public record contracts

The three surviving operations remain in the raw results. Indexes refer
to PIT instruction indexes on the paired revision.

- `BytecodeLocation` constructor, index 8. Without the explicit owner
  check, null name or descriptor still causes a null rejection. Otherwise
  owner is the first component dereferenced by the empty-string guard.
  A missing owner therefore still throws NullPointerException before
  any empty-component or position error.
- `BytecodeEvidence` constructor, index 24. An invalid version fails first.
  Every supported version reads the identity profile before using the
  transition or snapshot lists. With a missing identity, either the
  terminal null check or that profile read throws NullPointerException.
- `BytecodeEvidence.Identity` constructor, index 30. Removing the size
  call from the upper-bound check cannot admit a ninth actor. Every
  element of the copied list must have an ID equal to its position,
  and the Actor constructor rejects ID eight. Empty lists still fail.

These checks have no caller-visible mutation before rejection. The
equivalence concerns accepted values and exception categories. A JVM
can supply different detail text for an implicit null dereference, and
an oversized list can reach a different validation message. The public
records do not specify that wording. Revisit these cases if validation order,
profile access, actor construction or the diagnostic contract changes.
