# ADR: Progress Properties — Livelock, Starvation & Liveness (`E5`)

- **Status:** Accepted (explicit non-goal in the current SC profile)
- **Date:** 2026-12-25

## Context

Interleave checks **safety properties** (invariants, `@Check`, assertions) and **monitor deadlocks**. It does not currently check livelock, starvation, fairness, or general liveness properties (e.g., `<> p` / `[]<> p`).

## Decision

1. **Livelock, starvation, and general liveness remain explicit non-goals** for the current bounded SC profile (`9-F8` stays parked).
2. **Why:** Interleave's execution model bounds actor instruction fuel and loop iterations, ending exhausted prefixes as `INCOMPLETE` rather than treating them as infinite fair executions. Meaningful liveness checking requires cycle detection over complete fuel-free states plus an explicit fairness assumption (research item `F16`).
3. **Documentation:** `README.md` and `docs/guides/bytecode-authoring.md` document the bounded safety and monitor-deadlock profile; any future progress check must update those docs alongside its spec.

## Consequences

- No false claims of livelock or starvation detection.
- Any future bounded-progress check must ship as a separate approved spec with explicit fairness assumptions and adversarial counterexamples.
