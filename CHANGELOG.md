# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [0.1.0] — Unreleased

First versioned pre-1.0 release baseline for Interleave.

### Added
- **Bounded Java bytecode checking** (Specs 94A–101): metadata-only JDK 26 Class-File API loader, owned SC interpreter (no host-JVM target execution), heap/objects/arrays/aliases, exceptions and restricted try-with-resources, finite core library (`String`/wrappers/`Math`/`Objects`/local `StringBuilder`/safe array clone/concat), narrow SC atomics (`AtomicInteger`, `AtomicBoolean`, `AtomicReference`), DFS/CBS/restricted DPOR, bitstate membership, strict artifact-bound replay.
- **Explicit & source model checking:** built-in corpus (8 programs), typed & declarative JSON DSL, `.ilv` concurrent source language (Spec 16), static POR, DPOR, CBS, thread symmetry reduction (Specs 75–93), delta debugging and shortest cutoff subsequence minimization, resource prefix capture/replay.
- **Front door & CI hygiene:** restructured `README.md`, `docs/README.md` index, `scripts/smoke.sh`, Linux + macOS fast CI (`smoke-and-macos`), Spotless (`palantir-java-format`), `SECURITY.md`, `CODE_OF_CONDUCT.md`, bug/soundness issue template, Gradle wrapper checksum pin, and docs-only CI gating.
- **Release distribution:** tag-triggered GitHub Release shipping `interleave-0.1.0.jar`, runnable `distZip` (`bin/interleave`), `SHA256SUMS.txt`, and `sbom.spdx.json`.
