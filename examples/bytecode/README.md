<!-- External compiler inputs for the94C public bytecode vertical release. -->
# Bounded Java bytecode examples

These models exercise real compiled Java under Interleave's bounded sequentially consistent profile.
`LostUpdate` admits a false final check with counter1 and successful completion with counter2.
`TwoLockDeadlock` admits a concrete wait cycle and successful serialized execution. Neither example
creates threads or executes target code on the host JVM during checking.

Build Interleave with JDK26, then explicitly compile the examples into a directory:

```sh
./gradlew --max-workers=1 -PpitestThreads=1 build
javac --release 17 -g -cp build/libs/interleave-0.1.0.jar -d build/bytecode-examples examples/bytecode/LostUpdate.java examples/bytecode/TwoLockDeadlock.java
./gradlew --max-workers=1 -PpitestThreads=1 run --args='--bytecode examples.bytecode.LostUpdate --class-path build/bytecode-examples --strategy DFS --store exact --json'
./gradlew --max-workers=1 -PpitestThreads=1 run --args='--bytecode examples.bytecode.TwoLockDeadlock --class-path build/bytecode-examples --strategy DFS --store exact'
```

The jar basename above assumes the clone directory is `interleave`; use the actual jar in `build/libs`
when building an isolated worktree with a different directory name. The loader never compiles inputs
or discovers jars. Class-directory entries must remain immutable regular files while loading. After
successful loading, changes to that directory cannot alter the frozen program or its replay identity.

Library entry points are `BytecodeProgramLoader.load(directory,binaryName)`,
`InterleaveRunner.builder().build().runBytecode(program)` and
`new TraceReplayer().replayBytecode(program,record)`. Custom immutable `BytecodeLimits` are optional.
Exact DFS, context-bounded search and conservatively admitted DPOR are available; incompatible strategies, stores, generic properties and
symmetry selections reject before invoking callbacks. JSON records retain BYTECODE identity and real
method/descriptor/BCI locations, with compiler lines when available. Recompile with `-g:none` to omit
line tables; replay remains based on exact artifact bytes and real BCIs.

Straight-line `static final Object` locks and 1D primitive arrays are admitted under `BYTECODE-SC-7`
(Spec 137). Executable `<clinit>` outside that allowlist (branches, calls, handlers, enums, and
compiler-generated assertion-status setup) is rejected; use declared `@Check` methods instead of Java `assert`.
Restricted DPOR and narrow SC atomics are implemented; owned bytecode bitstate is also supported across DFS/CBS/DPOR. Weak memory remains unselected. Compiler-generated synchronized
cleanup is supported; runtime null/division faults remain modeled behavior rather than loader errors.

The heap/core-library profile (SC5, or SC6 when atomic intrinsics are reachable) also interprets actor-created application objects, inherited/hidden
fields, constructor chaining, closed virtual/interface dispatch and private nest access. Arrays retain
exact rank/component types, reference aliases and per-dimension allocation charges; all primitive and reference array loads/stores are supported. Long and double occupy two local slots
and one logical operand. Long/double shared accesses are single SC accesses in this profile; no
Java Memory Model tearing or weak-memory behavior is claimed. Array cloning is admitted only for sources proven actor-exclusive or free of actor writes after setup.
Null, bounds, negative-size, array-store and cast faults are modeled, including monitor cleanup.

