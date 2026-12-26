# Benchmarks, Coverage & Search Tradeoffs

Measured baselines for **Interleave `v0.1.0` (`7d6c16a`)** alongside the historical 2026-09-29 corpus table.

> **Environment (2026-12-25 measurements):** macOS 27.3.1 (arm64), OpenJDK 26.0.2.1, `./gradlew --max-workers=1 -PpitestThreads=1 --no-daemon`. Single-run wall times are indicative only (not multi-fork medians).

## 1. Current Corpus Baseline (2026-12-25, exact store)

After the exhaustive invariant guard, unannotated invariants remain exhaustive under `STATIC_POR` and `DPOR`, while `peterson` (no invariant) still reduces `42 → 18` (**57%↓**). CBS runs at `K=2`.

| Program | DFS | Static POR | DPOR | CBS (K=2) | Verdict (exhaustive) | Verdict (CBS) |
|---|---:|---:|---:|---:|---|---|
| `peterson` | 42 | 18 (57%↓) | 42 | 65 | `PASS` | `INCOMPLETE` |
| `broken-peterson` | 46 | 46 | 46 | 76 | `VIOLATION` | `VIOLATION` |
| `broken-peterson-v2` | 46 | 46 | 46 | 68 | `VIOLATION` | `VIOLATION` |
| `deadlock` | 15 | 15 | 15 | 21 | `DEADLOCK` | `DEADLOCK` |
| `double-checked-locking` | 17 | 17 | 17 | 31 | `VIOLATION` | `VIOLATION` |
| `lost-update` | 13 | 13 | 13 | 17 | `VIOLATION` | `VIOLATION` |
| `lost-update-3t` | 84 | 84 | 84 | 139 | `VIOLATION` | `VIOLATION` |
| `torn-counter` | 8 | 8 | 8 | 8 | `VIOLATION` | `VIOLATION` |

`soundness: true` across all 32 exact runs.

## 2. Bytecode Examples Baseline (2026-12-25, DFS / exact)

Compiled with `javac --release 17 -g` against `interleave-0.1.0.jar`.

| Model | States | Wall (ms, single run) | Verdict |
|---|---:|---:|---|
| `examples.bytecode.LostUpdate` | 60 | 33 | `VIOLATION` |
| `examples.bytecode.TwoLockDeadlock` | 116 | 44 | `VIOLATION` (`DEADLOCK` outcome) |
| `examples.bytecode.WidePrimitives` | 14 | 21 | `PASS` |
| `examples.bytecode.HeapPublication` | 14 | 22 | `PASS` |
| `examples.bytecode.ResourceCleanup` | 82 | 62 | `PASS` |
| `examples.bytecode.CoreLibrary` | 21 | 54 | `PASS` |
| `examples.bytecode.AtomicCounter` | 264 | 73 | `PASS` |

`soundness: true` across all 7 models. Further cost analysis and multi-actor scaling work remain queued under [F03](../plans/bytecode-follow-ups.md).

## 3. JaCoCo Informational Coverage Baseline (2026-12-25)

Generated via `./gradlew --max-workers=1 -PpitestThreads=1 --no-daemon test jacocoTestReport` (using the `jacoco` plugin configuration added on top of `v0.1.0` / `7d6c16a` in this PR). JaCoCo is **informational only** — PIT remains the enforced mutation gate.

| Scope | Covered / Total | Coverage |
|---|---:|---:|
| Instructions | 63,477 / 66,732 | **95.1%** |
| Branches | 7,877 / 8,791 | **89.6%** |
| Lines | 11,459 / 11,903 | **96.3%** |
| Methods | 1,659 / 1,734 | **95.7%** |
| Classes | 310 / 315 | **98.4%** |

Notable package line / branch coverage:
- `search`: **100.0%** / 96.2% · `cb`: **100.0%** / 98.6% · `report`: **99.6%** / 95.6%
- `bytecode`: **99.1%** / 94.9% · `state`: **99.1%** / 98.4% · `cli`: **99.0%** / 96.6%
- `format/dsl`: **93.9%** / 86.1% · `core`: **93.9%** / 75.7% · `bugs` (legacy Java classes): **76.3%** / 38.6%

## 4. Historical Corpus Results (2026-09-29)

Predates the exhaustive invariant guard and property-aware 13.08 path; kept for historical provenance.

| Program | DFS | Static POR | DPOR | CBS (K=2) | Verdict (exhaustive) | Verdict (CBS) |
|---|---:|---:|---:|---:|---|---|
| `peterson` | 42 | 18 (57%↓) | 38 (10%↓) | 65 | `PASS` | `INCOMPLETE` |
| `broken-peterson` | 46 | 15 (67%↓) | 46 | 76 | `VIOLATION` | `VIOLATION` |
| `broken-peterson-v2` | 46 | 12 (74%↓) | 46 | 68 | `VIOLATION` | `VIOLATION` |
| `deadlock` | 15 | 15 | 15 | 21 | `DEADLOCK` | `DEADLOCK` |
| `double-checked-locking` | 17 | 14 (18%↓) | 17 | 31 | `VIOLATION` | `VIOLATION` |
| `lost-update` | 13 | 9 (31%↓) | 13 | 17 | `VIOLATION` | `VIOLATION` |
| `torn-counter` | 8 | 8 | 8 | 8 | `VIOLATION` | `VIOLATION` |

## 5. Search Mode Tradeoffs

### Bitstate (`--store bitstate`)

- Bloom-filter visited set: **O(m)** bits vs **O(n)** exact state keys.
- False positives can suppress unseen states; false negatives cannot occur.
- **Verdicts:** source models, checked symmetry, and CBS bitstate runs emit `APPROXIMATE_PASS`. Legacy built-in bitstate `DFS`, `STATIC_POR`, and `DPOR` runs (without symmetry) retain `PASS` by design, but are still approximate and **not** exhaustive proofs.
- Reports include bit density and estimated false-positive rate.
- Defaults: `--bitstate-size 1000003 --bitstate-k 4`.

### Context-Bounded Search (`--strategy CONTEXT_BOUNDED --max-preemptions K`)

- Counts only **preemptive** context switches away from a still-enabled thread (forced switches after block/exit are free).
- Deduplicates states by `(config, lastThreadId)` with minimum cost, so CBS can visit *more* configurations than plain DFS at `K=2`.
- CLI enforces `--store exact` when `K > 2` (or with `--iterative-deepening` above `K=2`).

### Bytecode Profile Measurements

See individual measurement ledgers under [`docs/measurements/`](../measurements/):
- [94B — reference vs batched execution](../measurements/94B-bytecode-concurrency.md)
- [95 — heap & sharedness costs](../measurements/95-bytecode-heap.md)
- [99 — restricted DPOR admission & preservation](../measurements/99-bytecode-dpor.md)
- [101 — bitstate & pinned JPF compatibility](../measurements/101-jpf-compatibility.md)
- [103 — loader efficiency](../measurements/103-loader-efficiency.md)
