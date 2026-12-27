/**
 * Bounded admission and deterministic setup/intrinsic execution for simple final Java enums (Spec 139 Stage 2).
 */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.bytecode.BytecodeState.*;
import static java.lang.classfile.ClassFile.ACC_ENUM;
import static java.lang.classfile.ClassFile.ACC_FINAL;
import static java.lang.classfile.ClassFile.ACC_STATIC;
import static java.lang.classfile.ClassFile.ACC_SYNTHETIC;

import java.lang.classfile.ClassModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LoadInstruction;
import java.lang.classfile.instruction.NewObjectInstruction;
import java.lang.classfile.instruction.NewReferenceArrayInstruction;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Supports simple {@code final enum} classes extending {@code java/lang/Enum} with no abstract
 * methods, no constant-specific subclasses, no user constructor arguments, and only the trivial
 * forwarding constructor {@code (String, int) -> super(String, int)}. Enum constants and the
 * synthetic {@code $VALUES} array are allocated deterministically during setup under
 * {@code BytecodeState.SETUP} budgets; nothing runs on the host JVM.
 */
final class BytecodeEnum {
    /** Internal field storing the constant's {@code String} name. */
    private static final BytecodeProgram.FieldId NAME = new BytecodeProgram.FieldId("@Enum", "name", "internal");
    /** Internal field storing the constant's zero-based ordinal. */
    private static final BytecodeProgram.FieldId ORDINAL = new BytecodeProgram.FieldId("@Enum", "ordinal", "internal");
    /** Admitted {@code java/lang/Enum} intrinsic signatures. */
    private static final Set<String> ENUM_OPS =
            Set.of("<init>(Ljava/lang/String;I)V", "name()Ljava/lang/String;", "ordinal()I");

    /** One parsed simple enum constant entry from {@code <clinit>}. */
    private record ConstantDef(String name, int ordinal) {}

    /** Parsed simple-enum initializer including the synthetic values-array field name. */
    private record ParsedEnum(List<ConstantDef> constants, String valuesFieldName) {}

    /** Prevents instantiation of this static helper. */
    private BytecodeEnum() {}

    /**
     * Returns whether {@code type} is a simple {@code final enum} extending {@code java/lang/Enum}.
     *
     * @param type parsed application class model
     * @return {@code true} when {@code ACC_ENUM | ACC_FINAL} and superclass is {@code java/lang/Enum}
     */
    static boolean isSimpleEnum(ClassModel type) {
        if (type == null) return false;
        int flags = type.flags().flagsMask();
        if ((flags & (ACC_ENUM | ACC_FINAL)) != (ACC_ENUM | ACC_FINAL)) return false;
        return type.superclass()
                .map(s -> s.asInternalName().equals("java/lang/Enum"))
                .orElse(false);
    }

    /**
     * Tests whether {@code id} is one of the admitted {@code java/lang/Enum} intrinsics.
     *
     * @param id resolved method identity
     * @return {@code true} for {@code <init>(String, int)}, {@code name()}, or {@code ordinal()}
     */
    static boolean handles(BytecodeMethod.Id id) {
        return id != null && id.owner().equals("java/lang/Enum") && ENUM_OPS.contains(id.name() + id.descriptor());
    }

    /**
     * Executes one admitted {@code java/lang/Enum} intrinsic on the modeled heap.
     *
     * @param state owned execution state
     * @param call prepared intrinsic call
     * @return {@code null} for constructor, {@link Ref} for {@code name()}, or {@link Int} for {@code ordinal()}
     */
    static Value execute(BytecodeState state, BytecodeIntrinsics.Call call) {
        var object = OpcodeExecutor.object(state, call.receiver());
        return switch (call.method().name()) {
            case "<init>" -> {
                object.fields.put(NAME, call.arguments().get(0));
                object.fields.put(ORDINAL, call.arguments().get(1));
                yield null;
            }
            case "name" -> object.fields.get(NAME);
            case "ordinal" -> object.fields.get(ORDINAL);
            default -> throw new IllegalStateException("Unexpected enum intrinsic: " + call.method());
        };
    }

