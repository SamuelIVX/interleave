/**
 * Bounded, descriptor-level {@code java.util.List}/{@code ArrayList} and {@code java.util.Map}/{@code HashMap}
 * intrinsics (Spec 140 / {@code F07}); no target JDK collection code executes on the host JVM.
 */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.bytecode.BytecodeState.*;

import java.util.ArrayList;
import java.util.Set;

/**
 * Models {@code java.util.ArrayList} and {@code java.util.HashMap} backed directly by
 * {@code ObjectValue.elements} so aliasing, concurrent mutation, canonical state encoding, and
 * trace replay reuse existing heap machinery.
 */
final class BytecodeCollections {
    /** Maximum recursion depth for nested collection {@code equals}/{@code hashCode}. */
    private static final int MAX_EQUALITY_DEPTH = 16;
    /** Maximum node visits across one nested collection {@code equals}/{@code hashCode} call (prevents DAG blowup). */
    private static final int MAX_EQUALITY_VISITS = 256;

    /** Internal control signal converted to a resource cutoff instead of a catchable target exception. */
    private static final class BudgetExhausted extends RuntimeException {}

    /** Dispatched equality declaration whose modeled structural semantics are safe to reuse. */
    private static final BytecodeMethod.Id OBJECT_EQUALS =
            new BytecodeMethod.Id("java/lang/Object", "equals", "(Ljava/lang/Object;)Z");
    /** Dispatched hash declaration whose modeled structural semantics are safe to reuse. */
    private static final BytecodeMethod.Id OBJECT_HASH = new BytecodeMethod.Id("java/lang/Object", "hashCode", "()I");
    /** Non-constructor operations admitted on both {@code java/util/ArrayList} and {@code java/util/List}. */
    private static final Set<String> LIST_OPS = Set.of(
            "size()I",
            "isEmpty()Z",
            "add(Ljava/lang/Object;)Z",
            "add(ILjava/lang/Object;)V",
            "get(I)Ljava/lang/Object;",
            "set(ILjava/lang/Object;)Ljava/lang/Object;",
            "remove(I)Ljava/lang/Object;",
            "clear()V",
            "hashCode()I",
            "equals(Ljava/lang/Object;)Z");
    /** Constructors admitted on {@code java/util/ArrayList}. */
    private static final Set<String> ARRAY_LIST_CTORS = Set.of("<init>()V", "<init>(I)V");
    /** Non-constructor operations admitted on both {@code java/util/HashMap} and {@code java/util/Map}. */
    private static final Set<String> MAP_OPS = Set.of(
            "size()I",
            "isEmpty()Z",
            "put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
            "get(Ljava/lang/Object;)Ljava/lang/Object;",
            "containsKey(Ljava/lang/Object;)Z",
            "remove(Ljava/lang/Object;)Ljava/lang/Object;",
            "clear()V",
            "hashCode()I",
            "equals(Ljava/lang/Object;)Z");
    /** Constructors admitted on {@code java/util/HashMap}. */
    private static final Set<String> HASH_MAP_CTORS = Set.of("<init>()V", "<init>(I)V");
    /** Non-constructor operations admitted on {@code java/util/ArrayDeque} and {@code Deque}/{@code Queue}. */
    private static final Set<String> DEQUE_OPS = Set.of(
            "size()I",
            "isEmpty()Z",
            "clear()V",
            "addFirst(Ljava/lang/Object;)V",
            "addLast(Ljava/lang/Object;)V",
            "offer(Ljava/lang/Object;)Z",
            "offerFirst(Ljava/lang/Object;)Z",
            "offerLast(Ljava/lang/Object;)Z",
            "removeFirst()Ljava/lang/Object;",
            "removeLast()Ljava/lang/Object;",
            "poll()Ljava/lang/Object;",
            "pollFirst()Ljava/lang/Object;",
            "pollLast()Ljava/lang/Object;",
            "peek()Ljava/lang/Object;",
            "peekFirst()Ljava/lang/Object;",
            "peekLast()Ljava/lang/Object;",
            "push(Ljava/lang/Object;)V",
            "pop()Ljava/lang/Object;");
    /** Constructors admitted on {@code java/util/ArrayDeque}. */
    private static final Set<String> ARRAY_DEQUE_CTORS = Set.of("<init>()V", "<init>(I)V");
    /** Mutating operations that can publish a new reference into shared collection storage. */
    private static final Set<String> REF_WRITE_OPS =
            Set.of("add", "set", "put", "addFirst", "addLast", "offer", "offerFirst", "offerLast", "push");
    /** Element-reading operations whose return value may alias a previously stored array or object. */
    private static final Set<String> REF_READ_OPS = Set.of(
            "get",
            "set",
            "put",
            "peek",
            "peekFirst",
            "peekLast",
            "poll",
            "pollFirst",
            "pollLast",
            "remove",
            "removeFirst",
            "removeLast",
            "pop");

