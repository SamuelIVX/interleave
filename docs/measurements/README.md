# Measurements & Evidence Ledgers

Immutable per-phase verification, JPF compatibility, and mutation-hardening ledgers (80 files). None are moved or deleted so cross-references and audit history stay intact.

For current summary numbers and `v0.1.0` baselines, see [`../reference/benchmarks.md`](../reference/benchmarks.md).

## Eras

| Era | Files | Focus |
|---|---|---|
| **Source DSL, Trace & Symmetry** | `68-*` through `93-*` | Search/sleep profiling, traversal traces, helpers, nested atomics, thread symmetry, shortest cutoff, resource prefixes, declarative symmetry |
| **Bytecode Profile & JPF** | `94A-*` through `101-*` | Bytecode foundation/concurrency/release, heap, exceptions, core library, CBS, DPOR, atomics, bitstate, and JPF compatibility (`101-jpf-compatibility.md`) |
| **CI-First Calibration & Efficiency** | `102-*`, `103-*` | Calibration pipeline research/audits, oracle measurement scripts (`102-oracle-measurement.gradle`), and loader efficiency series (`103-loader-series.py`) |
| **Bytecode & CLI Hardening** | `104-*` through `136-*` | Input/declaration/field/hierarchy/reference admission, artifact identity, dispatch, verifier, library joins, state sharing, search, evidence, CLI contracts, validation order |
| **Aggregate Ledgers** | `bytecode-mutation-progress.md`, `library-mutation-progress.md`, `mutation-hardening-inventory.csv`, `mutation-profile-transition.json` | Rolling mutation progress trackers, inventory CSV, and profile-transition metadata |

## Helper Scripts

- `94C-compare-mutations.py` — compares mutation reports across bytecode release baselines
- `102-oracle-measurement.gradle` — oracle measurement Gradle helper
- `103-loader-measurement.gradle`, `103-loader-series.py` — loader efficiency measurement harness
