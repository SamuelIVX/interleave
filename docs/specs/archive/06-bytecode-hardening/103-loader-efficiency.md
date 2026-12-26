<!-- Loader measurement and optimization gate; CLI visibility and hardening are sequential later work. -->
# Loader efficiency

## Purpose

Measure complete bytecode admission/setup independently from diagnostic profiling and
PIT workload runtime. Adopt only a supported optimization that improves complete-load
latency beyond observed variation. This work follows the approved loader/CLI/hardening
plan and [Spec102](102-ci-first-mutation-verification.md); it does not activate deferred
bytecode capabilities or change mutation policy.

## Contract

1. Materialize a fixed manifest before timing. Cover arithmetic, repeated field/method
   references, inheritance, default/interface dispatch, protected access, monitor cleanup,
   handlers, builders, array clone/aliases/publication, large setup and malformed,
   inaccessible and unsupported inputs. Retain exact artifact hashes, class/method/opcode
   counts, limits, JDK/JVM settings and machine conditions.
2. Every complete-load measurement performs admission and interpreted setup anew. Do not
   cache accepted programs, initialized states or rejected verdicts across requests.
3. Report fresh-JVM first load separately from ten warmups and thirty recorded repeated
   loads per fixture. Use five baseline/candidate process pairs, alternating arm order.
   Preserve every sample and disclose warmup trends; fresh JVM does not mean cold disk.
4. Keep diagnostic profiling separate from uninstrumented timing. Report allocation and
   GC alongside elapsed time, with the scope and precision of each counter stated.
5. Record the numerical target after baseline attribution and before production edits.
   Reject candidates whose improvement cannot be distinguished from variability, or
   whose other-family regressions remain unexplained. Allocation reduction alone does
   not satisfy a complete-load latency target.
6. The first candidate may reuse one final hierarchy only after discovery closes and
   final hierarchy validation completes. The JDK resolver, monitor/access verification,
   program construction, interpreted setup and returned program share that hierarchy.
   Recursive discovery retains its current snapshots. No discovery scheduling rewrite,
   cross-load cache, merged verifier or library fixed-point rewrite belongs here.
7. Through the existing loader interface, compare accepted identity, metadata and setup
   plus representative execution. Preserve rejected category/location, late discoveries,
   independent and concurrent loads, changed bytes, cycles, defaults, access, cleanup and
   missing metadata. Retain existing execution/replay and release compatibility checks.
8. Retain all configured PIT operators and eligible tests. Representative PIT feedback
   compares exact unchanged mutant identities/statuses; moved instructions require
   explicit lineage, never disappearance-as-kill credit. A discarded production candidate
   does not create a new accepted mutation population.
9. The opt-in runner must not execute in ordinary tests or PIT coverage discovery, add
   benchmark dependencies, ship in the library, or modify process-wide standard streams.
10. Publish this work independently and stop for review. The CLI seam and per-behavior
    mutant disposition batches remain sequential later PRs. Preserve `CONTEXT.md` ownership.

## Acceptance and evidence

The [measurement ledger](../../../measurements/103-loader-efficiency.md) owns the baseline,
pre-change target, all candidate results, retained evidence paths and actual checks.
Failed optimizations remain visible there rather than becoming production complexity.
Conditional declaration-flags indexing or per-analysis call-target reuse requires its
own measured justification and reviewable change; it is not implicit in a failed trial.

The end-to-end goal remains ≤150minutes for each full reference, within the existing
180-minute cap. Loader measurements and scoped PIT cannot certify that goal. Final
acceptance requires one immutable revision/profile, both full references and two fresh
four-shard trials, exact identity/status validation and no lost inherited kills.