    /**
     * Validates whether {@code code} is the exact {@code javac}-emitted {@code <clinit>} body for an
     * admitted simple {@code final enum}, including trivial constructor and {@code $values()} bodies.
     *
     * @param code decoded {@code <clinit>} method
     * @param ownerType parsed {@link ClassModel} of the owning class, or {@code null} if unavailable
     * @param fields resolved field declarations containing at least the owning class's fields
     * @param methods loaded method map containing the enum's {@code <init>} and {@code $values} bodies when available
     * @param limits configured execution limits, or {@code null} during class-local preflight
     * @return {@code true} when {@code code} is admitted as a simple-enum initializer
     */
    static boolean isSimpleEnumClinit(
            BytecodeMethod code,
            ClassModel ownerType,
            Map<BytecodeProgram.FieldId, BytecodeProgram.Field> fields,
            Map<BytecodeMethod.Id, BytecodeMethod> methods,
            BytecodeLimits limits) {
        if (!isSimpleEnum(ownerType)) return false;
        ParsedEnum parsed = parseConstants(code, fields);
        if (parsed == null) return false;
        if (limits != null && parsed.constants().size() > limits.maxArrayLength()) return false;
        String owner = code.id.owner();
        var initMethod = findDecodedMethod(ownerType, owner, "<init>", "(Ljava/lang/String;I)V");
        if (initMethod == null || !isTrivialEnumConstructor(initMethod)) return false;
        var valuesMethod = findDecodedMethod(ownerType, owner, "$values", "()[L" + owner + ";");
        if (valuesMethod == null || !isTrivialValuesHelper(valuesMethod, parsed.constants())) return false;
        return true;
    }

    /** Decodes one required helper/constructor directly from {@code ownerType} metadata. */
    private static BytecodeMethod findDecodedMethod(
            ClassModel ownerType, String owner, String name, String descriptor) {
        for (var method : ownerType.methods()) {
            if (method.methodName().equalsString(name)
                    && method.methodType().stringValue().equals(descriptor)
                    && method.code().isPresent()) {
                return new BytecodeMethod(owner, method, null);
            }
        }
        return null;
    }

    /**
     * Executes an admitted simple-enum {@code <clinit>} deterministically under
     * {@link BytecodeState#SETUP} budgets without executing target bytecode on the host JVM.
     *
     * @param program validated bytecode program
     * @param clinit admitted simple-enum initializer method
     * @param state current setup state
     * @return updated setup state with constants (including default instance fields) and {@code $VALUES} populated
     * @throws BytecodeLoadException with category {@code SETUP} on setup budget or array-length exhaustion
     */
    static BytecodeState executeSimpleEnumClinit(BytecodeProgram program, BytecodeMethod clinit, BytecodeState state) {
        String owner = clinit.id.owner();
        if (!isSimpleEnum(program.hierarchy.metadata(owner))) {
            throw BytecodeLoader.problem("UNSUPPORTED", "Executable application <clinit>", clinit.location(0));
        }
        ParsedEnum parsed = parseConstants(clinit, program.fields);
        if (parsed == null) {
            throw BytecodeLoader.problem("UNSUPPORTED", "Executable application <clinit>", clinit.location(0));
        }
        var constants = parsed.constants();
        if (constants.size() > program.limits.maxArrayLength()) {
            throw BytecodeLoader.problem("SETUP", "Enum $VALUES exceeds maxArrayLength", clinit.location(0));
        }
        var instanceFields = program.hierarchy.instanceFields(owner);
        var setup = state.executions.get(SETUP);
        var valuesList = new ArrayList<Value>(constants.size());
        for (var def : constants) {
            int cells = 1 + 2 + instanceFields.size();
            chargeSetup(program, setup, 6, 1, cells, clinit.location(0));
            var ref = new Ref(SETUP, setup.nextSequence++);
            var obj = new ObjectValue(owner);
            obj.initialized = true;
            obj.shared = true;
            for (var field : instanceFields) {
                obj.fields.put(field.id(), field.initial());
            }
            Ref nameRef = program.strings.get(def.name());
            if (nameRef == null) {
                throw BytecodeLoader.problem(
                        "SETUP", "Missing interned enum constant name: " + def.name(), clinit.location(0));
            }
            obj.fields.put(NAME, nameRef);
            obj.fields.put(ORDINAL, new Int(def.ordinal()));
            state.heap.put(ref, obj);
            state.statics.put(new BytecodeProgram.FieldId(owner, def.name(), "L" + owner + ";"), ref);
            valuesList.add(ref);
        }
        // Allocate synthetic $VALUES (or collision-adjusted $VALUES$) array.
        int arrayCells = 1 + valuesList.size();
        chargeSetup(program, setup, 3, 1, arrayCells, clinit.location(0));
        var valuesRef = new Ref(SETUP, setup.nextSequence++);
        var arrayObj = new ObjectValue("[L" + owner + ";");
        arrayObj.initialized = true;
        arrayObj.shared = true;
        arrayObj.elements = valuesList;
        state.heap.put(valuesRef, arrayObj);
        state.statics.put(new BytecodeProgram.FieldId(owner, parsed.valuesFieldName(), "[L" + owner + ";"), valuesRef);
        return state;
    }

