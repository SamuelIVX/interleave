<!-- Group 9 contracts for reporting, replay and benchmark metrics. -->
# Benchmark and report evidence

Address the 83 historical Group 9 cases after [Spec 131](131-bytecode-transport.md).
Keep the public benchmark API, serialized schemas and mutation policy unchanged.

- On exact DFS, include the benchmark name and both verdicts in a mismatch.
  Preserve the source cutoff exception to the expectation check. Capture
  source snapshots under symmetry. Stop increasing the context bound on
  a real deadlock even for approximate storage.
- For non-bytecode benchmarks, request collection before each search’s
  initial heap reading and time only the explorer. Report zero for negative
  elapsed time or negative heap growth.
  Exercise both stores without requiring a minimum runtime or allocation.
- Reject empty bytecode selections. Report the bound actually reached,
  precision, filter statistics and fallback provenance. Copy the bytecode
  runner’s elapsed time and signed heap delta unchanged, including negative
  deltas when the JVM reclaims memory.
  Preserve JSON values and Markdown content under the existing
  [JSON](../03-source-dsl-and-contracts/44-report-json-contracts.md) and [Markdown](../03-source-dsl-and-contracts/45-report-markdown-contracts.md) contracts.
- Keep legacy expectations separate from bytecode models with the same
  name. Replay both violation and deadlock witnesses. Exact bytecode
  results require evidence even when a limit interrupted the run.

Compare all four report targets with the same operators and eligible tests.
Keep moved measurement operations separate from historical kills in the
[inventory](../../../measurements/mutation-hardening-inventory.csv).
Record [paired results](../../../measurements/132-benchmark-evidence.md) and
isolated assertions, including any remaining limitations.