    /** Prevents instantiation of this static intrinsic module. */
    private BytecodeCollections() {}

    /**
     * Tests whether {@code id} is an exact admitted {@code List}/{@code ArrayList} or
     * {@code Map}/{@code HashMap} operation (including inherited {@code AbstractMap} equality/hash).
     *
     * @param id resolved method identity
     * @return {@code true} for admitted collection constructors and methods
     */
    static boolean handles(BytecodeMethod.Id id) {
        if (id == null) return false;
        String sig = id.name() + id.descriptor();
        if (id.owner().equals("java/util/ArrayList")) {
            return ARRAY_LIST_CTORS.contains(sig) || LIST_OPS.contains(sig);
        }
        if (id.owner().equals("java/util/List")) return LIST_OPS.contains(sig);
        if (id.owner().equals("java/util/HashMap")) {
            return HASH_MAP_CTORS.contains(sig) || MAP_OPS.contains(sig);
        }
        if (id.owner().equals("java/util/AbstractMap")) {
            return sig.equals("hashCode()I") || sig.equals("equals(Ljava/lang/Object;)Z");
        }
        if (id.owner().equals("java/util/Map")) return MAP_OPS.contains(sig);
        if (id.owner().equals("java/util/ArrayDeque")) {
            return ARRAY_DEQUE_CTORS.contains(sig) || DEQUE_OPS.contains(sig);
        }
        if (id.owner().equals("java/util/Collection")) {
            return sig.equals("size()I") || sig.equals("isEmpty()Z") || sig.equals("clear()V");
        }
        return (id.owner().equals("java/util/Deque") || id.owner().equals("java/util/Queue"))
                && DEQUE_OPS.contains(sig);
    }

    /**
     * Tests whether {@code id} can publish a reference argument into shared collection storage.
     *
     * @param id admitted collection method identity
     * @return {@code true} for {@code add}, {@code set}, {@code put}, {@code addFirst}, {@code addLast},
     *     {@code offer}, {@code offerFirst}, {@code offerLast}, or {@code push}
     */
    static boolean isMutatingRefWrite(BytecodeMethod.Id id) {
        return id != null && REF_WRITE_OPS.contains(id.name());
    }

    /**
     * Tests whether {@code id} returns a stored element from an admitted collection.
     *
     * @param id admitted collection method identity
     * @return {@code true} for {@code get}, {@code peek*}, {@code poll*}, {@code remove*}, or {@code pop}
     */
    static boolean isElementRead(BytecodeMethod.Id id) {
        return id != null && REF_READ_OPS.contains(id.name());
    }

