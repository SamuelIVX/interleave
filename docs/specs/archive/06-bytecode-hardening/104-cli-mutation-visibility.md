<!-- Reusable CLI execution and mutation visibility; timeout policy remains unchanged. -->
# CLI mutation visibility

This is the second implementation step in the approved loader, CLI and mutation-hardening
sequence, following [Spec 103](103-loader-efficiency.md). `CONTEXT.md` retains domain ownership.

## Contract

Keep the public `Main` constructor and entry point. A single package-private
`Main.run(String[], PrintStream, PrintStream)` returns zero on success and one on a
controlled failure. The public adapter supplies standard streams and exits only for a
nonzero result. Unexpected failures retain their existing propagation boundaries.

Parsing, bytecode execution, corpus generation and usage output use the supplied streams.
Every controlled failure returns immediately. Preserve text, stream selection, validation
order and existing exception catches. Leave caller-owned streams open; options belong to
each invocation. No global stream swapping, exit callbacks or parser rewrite is needed.

Ordinary CLI tests execute in-process through a test-only bridge in the CLI package.
The bridge captures stdout and stderr separately and preserves their combined order.
Bytecode release-test callers share it, retaining their transcripts and existing behavioral
assertions. Keep real process tests for success/failure status, alternate working-directory
behavior and packaged JAR execution.

## Verification and limits

Check separate streams, validation order, caller-owned stream lifetime and repeated
success/failure/success calls. Run ordinary checks and strict Javadoc. Measure the same
unchanged three-class mutant population that contained the CI timeouts, then run scoped
CLI PIT with all operators and eligible tests. Account for moved instructions as lineage,
without assigning kill credit to disappearance. The tiny process adapter may remain
uncovered; record its actual census.

Reversed-increment CLI mutants reproduced nontermination during the first scoped census.
The PIT-only logical-work harness therefore bounds argument reads by `3*N+2`, where N is the argument-array length. It validates
the static signatures and 16/8/3 read checkpoints in `run`/`handleGenerate`/`handleBytecode`. An isolated
regression requires the exact excess-work assertion from the reproduced mutation. Do not raise timeouts, remove
operators/tests or count timeouts as kills. Newly visible CLI mutants add execution work;
report that cost separately from savings on unchanged mutants.

The [measurement ledger](../../../measurements/104-cli-mutation-visibility.md) records the
actual checks and evidence. Local scoped runs cannot certify the full-reference goal of
150 minutes or explain the physical cause of an unreproduced CI stall. Final calibration
still requires the approved immutable-revision full references and fresh shard trials.

## CI profile transition

Sam explicitly authorized the CI integration after local verification exposed that the
new harness bytes cannot satisfy an ordinary baseline/candidate protocol match.
Use the [Spec 102 explicit transition path](102-ci-first-mutation-verification.md#explicit-harness-profile-transition-validation),
with the base-bound declaration in `docs/measurements/mutation-profile-transition.json`.
It validates only the candidate affected census, preserves both revisions' build/default
preflights, and withholds paired-preservation and full-calibration claims. Do not relax
ordinary protocol equality or overlay the candidate harness onto the baseline revision.
