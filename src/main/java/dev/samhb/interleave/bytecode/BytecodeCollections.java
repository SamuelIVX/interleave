/**
 * Bounded, descriptor-level {@code java.util.List} / {@code java.util.ArrayList} intrinsics
 * (Spec 140 Stage 1 / {@code F07}); no target JDK collection code executes on the host JVM.
 */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.bytecode.BytecodeState.*;

import java.util.ArrayList;
import java.util.Set;

/**
 * Models {@code java.util.ArrayList} backed directly by {@code ObjectValue.elements} so aliasing,
 * concurrent mutation, canonical state encoding, and trace replay reuse existing heap machinery.
 */
final class BytecodeCollections {
    /** Non-constructor operations admitted on both {@code java/util/ArrayList} and {@code java/util/List}. */
    private static final Set<String> LIST_OPS = Set.of(
            "size()I",
            "isEmpty()Z",
            "add(Ljava/lang/Object;)Z",
            "add(ILjava/lang/Object;)V",
            "get(I)Ljava/lang/Object;",
            "set(ILjava/lang/Object;)Ljava/lang/Object;",
            "remove(I)Ljava/lang/Object;",
            "clear()V");
    /** Constructors admitted on {@code java/util/ArrayList}. */
    private static final Set<String> ARRAY_LIST_CTORS = Set.of("<init>()V", "<init>(I)V");

    /** Prevents instantiation of this static intrinsic module. */
    private BytecodeCollections() {}

    /**
     * Tests whether {@code id} is an exact admitted {@code List} or {@code ArrayList} operation.
     *
     * @param id resolved method identity
     * @return {@code true} for admitted {@code java/util/ArrayList} constructors and {@code List} ops
     */
    static boolean handles(BytecodeMethod.Id id) {
        if (id == null) return false;
        String sig = id.name() + id.descriptor();
        if (id.owner().equals("java/util/ArrayList")) {
            return ARRAY_LIST_CTORS.contains(sig) || LIST_OPS.contains(sig);
        }
        return id.owner().equals("java/util/List") && LIST_OPS.contains(sig);
    }

    /**
     * Computes additional fuel beyond the base invoke unit (linear in shifted or cleared elements).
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
        if (name.equals("clear")) return Math.max(1, size);
        if ((name.equals("add") || name.equals("remove"))
                && call.method().descriptor().startsWith("(I")) {
            int index = ((Int) call.arguments().getFirst()).value();
            if (index >= 0 && index <= size) return Math.max(1, size - index);
        }
        return 1;
    }

    /**
     * Applies one admitted {@code ArrayList}/{@code List} operation on the modeled heap with
     * permanent allocator accounting and bounded {@code maxArrayLength} enforcement.
     *
     * @param program frozen limits and metadata
     * @param state owned execution state
     * @param execution active caller execution for cutoff/cell accounting
     * @param owner caller namespace
     * @param call prepared intrinsic call
     * @return method return value, or {@code null} for {@code void} or cutoff
     * @throws OpcodeExecutor.Trap for modeled {@code IllegalArgumentException} or {@code IndexOutOfBoundsException}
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
                if (initialCapacity < 0) {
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
        return switch (name) {
            case "size" -> new Int(elements.size());
            case "isEmpty" -> new Int(elements.isEmpty() ? 1 : 0);
            case "clear" -> {
                elements.clear();
                yield null;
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

    /** Throws modeled {@code IndexOutOfBoundsException} when {@code index} is outside {@code [0, size)}. */
    private static void checkElementIndex(int index, int size) {
        if (index < 0 || index >= size) {
            throw new OpcodeExecutor.Trap("java/lang/IndexOutOfBoundsException", null);
        }
    }
}
