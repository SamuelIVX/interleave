/**
 * Conservative allowlist validator and deterministic setup executor for static initializers ({@code <clinit>}).
 */
package dev.samhb.interleave.bytecode;

import static java.lang.classfile.ClassFile.ACC_STATIC;

import java.lang.classfile.Opcode;
import java.lang.classfile.TypeKind;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.NewObjectInstruction;
import java.lang.classfile.instruction.NewPrimitiveArrayInstruction;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;

/**
 * Validates and executes the bounded straight-line {@code <clinit>} subset defined by Spec 137.
 * All admitted instructions execute strictly through {@link OpcodeExecutor} during setup under
 * {@code BytecodeLimits} setup budgets; nothing runs on the host JVM.
 */
final class BytecodeClinit {
    /**
     * Abstract operand-stack entry used during conservative {@code <clinit>} admission.
     */
    private sealed interface Slot
            permits IntSlot, LongSlot, FloatSlot, DoubleSlot, NullSlot, StringSlot, UninitObj, Obj, ArraySlot {
        /**
         * Returns whether this value occupies two JVM operand-stack slots.
         *
         * @return {@code true} for {@code long} and {@code double}
         */
        default boolean wide() {
            return this instanceof LongSlot || this instanceof DoubleSlot;
        }
    }

    /** Integer slot with optional compile-time constant value. */
    private record IntSlot(Integer constant) implements Slot {}

    /** Category-two {@code long} slot. */
    private record LongSlot() implements Slot {}

    /** Category-one {@code float} slot. */
    private record FloatSlot() implements Slot {}

    /** Category-two {@code double} slot. */
    private record DoubleSlot() implements Slot {}

    /** {@code null} reference literal slot. */
    private record NullSlot() implements Slot {}

    /** {@code java.lang.String} literal slot. */
    private record StringSlot() implements Slot {}

    /** Freshly allocated, uninitialized {@code java/lang/Object} token. */
    private record UninitObj(int id) implements Slot {}

    /** Initialized {@code java/lang/Object} reference slot. */
    private record Obj() implements Slot {}

    /** Freshly allocated 1D primitive array slot. */
    private record ArraySlot(TypeKind kind) implements Slot {}

    private static final LongSlot LONG = new LongSlot();
    private static final FloatSlot FLOAT = new FloatSlot();
    private static final DoubleSlot DOUBLE = new DoubleSlot();
    private static final NullSlot NULL = new NullSlot();
    private static final StringSlot STRING = new StringSlot();
    private static final Obj OBJ = new Obj();

    /** Prevents instantiation of this static helper. */
    private BytecodeClinit() {}

    /**
     * Returns whether any loaded method is an admitted non-empty {@code <clinit>}.
     *
     * @param methods loaded method map
     * @return {@code true} if at least one executable {@code <clinit>} is present
     */
    static boolean hasExecutableClinit(Map<BytecodeMethod.Id, BytecodeMethod> methods) {
        for (BytecodeMethod.Id id : methods.keySet()) {
            if (id.name().equals("<clinit>")) return true;
        }
        return false;
    }

    /**
     * Validates every non-empty {@code <clinit>} in {@code methods} against the Spec 137 allowlist.
     *
     * @param methods validated reachable methods plus candidate {@code <clinit>} bodies
     * @param fields resolved field declarations across all loaded classes
     * @param limits configured execution limits
     * @throws BytecodeLoadException with {@code UNSUPPORTED} ({@code BC-UNSUPPORTED-CLINIT}) on rejection
     */
    static void validateAll(
            Map<BytecodeMethod.Id, BytecodeMethod> methods,
            Map<BytecodeProgram.FieldId, BytecodeProgram.Field> fields,
            BytecodeLimits limits) {
        for (BytecodeMethod method : methods.values()) {
            if (method.id.name().equals("<clinit>")) validate(method, fields, limits);
        }
    }

