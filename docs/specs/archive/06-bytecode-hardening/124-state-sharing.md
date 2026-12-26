<!-- Group 5 regression scope for state and sharing. -->
# Canonical state and shared ownership

Follow [Spec 123](123-library-joins.md) with the 53 historical mutants in
BytecodeState and BytecodeSharing. The other 50 Group 5 cases concern
opcode execution, checks, observations and primitive constants.

## Contracts

- Distinguish typed slots, raw floating point bits, array lengths, frame
  boundaries and pending fault data in version 5 canonical bytes. Decode
  the bytes independently. Setup must resolve constant strings and assign
  distinct class monitors to distinct loaded classes.
- Keep actor roots live through returns, exception propagation, frozen
  intrinsic calls and local overwrites. Track visits per owner and count
  non-null edges. Publishing an array promotes its reachable graph
  permanently. Losing a parent must also promote descendants still held
  by an actor before the next observation.

## Verification

Compare paired scoped PIT reports on merged main and the test changes
with all covering tests and operators. Require the same identities, no
lost kills and isolated assertion failures for each claimed detection.
Record remaining survivors and their proofs in the
[measurements](../../../measurements/124-state-sharing.md) and update the
[shared inventory](../../../measurements/mutation-hardening-inventory.csv).
Keep production, harness, resource limits and CI policy unchanged.
