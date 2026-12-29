/** Exact finite library descriptors and modeled effects; target methods are never host-invoked. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.bytecode.BytecodeState.*;

import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.InvokeInstruction;
import java.nio.ByteBuffer;
import java.util.*;

/** Preflights full costs on committed state, then applies one selected sequentially consistent body. */
final class BytecodeIntrinsics {
    /** Exact String operations, independently of metadata availability. */
    private static final Set<String> STRING = Set.of(
            "<init>()V",
            "<init>(Ljava/lang/String;)V",
            "length()I",
            "isEmpty()Z",
            "charAt(I)C",
            "equals(Ljava/lang/Object;)Z",
            "hashCode()I",
            "toString()Ljava/lang/String;",
            "concat(Ljava/lang/String;)Ljava/lang/String;",
            "valueOf(I)Ljava/lang/String;",
            "valueOf(J)Ljava/lang/String;",
            "valueOf(Z)Ljava/lang/String;",
            "valueOf(C)Ljava/lang/String;");
    /** Exact selected integral Math declarations. */
    private static final Set<String> MATH =
            Set.of("abs(I)I", "abs(J)J", "min(II)I", "max(II)I", "min(JJ)J", "max(JJ)J");
    /** Exact Objects operations; supplier/callback overloads remain unsupported. */
    private static final Set<String> OBJECTS = Set.of(
            "requireNonNull(Ljava/lang/Object;)Ljava/lang/Object;",
            "requireNonNull(Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/Object;",
            "isNull(Ljava/lang/Object;)Z",
            "nonNull(Ljava/lang/Object;)Z");
    /** Prevents construction of this stateless registry/executor. */
    private BytecodeIntrinsics() {}

    /** Tests the exact selected declaring owner/name/descriptor.
     * @param id resolved declaration
     * @return whether this module implements the operation */
    static boolean handles(BytecodeMethod.Id id) {
        if (id == null) return false;
        String signature = id.name() + id.descriptor();
        return switch (id.owner()) {
            case "java/lang/String" -> STRING.contains(signature);
            case "java/lang/Object" ->
                Set.of("equals(Ljava/lang/Object;)Z", "hashCode()I", "wait()V", "notify()V", "notifyAll()V")
                        .contains(signature);
            case "java/lang/Record" -> signature.equals("<init>()V");
            case "java/lang/Thread" ->
                Set.of("<init>()V", "<init>(Ljava/lang/Runnable;)V", "start()V", "join()V")
                        .contains(signature);
            case "java/lang/Math" -> MATH.contains(signature);
            case "java/util/Objects" -> OBJECTS.contains(signature);
            default ->
                BytecodeAtomics.handles(id)
                        || BytecodeWrappers.handles(id)
                        || BytecodeBuilders.handles(id)
                        || BytecodeCollections.handles(id)
                        || BytecodeEnum.handles(id)
                        || id.owner().startsWith("[") && signature.equals("clone()Ljava/lang/Object;");
        };
    }

    /** Tests implicit target allocation, mutation and synchronization over the complete operation.
     * @param id resolved declaration
     * @return whether safe for a pure check */
    static boolean pure(BytecodeMethod.Id id) {
        if (!handles(id)
                || id.owner().startsWith("[")
                || id.name().equals("<init>")
                || id.name().equals("concat")) return false;
        if (BytecodeBuilders.handles(id)) return id.name().equals("length");
        if (id.owner().equals("java/lang/Thread")) return false;
        if (id.owner().equals("java/lang/Object")
                && Set.of("wait", "notify", "notifyAll").contains(id.name())) return false;
        if (BytecodeCollections.handles(id))
            return id.name().equals("size") || id.name().equals("isEmpty");
        if (BytecodeAtomics.handles(id)) return id.name().equals("get");
        if (id.name().equals("valueOf"))
            return id.owner().equals("java/lang/Boolean") || id.descriptor().equals("(Z)Ljava/lang/String;");
        return true;
    }

    /** Pure full-cost call description; no target allocation or committed continuation.
     * @param method exact resolved declaration
     * @param receiver instance identity, null only for static calls
     * @param arguments ordered computational arguments
     * @param cost invoke plus additional work */
    record Call(BytecodeMethod.Id method, Ref receiver, List<Value> arguments, int cost) {
        /** Freezes arguments without retaining the mutable operand list. */
        Call {
            arguments = List.copyOf(arguments);
        }
    }