    /**
     * Computes additional fuel beyond the base invoke unit (linear in shifted, cleared, or scanned elements).
     *
     * @param state committed heap
     * @param call prepared intrinsic call
     * @return non-negative additional work cost
     */
    static int additionalCost(BytecodeState state, BytecodeIntrinsics.Call call) {
        var receiver = call.receiver();
        if (receiver == null || receiver.equals(NULL)) return 1;
        var object = state.heap.get(receiver);
        if (object == null || object.elements == null) return 1;
        String name = call.method().name();
        int size = object.elements.size();
        if (isMap(call.method().owner())) {
            int entries = size / 2;
            if (name.equals("size") || name.equals("isEmpty")) return 1;
            if (name.equals("equals")) {
                var other = (Ref) call.arguments().getFirst();
                if (!other.equals(NULL)) {
                    var otherObj = state.heap.get(other);
                    if (otherObj != null && otherObj.elements != null) {
                        return Math.max(1, entries * Math.max(1, otherObj.elements.size() / 2));
                    }
                }
                return 1;
            }
            return Math.max(1, entries);
        }
        if (name.equals("clear") || name.equals("hashCode")) return Math.max(1, size);
        if (isDeque(call.method().owner())
                && (name.equals("addFirst")
                        || name.equals("push")
                        || name.equals("offerFirst")
                        || name.equals("removeFirst")
                        || name.equals("pop")
                        || name.equals("poll")
                        || name.equals("pollFirst"))) {
            return Math.max(1, size);
        }
        if (name.equals("equals")) {
            var other = (Ref) call.arguments().getFirst();
            if (!other.equals(NULL)) {
                var otherObj = state.heap.get(other);
                if (otherObj != null && otherObj.elements != null) {
                    return Math.max(1, Math.min(size, otherObj.elements.size()));
                }
            }
            return 1;
        }
        if ((name.equals("add") || name.equals("remove"))
                && call.method().descriptor().startsWith("(I")) {
            int index = ((Int) call.arguments().getFirst()).value();
            if (index >= 0 && index <= size) return Math.max(1, size - index);
        }
        return 1;
    }

    /**
     * Applies one admitted {@code ArrayList}/{@code List} or {@code HashMap}/{@code Map} operation
     * on the modeled heap with permanent allocator accounting and bounded {@code maxArrayLength} enforcement.
     *
     * @param program frozen limits and metadata
     * @param state owned execution state
     * @param execution active caller execution for cutoff/cell accounting
     * @param owner caller namespace
     * @param call prepared intrinsic call
     * @return method return value, modeled {@link BytecodeState#NULL}, or Java {@code null} for {@code void}/cutoff
     * @throws OpcodeExecutor.Trap for modeled {@code IllegalArgumentException}, {@code IndexOutOfBoundsException},
     *     or {@code IllegalStateException} (uninitialized subclass storage)
     */
    static Value execute(
            BytecodeProgram program,
            BytecodeState state,
            Execution execution,
            int owner,
            BytecodeIntrinsics.Call call) {
        var object = OpcodeExecutor.object(state, call.receiver());
        var id = call.method();
        var args = call.arguments();
        String name = id.name();
        var frame = execution.frames.getLast();
        if (name.equals("<init>")) {
            if (id.descriptor().equals("(I)V")) {
                int initialCapacity = ((Int) args.getFirst()).value();
                if (initialCapacity < 0 && !isDeque(id.owner())) {
                    throw new OpcodeExecutor.Trap("java/lang/IllegalArgumentException", null);
                }
                if (initialCapacity > program.limits.maxArrayLength()) {
                    OpcodeExecutor.cutoff(
                            execution,
                            frame,
                            owner,
                            "ARRAY_LENGTH",
                            program.limits.maxArrayLength(),
                            initialCapacity,
                            program.limits.maxArrayLength());
                    return null;
                }
            }
            object.elements = new ArrayList<>();
            object.initialized = true;
            return null;
        }
        var elements = object.elements;
        if (elements == null) {
            throw new OpcodeExecutor.Trap("java/lang/IllegalStateException", null);
        }
        if (isMap(id.owner())) {
            return executeMap(program, state, execution, owner, call, elements);
        }
        if (isDeque(id.owner()) || id.owner().equals("java/util/Collection")) {
            return executeDeque(program, state, execution, owner, call, elements);
        }
        return switch (name) {
            case "size" -> new Int(elements.size());
            case "isEmpty" -> new Int(elements.isEmpty() ? 1 : 0);
            case "clear" -> {
                elements.clear();
                yield null;
            }
            case "hashCode" -> {
                int[] visits = {MAX_EQUALITY_VISITS};
                try {
                    int hash = 1;
                    for (Value element : elements) {
                        hash = 31 * hash + elementHash(program, state, element, 0, visits);
                    }
                    yield new Int(hash);
                } catch (BudgetExhausted exhausted) {
                    OpcodeExecutor.cutoff(execution, frame, owner, "EQUALITY_BUDGET", MAX_EQUALITY_VISITS, 1, 0);
                    yield null;
                }
            }
            case "equals" -> {
                var other = (Ref) args.getFirst();
                if (other.equals(call.receiver())) yield new Int(1);
                if (other.equals(NULL)) yield new Int(0);
                var otherObj = state.heap.get(other);
                if (otherObj == null
                        || otherObj.elements == null
                        || !usesModeledListEquals(program, otherObj.type)
                        || elements.size() != otherObj.elements.size()) {
                    yield new Int(0);
                }
                int[] visits = {MAX_EQUALITY_VISITS};
                try {
                    boolean equal = true;
                    for (int i = 0; i < elements.size(); i++) {
                        if (!elementEquals(program, state, elements.get(i), otherObj.elements.get(i), 0, visits)) {
                            equal = false;
                            break;
                        }
                    }
                    yield new Int(equal ? 1 : 0);
                } catch (BudgetExhausted exhausted) {
                    OpcodeExecutor.cutoff(execution, frame, owner, "EQUALITY_BUDGET", MAX_EQUALITY_VISITS, 1, 0);
                    yield null;
                }
            }
            case "get" -> {
                int index = ((Int) args.getFirst()).value();
                checkElementIndex(index, elements.size());
                yield elements.get(index);
            }
            case "set" -> {
                int index = ((Int) args.getFirst()).value();
                checkElementIndex(index, elements.size());
                yield elements.set(index, args.get(1));
            }
            case "remove" -> {
                int index = ((Int) args.getFirst()).value();
                checkElementIndex(index, elements.size());
                yield elements.remove(index);
            }
            case "add" -> {
                boolean indexed = id.descriptor().startsWith("(I");
                int index = indexed ? ((Int) args.getFirst()).value() : elements.size();
                if (indexed && (index < 0 || index > elements.size())) {
                    throw new OpcodeExecutor.Trap("java/lang/IndexOutOfBoundsException", null);
                }
                if (elements.size() >= program.limits.maxArrayLength()) {
                    OpcodeExecutor.cutoff(
                            execution,
                            frame,
                            owner,
                            "ARRAY_LENGTH",
                            program.limits.maxArrayLength(),
                            elements.size() + 1,
                            program.limits.maxArrayLength());
                    yield null;
                }
                int cellLimit = owner == SETUP ? program.limits.setupHeapCells() : program.limits.actorHeapCells();
                if (execution.cells >= cellLimit) {
                    OpcodeExecutor.cutoff(execution, frame, owner, "HEAP_CELLS", cellLimit, 1, 0);
                    yield null;
                }
                execution.cells++;
                Value element = indexed ? args.get(1) : args.getFirst();
                elements.add(index, element);
                yield indexed ? null : new Int(1);
            }
            default -> throw new IllegalStateException("Unexpected collection intrinsic: " + id);
        };
    }

