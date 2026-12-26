# Specifications Index

Specifications are separated into **active** (draft or in-progress) and **archive** (completed historical specs organized by era).

## Active

- [`active/`](active/) — draft and in-progress specifications (currently empty; Spec 137 merged in PR #210)

## Archive

Historical specifications and mutation-evidence records — **do not delete or rewrite history**:

| Bucket | Scope | Contents |
|---|---|---|
| [`archive/01-core-engine/`](archive/01-core-engine/) | Specs 01–10 | Peterson, DFS oracle, static POR, DPOR, delta-debug, state hashing, bugs & reporting, corpus mining, JSON DSL |
| [`archive/02-hardening-and-debt/`](archive/02-hardening-and-debt/) | Specs 11–20 + JSON | Context-bounded search, mutation hardening, deferred debt, test quality (`test-quality-mutations.json`), property-aware DPOR, concurrent-program parser, replay, CBS, bitstate |
| [`archive/03-source-dsl-and-contracts/`](archive/03-source-dsl-and-contracts/) | Specs 21–70 | Source scalar/array expressions, soundness & verdict contracts, DPOR contracts, report/trace contracts, compiler/parser verification closeout |
| [`archive/04-symmetry-and-prefixes/`](archive/04-symmetry-and-prefixes/) | Specs 71–93 | Bounded helpers, nested atomics, thread symmetry canonicalization/search/composition, shortest cutoff, resource prefixes, declarative symmetry |
| [`archive/05-bytecode-profile/`](archive/05-bytecode-profile/) | Specs 94A–101 | Bytecode foundation, concurrency, release, heap, exceptions, core library, CBS, DPOR, atomics, bitstate |
| [`archive/06-bytecode-hardening/`](archive/06-bytecode-hardening/) | Specs 102–137 | CI-first mutation, loader/verifier/dispatch/library/search/evidence/CLI hardening, and bounded `<clinit>` allowlist (note: no Spec 134) |
