<!-- Research note separating F16b (frozen exhaustion) from closed F16a (cycle detection). -->
# F16b Research Note: Frozen Exhaustion Semantics

## Scope

[bytecode-follow-ups.md](bytecode-follow-ups.md) split `F16` into two distinct questions:
- **`F16a` (fuel-free cycle detection) — Closed:** canonical state keys include each actor's
  monotonic `instructions` counter, so repeating-PC loops terminate at `INSTRUCTION_FUEL` rather
  than by repeating keys. General unbounded non-repeating state growth is undecidable, so fuel and
  `MAX_STATES` remain the sound bounded approximation.
- **`F16b` (frozen exhaustion) — This note:** examines how `CUTOFF` ends a prefix when one actor
  exhausts fuel/limits while other actors or observers are still runnable or holding monitors.

## Current behavior in `interleave`

1. In [OpcodeExecutor.java](../../src/main/java/dev/samhb/interleave/bytecode/OpcodeExecutor.java),
   `requirePrefixActive` throws `IllegalStateException("Execution prefix already ended")` if any
   execution is in terminal `Phase.FAILED` or `Phase.CUTOFF` and a different owner attempts to step.
2. When an actor exhausts `INSTRUCTION_FUEL`, it first transitions to `Phase.CUTOFF_PENDING` and the
   scheduler yields ([BytecodeScheduler.java](../../src/main/java/dev/samhb/interleave/bytecode/BytecodeScheduler.java)).
   While cutoff is pending, another runnable actor can still execute before a later scheduling
   selection delivers terminal `Phase.CUTOFF`, as permitted by
   [bytecode-contract.md](bytecode-contract.md).
3. Prefix freezing begins only at **terminal `Phase.CUTOFF` delivery** — after that transition,
   no other actor steps on that prefix. The search honestly reports `INCOMPLETE` / `CUTOFF` with the
   exact `reason`, `location`, `limit`, `required`, `remaining`, and `budgetOwner`.
4. Pending cleanup fault context is retained (see Spec 94C), so a fault observed during monitor
   cleanup is never silently dropped or misclassified as a clean completion.

## Tradeoff and counterexample

- **Freeze at terminal `CUTOFF` delivery (current):** sound and minimal. Once `CUTOFF` is delivered,
  no post-cutoff states are explored, avoiding state explosion and preserving the single-prefix
  termination invariant in `requirePrefixActive`.
- **Continue other actors after terminal `CUTOFF` (alternative):** breaks the single-prefix
  termination invariant and can alter check outcomes past the bounded envelope.

Concrete schedule counterexample:
- Shared state: `int x = 0; boolean ready = false;`
- Actor 0: loops until exhausting `INSTRUCTION_FUEL` before setting `ready = true`.
- Actor 1: `if (ready) { return; } x = 1;`
- `@Check(when = Check.When.FINAL)` (or `ALWAYS`): `x == 0`
- **Current behavior (freeze at terminal `CUTOFF`):** Actor 0 hits `CUTOFF_PENDING`, then terminal
  `CUTOFF` is delivered before Actor 1 executes `x = 1`. The prefix ends honestly as
  `INCOMPLETE` / `CUTOFF` with `x == 0` intact; `FINAL` checks do not run on an abnormal prefix.
- **If Actor 1 continued past terminal `CUTOFF`:** Actor 1 runs `x = 1`, tripping the `ALWAYS`
  check `x == 0` (or producing a misleading post-cutoff state where `ready` is still `false` solely
  because Actor 0 was artificially stopped by fuel, not by a real schedule of the program).

## Conclusion

Keep the current **freeze-at-terminal-`CUTOFF`-delivery** semantics (allowing runnable actors to
interleave only while cutoff is `CUTOFF_PENDING`). It is sound, honest about incompleteness, and
keeps replay/evidence unambiguous. Reopen only if a specific use case needs per-actor partial-run
diagnostics distinct from whole-prefix `CUTOFF`.
