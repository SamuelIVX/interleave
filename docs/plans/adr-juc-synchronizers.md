# ADR: `java.util.concurrent` Locks and Synchronizers (`E3`)

- **Status:** Accepted (deferred until after `E1`, `F08`, and `D3`)
- **Date:** 2026-12-25

## Context

Interleave's bounded bytecode profile currently models `synchronized` monitors and a narrow SC subset of `java.util.concurrent.atomic` (`AtomicInteger`, `AtomicBoolean`, `AtomicReference` — Spec 100). Higher-level synchronizers (`ReentrantLock`, `Condition`, `Semaphore`, `CountDownLatch`, `ConcurrentHashMap`) are not modeled and reject during loading (for example as `BC-UNSUPPORTED-PLATFORM-META` or `BC-UNSUPPORTED-PLATFORM-OP`, depending on where the reference is rejected).

## Decision

1. **Do not model higher-level `java.util.concurrent` classes yet.** They remain explicitly rejected during loading. For **mutual exclusion** only, [guides/bytecode-authoring.md](../guides/bytecode-authoring.md) recommends `synchronized` monitors; blocking `Condition`/latch coordination is not directly replaceable until `wait`/`notify` (`F08`) is modeled.
2. **Prerequisites before revisiting:**
   - `E1` (side-effect-free `<clinit>` allowlist),
   - `F08` (`wait`/`notify`/`notifyAll` wait-set semantics — directly informs `Condition`), and
   - `D3` (randomized concurrent differential testing).
3. **When revisited:** treat each class family (`ReentrantLock`/`Condition`, `Semaphore`, `CountDownLatch`) as its own built-in intrinsic spec with explicit linearization points, permanent allocation accounting, strict replay, and DPOR fallback rules — never via host-JVM execution.

## Consequences

- Keeps the current SC interpreter small, auditable, and strictly replayable.
- Users receive a clear rejection code (see [docs/diagnostics.md](../diagnostics.md)) instead of silent mismodeling; mutual-exclusion cases can use `synchronized` monitors, while blocking coordination waits for `F08`.