    /** Delegated {@code ArrayDeque} methods whose subclass overrides would be bypassed by alias intrinsics. */
    private static final Set<String> DEQUE_DELEGATES = Set.of(
            "addFirst(Ljava/lang/Object;)V",
            "addLast(Ljava/lang/Object;)V",
            "offerFirst(Ljava/lang/Object;)Z",
            "offerLast(Ljava/lang/Object;)Z",
            "removeFirst()Ljava/lang/Object;",
            "pollFirst()Ljava/lang/Object;",
            "pollLast()Ljava/lang/Object;",
            "peekFirst()Ljava/lang/Object;");

    /**
     * Rejects {@code ArrayDeque} subclasses that override delegated target methods (such as
     * {@code addFirst} called by {@code push}) because alias intrinsics execute directly.
     *
     * @param type application class model
     * @param hierarchy closed hierarchy metadata
     * @throws BytecodeLoadException with {@code UNSUPPORTED} when a delegated method is overridden
     */
    static void validateArrayDequeSubclass(java.lang.classfile.ClassModel type, BytecodeHierarchy hierarchy) {
        String name = type.thisClass().asInternalName();
        if (name.equals("java/util/ArrayDeque") || !hierarchy.assignable(name, "java/util/ArrayDeque")) return;
        for (var method : type.methods()) {
            String sig = method.methodName().stringValue() + method.methodType().stringValue();
            if (DEQUE_DELEGATES.contains(sig)) {
                throw BytecodeLoader.problem(
                        "UNSUPPORTED",
                        "Unsupported platform operation " + name + "." + sig + " (overrides ArrayDeque delegate)",
                        null);
            }
        }
    }

