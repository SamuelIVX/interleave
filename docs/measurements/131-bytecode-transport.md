<!-- Paired mutation results for the remaining Group 8 cases. -->
# Bytecode transport and replay

[Spec 131](../specs/archive/06-bytecode-hardening/131-bytecode-transport.md) covers 74 historical
cases on main at `7343134`. The comparison uses the same selector on both
revisions. The pair predates the merge of #194, which changed the runner
outside these seven targets. The integrated build includes #194.
Complete affected verification remains with CI.

```sh
python3 -B tools/mutation.py local --classes 'dev.samhb.interleave.BytecodeTraceJson*,dev.samhb.interleave.ResultJson*,dev.samhb.interleave.TestResult*,dev.samhb.interleave.TraceRecord*,dev.samhb.interleave.bytecode.BytecodeReplay,dev.samhb.interleave.bytecode.BytecodeSnapshots,dev.samhb.interleave.search.TraceReplayer*'
```

| Revision | Killed | Survived | Uncovered | Total |
| --- | ---: | ---: | ---: | ---: |
| Main | 1,019 | 65 | 9 | 1,093 |
| Candidate | 1,088 | 3 | 2 | 1,093 |

We matched class, method, descriptor, operator, ordered indexes and blocks.
The production and mutation harness classes have identical hashes.
All inherited kills remain. For each of the 69 new detections, the regression passed on
unchanged code and failed by assertion in a separate mutant JVM.
The local `interleave-131-evidence` directory holds both XML reports,
compiled input manifests and `verified.json` with the individual hashes.
The [inventory](mutation-hardening-inventory.csv) preserves raw statuses.

## Reconciling the 74 historical cases

Of the original 74, 69 are killed and five are equivalent. One of those
69 was already killed on main by `BytecodeBitstateReleaseTest` (the
store type in `TestResult.toJson`, index 30). That leaves 68 new historical
detections. The remaining new kill is outside that list. In
`BytecodeTraceJson.value` at line 79, index 104, the mutant subtracts
one from the depth. The nested array test rejects depth 65 before
checking the program kind. This accounts for all 69 new kills without
double-counting the existing detection.

## What the tests distinguish in the original list

- **31 snapshot mutations.** Array length and elements, class monitor
  identity, pending calls, fault information, return values and explicit
  null frame slots must survive projection. Typed locals retain their tags
  and raw values in the display.
- **29 transport mutations.** Tests exercise the 16 Mi UTF-16 unit limit,
  depth 64 and one million nodes. The latter two use a wrong program kind
  so the first rejection distinguishes the inclusive boundary from overflow.
  The text test starts with a surrogate pair. In an isolated full-record
  experiment, decrementing the index repeated the pair until heap exhaustion.
  At offset zero the mutation instead reads index −1 immediately and fails
  the assertion. Only the assertion counts. Result tests also check identity
  without storage and storage without witnesses.
- **Nine replay mutations.** Cancellation takes precedence over invalid
  choices after entry. An observer interruption remains cancellation.
  An omitted actor must actually require a switch. In the source model,
  schedule 0,1 spends one preemption. Switching back would exceed K=1 and
  must identify the second occurrence of thread 0’s repeated action.

## Five equivalent cases under supported inputs

PIT reports the array comparison and replay alignment rejection as uncovered.
The builder capacity, empty states and source evidence cases survive.

- `BytecodeTraceJson.same` (110) accepts unequal array lengths under
  mutation. The reader copies every thread, outcome and state once.
  Evidence lists preserve order and multiplicity through construction and
  serialization. Objects retain their keyed shapes or fail comparison,
  and display leaves must be strings. No corresponding pair of arrays can
  have different lengths at this check.
- `ResultJson.bytecodeText` (17) starts a builder at zero capacity. The
  loop checks the input length independently. Growth may allocate more
  memory but cannot change the text when allocation succeeds.
- `TraceRecord` (38) passes null instead of an empty state list. The
  final constructor normalizes both to an immutable empty list.
- `BytecodeReplay.replay` (25) checks for source evidence after requiring
  bytecode evidence. Construction forbids both together, and the JSON
  reader always supplies null source evidence.
- `BytecodeReplay.replay` (28) rejects misaligned lists. Construction
  aligns choices, outcomes and transitions and requires one extra state.
  Bytecode evidence requires one more snapshot than transitions. Immutable
  copies preserve alignment.

The replay arguments cover constructed records, strict JSON imports and
normal Java serialization round trips. They make no claim about altered
object streams that bypass constructor invariants.