    /** Charges setup instruction, allocation, and heap-cell budgets or throws {@code SETUP}. */
    private static void chargeSetup(
            BytecodeProgram program,
            Execution setup,
            int instructions,
            int allocations,
            int cells,
            BytecodeLocation location) {
        if ((long) setup.instructions + instructions > program.limits.setupInstructions()
                || (long) setup.allocations + allocations > program.limits.setupAllocations()
                || (long) setup.cells + cells > program.limits.setupHeapCells()) {
            throw BytecodeLoader.problem("SETUP", "Setup budget exhausted initializing enum", location);
        }
        setup.instructions += instructions;
        setup.allocations += allocations;
        setup.cells += cells;
    }

    /**
     * Verifies the enum constructor body is strictly the trivial forwarding call:
     * {@code ALOAD_0; ALOAD_1; ILOAD_2; INVOKESPECIAL java/lang/Enum.<init>(Ljava/lang/String;I)V; RETURN}.
     */
    private static boolean isTrivialEnumConstructor(BytecodeMethod ctor) {
        if (!ctor.code.exceptionHandlers().isEmpty()) return false;
        var ops = new ArrayList<>(ctor.ops.values());
        if (ops.size() != 5) return false;
        if (!(ops.get(0).instruction() instanceof LoadInstruction l0) || l0.slot() != 0) return false;
        if (!(ops.get(1).instruction() instanceof LoadInstruction l1) || l1.slot() != 1) return false;
        if (!(ops.get(2).instruction() instanceof LoadInstruction l2) || l2.slot() != 2) return false;
        if (!(ops.get(3).instruction() instanceof InvokeInstruction inv)
                || inv.opcode() != Opcode.INVOKESPECIAL
                || !inv.owner().asInternalName().equals("java/lang/Enum")
                || !inv.name().stringValue().equals("<init>")
                || !inv.type().stringValue().equals("(Ljava/lang/String;I)V")) return false;
        return ops.get(4).instruction().opcode() == Opcode.RETURN;
    }

    /**
     * Verifies the synthetic {@code $values()} helper strictly allocates an array of length
     * {@code constants.size()}, populates each slot with the matching constant in declaration order,
     * and returns it.
     */
    private static boolean isTrivialValuesHelper(BytecodeMethod helper, List<ConstantDef> constants) {
        if (!helper.code.exceptionHandlers().isEmpty()) return false;
        String owner = helper.id.owner();
        String ownDesc = "L" + owner + ";";
        var ops = new ArrayList<>(helper.ops.values());
        int expected = 3 + constants.size() * 4;
        if (ops.size() != expected) return false;
        if (!(ops.get(0).instruction() instanceof ConstantInstruction lenConst)
                || !(lenConst.constantValue() instanceof Integer len)
                || len != constants.size()) return false;
        if (!(ops.get(1).instruction() instanceof NewReferenceArrayInstruction arr)
                || !arr.componentType().asInternalName().equals(owner)) return false;
        for (int i = 0; i < constants.size(); i++) {
            int base = 2 + i * 4;
            if (ops.get(base).instruction().opcode() != Opcode.DUP) return false;
            if (!(ops.get(base + 1).instruction() instanceof ConstantInstruction idxConst)
                    || !(idxConst.constantValue() instanceof Integer idx)
                    || idx != i) return false;
            if (!(ops.get(base + 2).instruction() instanceof FieldInstruction get)
                    || get.opcode() != Opcode.GETSTATIC
                    || !get.owner().asInternalName().equals(owner)
                    || !get.name().stringValue().equals(constants.get(i).name())
                    || !get.type().stringValue().equals(ownDesc)) return false;
            if (ops.get(base + 3).instruction().opcode() != Opcode.AASTORE) return false;
        }
        return ops.get(expected - 1).instruction().opcode() == Opcode.ARETURN;
    }