`WidePrimitives.java` exercises wide arguments/arrays, a long overflow result, negative zero and
runtime IEEE infinity. Its declared FINAL check passes. Compile it with the same explicit classpath
and select `--bytecode examples.bytecode.WidePrimitives`. All primitive arithmetic, shifts,
comparisons and conversions follow JVM computation rules. Integer division/remainder by zero faults;
floating division produces IEEE values. Primitive field/return narrowing follows the declared type;
invocation arguments retain their computational values. Raw constant-pool floating bits survive
transport without conversion through potentially NaN-collapsing Class-File API numeric accessors.
Arithmetic/FP-width conversion NaNs use profile-canonical positive quiet bits for replay across
hosts; FNEG/DNEG flip sign bits directly. Transport never canonicalizes payloads. The exact finite library descriptors in [Spec97](../../docs/specs/archive/05-bytecode-profile/97-bytecode-core-library.md#descriptor-registry-and-intrinsic-cost-model) are now supported; unsupported overloads still reject before exploration.

`HeapPublication.java` demonstrates a published cycle with an aliased array and interface check:

```sh
javac --release 17 -g -cp build/libs/interleave-0.1.0.jar -d build/bytecode-examples examples/bytecode/HeapPublication.java
./gradlew --max-workers=1 -PpitestThreads=1 run --args='--bytecode examples.bytecode.HeapPublication --class-path build/bytecode-examples --json'
```

Allocations are charged permanently to setup or the allocating actor, including after escape and loss
of reachability. Identities are namespace plus sequence and are never renumbered/reused. A failed
multidimensional allocation retains earlier successful dimensions in cutoff evidence. No actor is
frozen after exhaustion: that entire prefix ends and sibling alternatives continue. Each object costs
one header cell plus inherited instance fields; each array costs one header plus length elements.
Unknown reachability is shared; sharing is irreversible within a run. This implementation conservatively
keeps all field/array accesses and allocations as scheduling boundaries, including local heap accesses.
Local arithmetic/transport still batches; REFERENCE and BATCHED use one executor.

The exception profile also supports ordered typed/catch-all handlers, rethrow, compiled finally and
try-with-resources using interpreted application `AutoCloseable.close` callbacks. Throwable,
Exception, RuntimeException and selected VM exception constructors retain message/cause/suppression
state. String literals and String ConstantValue fields are interned immutable UTF-16 payloads;
message identity is preserved, but String operations outside Spec97’s finite registry and general JDK execution remain unsupported.
Unknown implicit VM message inspection rejects before exploration. In particular, a catch block
calling `getMessage` on an implicit null/division fault is unsupported. Conservative joins can also
reject an explicit message whose receiver origin is unknown; a statically typed application exception
subclass or a proven straight-line explicit allocation avoids that ambiguity.

`ResourceCleanup.java` preserves the body failure, closes two resources in reverse order and retains
their ordered suppressed failures. Its FINAL check passes:

```sh
javac --release 17 -g -cp build/libs/interleave-0.1.0.jar -d build/bytecode-examples examples/bytecode/ResourceCleanup.java
./gradlew --max-workers=1 -PpitestThreads=1 run --args='--bytecode examples.bytecode.ResourceCleanup --class-path build/bytecode-examples --json'
```

A Throwable costs six base cells plus inherited application fields and one cell per suppressed
reference. Appended suppression remains charged to the exception's original allocator, even when
another actor performs the call. Nonempty `getSuppressed` results allocate fresh arrays charged to the
caller; empty results share a bounded constant array. Constants consume setup cells without consuming
setup application-allocation counts or changing application identities. Strings cost a header, length
and one cell per UTF-16 unit. No target objects are garbage-collected or renumbered.

Trusted synchronized getters and suppression operations acquire the receiver monitor and can block or
deadlock. Entry/body/exit are separate events; full instruction fuel is checked before blocking.
`NullPointerException.getMessage` also acquires its receiver monitor for an explicit null message;
a non-null explicit message returns without that acquisition. Potential NPE getter targets and other
synchronizing intrinsics reject in checks. Constructor internal stack-trace synchronization is modeled,
but stack-trace APIs are unsupported.
Throwable `initCause`, cause-only platform constructors and application `fillInStackTrace` overrides
reject because they can invoke callbacks outside this narrow intrinsic contract. Error/LinkageError
metadata supports VM-fault ancestry and catches; it does not admit their arbitrary construction.

Current evidence uses schema3 (DFS), schema4 (CBS) or schema5 (requested DPOR), with profileSC5 or atomic profileSC6 and canonical state5. SC1/SC2 schema1 and SC3/SC4 schema2 JSON evidence remain displayable,
but current strict replay rejects older semantic identities. New cutoffs record the executing actor
and the charged budget owner separately; legacy absent ownership is never guessed. The source/JSON
model routes retain their existing semantics. [The96 ledger](../../docs/measurements/96-bytecode-exceptions.md)
records actual exception acceptance, measurements and the batching preservation argument; the95 ledger
retains the historical heap-profile evidence.

[The shared contract](../../docs/plans/bytecode-contract.md) defines the complete supported profile.
The [94B ledger](../../docs/measurements/94B-bytecode-concurrency.md) contains real reference/batched
measurements and the preservation argument. These examples establish no Java Memory Model coverage.

## Finite library profile

`CoreLibrary.java` clones a local array, appends to a local builder, publishes its immutable String
result and a cached Integer, then checks them through pure descriptors. Compile it with the same
explicit annotation classpath and select `--bytecode examples.bytecode.CoreLibrary`.

String payloads retain exact UTF-16 units. String copies are fresh; `toString` returns the receiver;
`concat("")` returns the receiver; boolean `String.valueOf` returns setup-interned `"true"`/`"false"`.
Integer caches are exactly−128..127; Byte/Short/Long/Character/Boolean use the fixed ranges in Spec97,
and Float/Double always allocate. Cache payloads cost setup cells, never actor allocations or sequences.
Object hashes use the specified stable identity encoding, while application equals/hashCode overrides
execute interpreted bytecode. No target callback is executed on the host.

A builder must remain local, including through every helper/dispatch path. Retaining one in the fixture,
a static or an array rejects during loading. Only immutable String results may publish. Clone is shallow
and preserves exact array type; a possibly concurrently written source rejects rather than pretending
its copy is an atomic snapshot. Conservative analysis may reject safe programs it cannot prove local.
StringConcatFactory recipes admit only the exact selected bootstrap, primitive/String operands and
primitive/String constants, with at most200 JVM argument slots; long/double each occupy two.
Object conversions, lambdas and other bootstraps remain unsupported.

Every intrinsic checks its complete invoke-plus-work fuel before selection. An omitted call preserves
operands, BCI, payloads, allocation sequence and counters. Result length/cell/allocation checks precede
result materialization. Concat preflight counts units without constructing a potentially huge result.
Schema3 widens `cutoff.required` to a long, still bounded to JSON's exact safe-integer range; class-file
and arity bounds keep real work well below it. Canonical state5 writes that field as64 bits. Native
object streams remain build-specific; older native cutoff records require their matching producer.
JSON legacy display/import remains supported, and strict replay requires current profile/artifact identity.

## Replay and transport

```java
import dev.samhb.interleave.InterleaveRunner;
import dev.samhb.interleave.TraceRecord;
import dev.samhb.interleave.format.BytecodeProgramLoader;
import dev.samhb.interleave.search.TraceReplayer;
import java.nio.file.Path;

var program = BytecodeProgramLoader.load(Path.of("build/bytecode-examples"),
    "examples.bytecode.LostUpdate");
var result = InterleaveRunner.builder().build().runBytecode(program);
var saved = result.failingTraces().getFirst().toJson();
var replayed = new TraceReplayer().replayBytecode(program, TraceRecord.fromJson(saved));
```

`TraceRecord.fromJson` imports only the distinct
BYTECODE schema and does not authenticate target execution; strict replay performs that check.
It rejects duplicate keys, conflicting fields, unknown schemas and scalar coercions, with limits of
16 Mi UTF-16 code units of JSON text, 64 nesting levels and one million JSON nodes. Tagged wide numeric values
are decimal strings or fixed-width lowercase raw-bit hex, including noncanonical NaNs and signed zero. Native Java streams are build-specific:
the current BYTECODE payload is versioned. Legacy JSON may omit budget ownership; older native records with an int `required` field
reject and require their matching producing build. Strict replay still requires the current
artifact/profile/limits.
Streams produced before the 94C field additions (including merged 94B at `6eb939e`) are outside the
compatible native shape. Export JSON using the producing build before upgrading; a source/declarative
record must continue through its existing consumer route. This importer accepts BYTECODE only.
Keep the original class files for cross-process replay; debug metadata is part of artifact identity.

The viewer accepts result JSON, report JSON or a standalone BYTECODE witness. It shows genuine
method/descriptor/BCI locations and optional compiler lines, monitor waits and exact omitted cutoff
operations. Viewer validation checks shape and precision; only Java strict replay authenticates the
record against an artifact. A completed witness is one execution, not an exhaustive PASS. A global
stop keeps its original INCOMPLETE verdict even if replay observes a completed or failed prefix.

Default actor fuel remains 256 instructions, separately from scheduling transitions. Loops/retries
can exhaust it; a modeled cutoff ends that prefix and leaves the result incomplete. Observer faults
or exhaustion are incomplete rather than actor violations. `maxStates` and `maxTime` are checker
limits; the time limit is checked at scheduling boundaries. The internal exact-store safety budget is
64 MiB of canonical key payloads, excluding JVM overhead. Heap delta in reports is an instantaneous
JVM measurement, not retained-memory evidence. The 94B tiny-fixture measurements justify retaining
provisional defaults, without establishing performance for larger programs.


## Context-bounded exploration

```sh
./gradlew --max-workers=1 -PpitestThreads=1 run --args='--bytecode examples.bytecode.LostUpdate --class-path build/bytecode-examples --strategy CONTEXT_BOUNDED --max-preemptions 1 --json'
./gradlew --max-workers=1 -PpitestThreads=1 run --args='--bytecode examples.bytecode.TwoLockDeadlock --class-path build/bytecode-examples --strategy CONTEXT_BOUNDED --max-preemptions 2 --iterative-deepening --json'
```

Library callers select `InterleaveRunner.builder().strategy(Strategy.CONTEXT_BOUNDED)` and optionally
`.maxPreemptions(k)` (default2) and `.iterativeDeepening(true)`. DFS remains the omitted strategy.
A switch away from an enabled prior actor costs one preemption. A forced switch after blocking or
termination costs zero; pending terminal events remain selectable. Preemption costs are calculated at production batched
scheduling boundaries, rather than individual bytecodes. Internal instruction-reference costs are
separate and are not assumed equivalent.

An over-bound choice yields an INCOMPLETE `PREEMPTION_BOUND` prefix with the omitted actor's real
method/BCI, selected bound and budget owner. That choice executes nothing and spends no actor fuel.
Other choices continue. Fuel exhaustion still ends its selected prefix rather than freezing an actor.
A real violation/deadlock remains a finding alongside incomplete prefixes. A resource interruption
never becomes a modeled cutoff. Bounds0 and above are accepted; negative/overflowed values and CBS
options on DFS reject before artifact loading.

With EXACT storage, each iteration has fresh exact state/context membership. External state/time limits cover the whole
iterative run; results retain the selected iteration's concrete evidence and report its actual bound.
The first observed failure bound is not a shortest schedule or an unconditional minimum after an
interruption. Schema4 adds CBS identity and bound while preserving DFS schema3 JSON. Strict replay
recomputes enabledness and cost, rejects over-bound executed choices, and authenticates unexecuted
omissions; the viewer validates shape and displays the strategy/bound but does not execute replay.
Old producer native streams remain specific to their library build; JSON is the portable route.


Select `--strategy DPOR` to request exact reduction. LostUpdate uses the admitted primitive fixture
profile; with EXACT storage, TwoLockDeadlock uses exact DFS fallback because monitor dependencies are not yet certified.
Reports show requested/effective traversal and a specific fallback reason. Loops, helpers/dispatch,
allocations, reference publication, exceptions and core-library operations also fall back, except
for `Object.<init>()V` during setup. Supported execution behavior stays available; a fallback is not
an input rejection. ALWAYS checks retain full branching. See the [Spec99 argument and measurements](../../docs/measurements/99-bytecode-dpor.md).

## Narrow sequentially consistent atomics

`AtomicCounter.java` uses interpreted `AtomicInteger.get` and strong `compareAndSet` to increment
from two fixed actors. Compile explicitly, then request DPOR to see its documented exact DFS fallback:

```sh
javac --release 17 -g -cp build/libs/interleave-0.1.0.jar -d build/bytecode-examples examples/bytecode/AtomicCounter.java
./gradlew --max-workers=1 -PpitestThreads=1 run --args='--bytecode examples.bytecode.AtomicCounter --class-path build/bytecode-examples --strategy DPOR --json'
```

AtomicInteger, AtomicBoolean and AtomicReference support only default/value constructors, `get`,
`set` and strong `compareAndSet`, with the exact descriptors in [Spec100](../../docs/specs/archive/05-bytecode-profile/100-bytecode-atomics.md#acceptance-criteria).
Each invocation is indivisible and costs two instruction-fuel units; failed CAS still reads and costs
two units. An allocation costs one allocation and two cells (header plus payload), permanently
charged to its allocator. AtomicReference compares identity, including null; successful replacements into a shared receiver
publish the complete reachable graph, while failed CAS never publishes its unused replacement.
Checks can read through `get`; constructors and mutations remain impure.

Programs with reachable atomic intrinsics use `BYTECODE-SC-6`; earlier non-atomic programs retain
`BYTECODE-SC-5` and their artifact fingerprints. Heap fields, reference aliases and exact resource
state travel through existing lossless snapshots and strict JSON/native replay. The payload schema
is unchanged. DFS and CBS support bounded retries. Cyclic DPOR requests report
`CYCLIC_OR_BACKWARD_CONTROL_FLOW`; acyclic atomic requests report `UNSUMMARIZED_ATOMIC_EFFECTS`,
both with effective DFS. Exhaustion ends the prefix and reports INCOMPLETE; it never freezes an actor.

This remains an SC interpreter, with no Java Memory Model coverage, weak CAS, callback update methods,
lazy/acquire/release/opaque accesses, fences or unrestricted JDK execution. See the
[implementation ledger](../../docs/measurements/100-bytecode-atomics.md) for verification and limits.

## Approximate bytecode storage

Bytecode still defaults to DFS with EXACT storage. Select BITSTATE explicitly to trade completeness
for one run-owned filter, while keeping the chosen strategy and any DPOR fallback:

```sh
./gradlew --max-workers=1 -PpitestThreads=1 run --args='--bytecode examples.bytecode.AtomicCounter --class-path build/bytecode-examples --strategy DPOR --store bitstate --bitstate-size 1000003 --bitstate-k 4 --json'
```

Library selection is `InterleaveRunner.builder().bytecodeBitstate(1_000_003, 4).build().runBytecode(program)`.
Bits and probes must be positive. This owned selection rejects ordinary `run(Program)`, arbitrary
properties/store callbacks and symmetry. `BenchmarkHarness` can select both stores and all supported
strategies explicitly; omitted filters retain DFS/EXACT. Static POR, symmetry and weak-memory bytecode
semantics remain unsupported.

A filter hit can suppress an unseen state, including a violation. No-failure results therefore say
APPROXIMATE_PASS, or INCOMPLETE when an actual cutoff/observer/resource stop was found. They never
claim exact absence. Real violations and deadlocks still have concrete strictly replayable schedules.
An extremely small filter can leave no concrete witness at all; reports/viewer retain artifact,
profile, selected strategy, fallback and approximate precision without manufacturing a completion.

The one filter encodes complete values/continuations and the selected strategy context. Each CBS
iteration starts fresh. Actual modeled cutoffs observed at earlier bounds remain in an approximate
iterative result if later filtering misses those paths; superseded preemption-bound omissions do not.
Filter settings and occupancy describe the selected final iteration. The bit budget covers membership,
not the target heap, active DFS stack, retained witnesses or total JVM memory. The checker preflights
rounded filter backing plus temporary probe storage against its separate safety budget.

Snapshots and trace schemas are unchanged; SC5/SC6 language/profile identities retain their existing
meaning. Result JSON adds `bytecodeStorage`; native TestResult streams remain build-specific. Older
EXACT JSON remains readable. A standalone trace records a concrete path but no originating store;
the viewer labels its store UNRECORDED rather than inferring an exhaustive run. See the
[zero-collision/product proof](../../docs/measurements/101-bytecode-bitstate.md) and
[pinned JPF experiment](../../docs/measurements/101-jpf-compatibility.md).