    /**
     * Validates one non-empty {@code <clinit>} body.
     *
     * @param code decoded {@code <clinit>} method
     * @param fields resolved field declarations
     * @param limits configured execution limits
     */
    private static void validate(
            BytecodeMethod code, Map<BytecodeProgram.FieldId, BytecodeProgram.Field> fields, BytecodeLimits limits) {
        if (!code.code.exceptionHandlers().isEmpty()) {
            throw reject(code, 0);
        }
        int lastBci = code.ops.lastKey();
        Deque<Slot> stack = new ArrayDeque<>();
        int nextObjId = 0;
        for (BytecodeMethod.Op op : code.ops.values()) {
            int bci = op.bci();
            Opcode opcode = op.instruction().opcode();
            if (opcode == Opcode.RETURN) {
                if (bci != lastBci || !stack.isEmpty()) throw reject(code, bci);
                return;
            }
            switch (opcode) {
                case NOP -> {}
                case ACONST_NULL -> stack.push(NULL);
                case ICONST_M1, ICONST_0, ICONST_1, ICONST_2, ICONST_3, ICONST_4, ICONST_5, BIPUSH, SIPUSH -> {
                    ConstantInstruction ci = (ConstantInstruction) op.instruction();
                    Integer value = ci.constantValue() instanceof Integer i ? i : null;
                    stack.push(new IntSlot(value));
                }
                case LCONST_0, LCONST_1 -> stack.push(LONG);
                case FCONST_0, FCONST_1, FCONST_2 -> stack.push(FLOAT);
                case DCONST_0, DCONST_1 -> stack.push(DOUBLE);
                case LDC, LDC_W, LDC2_W -> {
                    ConstantInstruction ci = (ConstantInstruction) op.instruction();
                    Object value = ci.constantValue();
                    if (value instanceof Integer i) stack.push(new IntSlot(i));
                    else if (value instanceof Long) stack.push(LONG);
                    else if (value instanceof Float) stack.push(FLOAT);
                    else if (value instanceof Double) stack.push(DOUBLE);
                    else if (value instanceof String) stack.push(STRING);
                    else throw reject(code, bci);
                }
                case POP -> {
                    Slot v = pop(stack, code, bci);
                    if (v.wide()) throw reject(code, bci);
                }
                case POP2 -> {
                    Slot v1 = pop(stack, code, bci);
                    if (!v1.wide()) {
                        Slot v2 = pop(stack, code, bci);
                        if (v2.wide()) throw reject(code, bci);
                    }
                }
                case DUP -> {
                    Slot v = peek(stack, code, bci);
                    if (v.wide()) throw reject(code, bci);
                    stack.push(v);
                }
                case DUP_X1 -> {
                    Slot v1 = pop(stack, code, bci);
                    Slot v2 = pop(stack, code, bci);
                    if (v1.wide() || v2.wide()) throw reject(code, bci);
                    stack.push(v1);
                    stack.push(v2);
                    stack.push(v1);
                }
                case DUP_X2 -> {
                    Slot v1 = pop(stack, code, bci);
                    if (v1.wide()) throw reject(code, bci);
                    Slot v2 = pop(stack, code, bci);
                    if (v2.wide()) {
                        stack.push(v1);
                        stack.push(v2);
                        stack.push(v1);
                    } else {
                        Slot v3 = pop(stack, code, bci);
                        if (v3.wide()) throw reject(code, bci);
                        stack.push(v1);
                        stack.push(v3);
                        stack.push(v2);
                        stack.push(v1);
                    }
                }
                case DUP2 -> {
                    Slot v1 = pop(stack, code, bci);
                    if (v1.wide()) {
                        stack.push(v1);
                        stack.push(v1);
                    } else {
                        Slot v2 = pop(stack, code, bci);
                        if (v2.wide()) throw reject(code, bci);
                        stack.push(v2);
                        stack.push(v1);
                        stack.push(v2);
                        stack.push(v1);
                    }
                }
                case NEW -> {
                    NewObjectInstruction alloc = (NewObjectInstruction) op.instruction();
                    if (!alloc.className().asInternalName().equals("java/lang/Object")) {
                        throw reject(code, bci);
                    }
                    stack.push(new UninitObj(nextObjId++));
                }
                case INVOKESPECIAL -> {
                    InvokeInstruction invoke = (InvokeInstruction) op.instruction();
                    if (!invoke.owner().asInternalName().equals("java/lang/Object")
                            || !invoke.name().stringValue().equals("<init>")
                            || !invoke.type().stringValue().equals("()V")) {
                        throw reject(code, bci);
                    }
                    Slot target = pop(stack, code, bci);
                    if (!(target instanceof UninitObj uninit)) throw reject(code, bci);
                    replaceUninit(stack, uninit.id());
                }
                case NEWARRAY -> {
                    NewPrimitiveArrayInstruction arr = (NewPrimitiveArrayInstruction) op.instruction();
                    Slot lenSlot = pop(stack, code, bci);
                    if (!(lenSlot instanceof IntSlot intLen)
                            || intLen.constant() == null
                            || intLen.constant() < 0
                            || intLen.constant() > limits.maxArrayLength()) {
                        throw reject(code, bci);
                    }
                    stack.push(new ArraySlot(arr.typeKind()));
                }
                case BASTORE -> storePrimitive(stack, code, bci, TypeKind.BYTE, TypeKind.BOOLEAN, IntSlot.class);
                case CASTORE -> storePrimitive(stack, code, bci, TypeKind.CHAR, null, IntSlot.class);
                case SASTORE -> storePrimitive(stack, code, bci, TypeKind.SHORT, null, IntSlot.class);
                case IASTORE -> storePrimitive(stack, code, bci, TypeKind.INT, null, IntSlot.class);
                case LASTORE -> storePrimitive(stack, code, bci, TypeKind.LONG, null, LongSlot.class);
                case FASTORE -> storePrimitive(stack, code, bci, TypeKind.FLOAT, null, FloatSlot.class);
                case DASTORE -> storePrimitive(stack, code, bci, TypeKind.DOUBLE, null, DoubleSlot.class);
                case PUTSTATIC -> {
                    FieldInstruction field = (FieldInstruction) op.instruction();
                    String owner = field.owner().asInternalName();
                    if (!owner.equals(code.id.owner())) throw reject(code, bci);
                    var id = new BytecodeProgram.FieldId(
                            owner, field.name().stringValue(), field.type().stringValue());
                    var decl = fields.get(id);
                    if (decl == null || (decl.flags() & ACC_STATIC) == 0) throw reject(code, bci);
                    Slot value = pop(stack, code, bci);
                    if (!assignable(value, id.descriptor())) throw reject(code, bci);
                }
                default -> throw reject(code, bci);
            }
        }
        throw reject(code, lastBci);
    }

