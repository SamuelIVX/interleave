# Documentation Index

Navigation map for `docs/`, separating **user guidance** from **immutable engineering records** and **planning documents**.

## 1. User Guides & Examples

Start here when writing or running models:
- [Project README](../README.md) — overview, support matrix, and quickstarts
- [Bytecode model authoring guide](guides/bytecode-authoring.md) — accepted vs rejected Java idioms and strategy selection
- [Template bytecode project](../examples/template-project/README.md) — minimal Java 17 starter model
- [Bytecode examples](../examples/bytecode/README.md) — compiled Java 17–26 models (`LostUpdate`, `TwoLockDeadlock`, `WidePrimitives`, `HeapPublication`, `ResourceCleanup`, `CoreLibrary`, `AtomicCounter`)
- [Source & JSON examples](../examples/programs/README.md) — `.ilv` and declarative JSON models
- [Changelog](../CHANGELOG.md) — versioned release notes (`0.1.0`)
- [Contributing guide](../CONTRIBUTING.md) — prerequisites, build/test commands, review & AI-assistance policy
- [Security policy](../SECURITY.md) — vulnerability/soundness reporting and loader trust boundaries
- [Static trace visualizer](visualizer.html) — select a timeline row or use the slider and step buttons to inspect configurations from the initial state through the final state (`docs/visualizer-normalize-check.mjs`, `docs/visualizer-e2e.mjs`)

## 2. Reference & Active Contracts

Canonical definitions of semantics, formats, and vocabulary:
- [Domain vocabulary (`CONTEXT.md`)](../CONTEXT.md) — actors, scheduling transitions, instruction fuel, cutoffs, sharedness history, strategy products
- [JSON & `.ilv` format reference](reference/json-formats.md) — typed/declarative schemas, 19 step types, `.ilv` limits
- [Benchmarks & search tradeoffs](reference/benchmarks.md) — historical corpus numbers, bitstate & CBS tradeoffs
- [Bytecode loader threat model](reference/threat-model.md) — trust boundaries, input ceilings, residual risks
- [Bytecode diagnostics reference](diagnostics.md) — stable `BC-UNSUPPORTED-*` / `BC-LIMIT-*` codes and remedies
- [Bytecode contract (`#12`)](plans/bytecode-contract.md) — released bounded SC profile and exclusions
- [Approximate symmetry contract](plans/approximate-symmetry-contract.md) — source bitstate symmetry (`B9`)
- [Declarative symmetry contract](plans/declarative-symmetry-contract.md) — certified JSON symmetry (`B10`)
- [Resource prefix contract](plans/resource-prefix-contract.md) — `MAX_STATES`/`MAX_TIME` captured execution prefixes

## 3. Immutable Engineering Records

Historical specifications and measurement ledgers — **do not delete or rewrite history**:
- [`docs/specs/`](specs/README.md) — [`active/`](specs/active/) for draft/in-progress specs; [`archive/`](specs/archive/) for completed Specs 01–137 (175 archived Markdown specs + `test-quality-mutations.json`)
- [`docs/measurements/`](measurements/README.md) — 80 per-phase verification, JPF compatibility, and mutation-hardening ledgers (including `mutation-hardening-inventory.csv`)
- [`tools/`](../tools/README.md) — CI-first mutation tooling, JPF differential probe harness, and Python unit tests

## 4. Plans & Roadmaps

| Document | Lifecycle | Purpose |
|---|---|---|
| [bytecode-follow-ups.md](plans/bytecode-follow-ups.md) | **Active** | Consolidated `F01–F16` bytecode queue |
| [future-work.md](plans/future-work.md) | **Active** | High-level roadmap & parked items |
| [adr-juc-synchronizers.md](plans/adr-juc-synchronizers.md) | **Accepted ADR** | `java.util.concurrent` locks/synchronizers deferred until after `E1`/`F08`/`D3` |
| [adr-progress-properties.md](plans/adr-progress-properties.md) | **Accepted ADR** | Livelock, starvation & liveness explicit non-goal (`9-F8` / `F16`) |
| [jpf-comparison-protocol.md](plans/jpf-comparison-protocol.md) | **Active** | 12-model JPF differential comparison protocol (`D2`) |
| [139-compiler-constructs.md](specs/archive/07-bytecode-expansion/139-compiler-constructs.md) | **Shipped (v0.2.0)** | Unified `F06` compiler-constructs spec (Stage 1 `assert` included) |
| [138-library-analysis-budget.md](specs/archive/07-bytecode-expansion/138-library-analysis-budget.md) | **Shipped (v0.2.0)** | Bounded library allocation-flow analysis (`F05`) |
| [137-bytecode-clinit-allowlist.md](specs/archive/06-bytecode-hardening/137-bytecode-clinit-allowlist.md) | **Shipped (PR #210)** | Conservative side-effect-free `<clinit>` allowlist (`E1` / `F06` stage 1) |
| [viz-security-hardening.md](plans/viz-security-hardening.md) | Reference / Active | Security posture for static trace viewer |
| [post-task10-follow-ups.md](plans/post-task10-follow-ups.md) | Historical (complete) | Post-#10 bundles A–L2 (merged) |
| [bytecode-specification-review.md](plans/bytecode-specification-review.md) | Historical record | Authoring review for Specs 94A–101 |
| [ci-first-mutation-review.md](plans/ci-first-mutation-review.md) | Historical record | Spec 102 authoring review |
| [ci-mutation-speedup.md](plans/ci-mutation-speedup.md) | Historical / Superseded | Pre-Spec-102 CI speedup analysis |
| [coderabbit-configuration-audit.md](plans/coderabbit-configuration-audit.md) | Historical record | `.coderabbit.yaml` audit |
| [library-api-mode.md](plans/library-api-mode.md) | Historical (shipped) | Original library/API mode design |
| [test-quality-audit.md](plans/test-quality-audit.md) | Historical record | Spec 14 per-method test audit (514 methods) |
| [trace-visualizer-tier1.md](plans/trace-visualizer-tier1.md) | Historical (shipped) | Tier 1 static viewer design |
