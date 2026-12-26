# Benchmarks & Search Tradeoffs

> **Note:** The table below is a **historical baseline** recorded on 2026-09-29 (before property-aware 13.08 reduction and the bytecode heap/DPOR profiles). Further measurements and a ranked cost report are queued under [F03](../plans/bytecode-follow-ups.md).

## Historical Corpus Results (2026-09-29)

Exact store state counts; CBS runs at `K=2`.

| Program | DFS | Static POR | DPOR | CBS (K=2) | Verdict (exhaustive) | Verdict (CBS) |
|---|---:|---:|---:|---:|---|---|
| `peterson` | 42 | 18 (57%↓) | 38 (10%↓) | 65 | `PASS` | `INCOMPLETE` |
| `broken-peterson` | 46 | 15 (67%↓) | 46 | 76 | `VIOLATION` | `VIOLATION` |
| `broken-peterson-v2` | 46 | 12 (74%↓) | 46 | 68 | `VIOLATION` | `VIOLATION` |
| `deadlock` | 15 | 15 | 15 | 21 | `DEADLOCK` | `DEADLOCK` |
| `double-checked-locking` | 17 | 14 (18%↓) | 17 | 31 | `VIOLATION` | `VIOLATION` |
| `lost-update` | 13 | 9 (31%↓) | 13 | 17 | `VIOLATION` | `VIOLATION` |
| `torn-counter` | 8 | 8 | 8 | 8 | `VIOLATION` | `VIOLATION` |

`peterson` is correct, so exhaustive search reports `PASS` while bounded CBS reports `INCOMPLETE` — a bounded search that runs out of budget cannot prove the pruned region safe.

## Search Mode Tradeoffs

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
