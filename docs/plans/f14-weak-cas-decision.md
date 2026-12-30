<!-- Decision brief for the separable SC weakCompareAndSet slice of F14. -->
# F14 Decision Brief: `weakCompareAndSet` under Sequential Consistency

## Context

In [bytecode-follow-ups.md](bytecode-follow-ups.md), `F14` (atomic ordering variants) was closed as
deferred pending `F13` (weak-memory model selection), with one explicitly noted exception:
**`weakCompareAndSet` spurious failure is observable under SC** and does not require a weak-memory
model (`acquire`/`release`/`opaque`/`lazySet`/fences are vacuous under SC beyond admission).

Today, [BytecodeAtomics.java](../../src/main/java/dev/samhb/interleave/bytecode/BytecodeAtomics.java)
admits `get`, `set`, `compareAndSet`, `getAndSet`, and `AtomicInteger` RMW helpers (`getAndAdd`,
`addAndGet`, `getAndIncrement`, `incrementAndGet`, `getAndDecrement`, `decrementAndGet`). Any
`weakCompareAndSet*` call is rejected as an unsupported library method.

## Descriptors in scope (if admitted later)

| Owner | Descriptor |
|---|---|
| `java/util/concurrent/atomic/AtomicInteger` | `weakCompareAndSet(II)Z`, `weakCompareAndSetPlain(II)Z`, `weakCompareAndSetVolatile(II)Z` |
| `java/util/concurrent/atomic/AtomicBoolean` | `weakCompareAndSet(ZZ)Z`, `weakCompareAndSetPlain(ZZ)Z`, `weakCompareAndSetVolatile(ZZ)Z` |
| `java/util/concurrent/atomic/AtomicReference` | `weakCompareAndSet(Ljava/lang/Object;Ljava/lang/Object;)Z`, `weakCompareAndSetPlain(...)Z`, `weakCompareAndSetVolatile(...)Z` |

`weakCompareAndSetAcquire` / `weakCompareAndSetRelease` remain coupled to `F13` ordering semantics.

## Policy options

1. **Keep rejected (current default, recommended until needed):** honest boundary; avoids
   expanding state space or introducing a spurious-failure convention without a concrete user case.
2. **Admit as exact `compareAndSet` (no spurious failure):** widens admission for code that already
   uses `weakCompareAndSet` in retry loops, *but* can miss bugs in programs that assume spurious
   failure never happens — unsafe unless explicitly documented as a stronger guarantee.
3. **Admit with nondeterministic SC spurious failure (branch on `{normal CAS, return false}`):**
   sound under the JDK spec (even under SC, `weakCompareAndSet` may spuriously fail), but:
   - Doubles branching at every matching `weakCompareAndSet` site (fuel/state-space impact).
   - Must fall back in DPOR (`UNSUMMARIZED_ATOMIC_EFFECTS`) unless summarized as an extra choice.
   - Requires a dedicated spec covering canonical choice encoding, replay, and evidence output.

## Decision

Retain **Option 1** (keep rejected) until a concrete workload requires `weakCompareAndSet`. If
selected later, **Option 3** is the only sound general semantics under SC; **Option 2** must not be
silently substituted.
