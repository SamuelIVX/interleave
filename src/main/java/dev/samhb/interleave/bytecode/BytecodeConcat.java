/** Metadata-only admission and bounded lowering of StringConcatFactory recipes. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.bytecode.BytecodeState.*;

import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.constant.DirectMethodHandleDesc;
import java.util.*;

/** Never links or invokes a bootstrap, conversion callback or target method on the host JVM. */
final class BytecodeConcat {
    /** Exact trusted bootstrap descriptor, checked without loading its declaring class. */
    private static final String BOOTSTRAP =
            "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/String;[Ljava/lang/Object;)Ljava/lang/invoke/CallSite;";
    /** Prevents construction of this lowering utility. */
    private BytecodeConcat() {}
    /** Rejects unknown bootstraps, object conversion callbacks and malformed recipes before execution.
     * @param invoke untrusted dynamic metadata
     * @param location real callsite
     * @throws BytecodeLoadException for unsupported or malformed bootstrap data */
    static void validate(InvokeDynamicInstruction invoke, BytecodeLocation location) {
        var handle = invoke.bootstrapMethod();
        var args = invoke.bootstrapArgs();
        if (!handle.owner().descriptorString().equals("Ljava/lang/invoke/StringConcatFactory;")
                || !handle.methodName().equals("makeConcatWithConstants")
                || handle.kind() != DirectMethodHandleDesc.Kind.STATIC
                || !handle.lookupDescriptor().equals(BOOTSTRAP)
                || args.isEmpty()
                || !(args.getFirst() instanceof String))
            throw BytecodeLoader.problem(
                    "UNSUPPORTED",
                    "Only exact StringConcatFactory.makeConcatWithConstants recipes are supported",
                    location);
        var type = invoke.typeSymbol();
        if (!type.returnType().descriptorString().equals("Ljava/lang/String;")
                || type.parameterList().stream().anyMatch(p -> !allowed(p.descriptorString())))
            throw BytecodeLoader.problem("UNSUPPORTED", "Concat accepts only primitive/String operands", location);
        int slots = type.parameterList().stream()
                .mapToInt(p -> Set.of("J", "D").contains(p.descriptorString()) ? 2 : 1)
                .sum();
        if (slots > 200)
            throw BytecodeLoader.problem(
                    "UNSUPPORTED", "Concat exceeds StringConcatFactory's 200 parameter slots", location);
        String recipe = (String) args.getFirst();
        long operands = recipe.chars().filter(c -> c == 1).count(),
                constants = recipe.chars().filter(c -> c == 2).count();
        if (operands != type.parameterCount() || constants != args.size() - 1)
            throw BytecodeLoader.problem("MALFORMED", "Concat recipe arity mismatch", location);
        for (var constant : args.subList(1, args.size()))
            if (!(constant instanceof String
                    || constant instanceof Integer
                    || constant instanceof Long
                    || constant instanceof Float
                    || constant instanceof Double))
                throw BytecodeLoader.problem("UNSUPPORTED", "Unsupported concat constant", location);
    }
    /** Excludes conversions requiring arbitrary target callbacks.
     * @param descriptor exact computational type
     * @return whether no user conversion can execute */
    private static boolean allowed(String descriptor) {
        return descriptor.equals("Ljava/lang/String;")
                || Set.of("Z", "B", "C", "S", "I", "J", "F", "D").contains(descriptor);
    }
    /** Computes deterministic UTF-16 output from admitted values, without target allocations.
     * @param state modeled heap
     * @param frame operand source
     * @param invoke validated recipe
     * @return host representation of the target result */
    static String text(BytecodeState state, BytecodeFrame frame, InvokeDynamicInstruction invoke) {
        var type = invoke.typeSymbol();
        int count = type.parameterCount(), base = frame.stack.size() - count, argument = 0, constant = 1;
        String recipe = (String) invoke.bootstrapArgs().getFirst();
        var result = new StringBuilder();
        for (int i = 0; i < recipe.length(); i++) {
            char unit = recipe.charAt(i);
            if (unit == 1) {
                Value value = frame.stack.get(base + argument);
                String descriptor = type.parameterType(argument++).descriptorString();
                result.append(
                        descriptor.equals("Ljava/lang/String;")
                                ? value.equals(NULL) ? "null" : BytecodeStrings.text(state, (Ref) value)
                                : BytecodeIntrinsics.converted(descriptor.charAt(0), value));
            } else if (unit == 2)
                result.append(invoke.bootstrapArgs().get(constant++).toString());
            else result.append(unit);
        }
        return result.toString();
    }
    /** Complete modeled fuel: invoke, logical result units and dynamic operand conversions.
     * @param state committed heap
     * @param frame committed operands
     * @param invoke validated recipe
     * @return positive required work without committing any resource */
    static long cost(BytecodeState state, BytecodeFrame frame, InvokeDynamicInstruction invoke) {
        return 1
                + Math.max(1, length(state, frame, invoke))
                + invoke.typeSymbol().parameterCount();
    }

    /** Counts output units without materializing a possibly over-budget result.
     * Class-file size/arity bounds keep this sum within long even with repeated constants.
     * @param state committed heap
     * @param frame committed operands
     * @param invoke admitted recipe
     * @return exact UTF-16 length */
    static long length(BytecodeState state, BytecodeFrame frame, InvokeDynamicInstruction invoke) {
        var type = invoke.typeSymbol();
        int base = frame.stack.size() - type.parameterCount(), argument = 0, constant = 1;
        long length = 0;
        String recipe = (String) invoke.bootstrapArgs().getFirst();
        for (int i = 0; i < recipe.length(); i++) {
            char unit = recipe.charAt(i);
            if (unit == 1) {
                Value value = frame.stack.get(base + argument);
                String descriptor = type.parameterType(argument++).descriptorString();
                length += descriptor.equals("Ljava/lang/String;")
                        ? value.equals(NULL) ? 4 : BytecodeStrings.length(state, (Ref) value)
                        : BytecodeIntrinsics.converted(descriptor.charAt(0), value)
                                .length();
            } else if (unit == 2)
                length += invoke.bootstrapArgs().get(constant++).toString().length();
            else length++;
        }
        return length;
    }
}