    /** Tests whether an owner type belongs to the admitted {@code ArrayDeque}/{@code Deque}/{@code Queue} family. */
    private static boolean isDeque(String owner) {
        return owner.equals("java/util/ArrayDeque")
                || owner.equals("java/util/Deque")
                || owner.equals("java/util/Queue");
    }

    /**
     * Executes one admitted {@code ArrayDeque}/{@code Deque}/{@code Queue} (or {@code Collection}
     * {@code size}/{@code isEmpty}/{@code clear}) operation directly over {@code elements}, which aliases
     * modeled collection storage. {@code owner} selects the charged allocator namespace ({@code SETUP} or
     * actor); cutoffs ({@code ARRAY_LENGTH}/{@code HEAP_CELLS}) update {@code execution} without mutating
     * {@code elements}. Rejects {@code null} elements with modeled {@code NullPointerException} and empty
     * {@code removeFirst}/{@code removeLast}/{@code pop} with modeled {@code NoSuchElementException}.
     * Distinguishes modeled {@link BytecodeState#NULL} (empty {@code poll*}/{@code peek*}) from Java
     * {@code null} ({@code void} returns and cutoffs).
     */
    private static Value executeDeque(
            BytecodeProgram program,
            BytecodeState state,
            Execution execution,
            int owner,
            BytecodeIntrinsics.Call call,
            java.util.List<Value> elements) {
        var id = call.method();
        var args = call.arguments();
        var frame = execution.frames.getLast();
        String name = id.name();
        return switch (name) {
            case "size" -> new Int(elements.size());
            case "isEmpty" -> new Int(elements.isEmpty() ? 1 : 0);
            case "clear" -> {
                elements.clear();
                yield null;
            }
            case "peek", "peekFirst" -> elements.isEmpty() ? NULL : elements.getFirst();
            case "peekLast" -> elements.isEmpty() ? NULL : elements.getLast();
            case "poll", "pollFirst" -> elements.isEmpty() ? NULL : elements.removeFirst();
            case "pollLast" -> elements.isEmpty() ? NULL : elements.removeLast();
            case "removeFirst", "pop" -> {
                if (elements.isEmpty()) throw new OpcodeExecutor.Trap("java/util/NoSuchElementException", null);
                yield elements.removeFirst();
            }
            case "removeLast" -> {
                if (elements.isEmpty()) throw new OpcodeExecutor.Trap("java/util/NoSuchElementException", null);
                yield elements.removeLast();
            }
            case "addFirst", "push", "addLast", "offer", "offerFirst", "offerLast" -> {
                Value element = args.getFirst();
                if (element.equals(NULL)) throw new OpcodeExecutor.Trap("java/lang/NullPointerException", null);
                if (elements.size() >= program.limits.maxArrayLength()) {
                    OpcodeExecutor.cutoff(
                            execution,
                            frame,
                            owner,
                            "ARRAY_LENGTH",
                            program.limits.maxArrayLength(),
                            elements.size() + 1,
                            program.limits.maxArrayLength());
                    yield null;
                }
                int cellLimit = owner == SETUP ? program.limits.setupHeapCells() : program.limits.actorHeapCells();
                if (execution.cells >= cellLimit) {
                    OpcodeExecutor.cutoff(execution, frame, owner, "HEAP_CELLS", cellLimit, 1, 0);
                    yield null;
                }
                execution.cells++;
                boolean front = name.equals("addFirst") || name.equals("push") || name.equals("offerFirst");
                if (front) elements.addFirst(element);
                else elements.addLast(element);
                yield name.startsWith("offer") ? new Int(1) : null;
            }
            default -> throw new IllegalStateException("Unexpected deque intrinsic: " + id);
        };
    }

    /** Tests whether an owner type belongs to the admitted {@code Map}/{@code HashMap} family. */
    private static boolean isMap(String owner) {
        return owner.equals("java/util/Map")
                || owner.equals("java/util/HashMap")
                || owner.equals("java/util/AbstractMap");
    }

