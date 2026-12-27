/**
 * Metadata-only admission and bounded interpretation of {@code SwitchBootstraps.typeSwitch} (Spec 139 Stage 4a).
 */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.bytecode.BytecodeState.*;

import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.DirectMethodHandleDesc;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Admits exact {@code java/lang/runtime/SwitchBootstraps.typeSwitch} call sites with {@code ClassDesc},
 * {@code String}, or {@code Integer} case labels without host-JVM bootstrap linkage or execution.
 */
final class BytecodeTypeSwitch {
    /** Exact trusted bootstrap descriptor, checked without loading {@code SwitchBootstraps}. */
    private static final String BOOTSTRAP =
            "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;[Ljava/lang/Object;)Ljava/lang/invoke/CallSite;";
    /** Boxed primitive wrapper types matched by {@code Integer} constant labels in {@code typeSwitch}. */
    private static final Set<String> INTEGRAL_WRAPPERS =
            Set.of("java/lang/Integer", "java/lang/Byte", "java/lang/Short", "java/lang/Character");

    /** Prevents construction of this static helper. */
    private BytecodeTypeSwitch() {}

    /**
     * Tests whether {@code invoke} targets the exact {@code SwitchBootstraps.typeSwitch} bootstrap.
     *
     * @param invoke untrusted {@code invokedynamic} instruction
     * @return {@code true} when owner, name, kind, and lookup descriptor match exactly
     */
    static boolean isTypeSwitch(InvokeDynamicInstruction invoke) {
        var handle = invoke.bootstrapMethod();
        return handle.owner().descriptorString().equals("Ljava/lang/runtime/SwitchBootstraps;")
                && handle.methodName().equals("typeSwitch")
                && handle.kind() == DirectMethodHandleDesc.Kind.STATIC
                && handle.lookupDescriptor().equals(BOOTSTRAP);
    }

    /**
     * Rejects malformed {@code typeSwitch} descriptors or unsupported label constants before execution.
     *
     * @param invoke validated bootstrap target
     * @param location real callsite location
     * @throws BytecodeLoadException for unsupported or malformed bootstrap metadata
     */
    static void validate(InvokeDynamicInstruction invoke, BytecodeLocation location) {
        var type = invoke.typeSymbol();
        if (type.parameterCount() != 2
                || !type.parameterType(0).isClassOrInterface()
                        && !type.parameterType(0).isArray()
                || !type.parameterType(1).descriptorString().equals("I")
                || !type.returnType().descriptorString().equals("I")) {
            throw BytecodeLoader.problem(
                    "MALFORMED", "SwitchBootstraps.typeSwitch requires (reference, int) -> int descriptor", location);
        }
        for (var arg : invoke.bootstrapArgs()) {
            if (arg instanceof ClassDesc cls) {
                if (!cls.isClassOrInterface() && !cls.isArray()) {
                    throw BytecodeLoader.problem(
                            "UNSUPPORTED", "Unsupported SwitchBootstraps.typeSwitch label: primitive class", location);
                }
            } else if (!(arg instanceof String || arg instanceof Integer)) {
                throw BytecodeLoader.problem(
                        "UNSUPPORTED",
                        "Unsupported SwitchBootstraps.typeSwitch label: "
                                + arg.getClass().getSimpleName(),
                        location);
            }
        }
    }

    /**
     * Returns all {@link ClassDesc} case labels that require class loading and access validation.
     *
     * @param invoke validated {@code typeSwitch} instruction
     * @return ordered list of class/array label descriptors
     */
    static List<ClassDesc> classLabels(InvokeDynamicInstruction invoke) {
        var result = new ArrayList<ClassDesc>();
        for (var arg : invoke.bootstrapArgs()) {
            if (arg instanceof ClassDesc cls) result.add(cls);
        }
        return result;
    }

    /**
     * Deterministic fuel cost linear in the number of case labels.
     *
     * @param invoke validated {@code typeSwitch} instruction
     * @return invoke plus one unit per label
     */
    static long cost(InvokeDynamicInstruction invoke) {
        return 1L + invoke.bootstrapArgs().size();
    }

    /**
     * Evaluates {@code SwitchBootstraps.typeSwitch} on the modeled heap using the top two stack slots
     * ({@code target}, {@code restartIndex}).
     *
     * @param program frozen program metadata
     * @param state modeled heap
     * @param frame active frame with {@code target} and {@code restartIndex} on top of the stack
     * @param invoke validated {@code typeSwitch} instruction
     * @return {@code -1} for {@code null}, matched label index, or {@code labels.size()} for default
     * @throws OpcodeExecutor.Trap {@code IndexOutOfBoundsException} if {@code restartIndex} is out of range
     */
    static int evaluate(
            BytecodeProgram program, BytecodeState state, BytecodeFrame frame, InvokeDynamicInstruction invoke) {
        int restartIndex = ((Int) frame.stack.getLast()).value();
        var target = (Ref) frame.stack.get(frame.stack.size() - 2);
        if (target.equals(NULL)) return -1;
        var labels = invoke.bootstrapArgs();
        if (restartIndex < 0 || restartIndex > labels.size()) {
            throw new OpcodeExecutor.Trap("java/lang/IndexOutOfBoundsException", null);
        }
        var object = OpcodeExecutor.object(state, target);
        String runtimeType = object.type;
        for (int i = restartIndex; i < labels.size(); i++) {
            var label = labels.get(i);
            if (label instanceof ClassDesc cls) {
                String internal = cls.isArray()
                        ? cls.descriptorString()
                        : BytecodeHierarchy.referenceType(cls.descriptorString());
                if (program.hierarchy.assignable(runtimeType, internal)) return i;
            } else if (label instanceof String text) {
                if (runtimeType.equals("java/lang/String")
                        && BytecodeStrings.text(state, target).equals(text)) {
                    return i;
                }
            } else if (label instanceof Integer value) {
                if (INTEGRAL_WRAPPERS.contains(runtimeType)
                        && ((Int) object.fields.get(BytecodeWrappers.VALUE)).value() == value.intValue()) {
                    return i;
                }
            }
        }
        return labels.size();
    }
}
