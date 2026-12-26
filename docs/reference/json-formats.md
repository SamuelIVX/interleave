# JSON & Source Model Formats

Reference for defining explicit-state concurrency models in **typed JSON**, **declarative JSON**, or **`.ilv` source syntax**.

> For compiled Java bytecode models, see [examples/bytecode/README.md](../../examples/bytecode/README.md) and the [bytecode contract](../plans/bytecode-contract.md).

---

## Program formats (JSON)

Interleave dispatches JSON files on the `format` field.

### Typed (`format: "typed"`)

Selects a hand-written `SharedState` and `InvariantRegistry` type:

```json
{
  "format": "typed",
  "name": "lost-update",
  "state": { "type": "counter", "counter": 0 },
  "threads": [
    { "id": 0, "steps": [{ "type": "read_counter" }, { "type": "write_counter" }] },
    { "id": 1, "steps": [{ "type": "read_counter" }, { "type": "write_counter" }] }
  ],
  "invariant": { "type": "counter_equals", "expected": 2 },
  "expected_verdict": "VIOLATION"
}
```

#### State types

| Type | Required fields |
|---|---|
| `peterson` | `flags`: `[bool, bool]`, `turn`: `int` |
| `counter` | `counter`: `int` |
| `dcl` | `initialized`: `bool` |
| `deadlock` | `flags`: `[bool, bool]` |
| `pair` | `high`: `int`, `low`: `int` |

#### Step types (19 total)

| `type` | Required params | Compatible state |
|---|---|---|
| `write_flag` | `value`: `bool` | `peterson` |
| `write_turn` | `value`: `int` | `peterson` |
| `busy_wait` | `other`: `int` | `peterson` |
| `read_flag` | `other`: `int` | `peterson` |
| `cs_enter` | — | `peterson` |
| `cs_exit` | — | `peterson` |
| `read_counter` | — | `counter` |
| `write_counter` | — | `counter` |
| `write_high` | `value`: `int` | `pair` |
| `write_low` | `value`: `int` | `pair` |
| `read_snapshot` | — | `pair` |
| `deadlock_write_flag` | `value`: `bool` | `deadlock` |
| `unconditional_wait` | `other`: `int` | `deadlock` |
| `dcl_lock` | — | `dcl` |
| `dcl_unlock` | — | `dcl` |
| `dcl_init` | — | `dcl` |
| `dcl_create_instance` | — | `dcl` |
| `dcl_read_instance` | — | `dcl` |
| `dcl_use_instance` | — | `dcl` |

All step types accept an optional `thread` parameter (defaults to the owning thread's ID; if present, must match). Steps like `busy_wait`, `read_flag`, and `unconditional_wait` require an `other` parameter (valid other thread ID).

#### Invariant types

| `type` | Params | Compatible state |
|---|---|---|
| `mutual_exclusion_peterson` | `thread0_cs_pc`, `thread1_cs_pc` | `peterson` |
| `counter_equals` | `expected` | `counter` |
| `dcl_uninitialized_observed` | (none) | `dcl` |
| `torn_read` | `high_value`, `low_value` | `pair` |

---

### Declarative (`format: "declarative"`)

Threads are lists of `{guard, effects}` over declared `fields`/`locals`, with an optional invariant `{expr}` or `{all: [...]}` and `when: "final" | "always"` (default `"final"`). See [09-json-dsl-core.md](../specs/archive/01-core-engine/09-json-dsl-core.md) and [10-json-dsl-invariants.md](../specs/archive/01-core-engine/10-json-dsl-invariants.md).

```json
{
  "format": "declarative",
  "name": "lost-update-declarative",
  "state": {
    "fields": [{ "name": "counter", "type": "int", "init": 0 }],
    "locals": [{ "name": "r", "type": "int", "init": 0 }]
  },
  "threads": [
    { "id": 0, "steps": [{ "effects": ["local.r = counter"] }, { "effects": ["counter = local.r + 1"] }] },
    { "id": 1, "steps": [{ "effects": ["local.r = counter"] }, { "effects": ["counter = local.r + 1"] }] }
  ],
  "invariant": { "expr": "counter == 2" },
  "expected_verdict": "VIOLATION"
}
```

Curated examples in `examples/programs/`:
- `bounded-buffer-declarative.json` — producer/consumer ring buffer (capacity 3)
- `semaphore-declarative.json` — binary semaphore acquire/release (supports certified symmetry via `--symmetry --store exact`)

### Built-in corpus (`src/main/resources/programs/`)

`peterson`, `broken-peterson`, `broken-peterson-v2`, `deadlock`, `double-checked-locking`, `lost-update`, `lost-update-3t` (declarative 3-thread), `torn-counter`.

---

## Readable `.ilv` Source Models

`.ilv` models support `atomic` blocks (including nested and guarded `atomic when`), `if`, `repeat N`, bounded `while (cond) limit N` (reports `LOOP_LIMIT` cutoff as `INCOMPLETE`), `assert (cond);`, integer/boolean fields, local arrays, and bounded `helper` definitions with optional scalar parameters and final scalar `return`.

**Hard limits:** 1 MiB input · 8 threads · 64 expanded actions per thread · 64 private actions per atomic block · 5,000 expanded expression nodes. No host functions or I/O.

- Examples: [examples/programs/README.md](../../examples/programs/README.md)
- Language contract: [16-concurrent-program-parser/01-language-and-semantics.md](../specs/archive/02-hardening-and-debt/16-concurrent-program-parser/01-language-and-semantics.md)
- Library loader: `new SourceProgramLoader().loadFromFile(path)` in `dev.samhb.interleave.format`
- Symmetry reduction: `--symmetry --store exact|bitstate` (see [Spec 77](../specs/archive/04-symmetry-and-prefixes/77-source-symmetry-strategy-composition.md), [Spec 81](../specs/archive/04-symmetry-and-prefixes/81-aliased-source-symmetry.md), [Spec 84](../specs/archive/04-symmetry-and-prefixes/84-certified-symmetry-backends.md))
- Cutoff simplification & resource prefixes: `--simplify-cutoff`, `--shortest-cutoff N`, `ResourcePrefix` (see [Specs 85–88](../specs/archive/04-symmetry-and-prefixes/85-shortest-cutoff-subsequence.md))
