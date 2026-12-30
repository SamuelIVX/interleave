/** Conservative metadata-only actor symmetry eligibility analysis for bytecode models (Spec 145). */
package dev.samhb.interleave.bytecode;

import java.lang.classfile.ClassFile;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.*;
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
            for (var op : method.ops.values()) {
                var code = op.instruction().opcode();
                if (code == Opcode.MONITORENTER || code == Opcode.MONITOREXIT)
                    return new Eligibility(false, List.of(), "UNSUMMARIZED_MONITOR_OR_EXCEPTION");
            }
        }
        var groups = new LinkedHashMap<List<Object>, List<Integer>>();
        for (int actor = 0; actor < program.actors.size(); actor++) {
            var method = program.methods.get(program.actors.get(actor));
            var signature = canonicalSignature(method);
            if (signature == null) return new Eligibility(false, List.of(), "UNSUPPORTED_INSTRUCTION");
            groups.computeIfAbsent(signature, ignored -> new ArrayList<>()).add(actor);
        }
        var classes = List.copyOf(groups.values());
        boolean hasSymmetry = classes.stream().anyMatch(group -> group.size() >= 2);
        return hasSymmetry
                ? new Eligibility(true, classes, null)
                : new Eligibility(false, classes, "NO_IDENTICAL_ACTORS");
    }

    /** Produces a structured, delimiter-free fingerprint of a method's instruction stream.
     * Uses resolved successor BCIs instead of {@code Label.toString()} so identical branching
     * methods match deterministically, and fails closed on unmodeled operand-bearing instructions.
     * @param method validated bytecode method
     * @return immutable structured token list independent of method name, or null when unencodable */
    private static List<Object> canonicalSignature(BytecodeMethod method) {
        var tokens = new ArrayList<Object>();
        tokens.add(method.id.descriptor());
        for (var op : method.ops.values()) {
            var insn = op.instruction();
            var token = new ArrayList<Object>();
            token.add(insn.opcode());
            if (insn instanceof FieldInstruction f) {
                token.add(f.owner().asInternalName());
                token.add(f.name().stringValue());
                token.add(f.type().stringValue());
            } else if (insn instanceof InvokeInstruction inv) {
                token.add(inv.owner().asInternalName());
                token.add(inv.name().stringValue());
                token.add(inv.type().stringValue());
                token.add(inv.isInterface());
            } else if (insn instanceof ConstantInstruction c) {
                token.add(
                        c.constantValue() == null
                                ? "NULL_CONST"
                                : c.constantValue().getClass().getName());
                token.add(Objects.toString(c.constantValue(), ""));
            } else if (insn instanceof LoadInstruction l) {
                token.add(l.slot());
            } else if (insn instanceof StoreInstruction s) {
                token.add(s.slot());
            } else if (insn instanceof IncrementInstruction inc) {
                token.add(inc.slot());
                token.add(inc.constant());
            } else if (insn instanceof BranchInstruction) {
                token.add(BytecodeVerifier.successors(method, op));
            } else if (insn instanceof NewPrimitiveArrayInstruction arr) {
                token.add(arr.typeKind());
            } else if (insn instanceof NewObjectInstruction obj) {
                token.add(obj.className().asInternalName());
            } else if (insn instanceof NewReferenceArrayInstruction arr) {
                token.add(arr.componentType().asInternalName());
            } else if (insn instanceof NewMultiArrayInstruction arr) {
                token.add(arr.arrayType().asInternalName());
                token.add(arr.dimensions());
            } else if (insn instanceof TypeCheckInstruction tc) {
                token.add(tc.type().asInternalName());
            } else if (insn instanceof LookupSwitchInstruction ls) {
                token.add(ls.cases().stream().map(SwitchCase::caseValue).toList());
                token.add(BytecodeVerifier.successors(method, op));
            } else if (insn instanceof TableSwitchInstruction ts) {
                token.add(ts.lowValue());
                token.add(ts.highValue());
                token.add(BytecodeVerifier.successors(method, op));
            } else if (insn instanceof InvokeDynamicInstruction) {
                return null;
            }
            tokens.add(List.copyOf(token));
        }
        return List.copyOf(tokens);
    }
}
