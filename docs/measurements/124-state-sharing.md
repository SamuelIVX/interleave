<!-- Group 5 paired verification and equivalence proofs for ownership and canonical state. -->
# State identity and shared ownership

[Spec 124](../specs/archive/06-bytecode-hardening/124-state-sharing.md) covers the first 53 of
103 Group 5 mutants. Both target sources are unchanged since the original
`7a5316b` census. The baseline is merged PR #187 at
`df976a83c1dea539c62f1c7d54fb611e74f5fae0`.

## Paired verification

```sh
python3 -B tools/mutation.py local --classes 'dev.samhb.interleave.bytecode.BytecodeState*,dev.samhb.interleave.bytecode.BytecodeSharing*'
```

| Scoped report | Killed | Survived | Uncovered | Total |
| --- | ---: | ---: | ---: | ---: |
| Merged main | 290 | 46 | 7 | 343 |
| Nine added tests | 340 | 3 | 0 | 343 |

Match class, method, descriptor, mutator, ordered indexes and blocks.
All 290 previous kills held. The added assertions caught 43 survivors
and seven uncovered mutants. The [inventory](mutation-hardening-inventory.csv)
adds 53 original identities and now records 571 kills and 76 equivalents.
The 50 remaining Group 5 mutants are outside this pair of reports.
Full affected verification remains with CI.

Local artifacts in `interleave-124-evidence` include base.xml, candidate.xml,
compiled input hashes, the preflight log and individual failures. Production
and harness class hashes match. Only BytecodeEncodingTest and
BytecodeSharingTest differ among test classes. Before installing the tests,
each passed against the unchanged engine. Each of the 50 detections also
produced an isolated JUnit assertion failure with its exact PIT mutation
loaded first and the existing mutation agent enabled. No timeout or
unexpected exception received credit.

## Distinguishing observations

- **26 state mutations.** Independent readers check slot tags, a UTF-16
  literal containing a zero code unit, signed zero, a NaN payload, fault
  depth and pending cause data. The final frame ends with an index and
  stack count of four bytes each plus two five-byte tagged integers.
  A referenced nested class supplies a second loaded monitor identity.
  The constant field must resolve to the interned string reference.
- **24 sharing mutations.** Isolated root graphs expose dropped references
  through erroneous promotions or work counts. Before publication an
  actor visits an array and one child through one non-null edge. With a
  static alias each owner visits both, doubling visits and edges. Clearing
  the static retains sharing. In the orphan case the actor reaches two
  nodes via one edge. Promotion from the abandoned array visits all three
  objects via two edges, giving five visits, three edges and three promotions.

## Why three mutations survive

These proofs cover supported interpreter states and the current output
stream. All three retain their raw survivor status.

- **BytecodeSharing.refresh, index 23.** Removing the explicit fixture
  insertion leaves the historical shared-object scan. Setup creates the
  fixture with shared set to true. Copies preserve it and only fresh
  allocations can start private. Their identities cannot overwrite the
  fixture at setup sequence zero. Both insertions use the same setup
  owner. Its seen set deduplicates before counting visits or edges.
  Reordering that owner's traversal changes neither reachability nor
  work because promotion starts only after all owners finish. Revisit if
  fixture ownership, root deduplication or promotion order changes.
- **BytecodeSharing.root, index 12.** Replacing the equality check with
  false also queues the null sentinel. Its reserved owner is -3, distinct
  from fixture, class monitors and actor allocations. It has no heap
  entry. The missing-object guard skips it before counting work or
  recording owners. The transient queue and seen set never enter state.
  Revisit if null can resolve to a heap entry or queue operations count
  toward work.
- **BytecodeState.canonicalBytes, index 418.** DataOutputStream writes
  directly to an in-memory ByteArrayOutputStream. The latter inherits
  the empty OutputStream flush operation. No buffered layer, external
  sink or callback exists, so omitting flush preserves bytes and failures.
  Revisit this proof if the stream chain changes.
