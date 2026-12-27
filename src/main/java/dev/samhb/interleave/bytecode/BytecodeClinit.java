/**
 * Conservative allowlist validator and deterministic setup executor for static initializers ({@code <clinit>}).
 */
package dev.samhb.interleave.bytecode;

import static java.lang.classfile.ClassFile.ACC_FINAL;
import static java.lang.classfile.ClassFile.ACC_STATIC;
import static java.lang.classfile.ClassFile.ACC_SYNTHETIC;

import java.lang.classfile.ClassModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.TypeKind;
import java.lang.classfile.instruction.BranchInstruction;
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
            permits IntSlot, LongSlot, FloatSlot, DoubleSlot, NullSlot, StringSlot, Obj, ArraySlot {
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
     * Performs class-local opcode and shape validation for one non-empty {@code <clinit>} before
     * call-graph discovery inspects actor references.
     *
     * @param code decoded {@code <clinit>} method
     * @param fields field declarations populated for at least the owning class
     * @throws BytecodeLoadException with {@code UNSUPPORTED} ({@code BC-UNSUPPORTED-CLINIT}) on rejection
     */
    static void validateLocal(
            BytecodeMethod code,
            ClassModel ownerType,
            Map<BytecodeProgram.FieldId, BytecodeProgram.Field> fields,
            Map<BytecodeMethod.Id, BytecodeMethod> methods) {
        validate(code, ownerType, fields, methods, null);
    }

    /**
     * Validates every non-empty {@code <clinit>} in {@code methods} against the Spec 137 allowlist,
     * including {@code maxArrayLength} bounds.
     *
     * @param methods validated reachable methods plus candidate {@code <clinit>} bodies
     * @param classes loaded application class models keyed by internal name
     * @param fields resolved field declarations across all loaded classes
     * @param limits configured execution limits
     * @throws BytecodeLoadException with {@code UNSUPPORTED} ({@code BC-UNSUPPORTED-CLINIT}) on rejection
     */
    static void validateAll(
            Map<BytecodeMethod.Id, BytecodeMethod> methods,
            Map<String, ClassModel> classes,
            Map<BytecodeProgram.FieldId, BytecodeProgram.Field> fields,
            BytecodeLimits limits) {
        for (BytecodeMethod method : methods.values()) {
            if (method.id.name().equals("<clinit>"))
                validate(method, classes.get(method.id.owner()), fields, methods, limits);
        }
    }

    /**
     * Validates one non-empty {@code <clinit>} body. When {@code limits} is {@code null}, checks all
     * class-local rules (leaving only {@code maxArrayLength} for the post-discovery pass).
     *
     * @param code decoded {@code <clinit>} method
     * @param ownerType owning {@link ClassModel}
     * @param fields resolved field declarations
     * @param methods loaded method map for enum constructor/{@code $values} verification
     * @param limits configured execution limits, or {@code null} for class-local preflight
     */
    private static void validate(
            BytecodeMethod code,
            ClassModel ownerType,
            Map<BytecodeProgram.FieldId, BytecodeProgram.Field> fields,
            Map<BytecodeMethod.Id, BytecodeMethod> methods,
            BytecodeLimits limits) {
        if (!code.code.exceptionHandlers().isEmpty()) {
            throw reject(code, 0);
        }
        if (BytecodeEnum.isSimpleEnumClinit(code, ownerType, fields, methods, limits)) return;
        int lastBci = code.ops.lastKey();
        var ops = new java.util.ArrayList<>(code.ops.values());
        int startIndex = assertionPrefixEnd(code, ops, fields);
        Deque<Slot> stack = new ArrayDeque<>();
        for (int index = startIndex; index < ops.size(); index++) {
            BytecodeMethod.Op op = ops.get(index);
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
                    if (!alloc.className().asInternalName().equals("java/lang/Object") || index + 2 >= ops.size()) {
                        throw reject(code, bci);
                    }
                    BytecodeMethod.Op dupOp = ops.get(index + 1);
                    BytecodeMethod.Op initOp = ops.get(index + 2);
                    if (dupOp.instruction().opcode() != Opcode.DUP
                            || !(initOp.instruction() instanceof InvokeInstruction invoke)
                            || invoke.opcode() != Opcode.INVOKESPECIAL
                            || !invoke.owner().asInternalName().equals("java/lang/Object")
                            || !invoke.name().stringValue().equals("<init>")
                            || !invoke.type().stringValue().equals("()V")) {
                        throw reject(code, bci);
                    }
                    stack.push(OBJ);
                    index += 2;
                }
                case INVOKESPECIAL -> throw reject(code, bci);
                case NEWARRAY -> {
                    NewPrimitiveArrayInstruction arr = (NewPrimitiveArrayInstruction) op.instruction();
                    Slot lenSlot = pop(stack, code, bci);
                    if (!(lenSlot instanceof IntSlot intLen)
                            || intLen.constant() == null
                            || intLen.constant() < 0
                            || (limits != null && intLen.constant() > limits.maxArrayLength())) {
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
                    if (startIndex == 7
                            && field.name().stringValue().equals("$assertionsDisabled")
                            && field.type().stringValue().equals("Z")) throw reject(code, bci);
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
            if (BytecodeEnum.isSimpleEnumClinit(
                    clinit, program.hierarchy.metadata(name), program.fields, program.methods, program.limits)) {
                state = BytecodeEnum.executeSimpleEnumClinit(program, clinit, state);
                continue;
            }
            var ops = new java.util.ArrayList<>(clinit.ops.values());
            int startIndex = assertionPrefixEnd(clinit, ops, program.fields);
            if (startIndex == 7) {
                var assertField = new BytecodeProgram.FieldId(name, "$assertionsDisabled", "Z");
                state.statics.put(assertField, new BytecodeState.Int(0));
            }
            state.start(BytecodeState.SETUP, clinit, java.util.List.of());
            if (startIndex == 7)
                state.frame(BytecodeState.SETUP).bci = ops.get(startIndex).bci();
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

    /**
     * Returns the first BCI that {@link OpcodeExecutor} or {@link BytecodeLibraryAnalysis} should
     * execute for {@code method}, skipping an admitted {@code javac} assertion-status prefix.
     *
     * @param method decoded method (may be any method)
     * @param fields resolved field declarations
     * @return starting BCI (normally {@code 0})
     */
    static int startBci(BytecodeMethod method, Map<BytecodeProgram.FieldId, BytecodeProgram.Field> fields) {
        if (!method.id.name().equals("<clinit>")) return 0;
        var ops = new java.util.ArrayList<>(method.ops.values());
        int startIndex = assertionPrefixEnd(method, ops, fields);
        return startIndex == 7 ? ops.get(startIndex).bci() : 0;
    }

    /**
     * Recognizes the exact 7-instruction {@code javac} assertion-status prefix initializing
     * own-class {@code static final boolean $assertionsDisabled}.
     *
     * @param code decoded {@code <clinit>} method
     * @param ops sequential instruction list
     * @param fields resolved field declarations containing at least the owning class's fields
     * @return {@code 7} when the exact prefix is present, or {@code 0} otherwise
     */
    private static int assertionPrefixEnd(
            BytecodeMethod code,
            java.util.List<BytecodeMethod.Op> ops,
            Map<BytecodeProgram.FieldId, BytecodeProgram.Field> fields) {
        if (ops.size() < 8) return 0;
        var op0 = ops.get(0).instruction();
        if (op0.opcode() != Opcode.LDC && op0.opcode() != Opcode.LDC_W) return 0;
        if (!(op0 instanceof ConstantInstruction.LoadConstantInstruction ldc)
                || !(ldc.constantValue() instanceof java.lang.constant.ClassDesc desc)) return 0;
        if (!isSelfOrEnclosingClass(code.id.owner(), desc.descriptorString())) return 0;
        if (!(ops.get(1).instruction() instanceof InvokeInstruction invoke)
                || invoke.opcode() != Opcode.INVOKEVIRTUAL
                || !invoke.owner().asInternalName().equals("java/lang/Class")
                || !invoke.name().stringValue().equals("desiredAssertionStatus")
                || !invoke.type().stringValue().equals("()Z")) return 0;
        if (!(ops.get(2).instruction() instanceof BranchInstruction ifne)
                || ifne.opcode() != Opcode.IFNE
                || code.target(ifne.target()) != ops.get(5).bci()) return 0;
        if (ops.get(3).instruction().opcode() != Opcode.ICONST_1) return 0;
        if (!(ops.get(4).instruction() instanceof BranchInstruction gotoOp)
                || gotoOp.opcode() != Opcode.GOTO
                || code.target(gotoOp.target()) != ops.get(6).bci()) return 0;
        if (ops.get(5).instruction().opcode() != Opcode.ICONST_0) return 0;
        if (!(ops.get(6).instruction() instanceof FieldInstruction put)
                || put.opcode() != Opcode.PUTSTATIC
                || !put.owner().asInternalName().equals(code.id.owner())
                || !put.name().stringValue().equals("$assertionsDisabled")
                || !put.type().stringValue().equals("Z")) return 0;
        var id = new BytecodeProgram.FieldId(code.id.owner(), "$assertionsDisabled", "Z");
        var decl = fields.get(id);
        if (decl == null
                || (decl.flags() & (ACC_STATIC | ACC_FINAL | ACC_SYNTHETIC))
                        != (ACC_STATIC | ACC_FINAL | ACC_SYNTHETIC)) return 0;
        return 7;
    }

    /**
     * Checks whether {@code descriptor} names {@code owner} itself or one of its enclosing classes
     * (matching {@code javac}'s emitted {@code LDC Outer.class} for nested assertion helpers).
     *
     * @param owner internal name of the class declaring {@code <clinit>}
     * @param descriptor class literal descriptor from {@code LDC}
     * @return {@code true} if {@code descriptor} matches {@code owner} or an enclosing prefix
     */
    private static boolean isSelfOrEnclosingClass(String owner, String descriptor) {
        if (descriptor.equals("L" + owner + ";")) return true;
        int sep = owner.indexOf('$');
        while (sep > 0) {
            if (descriptor.equals("L" + owner.substring(0, sep) + ";")) return true;
            sep = owner.indexOf('$', sep + 1);
        }
        return false;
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
        if (value instanceof NullSlot) {
            return descriptor.startsWith("L") || descriptor.startsWith("[");
        }
        return switch (descriptor) {
            case "Z", "B", "C", "S", "I" -> value instanceof IntSlot;
            case "J" -> value instanceof LongSlot;
            case "F" -> value instanceof FloatSlot;
            case "D" -> value instanceof DoubleSlot;
            case "Ljava/lang/Object;" ->
                value instanceof Obj || value instanceof StringSlot || value instanceof ArraySlot;
            case "Ljava/lang/String;" -> value instanceof StringSlot;
            default -> {
                if (descriptor.startsWith("[") && descriptor.length() == 2) {
                    if (!(value instanceof ArraySlot slot)) yield false;
                    yield descriptor.equals("[" + primitiveDescriptor(slot.kind()));
                }
                yield false;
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