    /**
     * Executes one admitted {@code Map}/{@code HashMap} operation over interleaved {@code [k, v]} pairs
     * in {@code elements} (precondition: even length). New entries charge {@code 2} heap cells permanently
     * to {@code owner}'s namespace ({@code SETUP} or actor) and trigger {@code ARRAY_LENGTH}/{@code HEAP_CELLS}
     * cutoffs before mutating storage. Recursive equality/hash exhaustion triggers an {@code EQUALITY_BUDGET}
     * cutoff rather than a catchable exception. Distinguishes modeled {@link BytecodeState#NULL} (returned for
     * absent keys or stored {@code null} values) from Java {@code null} (returned for {@code void} or cutoffs).
     */
    private static Value executeMap(
            BytecodeProgram program,
            BytecodeState state,
            Execution execution,
            int owner,
            BytecodeIntrinsics.Call call,
            java.util.List<Value> elements) {
        var id = call.method();
        var args = call.arguments();
        var frame = execution.frames.getLast();
        return switch (id.name()) {
            case "size" -> new Int(elements.size() / 2);
            case "isEmpty" -> new Int(elements.isEmpty() ? 1 : 0);
            case "clear" -> {
                elements.clear();
                yield null;
            }
            case "containsKey" -> {
                int[] visits = {MAX_EQUALITY_VISITS};
                try {
                    yield new Int(findKeyIndex(program, state, elements, args.getFirst(), 0, visits) >= 0 ? 1 : 0);
                } catch (BudgetExhausted exhausted) {
                    OpcodeExecutor.cutoff(execution, frame, owner, "EQUALITY_BUDGET", MAX_EQUALITY_VISITS, 1, 0);
                    yield null;
                }
            }
            case "get" -> {
                int[] visits = {MAX_EQUALITY_VISITS};
                try {
                    int idx = findKeyIndex(program, state, elements, args.getFirst(), 0, visits);
                    yield idx < 0 ? NULL : elements.get(idx + 1);
                } catch (BudgetExhausted exhausted) {
                    OpcodeExecutor.cutoff(execution, frame, owner, "EQUALITY_BUDGET", MAX_EQUALITY_VISITS, 1, 0);
                    yield null;
                }
            }
            case "remove" -> {
                int[] visits = {MAX_EQUALITY_VISITS};
                int idx;
                try {
                    idx = findKeyIndex(program, state, elements, args.getFirst(), 0, visits);
                } catch (BudgetExhausted exhausted) {
                    OpcodeExecutor.cutoff(execution, frame, owner, "EQUALITY_BUDGET", MAX_EQUALITY_VISITS, 1, 0);
                    yield null;
                }
                if (idx < 0) yield NULL;
                Value prev = elements.get(idx + 1);
                elements.remove(idx + 1);
                elements.remove(idx);
                yield prev;
            }
            case "put" -> {
                Value key = args.getFirst();
                Value value = args.get(1);
                int[] visits = {MAX_EQUALITY_VISITS};
                int idx;
                try {
                    idx = findKeyIndex(program, state, elements, key, 0, visits);
                } catch (BudgetExhausted exhausted) {
                    OpcodeExecutor.cutoff(execution, frame, owner, "EQUALITY_BUDGET", MAX_EQUALITY_VISITS, 1, 0);
                    yield null;
                }
                if (idx >= 0) {
                    yield elements.set(idx + 1, value);
                }
                if (elements.size() + 2 > program.limits.maxArrayLength()) {
                    OpcodeExecutor.cutoff(
                            execution,
                            frame,
                            owner,
                            "ARRAY_LENGTH",
                            program.limits.maxArrayLength(),
                            elements.size() + 2,
                            program.limits.maxArrayLength());
                    yield null;
                }
                int cellLimit = owner == SETUP ? program.limits.setupHeapCells() : program.limits.actorHeapCells();
                if (execution.cells + 2 > cellLimit) {
                    OpcodeExecutor.cutoff(
                            execution, frame, owner, "HEAP_CELLS", cellLimit, 2, cellLimit - execution.cells);
                    yield null;
                }
                execution.cells += 2;
                elements.add(key);
                elements.add(value);
                yield NULL;
            }
            case "hashCode" -> {
                int[] visits = {MAX_EQUALITY_VISITS};
                try {
                    int hash = 0;
                    for (int i = 0; i < elements.size(); i += 2) {
                        hash += elementHash(program, state, elements.get(i), 0, visits)
                                ^ elementHash(program, state, elements.get(i + 1), 0, visits);
                    }
                    yield new Int(hash);
                } catch (BudgetExhausted exhausted) {
                    OpcodeExecutor.cutoff(execution, frame, owner, "EQUALITY_BUDGET", MAX_EQUALITY_VISITS, 1, 0);
                    yield null;
                }
            }
            case "equals" -> {
                var other = (Ref) args.getFirst();
                if (other.equals(call.receiver())) yield new Int(1);
                if (other.equals(NULL)) yield new Int(0);
                var otherObj = state.heap.get(other);
                if (otherObj == null
                        || otherObj.elements == null
                        || !usesModeledMapEquals(program, otherObj.type)
                        || elements.size() != otherObj.elements.size()) {
                    yield new Int(0);
                }
                int[] visits = {MAX_EQUALITY_VISITS};
                try {
                    boolean equal = true;
                    for (int i = 0; i < elements.size(); i += 2) {
                        int otherIdx = findKeyIndex(program, state, otherObj.elements, elements.get(i), 0, visits);
                        if (otherIdx < 0
                                || !elementEquals(
                                        program,
                                        state,
                                        elements.get(i + 1),
                                        otherObj.elements.get(otherIdx + 1),
                                        0,
                                        visits)) {
                            equal = false;
                            break;
                        }
                    }
                    yield new Int(equal ? 1 : 0);
                } catch (BudgetExhausted exhausted) {
                    OpcodeExecutor.cutoff(execution, frame, owner, "EQUALITY_BUDGET", MAX_EQUALITY_VISITS, 1, 0);
                    yield null;
                }
            }
            default -> throw new IllegalStateException("Unexpected map intrinsic: " + id);
        };
    }

