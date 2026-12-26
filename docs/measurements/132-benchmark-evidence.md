<!-- Mutation evidence and historical operation mapping for reports and benchmarks. -->
# Benchmark and report evidence

[Spec 132](../specs/archive/06-bytecode-hardening/132-benchmark-evidence.md) covers the 83
historical cases in the four report targets. Both scoped runs use the
same operators, covering-test policy and parent tree from #195 at `3e123de`.
The candidate counts and indexes refer to `a5fff98`, before the review
patch moved the ending clock read ahead of the final heap sample and
clamped negative elapsed time to zero.

```sh
python3 -B tools/mutation.py local --classes 'dev.samhb.interleave.report.BenchmarkHarness*,dev.samhb.interleave.report.BenchmarkResult*,dev.samhb.interleave.report.ReportWriter*,dev.samhb.interleave.report.SoundnessAttestation*'
```

| Revision | Killed | Survived | Uncovered | Total |
| --- | ---: | ---: | ---: | ---: |
| Parent | 865 | 73 | 9 | 947 |
| Candidate | 933 | 13 | 1 | 947 |

The [inventory](mutation-hardening-inventory.csv) records 57 historical
kills, 12 moved operations, 13 equivalents and one unresolved case.
The source symmetry snapshot case was already killed on the parent.
The 56 new detections at unchanged coordinates include 48 survivors and
eight uncovered operations. The other 12 gains are killed successors.
They receive no historical kill credit.

Of 902 matching class, method, descriptor, operator, index and block
coordinates, no inherited kill became a non-kill. The remaining 45
operations on each side involve constructors and `runExplorer`. All 33
previously killed operations there retain killed counterparts with the
same operators, descriptions and multiplicities. The runtime lookup
moves to construction alongside the existing validation logic.
The other 12 operations map as shown below.

The local `interleave-132-evidence` directory holds both XML reports,
input manifests and `verified.json` with 69 individual mutant hashes.
Every listed mutant failed by assertion after its control passed in an
isolated JVM. The PIT harness was unchanged. Full affected verification
remains with CI.

## Witnesses

- A single looping actor exhausts exact context-bounded search at K=0
  and forces DPOR to fall back to DFS. The report must name both strategies,
  explain the fallback and include the actual run. An unrelated legacy
  expectation with the same model name must not affect soundness.
- A bytecode result with 32 occupied positions out of 128 has density
  0.25. Of 16,384 ordered probe pairs, 1,024 hit occupied positions
  twice, giving 0.0625. A witness-free approximate row can be sound.
  A witness-free exact row fails attestation, even after interruption.
- Replacing the root snapshot with the final snapshot must fail replay
  at boundary zero in both failure buckets. An unnamed error or an
  attestation that silently drops the witness is insufficient.
- The source loop reaches its limit before the first write. The row
  remains incomplete with its initial state. Without source identity
  or symmetry the ordinary exact verdict check still applies.
  Two symmetric increments violate the final assertion at x=2.
  A circular wait ends approximate iterative deepening at K=1.

## Measuring non-bytecode exploration

The public harness binds the JVM clock and runtime callbacks once, with
fresh sampling for each search. The package-private constructor accepts
controlled readings. The exact and approximate searches respectively
take 7 and 13 milliseconds on the scripted clock. Used heap rises from
300 to 650 bytes and from 600 to 800 bytes. A separate drop from 600
to 200 reports zero. The four row accessors keep their original mutation
coordinates.

The following indexes are in `BenchmarkHarness.runExplorer`. Each
successor keeps the method descriptor and operator. The inventory also
records each block. Method references supply the same runtime operations.

| Operation | Parent indexes | Candidate indexes |
| --- | --- | --- |
| Collection request | 8 | 6 |
| Initial total, free, subtraction | 12, 14, 15 | 12, 16, 17 |
| Starting clock | 19 | 24 |
| Final total, free, subtraction | 30, 32, 33 | 37, 41, 42 |
| Ending clock and elapsed time | 37, 39 | 49, 51 |
| Heap difference and clamp | 46, 47 | 58, 59 |

## Retained cases

Line references use the parent source. The fallback at line 405 is
uncovered. The other 13 cases survive, including the unresolved store check.

- `BenchmarkHarness.createResult` (398, 405) and the delegating
  `BenchmarkResult` constructor (174) pass null for empty state lists
  under mutation. The full constructor normalizes null to the same
  immutable empty list. A successful snapshot capture replaces the
  preliminary empty value regardless.
- `BenchmarkResult` (241) attempts the first incomplete trace even when
  the list is empty. The list throws before replay can start. The local
  catch produces the same empty snapshot list without invoking the model.
- `ReportWriter` (252) changes the spelling of 0.001, preserving its JSON
  number. Lines 113, 150, 153 and 161 change whitespace outside JSON
  values. Lines 62, 65, 67 and 72 change optional Markdown blank lines.
  Each table already ends on a line boundary and an empty summary
  contributes no content. These arguments follow the value and content
  contracts in [Spec 44](../specs/archive/03-source-dsl-and-contracts/44-report-json-contracts.md),
  [Spec 45](../specs/archive/03-source-dsl-and-contracts/45-report-markdown-contracts.md) and
  [Spec 78](../specs/archive/04-symmetry-and-prefixes/78-report-string-escaping.md).
- **Unresolved** — `runCbsIterative` (344) reverses which search mode
  checks store reuse. The harness supplies fresh stores, so the observed
  verdict remains unchanged. The identity set retains stores from earlier
  bounds in a different mode under mutation. Public results cannot establish
  equivalent retention. Revisit with a deterministic store lifetime check.
