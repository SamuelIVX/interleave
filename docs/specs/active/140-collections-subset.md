# Spec: Bounded Collections Subset (`F07`)

## Objective

Expand `interleave`'s bytecode admission profile to support a strictly bounded, descriptor-level subset of `java.util` collections without executing any JDK collection implementation on the host JVM. Stage 1 (this PR) admits `java.util.List` and `java.util.ArrayList` backed directly by `ObjectValue.elements` so aliasing, cross-actor mutation, canonical state encoding, and trace replay work seamlessly with existing heap machinery.

## Scope

- Package / Module: `interleave` / `src/main/java/dev/samhb/interleave/bytecode/`
- Modifies (Stage 1 — `List` / `ArrayList`, this PR):
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodeCollections.java` (new)
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodePlatform.java`
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodeIntrinsics.java`
  - `src/test/java/dev/samhb/interleave/bytecode/BytecodeCollectionsTest.java` (new)
  - `docs/guides/bytecode-authoring.md`
  - `docs/specs/active/140-collections-subset.md` (new)
- Modifies (Stage 3 — `Queue` / `Deque` / `ArrayDeque`, current PR):
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodeCollections.java`
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodePlatform.java`
  - `src/main/java/dev/samhb/interleave/bytecode/BytecodeLibraryAnalysis.java`
  - `src/main/java/dev/samhb/interleave/bytecode/OpcodeExecutor.java`
  - `src/test/java/dev/samhb/interleave/bytecode/BytecodeCollectionsTest.java`
  - `docs/guides/bytecode-authoring.md`
  - `docs/specs/active/140-collections-subset.md`
- Off-limits:
  - Host-JVM execution of `java.util` methods (`ArrayList`, `HashMap`, etc.).
  - `BytecodeLimits` public schema and `LibraryWorkBudget` shape-pinned classes (`BytecodeLibraryAnalysis`).
  - `BytecodeState` / `CanonicalEncoder` / `TraceReplayer` formats (reuses existing `ObjectValue.elements`).

## Non-Goals

- General `java.util` compatibility (no `Streams`, `Collections.*`, `Iterator`, `for-each`, `subList`, `remove(Object)`, `contains(Object)`, or `toArray()` in Stage 1).
- Modeling `ArrayList` internal resizing array copies or `RandomAccess` / `AbstractList` fields.
- Claiming `ArrayList` is thread-safe; concurrent unsynchronized mutation exposes races honestly.

## Invariants

1. **No host-JVM target execution:** every admitted `List`/`ArrayList` call executes strictly inside `BytecodeCollections.execute` over modeled `ObjectValue.elements`.
2. **Exact aliasing & sharing:** two `Ref` values pointing to the same `ArrayList` observe and mutate the exact same `ObjectValue.elements` list; canonical state bytes include the full ordered element payload.
3. **Fail-closed surface:** any `List` or `ArrayList` method outside the exact descriptor allowlist rejects at load time with `BC-UNSUPPORTED-PLATFORM-OP`.
4. **Permanent bounded accounting:** list length never exceeds `program.limits.maxArrayLength()`, and each element appended charges `1` cell permanently on the owning allocator namespace (`SETUP` or actor).

## Requirements

### Stage 1 — `List` / `ArrayList` (this PR)

1. WHEN a class constructs `new ArrayList<>()` or `new ArrayList<>(int initialCapacity)`, THE SYSTEM SHALL allocate a modeled `ArrayList` with empty `ObjectValue.elements`, rejecting negative `initialCapacity` with `IllegalArgumentException` and `initialCapacity > maxArrayLength` with cutoff `"ARRAY_LENGTH"`.
2. WHEN a class calls `add(Object)` or `add(int, Object)` on an admitted `ArrayList`, THE SYSTEM SHALL insert the element (shifting the tail for indexed insert), return `true` for `add(Object)`, enforce `0 <= index <= size` (`IndexOutOfBoundsException` otherwise), enforce `size < maxArrayLength` (cutoff `"ARRAY_LENGTH"`), and charge `1` heap cell permanently on the caller's allocator namespace.
3. WHEN a class calls `get(int)`, `set(int, Object)`, or `remove(int)`, THE SYSTEM SHALL enforce `0 <= index < size` (`IndexOutOfBoundsException` otherwise), return the element / previous element / removed element, and shift the tail on `remove(int)`.
4. WHEN a class calls `size()`, `isEmpty()`, or `clear()`, THE SYSTEM SHALL return the exact current element count, `size == 0`, or empty `ObjectValue.elements` respectively.
5. WHEN a class calls any admitted method through a `java.util.List` interface reference pointing at a modeled `ArrayList`, THE SYSTEM SHALL dispatch to the exact `BytecodeCollections` intrinsic body.
6. WHEN two actors concurrently access a shared `ArrayList`, THE SYSTEM SHALL preserve exact aliasing and sequentially consistent atomic intrinsic steps (exploring both insertion orderings on concurrent `add`, detecting compound check-then-act races such as `if (list.size() == 0) list.add(...)`, and keeping synchronized mutations consistent). Reference publication through `add` or `set` SHALL trigger sharedness refresh (`referencesChanged`).

### Stage 2 — `Map` / `HashMap` (merged in PR #222)

7. WHEN a class constructs `new HashMap<>()` or `new HashMap<>(int initialCapacity)`, THE SYSTEM SHALL allocate a modeled `HashMap` with empty interleaved `ObjectValue.elements`, rejecting negative capacity with `IllegalArgumentException` and `initialCapacity > maxArrayLength` with cutoff `"ARRAY_LENGTH"`.
8. WHEN a class calls `put`, `get`, `containsKey`, `remove`, `clear`, `size`, `isEmpty`, `hashCode`, or `equals` through `HashMap` or `Map`, THE SYSTEM SHALL execute deterministically over interleaved `[k, v]` pairs in `ObjectValue.elements`, enforcing `maxArrayLength / 2` entries (`"ARRAY_LENGTH"`), charging `2` heap cells per new entry (`"HEAP_CELLS"`), setting `referencesChanged = true` on `put`, bounding nested `equals`/`hashCode` recursion and node visits (`EQUALITY_BUDGET` cutoff, never a catchable exception), and checking dispatched ownership so subclass overrides are not silently replaced by structural collection equality. Mutable keys mutated after insertion are not modeled with insertion-time bucket hashes in Stage 2.

### Stage 3 — `Queue` / `Deque` / `ArrayDeque` (current PR)

9. WHEN a class constructs `new ArrayDeque<>()` or `new ArrayDeque<>(int initialCapacity)` and invokes admitted `Queue`/`Deque`/`ArrayDeque` operations (`addFirst`, `addLast`, `offer*`, `removeFirst`, `removeLast`, `poll*`, `peek*`, `push`, `pop`, `size`, `isEmpty`, `clear`), THE SYSTEM SHALL execute over `ObjectValue.elements`, reject `null` elements with modeled `NullPointerException`, throw modeled `NoSuchElementException` on empty `removeFirst`/`removeLast`/`pop`, enforce `maxArrayLength` and permanent `1`-cell charging, and propagate `referencesChanged` + `escaped` through `BytecodeCollections.isMutatingRefWrite`.

## Failure Modes & Edge Cases

1. WHEN `new ArrayList<>(n)` is called with `n < 0`, THE SYSTEM SHALL throw modeled `java/lang/IllegalArgumentException`.
2. WHEN `new ArrayList<>(n)` is called with `n > maxArrayLength`, THE SYSTEM SHALL end the prefix with cutoff `"ARRAY_LENGTH"` (never host OOM).
3. WHEN `add` is called on a list whose size equals `maxArrayLength`, THE SYSTEM SHALL end the prefix with cutoff `"ARRAY_LENGTH"` without mutating `ObjectValue.elements`.
4. WHEN `add` requires `1` heap cell and the caller's `heapCells` budget is exhausted, THE SYSTEM SHALL end the prefix with cutoff `"HEAP_CELLS"` without mutating `ObjectValue.elements`.
5. WHEN `get`, `set`, or `remove` receives `index < 0` or `index >= size`, or indexed `add` receives `index < 0` or `index > size`, THE SYSTEM SHALL throw modeled `java/lang/IndexOutOfBoundsException`.
6. WHEN a class invokes an unsupported `List`/`ArrayList` method (such as `iterator()`, `contains(Object)`, `remove(Object)`), THE SYSTEM SHALL reject at load time with `BC-UNSUPPORTED-PLATFORM-OP`.

## Acceptance Criteria

- `BytecodePlatform.ADMITTED` includes `"java/util/List"` and `"java/util/ArrayList"` (`"java/util/List"` excluded from `constructible`).
- `BytecodeCollectionsTest` verifies:
  - Constructor (`()V` and `(I)V` including negative capacity throwing `IllegalArgumentException`).
  - `add`, indexed `add`, `get`, `set`, `remove`, `size`, `isEmpty`, `clear`, and `List` interface dispatch matched against the JVM oracle.
  - `IndexOutOfBoundsException` for out-of-range `get`/`set`/`remove`/`add(int, Object)`.
  - Aliasing (`List a = new ArrayList(); List b = a;`) and `null` elements.
  - Concurrent synchronized and unsynchronized shared `ArrayList` exploration via `BytecodeExplorer`.
  - Cutoff behavior for `maxArrayLength` (`"ARRAY_LENGTH"`) and `actorHeapCells` (`"HEAP_CELLS"`).
  - Fail-closed load-time rejection of unsupported `ArrayList`/`List` methods (`iterator()`, `contains(Object)`).
- `spotlessCheck`, strict `javadoc`, `BytecodeDiagnosticsTest`, and the targeted `bytecode.*` suite pass on JDK 26.

## Design

- **`BytecodeCollections`:**
  - Admitted `java/util/ArrayList` descriptors: `<init>()V`, `<init>(I)V`, `size()I`, `isEmpty()Z`, `add(Ljava/lang/Object;)Z`, `add(ILjava/lang/Object;)V`, `get(I)Ljava/lang/Object;`, `set(ILjava/lang/Object;)Ljava/lang/Object;`, `remove(I)Ljava/lang/Object;`, `clear()V`, `hashCode()I`, `equals(Ljava/lang/Object;)Z` (required for closed-dispatch `Object` calls).
  - Admitted `java/util/List` interface descriptors: the same 8 non-constructor methods.
  - Storage: `object.elements` (already copied on `BytecodeState.copy()` and encoded by `BytecodeState.canonicalBytes()`).
  - Fuel cost (`BytecodeIntrinsics.plan`): `1 + additional`, where `add(int, Object)` and `remove(int)` charge `Math.max(1, size - index)`, `clear()` charges `Math.max(1, size)`, and all other admitted methods charge `2`.
  - Note on `pure(id)`: returns `true` for non-mutating `size()` and `isEmpty()` so `@Check` observers can assert list cardinality; all mutating and element-indexing methods return `false`.
  - Bounds/cutoff ordering: validate `index` and `capacity < 0` before checking `maxArrayLength` / `heapCells` cutoffs so dynamic exceptions match JVM semantics on valid-sized lists.

## Current State

- `BytecodeState.ObjectValue.elements` is already copied on state clone and encoded in `BytecodeState.canonicalBytes()` for every `ObjectValue`. `[verified]`
- `BytecodePlatform.ADMITTED` previously contained no `java.util` collection types. `[verified]`
- `BytecodeIntrinsics.plan` and `execute` already handle owner-scoped intrinsic dispatch with linear fuel preflight. `[verified]`
- `BytecodeCollections` handles exact descriptor-level `ArrayList` and `List` dispatch without touching any shape-pinned class. `[verified]`

## Tests

- `arrayListOperationsAndListDispatchMatchJvm (R1–R5)` — covers `()V`, `(I)V`, `add`, `add(int, Object)`, `get`, `set`, `remove`, `size`, `isEmpty`, `clear`, `null` elements, aliasing, and `List` interface dispatch against the JVM oracle.
- `boundsAndNegativeCapacityExceptionsMatchJvm (R1, R2, R3, FM1, FM5)` — covers negative capacity `IllegalArgumentException` and out-of-range `IndexOutOfBoundsException` across `add`, `get`, `set`, and `remove`.
- `arrayLengthAndHeapCellsCutoffsEnforced (R1, R2, FM2, FM3, FM4)` — verifies `"ARRAY_LENGTH"` and `"HEAP_CELLS"` cutoffs at exact boundaries without partial mutation.
- `sharedArrayListAcrossActorsSynchronized (R6)` — verifies synchronized `log.add` across two actors always completes with `size == 2` and passes `@Check(when = Check.When.FINAL)`.
- `sharedArrayListCheckThenActDetectsRaceUnsynchronized (R6)` — verifies unsynchronized `if (log.size() == 0) log.add(...)` exposes the `size == 2` race witness, while the synchronized variant stays at `size == 1`.
- `addAndSetPublishReferencedObjectFields (R6)` — verifies newly allocated objects published via `add` or `set` on a shared `ArrayList` are marked `shared == true` with normalized fields preserved.
- `uninitializedArrayListSubclassFailsWithModeledException (FM)` — verifies a crafted `ArrayList` subclass skipping `ArrayList.<init>()` throws modeled `IllegalStateException` instead of a host `NullPointerException`.
- `unsupportedCollectionMethodsRejectFailClosed (FM6)` — verifies `iterator()` and `contains(Object)` reject at load time with `UNSUPPORTED`.

## Constraints

- Dependencies: Spec 139 (`docs/specs/active/139-compiler-constructs.md`, `F06`) merged in PRs #213–#219.
- Backward compatibility: Existing models without `java.util.List` / `ArrayList` keep identical digests and behavior.
- Oracle Contract: Single-threaded operation results and exceptions match the JDK 26 JVM oracle.
