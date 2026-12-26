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
import java.lang.classfile.instruction.NewObjectInstruction;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Supports simple {@code final enum} classes extending {@code java/lang/Enum} with no abstract
 * methods or constant-specific subclasses. Enum constants and {@code $VALUES} are allocated
 * deterministically during setup under {@code BytecodeState.SETUP} budgets; nothing runs on the
 * host JVM.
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

    /** Prevents instantiation of this static helper. */
    private BytecodeEnum() {}

    /**
     * Returns whether {@code type} is a simple {@code final enum} extending {@code java/lang/Enum}.
     *
     * @param type parsed application class model
     * @return {@code true} when {@code ACC_ENUM | ACC_FINAL} and superclass is {@code java/lang/Enum}
     */
    static boolean isSimpleEnum(ClassModel type) {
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
     * Returns whether {@code code} matches the exact {@code javac}-emitted {@code <clinit>} body for
     * a simple {@code final enum}.
     *
     * @param code decoded {@code <clinit>} method
     * @param fields resolved field declarations containing at least the owning class's fields
     * @return {@code true} when {@code code} matches the simple-enum initializer pattern
     */
    static boolean isSimpleEnumClinit(BytecodeMethod code, Map<BytecodeProgram.FieldId, BytecodeProgram.Field> fields) {
        return parseConstants(code, fields) != null;
    }

    /**
     * Executes an admitted simple-enum {@code <clinit>} deterministically under
     * {@link BytecodeState#SETUP} budgets without executing target bytecode on the host JVM.
     *
     * @param program validated bytecode program
     * @param clinit admitted simple-enum initializer method
     * @param state current setup state
     * @return updated setup state with constants and {@code $VALUES} populated
     * @throws BytecodeLoadException with category {@code SETUP} on setup budget exhaustion
     */
    static BytecodeState executeSimpleEnumClinit(BytecodeProgram program, BytecodeMethod clinit, BytecodeState state) {
        var constants = parseConstants(clinit, program.fields);
        if (constants == null) {
            throw BytecodeLoader.problem("UNSUPPORTED", "Executable application <clinit>", clinit.location(0));
        }
        String owner = clinit.id.owner();
        var setup = state.executions.get(SETUP);
        var valuesList = new ArrayList<Value>(constants.size());
        for (var def : constants) {
            int cells = 1 + 2; // object header + NAME + ORDINAL internal fields
            chargeSetup(program, setup, 1, cells, clinit.location(0));
            var ref = new Ref(SETUP, setup.nextSequence++);
            var obj = new ObjectValue(owner);
            obj.initialized = true;
            obj.shared = true;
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
        // Allocate synthetic $VALUES array.
        int arrayCells = 1 + valuesList.size();
        chargeSetup(program, setup, 1, arrayCells, clinit.location(0));
        var valuesRef = new Ref(SETUP, setup.nextSequence++);
        var arrayObj = new ObjectValue("[L" + owner + ";");
        arrayObj.initialized = true;
        arrayObj.shared = true;
        arrayObj.elements = valuesList;
        state.heap.put(valuesRef, arrayObj);
        state.statics.put(new BytecodeProgram.FieldId(owner, "$VALUES", "[L" + owner + ";"), valuesRef);
        return state;
    }

    /** Charges setup instruction, allocation, and heap-cell budgets or throws {@code SETUP}. */
    private static void chargeSetup(
            BytecodeProgram program, Execution setup, int allocations, int cells, BytecodeLocation location) {
        if ((long) setup.instructions + 1 > program.limits.setupInstructions()
                || (long) setup.allocations + allocations > program.limits.setupAllocations()
                || (long) setup.cells + cells > program.limits.setupHeapCells()) {
            throw BytecodeLoader.problem("SETUP", "Setup budget exhausted initializing enum", location);
        }
        setup.instructions += 1;
        setup.allocations += allocations;
        setup.cells += cells;
    }

    /**
     * Parses the exact {@code javac} simple-enum {@code <clinit>} sequence, returning {@code null}
     * on any deviation.
     */
    private static List<ConstantDef> parseConstants(
            BytecodeMethod code, Map<BytecodeProgram.FieldId, BytecodeProgram.Field> fields) {
        if (!code.code.exceptionHandlers().isEmpty()) return null;
        String owner = code.id.owner();
        String ownDesc = "L" + owner + ";";
        String arrDesc = "[" + ownDesc;
        var ops = new ArrayList<>(code.ops.values());
        // Must end with: INVOKESTATIC owner.$values()arrDesc; PUTSTATIC owner.$VALUES:arrDesc; RETURN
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
                || !putValues.name().stringValue().equals("$VALUES")
                || !putValues.type().stringValue().equals(arrDesc)) return null;
        if (ops.get(tail + 2).instruction().opcode() != Opcode.RETURN) return null;
        var valuesField = fields.get(new BytecodeProgram.FieldId(owner, "$VALUES", arrDesc));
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
        return result;
    }
}