    /** Resolves runtime dispatch and all fuel without committing target state.
     * @param program frozen metadata
     * @param state committed heap
     * @param frame selected frame
     * @param op next operation
     * @return selected call, or null for another executor */
    static Call plan(BytecodeProgram program, BytecodeState state, BytecodeFrame frame, BytecodeMethod.Op op) {
        if (!(op.instruction() instanceof InvokeInstruction invoke)) return null;
        int count = invoke.typeSymbol().parameterCount();
        boolean isStatic = invoke.opcode() == Opcode.INVOKESTATIC;
        var receiver = isStatic ? null : (Ref) frame.stack.get(frame.stack.size() - count - 1);
        var id = invoke.owner().asInternalName().startsWith("[")
                ? new BytecodeMethod.Id(
                        invoke.owner().asInternalName(),
                        invoke.name().stringValue(),
                        invoke.type().stringValue())
                : program.hierarchy.method(
                        invoke.owner().asInternalName(),
                        invoke.name().stringValue(),
                        invoke.type().stringValue());
        if (id == null) return null;
        if (invoke.opcode() == Opcode.INVOKESPECIAL)
            id = program.hierarchy.special(
                    frame.method.id.owner(), invoke.owner().asInternalName(), id);
        if (!id.owner().startsWith("[")
                && !isStatic
                && receiver != null
                && !receiver.equals(NULL)
                && invoke.opcode() != Opcode.INVOKESPECIAL
                && (program.hierarchy.flags(id) & java.lang.classfile.ClassFile.ACC_PRIVATE) == 0)
            id = program.hierarchy.dispatch(state.heap.get(receiver).type, id);
        if (!handles(id)) return null;
        var arguments = frame.stack.subList(frame.stack.size() - count, frame.stack.size());
        int additional = 1;
        // Receiver validation faults before any selected intrinsic body executes.
        if (receiver != null
                && !receiver.equals(NULL)
                && !program.hierarchy.assignable(
                        state.heap.get(receiver).type, invoke.owner().asInternalName()))
            return new Call(id, receiver, arguments, 2);
        if (id.owner().equals("java/lang/String")) {
            if (isStatic)
                additional = Math.max(
                        1,
                        converted(id.descriptor().charAt(1), arguments.getFirst())
                                .length());
            else if (!receiver.equals(NULL)) {
                if (id.name().equals("<init>")) {
                    if (!arguments.isEmpty() && !arguments.getFirst().equals(NULL))
                        additional = Math.max(1, BytecodeStrings.length(state, (Ref) arguments.getFirst()));
                } else {
                    int length = BytecodeStrings.length(state, receiver);
                    if (id.name().equals("hashCode")) additional = Math.max(1, length);
                    if (id.name().equals("equals")
                            && arguments.getFirst() instanceof Ref other
                            && !other.equals(NULL)
                            && state.heap.get(other).type.equals("java/lang/String"))
                        additional = Math.max(1, Math.max(length, BytecodeStrings.length(state, other)));
                    if (id.name().equals("concat") && !arguments.getFirst().equals(NULL))
                        additional = Math.max(1, length + BytecodeStrings.length(state, (Ref) arguments.getFirst()));
                }
            }
        }
        var provisional = new Call(id, receiver, arguments, 2);
        if (BytecodeCollections.handles(id)) {
            additional = BytecodeCollections.additionalCost(state, provisional);
        }
        if (BytecodeBuilders.handles(id) && !receiver.equals(NULL)) {
            try {
                additional = id.name().equals("length") ? 1 : Math.max(1, BytecodeBuilders.length(state, provisional));
            } catch (OpcodeExecutor.Trap fault) {
                additional = 1;
            }
        }
        if (id.owner().startsWith("[") && !receiver.equals(NULL))
            additional = Math.max(1, state.heap.get(receiver).elements.size());
        return new Call(id, receiver, arguments, 1 + additional);
    }

