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
   execution is in `Phase.FAILED` or `Phase.CUTOFF` and a different owner attempts to step.
2. When an actor exhausts `INSTRUCTION_FUEL`, it transitions to `Phase.CUTOFF_PENDING` and then
   `Phase.CUTOFF`, freezing the prefix immediately.
3. Because cutoff wins over further interleavings of *other* actors, the search honestly reports
   `INCOMPLETE` / `CUTOFF` with the exact `reason`, `location`, `limit`, `required`, `remaining`,
   and `budgetOwner`.
4. Pending cleanup fault context is retained (see Spec 94C), so a fault observed during monitor
   cleanup is never silently dropped or misclassified as a clean completion.

## Tradeoff analyzed

- **Freeze immediately on first cutoff (current):** sound and minimal. No post-cutoff states are
  explored, avoiding state explosion from running remaining actors after the modeled execution has
  already left the bounded fuel envelope.
- **Continue other actors after one actor freezes (alternative):** could discover violations in
  independent actors *past* the cutoff, but breaks the single-prefix termination invariant in
  `requirePrefixActive`, complicates `FINAL` check semantics (a frozen actor never finished), and
  risks presenting partial-prefix violations as if the whole program ran normally.

## Conclusion

Keep the current **freeze-immediately** `CUTOFF` semantics. It is sound, honest about
incompleteness, and keeps replay/evidence unambiguous. Reopen only if a specific use case needs
per-actor partial-run diagnostics distinct from whole-prefix `CUTOFF`.
