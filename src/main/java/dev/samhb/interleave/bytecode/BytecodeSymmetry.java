/** Conservative metadata-only actor symmetry eligibility analysis for bytecode models (Spec 145). */
package dev.samhb.interleave.bytecode;

import java.lang.classfile.ClassFile;
import java.lang.classfile.instruction.BranchInstruction;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.IncrementInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LoadInstruction;
import java.lang.classfile.instruction.StoreInstruction;
import java.util.*;

/** Identifies structurally identical {@code @Actor} methods eligible for future symmetry canonicalization. */
final class BytecodeSymmetry {
    /** Metadata-only eligibility result for one validated model.
     * @param eligible whether at least one non-trivial identical-actor equivalence class exists
     * @param classes deterministic actor-ID equivalence classes (ascending order)
     * @param reason explicit ineligibility reason when {@code !eligible}, otherwise null */
    record Eligibility(boolean eligible, List<List<Integer>> classes, String reason) {
        /** Freezes equivalence classes. */
        Eligibility {
            classes = classes.stream().map(List::copyOf).toList();
        }
    }

    /** Prevents construction of this stateless analysis utility. */
    private BytecodeSymmetry() {}

    /** Computes conservative actor symmetry classes without executing target code.
     * @param program validated immutable model
     * @return symmetry eligibility and deterministic equivalence classes */
    static Eligibility analyze(BytecodeProgram program) {
        if (program.intrinsics.stream().anyMatch(id -> id.owner().equals("java/lang/Thread")))
            return new Eligibility(false, List.of(), "DYNAMIC_THREADS");
        if (program.checks.stream().anyMatch(BytecodeProgram.Check::always))
            return new Eligibility(false, List.of(), "OBSERVE_ALL_CHECK");
        if (program.intrinsics.stream()
                .anyMatch(id -> id.owner().equals("java/lang/Object")
                        && Set.of("wait", "notify", "notifyAll").contains(id.name())))
            return new Eligibility(false, List.of(), "WAIT_NOTIFY_STATE");
        for (var method : program.methods.values()) {
            if ((method.flags & ClassFile.ACC_SYNCHRONIZED) != 0
                    || !method.code.exceptionHandlers().isEmpty())
                return new Eligibility(false, List.of(), "UNSUMMARIZED_MONITOR_OR_EXCEPTION");
        }
        var groups = new LinkedHashMap<String, List<Integer>>();
        for (int actor = 0; actor < program.actors.size(); actor++) {
            var method = program.methods.get(program.actors.get(actor));
            String signature = canonicalSignature(method);
            groups.computeIfAbsent(signature, ignored -> new ArrayList<>()).add(actor);
        }
        var classes = List.copyOf(groups.values());
        boolean hasSymmetry = classes.stream().anyMatch(group -> group.size() >= 2);
        return hasSymmetry
                ? new Eligibility(true, classes, null)
                : new Eligibility(false, classes, "NO_IDENTICAL_ACTORS");
    }

    /** Produces a deterministic structural fingerprint of a method's instruction stream.
     * @param method validated bytecode method
     * @return canonical signature independent of method name */
    private static String canonicalSignature(BytecodeMethod method) {
        var sb = new StringBuilder();
        sb.append(method.id.descriptor()).append('|');
        for (var op : method.ops.values()) {
            var insn = op.instruction();
            sb.append(insn.opcode().name());
            if (insn instanceof FieldInstruction f) {
                sb.append(':')
                        .append(f.owner().asInternalName())
                        .append('.')
                        .append(f.name().stringValue())
                        .append(':')
                        .append(f.type().stringValue());
            } else if (insn instanceof InvokeInstruction inv) {
                sb.append(':')
                        .append(inv.owner().asInternalName())
                        .append('.')
                        .append(inv.name().stringValue())
                        .append(inv.type().stringValue());
            } else if (insn instanceof ConstantInstruction c) {
                sb.append('=').append(c.constantValue());
            } else if (insn instanceof LoadInstruction l) {
                sb.append('@').append(l.slot());
            } else if (insn instanceof StoreInstruction s) {
                sb.append('@').append(s.slot());
            } else if (insn instanceof IncrementInstruction inc) {
                sb.append('@').append(inc.slot()).append('+').append(inc.constant());
            } else if (insn instanceof BranchInstruction br) {
                sb.append('>').append(br.target().toString());
            }
            sb.append(';');
        }
        return sb.toString();
    }
}
