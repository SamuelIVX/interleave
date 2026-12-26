# JPF Differential Comparison Protocol (`D2`)

Expands the original 2-model Spec 101 JPF compatibility experiment to **12 matched Java 17 bytecode models** executed identically by both pinned `javapathfinder/jpf-core` (`6964d9b27065a778b988ebf619e8c66b9a797ec5`, JDK 17 host) and `interleave` (exact store, JDK 26 interpreter).

## Model Matrix (`tools/jpf/comparison/`)

| Model | Concurrency Pattern | Expected `final_values` | Expected `false_checks` | Expected `wait_graphs` |
|---|---|---:|---|---|
| `lost-update` | Plain `value++` race | `[1, 2]` | `Fixture.valid()Z` | `[]` |
| `deadlock` | Instance AB/BA two-lock cycle | `[]` | — | `[[[0,1],[1,0]]]` |
| `guarded-increment` | `synchronized (lock)` increment | `[2]` | — | `[]` |
| `write-write-race` | Plain `value = 1` vs `value = 2` | `[1, 2]` | — | `[]` |
| `message-passing` | Plain `data = 42; ready = 1` / read under SC | `[0, 42]` | — | `[]` |
| `dekker-sc` | Loop-free Dekker litmus under SC | `[0, 1]` | — | `[]` |
| `peterson-sc` | Loop-free Peterson litmus under SC (never `2`) | `[0, 1]` | — | `[]` |
| `reentrant-lock` | Nested `synchronized (lock)` reentrancy | `[2]` | — | `[]` |
| `clinit-lock-deadlock` | Spec 137 `static final Object` AB/BA deadlock | `[]` | — | `[[[0,1],[1,0]]]` |
| `clinit-guarded-counter` | Spec 137 `static final Object LOCK` increment | `[2]` | — | `[]` |
| `array-slot-race` | Shared `int[1]` increment race | `[1, 2]` | `Fixture.valid()Z` | `[]` |
| `volatile-flag` | `volatile int flag` publication under SC | `[0, 7]` | — | `[]` |

## Normalization Contract

- **Shared bytes:** both tools consume the exact same `javac --release 17 -g` `Fixture.class` compiled against `interleave`'s annotations.
- **Exact only:** `interleave` must run with `storeType == EXACT`, zero incomplete traces, and `limitExceeded == false`.
- **SC scope:** all fixtures terminate within `BytecodeLimits.defaults()` and JPF's `search.depth_limit = 2000`. Spin-loop mutual-exclusion tests use loop-free litmus forms so neither tool relies on arbitrary loop bounds.
- **Outcome projection:** `tools/jpf_probe.py` checks `jpf == interleave == expected_observation(name)` using the single `COMPARISONS` table.

## Running

- **Unit tests (no JPF install required):** `python3 -m unittest discover -s tools -p 'test_jpf_probe.py'`
- **Full cross-tool comparison in CI:** manually trigger [`.github/workflows/jpf-compare.yml`](../../.github/workflows/jpf-compare.yml) (`workflow_dispatch`). It checks out pinned `jpf-core`, builds it with JDK 17, builds `interleave` with JDK 26, executes `tools/jpf_probe.py`, and uploads `comparison.json` as an artifact.
- **Local full run:** follow the flags in [`tools/jpf_probe.py`](../../tools/jpf_probe.py) (`--jpf-home`, `--jdk-home`, `--compiler-home`, `--interleave-classpath`, `--output`).
