<!-- Group 8 acceptance criteria for snapshot capture, replay and result transport. -->
# Bytecode transport and replay

Complete the 74 cases left after [Spec 129](129-evidence-contracts.md).
Keep production code, serialized formats, operators and test selection unchanged.

- Preserve typed array elements, monitor identities, pending calls, fault
  details and frame slots when capturing and displaying a snapshot.
- Keep valid surrogate pairs intact and escape isolated UTF-16 units.
  Accept the inclusive length, depth and node limits. Reject duplicate
  members and untagged display locals.
- Preserve artifact identity and filter occupancy even without a witness.
  Reject approximate results that lack storage metadata.
- Distinguish cancellation at entry, inside an observer and before an
  actor choice. Reject a preemption that names the running actor and
  verify the source position of an omitted repeat occurrence.

Compare identical mutation coordinates on main and the candidate. Check
each new detection with an isolated assertion and preserve every inherited
kill. Record remaining cases in the [measurements](../../../measurements/131-bytecode-transport.md)
and [inventory](../../../measurements/mutation-hardening-inventory.csv).