    /** Returns whether {@code type} inherits the modeled {@code ArrayList}/{@code AbstractList} {@code equals}. */
    private static boolean usesModeledListEquals(BytecodeProgram program, String type) {
        if (!program.hierarchy.assignable(type, "java/util/ArrayList")) return false;
        var resolved = program.hierarchy.dispatch(type, OBJECT_EQUALS);
        return resolved.owner().equals("java/util/ArrayList")
                || resolved.owner().equals("java/util/AbstractList");
    }

    /** Returns whether {@code type} inherits the modeled {@code ArrayList}/{@code AbstractList} {@code hashCode}. */
    private static boolean usesModeledListHash(BytecodeProgram program, String type) {
        if (!program.hierarchy.assignable(type, "java/util/ArrayList")) return false;
        var resolved = program.hierarchy.dispatch(type, OBJECT_HASH);
        return resolved.owner().equals("java/util/ArrayList")
                || resolved.owner().equals("java/util/AbstractList");
    }

    /** Returns whether {@code type} inherits the modeled {@code HashMap}/{@code AbstractMap} {@code equals}. */
    private static boolean usesModeledMapEquals(BytecodeProgram program, String type) {
        if (!program.hierarchy.assignable(type, "java/util/HashMap")) return false;
        var resolved = program.hierarchy.dispatch(type, OBJECT_EQUALS);
        return resolved.owner().equals("java/util/HashMap") || resolved.owner().equals("java/util/AbstractMap");
    }

    /** Returns whether {@code type} inherits the modeled {@code HashMap}/{@code AbstractMap} {@code hashCode}. */
    private static boolean usesModeledMapHash(BytecodeProgram program, String type) {
        if (!program.hierarchy.assignable(type, "java/util/HashMap")) return false;
        var resolved = program.hierarchy.dispatch(type, OBJECT_HASH);
        return resolved.owner().equals("java/util/HashMap") || resolved.owner().equals("java/util/AbstractMap");
    }

    /** Finds the index of {@code key} in interleaved key/value storage, or {@code -1} if absent. */
    private static int findKeyIndex(
            BytecodeProgram program,
            BytecodeState state,
            java.util.List<Value> elements,
            Value key,
            int depth,
            int[] visits) {
        for (int i = 0; i < elements.size(); i += 2) {
            if (elementEquals(program, state, elements.get(i), key, depth, visits)) return i;
        }
        return -1;
    }