    /** Applies a fueled operation using only modeled values and owned heap payloads.
     * @param program selected limits/constants
     * @param state owned successor
     * @param execution selected caller/allocator
     * @param owner selected namespace
     * @param call complete pure plan
     * @return result, null for void or a resource cutoff
     * @throws OpcodeExecutor.Trap for a supported dynamic fault */
    static Value execute(BytecodeProgram program, BytecodeState state, Execution execution, int owner, Call call) {
        var id = call.method();
        var args = call.arguments();
        String name = id.name();
        if (call.receiver() != null) OpcodeExecutor.object(state, call.receiver());
        if (BytecodeAtomics.handles(id)) return BytecodeAtomics.execute(state, call);
        if (BytecodeBuilders.handles(id)) return BytecodeBuilders.execute(program, state, execution, owner, call);
        if (BytecodeCollections.handles(id)) return BytecodeCollections.execute(program, state, execution, owner, call);
        if (BytecodeEnum.handles(id)) return BytecodeEnum.execute(state, call);
        if (id.owner().startsWith("[")) {
            var source = state.heap.get(call.receiver());
            int cells = 1 + source.elements.size();
            if (!OpcodeExecutor.reserve(program, execution, execution.frames.getLast(), owner, cells)) return null;
            var reference = new Ref(owner, execution.nextSequence++);
            var copy = new ObjectValue(source.type);
            copy.initialized = true;
            copy.shared = owner == SETUP;
            copy.elements = new ArrayList<>(source.elements);
            state.heap.put(reference, copy);
            execution.allocations++;
            execution.cells += cells;
            return reference;
        }
        if (id.owner().equals("java/lang/Math")) {
            if (args.getFirst() instanceof LongValue a) {
                long b = args.size() == 2 ? ((LongValue) args.get(1)).value() : 0;
                return new LongValue(
                        switch (name) {
                            case "abs" -> Math.abs(a.value());
                            case "min" -> Math.min(a.value(), b);
                            default -> Math.max(a.value(), b);
                        });
            }
            int a = ((Int) args.getFirst()).value(), b = args.size() == 2 ? ((Int) args.get(1)).value() : 0;
            return new Int(
                    switch (name) {
                        case "abs" -> Math.abs(a);
                        case "min" -> Math.min(a, b);
                        default -> Math.max(a, b);
                    });
        }
        if (id.owner().equals("java/util/Objects")) {
            var argument = (Ref) args.getFirst();
            if (name.equals("isNull")) return new Int(argument.equals(NULL) ? 1 : 0);
            if (name.equals("nonNull")) return new Int(argument.equals(NULL) ? 0 : 1);
            if (argument.equals(NULL)) {
                var trap = new OpcodeExecutor.Trap("java/lang/NullPointerException", null);
                trap.payload = new BytecodeThrowables.Payload(args.size() == 2 ? args.get(1) : NULL, NULL, false);
                throw trap;
            }
            return argument;
        }
        if (id.owner().equals("java/lang/Record")) return null;
        if (id.owner().equals("java/lang/Thread")) {
            var thread = OpcodeExecutor.object(state, call.receiver());
            if (name.equals("<init>")) {
                if (!args.isEmpty()) {
                    var target = (Ref) args.getFirst();
                    thread.threadTarget = target.equals(NULL) ? null : target;
                }
                if (thread.type.equals("java/lang/Thread")) thread.initialized = true;
                return null;
            }
            if (name.equals("start")) {
                if (thread.threadStarted) {
                    throw new OpcodeExecutor.Trap("java/lang/IllegalThreadStateException", null);
                }
                int nextId = program.actors.size();
                for (int key : state.executions.keySet()) if (key >= nextId) nextId = key + 1;
                if (nextId >= 8) {
                    var frame = execution.frames.getLast();
                    execution.cutoff = new Cutoff("MAX_THREADS", frame.method.location(frame.bci), 8, 1, 0, owner);
                    execution.phase = Phase.CUTOFF_PENDING;
                    return null;
                }
                thread.threadStarted = true;
                thread.threadActorId = nextId;
                if (thread.threadTarget == null || thread.threadTarget.equals(NULL)) {
                    var done = new Execution();
                    done.phase = Phase.TERMINATED;
                    state.executions.put(nextId, done);
                } else {
                    var targetObj = state.heap.get(thread.threadTarget);
                    // Transitively mark target and all reachable captures as shared with the spawned child.
                    var queue = new ArrayList<Ref>();
                    var seen = new HashSet<Ref>();
                    queue.add(thread.threadTarget);
                    for (int i = 0; i < queue.size(); i++) {
                        var ref = queue.get(i);
                        if (ref == null || ref.equals(NULL) || !seen.add(ref)) continue;
                        var obj = state.heap.get(ref);
                        if (obj == null) continue;
                        obj.shared = true;
                        for (Value v : obj.fields.values()) if (v instanceof Ref r) queue.add(r);
                        if (obj.elements != null) for (Value v : obj.elements) if (v instanceof Ref r) queue.add(r);
                        if (obj.threadTarget != null) queue.add(obj.threadTarget);
                    }
                    // Unwrap Thread-as-Runnable delegation (matches JDK Thread.run() without starting inner Threads).
                    Ref entryRef = thread.threadTarget;
                    var seenTargets = new HashSet<Ref>();
                    while (entryRef != null
                            && !entryRef.equals(NULL)
                            && seenTargets.add(entryRef)
                            && program.hierarchy.assignable(state.heap.get(entryRef).type, "java/lang/Thread")) {
                        entryRef = state.heap.get(entryRef).threadTarget;
                    }
                    if (entryRef == null || entryRef.equals(NULL)) {
                        var done = new Execution();
                        done.phase = Phase.TERMINATED;
                        state.executions.put(nextId, done);
                    } else {
                        var entryObj = state.heap.get(entryRef);
                        var runId = program.hierarchy.dispatch(
                                entryObj.type, new BytecodeMethod.Id("java/lang/Runnable", "run", "()V"));
                        var runMethod = runId == null ? null : program.methods.get(runId);
                        if (runMethod == null) {
                            throw new OpcodeExecutor.Trap("java/lang/NoSuchMethodError", null);
                        }
                        state.start(nextId, runMethod, List.of(entryRef));
                    }
                }
                return null;
            }
            // join()V — matches JVM semantics: acquires target monitor (releasing/restoring if already held by caller).
            if (!thread.threadStarted) return null;
            var targetExec = state.executions.get(thread.threadActorId);
            boolean done = targetExec == null || targetExec.phase == Phase.TERMINATED;
            if (done && (thread.monitorOwner == -2 || thread.monitorOwner == owner)) return null;
            if (thread.monitorOwner == owner && thread.monitorDepth > 0) {
                execution.waitingDepth = thread.monitorDepth;
                thread.monitorOwner = -2;
                thread.monitorDepth = 0;
            }
            execution.joining = call.receiver();
            return null;
        }
        if (id.owner().equals("java/lang/Object")) {
            if (name.equals("equals")) return new Int(call.receiver().equals(args.getFirst()) ? 1 : 0);
            if (name.equals("hashCode")) return new Int(identityHash(call.receiver()));
            var monitor = OpcodeExecutor.object(state, call.receiver());
            if (monitor.monitorOwner != owner || monitor.monitorDepth == 0) {
                throw new OpcodeExecutor.Trap("java/lang/IllegalMonitorStateException", null);
            }
            if (name.equals("wait")) {
                execution.waitingOn = call.receiver();
                execution.waitingDepth = monitor.monitorDepth;
                execution.notified = false;
                monitor.monitorOwner = -2;
                monitor.monitorDepth = 0;
                monitor.waiters.add(owner);
                return null;
            }
            if (name.equals("notify")) {
                if (!monitor.waiters.isEmpty()) {
                    int woken = monitor.waiters.removeFirst();
                    state.executions.get(woken).notified = true;
                }
                return null;
            }
            for (int waiter : monitor.waiters) {
                state.executions.get(waiter).notified = true;
            }
            monitor.waiters.clear();
            return null;
        }
        var wrapper = BytecodeWrappers.kind(id.owner());
        if (wrapper != null) {
            if (name.equals("valueOf"))
                return BytecodeWrappers.box(program, state, execution, owner, wrapper, args.getFirst());
            var object = state.heap.get(call.receiver());
            var value = object.fields.get(BytecodeWrappers.VALUE);
            if (name.equals("equals")) {
                var other = (Ref) args.getFirst();
                return new Int(
                        !other.equals(NULL)
                                        && state.heap.get(other).type.equals(object.type)
                                        && BytecodeWrappers.equal(
                                                value,
                                                state.heap.get(other).fields.get(BytecodeWrappers.VALUE))
                                ? 1
                                : 0);
            }
            if (name.equals("hashCode"))
                return new Int(
                        wrapper.primitive().equals("Z")
                                ? ((Int) value).value() == 0 ? 1237 : 1231
                                : BytecodeWrappers.hash(value));
            return value;
        }
        if (name.equals("valueOf")) {
            String text = converted(id.descriptor().charAt(1), args.getFirst());
            return id.descriptor().charAt(1) == 'Z'
                    ? program.strings.get(text)
                    : BytecodeStrings.allocate(program, state, execution, owner, text);
        }
        if (name.equals("<init>")) {
            String text = args.isEmpty() ? "" : BytecodeStrings.text(state, (Ref) args.getFirst());
            BytecodeStrings.initialize(program, state, execution, call.receiver(), text);
            return null;
        }
        return switch (name) {
            case "length" -> new Int(BytecodeStrings.length(state, call.receiver()));
            case "isEmpty" -> new Int(BytecodeStrings.length(state, call.receiver()) == 0 ? 1 : 0);
            case "charAt" -> new Int(BytecodeStrings.unit(state, call.receiver(), ((Int) args.getFirst()).value()));
            case "equals" -> {
                var other = (Ref) args.getFirst();
                yield new Int(
                        !other.equals(NULL)
                                        && state.heap.get(other).type.equals("java/lang/String")
                                        && BytecodeStrings.text(state, call.receiver())
                                                .equals(BytecodeStrings.text(state, other))
                                ? 1
                                : 0);
            }
            case "hashCode" ->
                new Int(BytecodeStrings.text(state, call.receiver()).hashCode());
            case "toString" -> call.receiver();
            case "concat" -> {
                String suffix = BytecodeStrings.text(state, (Ref) args.getFirst());
                if (suffix.isEmpty()) yield call.receiver();
                String text = BytecodeStrings.text(state, call.receiver());
                if (!BytecodeStrings.reserve(program, execution, owner, text.length() + suffix.length())) yield null;
                yield BytecodeStrings.allocate(program, state, execution, owner, text + suffix);
            }
            default -> throw new IllegalStateException("Unimplemented registered intrinsic " + id);
        };
    }

