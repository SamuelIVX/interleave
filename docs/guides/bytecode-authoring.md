# Bytecode Model Authoring Guide

How to write compiled Java models for Interleave's bounded, sequentially consistent (SC) bytecode checker.

> For full semantics and versioned profile rules, see [bytecode-contract.md](../plans/bytecode-contract.md). For runnable examples, see [examples/bytecode/README.md](../../examples/bytecode/README.md).

## Minimal Structure

Annotate a `public final` fixture class with `@Model`, declare 1–8 `@Actor(id = N)` entry methods (`void`, no parameters), and declare optional pure `@Check` methods returning `boolean`.

```java
package my.model;

import dev.samhb.interleave.bytecode.Actor;
import dev.samhb.interleave.bytecode.Check;
import dev.samhb.interleave.bytecode.Model;

@Model
public final class CounterRace {
    public int counter;

    public CounterRace() {}

    @Actor(id = 0)
    public void incA() { counter++; }

    @Actor(id = 1)
    public void incB() { counter++; }

    @Check
    public boolean noLostUpdate() { return counter == 2; }
}
```

Save as `CounterRace.java`, compile with `javac --release 17` (Java 17–26 class files are accepted), and pass the output directory to `--class-path`:

```bash
javac --release 17 -g -cp build/libs/interleave-0.1.0.jar -d build/my-model CounterRace.java
./gradlew --max-workers=1 -PpitestThreads=1 run --args='--bytecode my.model.CounterRace --class-path build/my-model --strategy DFS --store exact --json'
```

## Accepted vs Rejected Idioms

