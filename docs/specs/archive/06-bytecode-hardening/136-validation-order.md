<!-- Validation order for instrumented search and iterative benchmark stores. -->
# Preserve validation under mutation testing

Follow [Spec 135](135-cli-runner-boundaries.md) and the
[benchmark identity contract](../02-hardening-and-debt/11-context-bounded/04-benchmark-harness.md).

- The PIT progress agent must let the explorer validate a null budget.
  Assign zero work allowance without dereferencing null. Preserve both
  existing bounds on loop work for every valid budget.
- After a populated search, rejecting null must leave the filter intact.
  With the entry check removed, the later budget access still throws but
  the filter has already been discarded. Verify both paths with the agent
  enabled and disabled.
- Ordinary iterative benchmarks must reject a store seen at any earlier
  bound, including reuse after a different store. Check the exception
  and the specific reason. Leave public store construction unchanged.

The [profile transition](102-ci-first-mutation-verification.md#explicit-harness-profile-transition-validation)
requires a fresh candidate census. Keep it separate from paired acceptance
and calibration. See the [measurements](../../../measurements/136-validation-order.md).

## CLI follow-up

Keep the public process adapter and [CLI contract](104-cli-mutation-visibility.md).
Test symmetry eligibility with the actual benchmark property. Separate
benchmark execution and report selection from parsing so a rejected run,
a missing trace and a property-sensitive witness can be exercised directly.
Preserve the scope of the argument exception handler, caller-owned streams,
validation order, diagnostics and statuses. Run process exit substitutions
in isolated JVMs and retain the ordinary PIT coverage classification.
