<!-- Group 7 contracts for runner diagnostics and interrupted searches. -->
# Runner evidence

Follow [Spec 127](127-bytecode-search.md) with the 34 historical
`InterleaveRunner` and visitor cases. Preserve production code, public
results, test selection, resource policy and mutation operators.

## Required behavior

- Include the initial and final flag values in a circular wait and
  preserve the write that caused a property violation.
- With declarative symmetry enabled, show the committed write that
  disabled the remaining thread. A later state limit on another branch
  must preserve an earlier deadlock and its snapshots.
- Keep completed and failing source schedules separate from the prefix
  where the search stopped. Changing a one-write schedule's verdict
  must not cause an additional diagnostic replay.
- Stop approximate iterative deepening at the first concrete deadlock.

## Verification

Compare the same runner mutations on the parent and candidate. Preserve
all parent kills and require an isolated failing assertion for each new
kill. Keep equivalent and unresolved cases visible under their raw PIT
outcomes. Link the [measurements](../../../measurements/128-runner-evidence.md)
to the [inventory](../../../measurements/mutation-hardening-inventory.csv).
