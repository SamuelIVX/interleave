<!-- Group 8 record validation for locations and bytecode replay evidence. -->
# Bytecode evidence contracts

Follow [Spec 128](128-runner-evidence.md) with 63 historical cases in
`BytecodeLocation`, `BytecodeEvidence` and its nested records. This
batch tests the constructor contract. Snapshot capture, replay and
result encoding account for the other 74 Group 8 cases.

## Contracts

- Preserve all three method identity components, nonnegative bytecode
  positions, positive compiler lines and valid opcode names. Enforce
  dense actor numbering from zero through at most seven.
- Require a valid artifact digest, a named model and profile, execution
  limits, and a strategy consistent with the selected bound or fallback.
- Require monitor identities, typed raw values, a fault stack and
  observer provenance. Keep setup, observer and actor budgets distinct.
- Reject a preemption cutoff with budget remaining. Only admitted DPOR
  can report a certificate contradiction. Validate replay observations
  alongside the original terminal result.
- Keep ordinary operations valid in schema one while rejecting intrinsic
  events there. Reject unsupported schema and profile combinations.

## Verification

Pair scoped PIT on merged PR #192 and the candidate, preserving existing
kills, eligible tests and operators. Require individual assertion failures
and passing controls for new detections. Keep raw outcomes and proofs
in the [measurements](../../../measurements/129-evidence-contracts.md) and
[shared inventory](../../../measurements/mutation-hardening-inventory.csv).