    /**
     * Executes all admitted {@code <clinit>} bodies in ascending lexicographical order of binary class internal name,
     * charging setup budgets strictly through {@link OpcodeExecutor}.
     *
     * @param program validated bytecode program
     * @param state initial setup state returned by {@link BytecodeState#beforeSetup(BytecodeProgram)}
     * @return updated setup state after all admitted {@code <clinit>} bodies terminate
     * @throws BytecodeLoadException with category {@code SETUP} if execution faults or hits a setup cutoff
     */
    static BytecodeState execute(BytecodeProgram program, BytecodeState state) {
        for (String name : program.classes) {
            var clinit = program.methods.get(new BytecodeMethod.Id(name, "<clinit>", "()V"));
            if (clinit == null) continue;
            state.start(BytecodeState.SETUP, clinit, java.util.List.of());
            while (state.executions.get(BytecodeState.SETUP).phase != BytecodeState.Phase.TERMINATED) {
                state = OpcodeExecutor.step(program, state, BytecodeState.SETUP).state();
                var execution = state.executions.get(BytecodeState.SETUP);
                if (execution.phase == BytecodeState.Phase.FAILED || execution.phase == BytecodeState.Phase.CUTOFF) {
                    throw BytecodeLoader.problem(
                            "SETUP",
                            execution.fault != null ? execution.fault.type() : execution.cutoff.reason(),
                            execution.fault != null ? execution.fault.location() : execution.cutoff.location());
                }
            }
        }
        return state;
    }

