# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [0.2.1] — 2026-12-30

### Performance
- **Copy-once scratch execution (`F04`, #231):** retained `OpcodeExecutor.step` as the copy-isolating reference seam and added `OpcodeExecutor.stepOwned` for exclusively owned scratch state. `BytecodeScheduler.advance` now copies once per batch (capturing pre-step `phase`/`instructions` and reusing `probe`), `BytecodeChecks.evaluate` steps directly on its private per-check `scratch`, and `requirePrefixActive` replaces its `Stream` with a plain loop (`7.74 GB → 1.62 GB`, **-79.0%** JFR sampled allocations).
- **Probe & canonical-encoding allocation trimming (#232):** replaced the `Stream` and `Set.of("start", "join")` allocations in `OpcodeExecutor.probe` with plain checks and pre-sized `ByteArrayOutputStream(512)` in `BytecodeState.canonicalBytes` with zero change to canonical bytes (`1.62 GB → 0.835 GB`, **-48.5%** further / **-89.2%** cumulative vs. `0.2.0`).

### Documentation
- **Fresh `F03` cost baseline & 90-suite responsibility audit (`#231`, `b91d2b4`):** recorded reproducible JDK 26 SerialGC, `ThreadMXBean`, and JFR baselines plus a 7-group contract inventory (`docs/measurements/f03-cost-baseline.md`).
- **Queue closeout (`c336ef8`, `#232`):** closed `F02` as superseded by the adopted 4-shard CI acceptance (preserving historical `45942608351`, `47980590442`, and `48483560372` records), and added decision/research notes for `F14` (`weakCompareAndSet` under SC, `docs/plans/f14-weak-cas-decision.md`) and `F16b` (frozen-exhaustion `CUTOFF_PENDING` vs. terminal `CUTOFF` semantics, `docs/plans/f16b-frozen-exhaustion-note.md`).

### Fixed
- Repaired two archived spec links in `docs/README.md` (`138`, `139` → `specs/archive/07-bytecode-expansion/`, `#231`).

## [0.2.0] — 2026-12-30

### Added
- **Bounded `<clinit>` (`E1`, Spec 137, #210):** straight-line constants, plain `new Object()`, 1D primitive arrays, own-class `PUTSTATIC`, and `javac`'s synthetic `$assertionsDisabled` prefix.
- **Compiler constructs (`F06`, Spec 139, #213, #215–#217, #219):** Java `assert`, simple `final enum`, `record` classes (constructors & component accessors), `SwitchBootstraps.typeSwitch` pattern switches, and non-adapted `LambdaMetafactory.metafactory` lambdas & method references.
- **Collections subset (`F07`, Spec 140, #221–#223):** bounded SC `List`/`ArrayList`, `Map`/`HashMap`, and `Queue`/`Deque`/`ArrayDeque` backed by `ObjectValue.elements` with `maxArrayLength`, permanent `heapCells` accounting, and reference-publication/origin tracking.
- **Monitor wait sets (`F08`, Spec 141 Stage 1, #224):** `Object.wait()`, `notify()` (deterministic lowest-ID waiter), and `notifyAll()`, full reentrant depth release/restore, `IllegalMonitorStateException` checks, natural `DEADLOCK` detection on missed signals, conditional `0x57` canonical trailer, and visualizer signal-wait support.
- **Bounded dynamic threads (`F09`, Spec 142 Stage 1, #225):** `Thread(Runnable)`, `start()`, and `join()` (including `synchronized (t) { t.join(); }`, `Thread`-as-`Runnable` delegation, and monitor contention blocking) within the `0..7` actor ceiling (`CUTOFF` `MAX_THREADS`), conditional `0x54` canonical trailer, and `DYNAMIC_THREADS` fallback from `DPOR` to `DFS`.
- **Scalar atomic DPOR (`F10`, Spec 143 Stage 1, #226):** summarizes `final` fixture fields of `AtomicInteger`/`AtomicBoolean` in `BytecodeDporAnalysis` (with duplicate/alias/null fail-closed fallback to exact `UNSUMMARIZED_ATOMIC_EFFECTS`).
- **Wider SC atomics (`F11`, Spec 144 Stage 1, #227):** `getAndSet` on `AtomicInteger`, `AtomicBoolean`, and `AtomicReference`, plus `getAndAdd`, `addAndGet`, `getAndIncrement`, `incrementAndGet`, `getAndDecrement`, and `decrementAndGet` on `AtomicInteger` (exact `2`-fuel cost, JVM 32-bit wrap-around, and `AtomicReference.getAndSet` origin propagation).
- **Public `Strategy.STATIC_POR` & symmetry eligibility (`F12`, Spec 145 Stages 1–2, #228, #230):** `staticPor` mode in `BytecodeExplorer`, metadata-only `BytecodeSymmetry` eligibility analyzer, and public `Strategy.STATIC_POR` routing across `InterleaveRunner`, `BytecodeRuntime`, `BytecodeReplay`, `BytecodeEvidence` (schema `version == 6`), `BenchmarkHarness`, `cli/Main`, and `docs/visualizer.js`.
- **Hardening & verification (`F05`, `D2`, #206–#208, #211–#212, #214, #218, #220):** bounded library allocation-flow analysis budget (`BC-LIMIT-LIBRARY-ANALYSIS`), JPF differential suite expanded to 12 fixtures, differential fuzzing, shared verification workflows, and tagged distribution attestation.

### Changed
- Moved `macOS compatibility (macos-latest)` out of `.github/workflows/build.yml` into `.github/workflows/macos.yml` (`v*` tags, weekly schedule, `workflow_dispatch`) to eliminate 15m runner-acquisition cancellations on `main` pushes (#229).
- Updated `docs/plans/bytecode-follow-ups.md` with honest `F02`–`F04` status and explicit `F13`–`F16` dispositions (#229).
- Archived completed Specs `138`–`145` into `docs/specs/archive/07-bytecode-expansion/`.

## [0.1.0] — Unreleased

First versioned pre-1.0 release baseline for Interleave.

### Added
- **Bounded Java bytecode checking** (Specs 94A–101): metadata-only JDK 26 Class-File API loader, owned SC interpreter (no host-JVM target execution), heap/objects/arrays/aliases, exceptions and restricted try-with-resources, finite core library (`String`/wrappers/`Math`/`Objects`/local `StringBuilder`/safe array clone/concat), narrow SC atomics (`AtomicInteger`, `AtomicBoolean`, `AtomicReference`), DFS/CBS/restricted DPOR, bitstate membership, strict artifact-bound replay.
- **Explicit & source model checking:** built-in corpus (8 programs), typed & declarative JSON DSL, `.ilv` concurrent source language (Spec 16), static POR, DPOR, CBS, thread symmetry reduction (Specs 75–93), delta debugging and shortest cutoff subsequence minimization, resource prefix capture/replay.
- **Front door & CI hygiene:** restructured `README.md`, `docs/README.md` index, `scripts/smoke.sh`, Linux + macOS fast CI (`smoke-and-macos`), Spotless (`palantir-java-format`), `SECURITY.md`, `CODE_OF_CONDUCT.md`, bug/soundness issue template, Gradle wrapper checksum pin, and docs-only CI gating.
- **Release distribution:** tag-triggered GitHub Release shipping `interleave-0.1.0.jar`, runnable `distZip` (`bin/interleave`), `SHA256SUMS.txt`, and `sbom.spdx.json`.
