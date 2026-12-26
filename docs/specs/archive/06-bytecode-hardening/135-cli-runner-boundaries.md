<!-- Runner measurement and regression follow-up to the CLI and bytecode search evidence. -->
# CLI and runner boundaries

Follow [Spec 133](133-cli-argument-contracts.md) and
[Spec 127](127-bytecode-search.md) without changing the public API,
test eligibility, mutation operators or timeouts.

- Preserve the section breaks in CLI help. Reject an unsafe bitstate
  preemption bound before printing a report and explain the exact alternative.
- Reject a null budget before clearing the previous search's filter.
- Include the actual sleeping actors in the DPOR membership key.
- Resolve a debug line at the greatest start offset up to the instruction,
  using the last entry for a tie. Line zero supplies no source line.
- An interrupted approximate iterative search must retain prior observer
  errors and limits once each. Exact search reports the selected iteration.
  Check both using state budgets independent of machine speed. Keep the
  first witness per outcome in encounter order across earlier passes.
  Give the selected iteration priority when an outcome recurs.
- Measure elapsed milliseconds across the whole run and deduct elapsed
  time from the deadline at each bound. Report the signed change in
  committed minus free heap bytes. Supply deterministic readings through
  a package-private overload. Public callers continue using JVM readings.

Use [isolated probes](../../../measurements/135-cli-runner-boundaries.md) to
distinguish each detection from unchanged behavior. Confirm aggregate
outcomes with fresh paired CI before updating the measured totals.