    /** Validates value, index, and array receiver for a primitive array store. */
    private static void storePrimitive(
            Deque<Slot> stack,
            BytecodeMethod code,
            int bci,
            TypeKind expected1,
            TypeKind expected2,
            Class<? extends Slot> valueType) {
        Slot value = pop(stack, code, bci);
        Slot index = pop(stack, code, bci);
        Slot array = pop(stack, code, bci);
        if (!valueType.isInstance(value)
                || !(index instanceof IntSlot)
                || !(array instanceof ArraySlot slot)
                || (slot.kind() != expected1 && slot.kind() != expected2)) {
            throw reject(code, bci);
        }
    }

    /** Checks whether a stack slot is assignable to a static field descriptor in this restricted subset. */
    private static boolean assignable(Slot value, String descriptor) {
        return switch (descriptor) {
            case "Z", "B", "C", "S", "I" -> value instanceof IntSlot;
            case "J" -> value instanceof LongSlot;
            case "F" -> value instanceof FloatSlot;
            case "D" -> value instanceof DoubleSlot;
            case "Ljava/lang/Object;" ->
                value instanceof Obj
                        || value instanceof NullSlot
                        || value instanceof StringSlot
                        || value instanceof ArraySlot;
            case "Ljava/lang/String;" -> value instanceof StringSlot || value instanceof NullSlot;
            default -> {
                if (descriptor.startsWith("[") && descriptor.length() == 2) {
                    if (value instanceof NullSlot) yield true;
                    if (!(value instanceof ArraySlot slot)) yield false;
                    yield descriptor.equals("[" + primitiveDescriptor(slot.kind()));
                }
                yield value instanceof NullSlot && descriptor.startsWith("L");
            }
        };
    }

    /** Returns the single-character JVM field descriptor for a primitive {@link TypeKind}. */
    private static String primitiveDescriptor(TypeKind kind) {
        return switch (kind) {
            case BOOLEAN -> "Z";
            case BYTE -> "B";
            case CHAR -> "C";
            case SHORT -> "S";
            case INT -> "I";
            case LONG -> "J";
            case FLOAT -> "F";
            case DOUBLE -> "D";
            default -> "";
        };
    }

    /** Replaces every stack alias of an uninitialized {@code Object} token after {@code <init>()V}. */
    private static void replaceUninit(Deque<Slot> stack, int id) {
        var copy = new ArrayDeque<Slot>(stack.size());
        while (!stack.isEmpty()) {
            Slot s = stack.removeLast();
            copy.push(s instanceof UninitObj u && u.id() == id ? OBJ : s);
        }
        stack.addAll(copy);
    }

    /** Pops one slot or rejects underflow. */
    private static Slot pop(Deque<Slot> stack, BytecodeMethod code, int bci) {
        if (stack.isEmpty()) throw reject(code, bci);
        return stack.pop();
    }

    /** Peeks one slot or rejects underflow. */
    private static Slot peek(Deque<Slot> stack, BytecodeMethod code, int bci) {
        if (stack.isEmpty()) throw reject(code, bci);
        return stack.peek();
    }

    /** Builds the canonical Spec 137 rejection exception. */
    private static BytecodeLoadException reject(BytecodeMethod code, int bci) {
        return BytecodeLoader.problem("UNSUPPORTED", "Executable application <clinit>", code.location(bci));
    }
}