    /** Consumes one recursive visit or throws {@link BudgetExhausted} to trigger an {@code EQUALITY_BUDGET} cutoff. */
    private static void chargeVisit(int depth, int[] visits) {
        if (depth > MAX_EQUALITY_DEPTH || --visits[0] < 0) {
            throw new BudgetExhausted();
        }
    }

    /** Deterministic bounded element hash supporting nested admitted collections without host callbacks. */
    private static int elementHash(BytecodeProgram program, BytecodeState state, Value value, int depth, int[] visits) {
        chargeVisit(depth, visits);
        if (!(value instanceof Ref ref) || ref.equals(NULL)) return 0;
        var obj = state.heap.get(ref);
        if (obj == null) return 0;
        if (obj.type.equals("java/lang/String"))
            return BytecodeStrings.text(state, ref).hashCode();
        var wrapper = BytecodeWrappers.kind(obj.type);
        if (wrapper != null) {
            var payload = obj.fields.get(BytecodeWrappers.VALUE);
            return wrapper.primitive().equals("Z")
                    ? ((Int) payload).value() == 0 ? 1237 : 1231
                    : BytecodeWrappers.hash(payload);
        }
        if (obj.elements != null && usesModeledListHash(program, obj.type)) {
            int hash = 1;
            for (Value e : obj.elements) hash = 31 * hash + elementHash(program, state, e, depth + 1, visits);
            return hash;
        }
        if (obj.elements != null && usesModeledMapHash(program, obj.type)) {
            int hash = 0;
            for (int i = 0; i < obj.elements.size(); i += 2) {
                hash += elementHash(program, state, obj.elements.get(i), depth + 1, visits)
                        ^ elementHash(program, state, obj.elements.get(i + 1), depth + 1, visits);
            }
            return hash;
        }
        return BytecodeIntrinsics.identityHash(ref);
    }

    /** Deterministic bounded element equality supporting nested admitted collections without host callbacks. */
    private static boolean elementEquals(
            BytecodeProgram program, BytecodeState state, Value a, Value b, int depth, int[] visits) {
        chargeVisit(depth, visits);
        if (a.equals(b)) return true;
        if (!(a instanceof Ref ra) || !(b instanceof Ref rb) || ra.equals(NULL) || rb.equals(NULL)) return false;
        var oa = state.heap.get(ra);
        var ob = state.heap.get(rb);
        if (oa == null || ob == null) return false;
        if (oa.type.equals("java/lang/String") && ob.type.equals("java/lang/String")) {
            return BytecodeStrings.text(state, ra).equals(BytecodeStrings.text(state, rb));
        }
        if (oa.type.equals(ob.type) && BytecodeWrappers.kind(oa.type) != null) {
            return BytecodeWrappers.equal(oa.fields.get(BytecodeWrappers.VALUE), ob.fields.get(BytecodeWrappers.VALUE));
        }
        if (oa.elements != null
                && ob.elements != null
                && usesModeledListEquals(program, oa.type)
                && usesModeledListEquals(program, ob.type)) {
            if (oa.elements.size() != ob.elements.size()) return false;
            for (int i = 0; i < oa.elements.size(); i++) {
                if (!elementEquals(program, state, oa.elements.get(i), ob.elements.get(i), depth + 1, visits))
                    return false;
            }
            return true;
        }
        if (oa.elements != null
                && ob.elements != null
                && usesModeledMapEquals(program, oa.type)
                && usesModeledMapEquals(program, ob.type)) {
            if (oa.elements.size() != ob.elements.size()) return false;
            for (int i = 0; i < oa.elements.size(); i += 2) {
                int idx = findKeyIndex(program, state, ob.elements, oa.elements.get(i), depth + 1, visits);
                if (idx < 0
                        || !elementEquals(
                                program, state, oa.elements.get(i + 1), ob.elements.get(idx + 1), depth + 1, visits)) {
                    return false;
                }
            }
            return true;
        }
        return false;
    }

    /** Throws modeled {@code IndexOutOfBoundsException} when {@code index} is outside {@code [0, size)}. */
    private static void checkElementIndex(int index, int size) {
        if (index < 0 || index >= size) {
            throw new OpcodeExecutor.Trap("java/lang/IndexOutOfBoundsException", null);
        }
    }
}