| Idiom | Status | What to do instead |
|---|---|---|
| Fixture-constructor fields (`this.lock = new Object();`) | **Accepted** | Preferred pattern for shared locks and state |
| `static final Object LOCK = new Object();` | **Admitted** (Spec 137, `BYTECODE-SC-7`) | Straight-line own-class static initialization executed during setup |
| Java `assert expr;` | **Admitted** (Spec 139, `BYTECODE-SC-7`) | Deterministic `-ea` semantics; throws modeled `java.lang.AssertionError` when false |
| Static 1D primitive arrays (`static final int[] T = {1, 2};`) | **Admitted** (Spec 137, `BYTECODE-SC-7`) | Length must be constant and `<= maxArrayLength` |
| Simple `final enum` (`ordinal()`, `name()`, `values()`) | **Admitted** (Spec 139 Stage 2, `BYTECODE-SC-7`) | No constant-specific bodies, custom constructors, field initializers, or user constructor args; `valueOf(String)` deferred |
| `record` classes (constructors, component accessors) | **Admitted** (Spec 139 Stage 3) | Admits `Record` class-file metadata (with bounded nested component annotations) and `java/lang/Record.<init>()V`; compiler-generated `equals`/`hashCode`/`toString` (`ObjectMethods.bootstrap`) remain rejected fail-closed with `UNSUPPORTED` |
| Pattern `switch` (`SwitchBootstraps.typeSwitch`, Java 21+) | **Admitted** (Spec 139 Stage 4a) | Admits type patterns, `case null`, guards (`restartIndex`), and `Class`/`String`/`Integer` case labels without host-JVM bootstrap linkage. Exhaustive switches over `sealed` subtypes without an explicit `default` reject fail-closed (`MatchException`); add an explicit `default` as a workaround. Record deconstruction patterns (`MatchException` + `Throwable.toString()`) and enum/other dynamic constant labels also reject fail-closed with `UNSUPPORTED` |
| `synchronized` blocks & methods, reentrant locks | **Accepted** | Modeled with deadlock detection and monitor cleanup |
| `wait()` / `notify()` / `notifyAll()` | **Admitted** (Spec 141 Stage 1 / `F08`) | Per-monitor deterministic wait sets (`TreeSet`), full reentrant release/restore, `IllegalMonitorStateException` ownership checks, natural `DEADLOCK` detection on missed signals. Timed `wait(long)` / `wait(long, int)` reject fail-closed with `UNSUPPORTED`; `@Check` rejects with `PURITY` |
| `Thread(Runnable)`, `start()`, `join()` | **Admitted** (Spec 142 Stage 1 / `F09`) | Bounded dynamic threads within the `0..7` actor ceiling (spawning past 8 total actors emits `CUTOFF` `MAX_THREADS`). `DPOR` falls back to `DFS` with reason `DYNAMIC_THREADS`. Timed `join`, `sleep`, `yield`, `interrupt`, and subclasses overriding `start()`/`join()` reject fail-closed with `UNSUPPORTED`; `@Check` rejects with `PURITY` |
| `AtomicInteger`, `AtomicBoolean`, `AtomicReference` (`get`/`set`/`compareAndSet`/`getAndSet`, plus `AtomicInteger` RMW helpers) | **Accepted** (`SC6`, Spec 144 Stage 1 / `F11`) | Exact SC descriptors (`getAndAdd`, `addAndGet`, `getAndIncrement`, `incrementAndGet`, `getAndDecrement`, `decrementAndGet`); no weak CAS, ordering variants, or callbacks |
| `ReentrantLock`, `Semaphore`, `CountDownLatch`, `ConcurrentHashMap` | **Rejected** | Use `synchronized` monitors for now |
| `Thread.sleep`, `yield`, interrupts, timed `join` | **Rejected** | Not modeled in Spec 142 Stage 1; use untimed `join()` and `wait()`/`notify()` |
| `String`, wrappers, `Math`, `Objects`, local `StringBuilder`, safe array clone | **Accepted** | Exact descriptors in Spec 97; builders must stay actor-local |
| `try` / `catch` / `finally` / restricted try-with-resources | **Accepted** | Implicit VM `getMessage()` on null/div-by-zero rejects |
| `long`, `float`, `double` arithmetic and arrays | **Accepted** | Single SC accesses; no JMM tearing claimed |
| Non-adapted lambdas & method references (`LambdaMetafactory.metafactory`) | **Admitted** (Spec 139 Stage 4b) | Synthesizes a closed verifiable closure class per call site with captured values stored in final fields; supports `STATIC`, `VIRTUAL`, `SPECIAL`, and `INTERFACE_VIRTUAL` handles when `samMethodType == instantiatedMethodType`. `altMetafactory`, constructor refs, and boxing/generic adaptation reject fail-closed with `UNSUPPORTED` |
| `java.util.List` / `java.util.ArrayList` (bounded subset) | **Admitted** (Spec 140 Stage 1 / `F07`) | Exact descriptors: `<init>()V`, `<init>(I)V`, `size`, `isEmpty`, `add(Object)`, `add(int, Object)`, `get`, `set`, `remove(int)`, `clear`, `hashCode`, `equals`; backed by `ObjectValue.elements` as SC atomic intrinsic steps with `maxArrayLength`, permanent `heapCells` accounting, and reference-publication tracking. Other `java.util` types/methods (`iterator`, `contains`, etc.) reject fail-closed with `UNSUPPORTED` |
| `java.util.Map` / `java.util.HashMap` (bounded subset) | **Admitted** (Spec 140 Stage 2 / `F07`) | Exact descriptors: `<init>()V`, `<init>(I)V`, `size`, `isEmpty`, `put`, `get`, `containsKey`, `remove`, `clear`, `hashCode`, `equals`; stored as interleaved key/value pairs in `ObjectValue.elements` with `maxArrayLength` (`maxArrayLength / 2` entries), `2` heap cells per new entry, and reference-publication tracking. Other `Map` methods (`keySet`, `entrySet`, `computeIfAbsent`, etc.) reject fail-closed with `UNSUPPORTED` |
| `java.util.Queue` / `Deque` / `ArrayDeque` (bounded subset) | **Admitted** (Spec 140 Stage 3 / `F07`) | Exact descriptors: `<init>()V`, `<init>(I)V`, `size`, `isEmpty`, `clear`, `addFirst`/`addLast`, `offer`/`offerFirst`/`offerLast`, `removeFirst`/`removeLast`, `poll`/`pollFirst`/`pollLast`, `peek`/`peekFirst`/`peekLast`, `push`/`pop`; rejects `null` elements (`NullPointerException`) and empty `remove*`/`pop` (`NoSuchElementException`), with `maxArrayLength` and permanent `1`-cell charging |
| Other `invokedynamic` bootstraps (outside concat, `typeSwitch`, `LambdaMetafactory.metafactory`) | **Rejected** | Use named methods or closed-hierarchy classes |
| JAR files on `--class-path` | **Rejected** | Pass an immutable directory of `.class` files |

## Resource Limits

Every model runs under immutable `BytecodeLimits` (defaults: 256 actor instructions, 128 actor allocations, 8,192 actor heap cells, call depth 32, array length 64, string length 256, 4,096 setup instructions, 1,024 check instructions). Setup exhaustion fails `BytecodeLoader.load` with a `SETUP` diagnostic before search begins. Actor or observer exhaustion ends that execution prefix as `INCOMPLETE` — it never silently freezes an actor.

Class-file loading limits are enforced separately by `BytecodeLoader` (1 MiB per class, 8 MiB total, 64 classes).

## Strategy Selection

- **Default (`--strategy DFS --store exact`):** exhaustive within limits.
- **Context-bounded (`--strategy CONTEXT_BOUNDED --max-preemptions K`):** bounds preemptive switches away from enabled actors; returns `INCOMPLETE` instead of `PASS` when bounded.
- **DPOR (`--strategy DPOR`):** reduces forward `int`/`boolean` fixture models with static fields; falls back conservatively to DFS with an explicit fallback reason for monitors, heap, loops, or atomics.
- **Approximate (`--store bitstate`):** single Bloom filter trading completeness for memory (`APPROXIMATE_PASS`).
