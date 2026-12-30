# interleave

An explicit-state concurrency model checker written in Java. It systematically explores thread interleavings under a **bounded, sequentially consistent (SC)** execution model, checks invariants, and emits deterministic, replayable counterexample traces.

Built toward an **eventual real-Java checker** — target bytecode is parsed via metadata-only JDK 26 Class-File API and strictly interpreted with owned state and resource bounds. **No target code is ever executed on the host JVM.**

---

## Support Matrix

| Capability | Built-in / JSON | `.ilv` Source | Compiled Java Bytecode |
|---|---|---|---|
| **Exact DFS & hashing** | Yes | Yes | Yes |
| **Context-bounded search (CBS)** | Yes | Yes | Yes (with `--iterative-deepening`) |
| **Static POR** | Yes (opt-in observations) | Yes | Yes (`Strategy.STATIC_POR`, schema v6, conservative DFS fallback) |
| **DPOR** | Yes | Yes | Restricted (forward `int`/`boolean`, static fields, and `final` scalar `AtomicInteger`/`AtomicBoolean`; conservative DFS fallback otherwise) |
| **Thread symmetry reduction** | Certified declarative JSON | Yes (exact & bitstate) | Eligibility analysis only (`BytecodeSymmetry`) |
| **Bitstate (approximate)** | Yes (`PASS` on legacy DFS/POR/DPOR; `APPROXIMATE_PASS` on CBS/declarative symmetry) | Yes (`APPROXIMATE_PASS`) | Yes (`APPROXIMATE_PASS`, one run-owned filter) |
| **Trace replay & viewer** | Step-outcome replay (does not verify terminal verdict or disabled choices) | Source replay & viewer | Strict artifact-bound replay (SC5/SC6/SC7, schema v1–v6) |
| **Key limits today** | 5 typed state types / sandboxed DSL | 8 threads, 64 actions/thread, bounded `while` | Bounded `≤8` total actors (static + dynamic `Thread(Runnable)`), straight-line `<clinit>`, `assert`/`enum`/`record`/`typeSwitch`/lambdas, bounded `ArrayList`/`HashMap`/`ArrayDeque`, `wait`/`notify`/`notifyAll`, SC atomics (`get`/`set`/`compareAndSet`/`getAndSet` + `AtomicInteger` RMW helpers), `javac` 17–26 only; **no weak memory (JMM)**, no timed `wait`/`join`/`sleep`/`interrupt`, no arbitrary host execution/reflection/I/O |

See [docs/plans/bytecode-contract.md](docs/plans/bytecode-contract.md) for the full released bytecode profile and exclusions.

---

## Prerequisites

- **JDK 26** (CI runs Temurin 26; compiled bytecode inputs support Java 17–26 class files)
- **Gradle 9.7.1** (wrapper included)
- **Platforms:** Linux and macOS are CI-verified (Windows is not currently tested in CI)

> **Local parallelism note:** Pass `--max-workers=1 -PpitestThreads=1` on local machines to avoid spawning parallel PIT minions (CI omits these flags).

---

## Quick Start

### 1. Build & run a built-in model

```bash
./gradlew --max-workers=1 -PpitestThreads=1 build
./gradlew --max-workers=1 -PpitestThreads=1 run --args="lost-update --strategy DFS --store exact"
```

Built-in corpus: `peterson`, `broken-peterson`, `broken-peterson-v2`, `deadlock`, `double-checked-locking`, `lost-update`, `lost-update-3t`, `torn-counter`.

### 2. Run a readable `.ilv` source model

```bash
./gradlew --max-workers=1 -PpitestThreads=1 run --args="--source examples/programs/atomic-increment.ilv --json"
```

### 3. Check compiled Java bytecode

```bash
javac --release 17 -g -cp build/libs/interleave-0.2.0.jar -d build/bytecode-examples examples/bytecode/LostUpdate.java examples/bytecode/TwoLockDeadlock.java
./gradlew --max-workers=1 -PpitestThreads=1 run --args="--bytecode examples.bytecode.LostUpdate --class-path build/bytecode-examples --strategy DFS --store exact --json"
./gradlew --max-workers=1 -PpitestThreads=1 run --args="--bytecode examples.bytecode.TwoLockDeadlock --class-path build/bytecode-examples --strategy DFS --store exact"
```