    /** Converts computational primitive arguments without target toString callbacks.
     * @param type primitive descriptor
     * @param value verified argument
     * @return deterministic UTF-16 result */
    static String converted(char type, Value value) {
        return switch (type) {
            case 'J' -> Long.toString(((LongValue) value).value());
            case 'Z' -> ((Int) value).value() == 0 ? "false" : "true";
            case 'F' -> Float.toString(BytecodePrimitives.single(value));
            case 'D' -> Double.toString(BytecodePrimitives.dual(value));
            case 'C' -> Character.toString((char) ((Int) value).value());
            default -> Integer.toString(((Int) value).value());
        };
    }

    /** Hashes the fixed tag/owner/sequence encoding with FNV-1a-32, independently of host identities.
     * @param reference permanent target identity
     * @return stable signed Java int; collisions do not establish equality */
    static int identityHash(Ref reference) {
        int tag, owner;
        long sequence = reference.sequence();
        if (reference.owner() == SETUP) {
            tag = 0;
            owner = 0;
        } else if (reference.owner() < 0) {
            tag = 2;
            owner = 0;
        } else if (reference.owner() == 8) {
            tag = 2;
            owner = sequence == 0 ? 8 : sequence >>> 32 == 0 ? 1 : (int) (sequence >>> 32);
            if (sequence >>> 32 != 0) sequence &= 0xffffffffL;
        } else {
            tag = 1;
            owner = reference.owner();
        }
        byte[] bytes = ByteBuffer.allocate(13)
                .put((byte) tag)
                .putInt(owner)
                .putLong(sequence)
                .array();
        int hash = 0x811c9dc5;
        for (byte value : bytes) {
            hash ^= Byte.toUnsignedInt(value);
            hash *= 0x01000193;
        }
        return hash;
    }
}
