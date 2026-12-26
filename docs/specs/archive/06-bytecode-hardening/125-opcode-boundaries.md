<!-- Group 5 opcode scheduling, execution and observer regressions. -->
# Opcode boundaries and observer work

Follow [Spec 124](124-state-sharing.md) with the remaining 50 Group 5
mutants in OpcodeExecutor, BytecodeChecks, BytecodeObservations and
BytecodePrimitives. Preserve the interpreter, accepted inputs, mutation
operators, covering tests and resource policy.

## Execution contracts

- Keep the scheduler's observable instruction sequence intact. A wide
  store can overwrite a reference in its second local. Discarding one
  wide operand leaves the slot beneath it untouched. Distinguish nulls
  from live references. Check object creation, dynamic concatenation,
  array allocation and individual element accesses.
- Stop sibling probes when a cutoff commits. Report the actual remaining
  allocation allowance at rejection.
- Initialize instance fields on allocation. Complete initialization only
  after the outer constructor returns. Report reference changes during throwable
  construction and atomic stores. Repeating a store of the same identity
  must leave the change flag clear.
- Deliver only the exception on handler entry and retain the first
  throwing location and frames across a rethrow.
- Count completed observer instructions even on interruption. Include
  both ALWAYS and FINAL checks when actors complete normally.

## Verification

Use the existing single-step seam for isolated instructions and loaded
fixtures for multi-step behavior. Compare exact identities across paired
scoped PIT runs on merged main and the test changes. Require an isolated
assertion failure for each new kill and preserve all inherited kills.
Record proofs and raw outcomes in the [measurements](../../../measurements/125-opcode-boundaries.md)
and [inventory](../../../measurements/mutation-hardening-inventory.csv).