These quickstarts are smoke-tested in CI by [`scripts/smoke.sh`](scripts/smoke.sh) (which builds with `jar`, resolves the application JAR dynamically excluding `mutation-harness`, and parses each JSON report's verdict and `soundness: true`). Release archives also ship a runnable distribution (`distZip` → `bin/interleave --bytecode ...`, requiring JDK 26). More bytecode walkthroughs live in [examples/bytecode/README.md](examples/bytecode/README.md).

---

## Key CLI Flags

| Flag | Description |
|---|---|
| `--json` | Emit JSON instead of Markdown |
| `--store exact\|bitstate` | Exact hashing vs Bloom-filter approximate membership |
| `--strategy DFS\|STATIC_POR\|DPOR\|CONTEXT_BOUNDED` | Exploration strategy (defaults: all for corpus/source; `DFS` for bytecode) |
| `--max-preemptions N` | Preemption bound for `CONTEXT_BOUNDED` (optional `--iterative-deepening`) |
| `--bitstate-size N`, `--bitstate-k N` | Bloom-filter size (default `1000003`) and probe count (default `4`) |
| `--all` | Run the full built-in corpus |
| `--file <path>` | Load a typed or declarative JSON model |
| `--source <path>` | Load a bounded `.ilv` source model |
| `--bytecode <fqcn> --class-path <dir>` | Check a compiled Java fixture from an immutable class directory |
| `--symmetry` | Checked orbit reduction for `.ilv` or certified declarative JSON (explicit `--store` required) |
| `--simplify-cutoff` / `--shortest-cutoff N` | Minimize an `INCOMPLETE` source cutoff witness (requires `--json --store exact --strategy`) |

---

## Library API

```java
// Compiled bytecode model
var program = BytecodeProgramLoader.load(Path.of("build/bytecode-examples"), "examples.bytecode.LostUpdate");
TestResult result = InterleaveRunner.builder()
    .strategy(Strategy.DFS)
    .maxStates(10_000)
    .maxTime(Duration.ofSeconds(30))
    .build()
    .runBytecode(program);

if (result.hasViolation()) {
    TraceRecord trace = result.failingTraces().getFirst();
    new TraceReplayer().replayBytecode(program, TraceRecord.fromJson(trace.toJson()));
}
```

Use JSON for portable artifacts — native Java object streams (`Serializable`) are build-specific. `TraceRecord.fromJson()` imports **bytecode** trace records only (not source traces); `TestResult` exposes `toJson()` for export but has no matching `fromJson()`.

---

## Testing & Verification

```bash
./gradlew --max-workers=1 -PpitestThreads=1 check        # spotlessCheck + tests + Python tool checks
./gradlew --max-workers=1 -PpitestThreads=1 javadoc      # strict Javadoc (all doclint, warnings as errors)
./gradlew --max-workers=1 -PpitestThreads=1 pitest       # full default mutation scope + ratchet
./scripts/smoke.sh                                        # quickstart smoke test
```

Code formatting is enforced by **Spotless** (`palantir-java-format`, 120-char line width). See [`AGENTS.md`](AGENTS.md) for local mutation commands and [`.github/workflows/`](.github/workflows/) for CI gates.

---

## Documentation & Roadmap

- **Navigation index:** [docs/README.md](docs/README.md)
- **JSON & `.ilv` format reference:** [docs/reference/json-formats.md](docs/reference/json-formats.md)
- **Historical benchmarks & tradeoffs:** [docs/reference/benchmarks.md](docs/reference/benchmarks.md)
- **Domain vocabulary:** [CONTEXT.md](CONTEXT.md)
- **Specs & measurement ledgers:** [docs/specs](docs/specs/README.md) ([active](docs/specs/active) · [archive](docs/specs/archive)) · [docs/measurements](docs/measurements)
- **Contributing / Security:** [CONTRIBUTING.md](CONTRIBUTING.md) · [SECURITY.md](SECURITY.md) · [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md)
- **Roadmap:** [docs/plans/future-work.md](docs/plans/future-work.md) · [docs/plans/bytecode-follow-ups.md](docs/plans/bytecode-follow-ups.md)

## Tech Stack

Java 26 · Gradle 9.7.1 · JUnit 5 · Gson 2.11.0 (sole runtime dependency) · PIT mutation testing · Spotless (Palantir Java Format) · static HTML/CSS/JS trace viewer ([docs/visualizer.html](docs/visualizer.html)).