    /**
     * Parses the exact {@code javac} simple-enum {@code <clinit>} sequence (including collision-adjusted
     * {@code $VALUES$} synthetic field names), returning {@code null} on any deviation.
     */
    private static ParsedEnum parseConstants(
            BytecodeMethod code, Map<BytecodeProgram.FieldId, BytecodeProgram.Field> fields) {
        if (!code.code.exceptionHandlers().isEmpty()) return null;
        String owner = code.id.owner();
        String ownDesc = "L" + owner + ";";
        String arrDesc = "[" + ownDesc;
        var ops = new ArrayList<>(code.ops.values());
        if (ops.size() < 3) return null;
        int tail = ops.size() - 3;
        if (tail % 6 != 0) return null;
        if (!(ops.get(tail).instruction() instanceof InvokeInstruction valuesCall)
                || valuesCall.opcode() != Opcode.INVOKESTATIC
                || !valuesCall.owner().asInternalName().equals(owner)
                || !valuesCall.name().stringValue().equals("$values")
                || !valuesCall.type().stringValue().equals("()" + arrDesc)) return null;
        if (!(ops.get(tail + 1).instruction() instanceof FieldInstruction putValues)
                || putValues.opcode() != Opcode.PUTSTATIC
                || !putValues.owner().asInternalName().equals(owner)
                || !putValues.type().stringValue().equals(arrDesc)) return null;
        String valuesName = putValues.name().stringValue();
        if (!valuesName.equals("$VALUES") && !valuesName.matches("\\$VALUES\\$+")) return null;
        if (ops.get(tail + 2).instruction().opcode() != Opcode.RETURN) return null;
        var valuesField = fields.get(new BytecodeProgram.FieldId(owner, valuesName, arrDesc));
        if (valuesField == null
                || (valuesField.flags() & (ACC_STATIC | ACC_FINAL | ACC_SYNTHETIC))
                        != (ACC_STATIC | ACC_FINAL | ACC_SYNTHETIC)) return null;
        var result = new ArrayList<ConstantDef>(tail / 6);
        for (int i = 0; i < tail; i += 6) {
            if (!(ops.get(i).instruction() instanceof NewObjectInstruction alloc)
                    || !alloc.className().asInternalName().equals(owner)) return null;
            if (ops.get(i + 1).instruction().opcode() != Opcode.DUP) return null;
            if (!(ops.get(i + 2).instruction() instanceof ConstantInstruction nameConst)
                    || !(nameConst.constantValue() instanceof String constName)) return null;
            if (!(ops.get(i + 3).instruction() instanceof ConstantInstruction ordConst)
                    || !(ordConst.constantValue() instanceof Integer ordinal)
                    || ordinal != i / 6) return null;
            if (!(ops.get(i + 4).instruction() instanceof InvokeInstruction initCall)
                    || initCall.opcode() != Opcode.INVOKESPECIAL
                    || !initCall.owner().asInternalName().equals(owner)
                    || !initCall.name().stringValue().equals("<init>")
                    || !initCall.type().stringValue().equals("(Ljava/lang/String;I)V")) return null;
            if (!(ops.get(i + 5).instruction() instanceof FieldInstruction putConst)
                    || putConst.opcode() != Opcode.PUTSTATIC
                    || !putConst.owner().asInternalName().equals(owner)
                    || !putConst.name().stringValue().equals(constName)
                    || !putConst.type().stringValue().equals(ownDesc)) return null;
            var constField = fields.get(new BytecodeProgram.FieldId(owner, constName, ownDesc));
            if (constField == null
                    || (constField.flags() & (ACC_STATIC | ACC_FINAL | ACC_ENUM))
                            != (ACC_STATIC | ACC_FINAL | ACC_ENUM)) return null;
            result.add(new ConstantDef(constName, ordinal));
        }
        return new ParsedEnum(result, valuesName);
    }
}
