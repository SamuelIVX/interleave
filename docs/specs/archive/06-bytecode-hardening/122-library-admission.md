<!-- Library admission regression scope and acceptance criteria. -->
# Library ownership and escape analysis

Start group four after [access verification](121-access-verifier.md). Reconcile
all 85 historical BytecodeLibraryAnalysis cases in the shared
[inventory](../../../measurements/mutation-hardening-inventory.csv). Test admission
through BytecodeProgramLoader.load before a search executes.

## Contracts

- Reject a builder when publication can occur through a field, a returned
  alias, a copied element, a handler, a helper or a possible virtual target.
  A cast alone cannot establish private array ownership.
- Permit an actor to write and clone an unpublished local array. Treat
  published sources with possible actor writes differently from read-only
  sources. Track separate allocations, copies and actor contexts.
- Preserve aliases under pending operands, branches, joins and exception
  handlers. Double and long arguments occupy two local slots. Comparisons
  produce a single int even when their inputs are wide.
- Respect private, virtual and special dispatch, including an intermediate
  override and abstract classes that cannot be runtime receivers.

## Verification

Use the same complete library analysis selector on merged main and with the
new test class. Compare every identity, preserve inherited kills and require
an isolated assertion failure for each gain. Keep the public reason for each
rejection and check the offending position for builder and clone diagnostics.
Preserve production, eligible tests, operators, thresholds and timeout policy.
Do not count a stalled analysis as a kill. Document unresolved cases and
their next checks in [the evidence](../../../measurements/122-library-admission.md).
Run the integrated build and strict Javadoc.
