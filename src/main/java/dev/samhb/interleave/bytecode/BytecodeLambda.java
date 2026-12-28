/**
 * Metadata-only admission and synthetic closure generation for {@code LambdaMetafactory.metafactory}
 * (Spec 139 Stage 4b).
 */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.bytecode.BytecodeState.*;
import static java.lang.classfile.ClassFile.*;

import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.TypeKind;
import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.DirectMethodHandleDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Admits exact {@code java/lang/invoke/LambdaMetafactory.metafactory} call sites without host-JVM
 * linkage or target execution. Each call site synthesizes a real {@link ClassModel} implementing the
 * functional interface with captured values stored in final fields and its single abstract method
 * forwarding directly to the verified implementation method handle.
 */
final class BytecodeLambda {
    /** Exact trusted bootstrap descriptor, checked without loading {@code LambdaMetafactory}. */
    private static final String BOOTSTRAP =
            "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                    + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)"
                    + "Ljava/lang/invoke/CallSite;";
    /** Supported implementation method-handle kinds for this slice. */
    private static final Set<DirectMethodHandleDesc.Kind> ALLOWED_KINDS = Set.of(
            DirectMethodHandleDesc.Kind.STATIC,
            DirectMethodHandleDesc.Kind.VIRTUAL,
            DirectMethodHandleDesc.Kind.SPECIAL,
            DirectMethodHandleDesc.Kind.INTERFACE_VIRTUAL);

    /**
     * One synthesized closure definition bound to a single {@code invokedynamic} call site.
     *
     * @param internalName generated internal class name ({@code <caller>$$Lambda$<idx>})
     * @param callerOwner original declaring class containing the {@code invokedynamic} call site
     * @param model parsed {@link ClassModel} of the synthetic closure class
     * @param captureFields ordered capture field identifiers matching call-site stack arguments
     * @param implMethod exact implementation target method identity
     * @param samMethod synthetic single abstract method identity
     */
    record Site(
            String internalName,
            String callerOwner,
            ClassModel model,
            List<BytecodeProgram.FieldId> captureFields,
            BytecodeMethod.Id implMethod,
            BytecodeMethod.Id samMethod) {}

    /** Prevents instantiation of this static helper. */
    private BytecodeLambda() {}

    /**
     * Tests whether {@code invoke} targets the exact {@code LambdaMetafactory.metafactory} bootstrap.
     *
     * @param invoke untrusted {@code invokedynamic} instruction
     * @return {@code true} when owner, name, kind, and lookup descriptor match exactly
     */
    static boolean isLambdaMetafactory(InvokeDynamicInstruction invoke) {
        var handle = invoke.bootstrapMethod();
        return handle.owner().descriptorString().equals("Ljava/lang/invoke/LambdaMetafactory;")
                && handle.methodName().equals("metafactory")
                && handle.kind() == DirectMethodHandleDesc.Kind.STATIC
                && handle.lookupDescriptor().equals(BOOTSTRAP);
    }

    /**
     * Validates a {@code LambdaMetafactory.metafactory} call site against Stage 4b boundaries.
     *
     * @param invoke candidate lambda call site
     * @param location real callsite location
     * @throws BytecodeLoadException with {@code UNSUPPORTED} or {@code MALFORMED} on deviation
     */
    static void validate(InvokeDynamicInstruction invoke, BytecodeLocation location) {
        var args = invoke.bootstrapArgs();
        if (args.size() != 3
                || !(args.get(0) instanceof MethodTypeDesc samType)
                || !(args.get(1) instanceof DirectMethodHandleDesc impl)
                || !(args.get(2) instanceof MethodTypeDesc instantiatedType)) {
            throw BytecodeLoader.problem(
                    "UNSUPPORTED", "Unsupported LambdaMetafactory recipe: expected 3 standard args", location);
        }
        if (!samType.equals(instantiatedType)) {
            throw BytecodeLoader.problem(
                    "UNSUPPORTED",
                    "Unsupported LambdaMetafactory recipe: adapted/generic functional signatures are deferred",
                    location);
        }
        if (!ALLOWED_KINDS.contains(impl.kind())) {
            throw BytecodeLoader.problem(
                    "UNSUPPORTED", "Unsupported LambdaMetafactory recipe: handle kind " + impl.kind(), location);
        }
        var callType = invoke.typeSymbol();
        if (!callType.returnType().isClassOrInterface()) {
            throw BytecodeLoader.problem("MALFORMED", "LambdaMetafactory return type must be an interface", location);
        }
    }

    /**
     * Synthesizes a closed, verifiable JVM class representing one lambda call site.
     *
     * @param callerOwner internal class name containing the {@code invokedynamic}
     * @param index deterministic call-site index assigned by {@link BytecodeLoader}
     * @param invoke validated {@code LambdaMetafactory.metafactory} instruction
     * @return parsed closure site definition with ordered capture field descriptors
     */
    static Site synthesize(String callerOwner, int index, InvokeDynamicInstruction invoke) {
        var args = invoke.bootstrapArgs();
        var samType = (MethodTypeDesc) args.get(0);
        var impl = (DirectMethodHandleDesc) args.get(1);
        var samInterface = invoke.typeSymbol().returnType();
        String samName = invoke.name().stringValue();
        String lambdaName = callerOwner + "$$Lambda$" + index;
        var lambdaDesc = ClassDesc.ofInternalName(lambdaName);
        var captureTypes = invoke.typeSymbol().parameterList();
        var captureFields = new ArrayList<BytecodeProgram.FieldId>(captureTypes.size());
        for (int i = 0; i < captureTypes.size(); i++) {
            captureFields.add(new BytecodeProgram.FieldId(
                    lambdaName, "cap" + i, captureTypes.get(i).descriptorString()));
        }
        String implOwner = BytecodeHierarchy.referenceType(impl.owner().descriptorString());
        var implMethod = new BytecodeMethod.Id(implOwner, impl.methodName(), impl.lookupDescriptor());
        var samMethod = new BytecodeMethod.Id(lambdaName, samName, samType.descriptorString());
        byte[] bytes = ClassFile.of().build(lambdaDesc, cb -> {
            cb.withFlags(ACC_PUBLIC | ACC_FINAL | ACC_SYNTHETIC);
            cb.withSuperclass(ClassDesc.ofInternalName("java/lang/Object"));
            cb.withInterfaceSymbols(samInterface);
            for (int i = 0; i < captureTypes.size(); i++) {
                cb.withField("cap" + i, captureTypes.get(i), ACC_PRIVATE | ACC_FINAL);
            }
            cb.withMethodBody(samName, samType, ACC_PUBLIC, code -> {
                for (int i = 0; i < captureTypes.size(); i++) {
                    code.aload(0);
                    code.getfield(lambdaDesc, "cap" + i, captureTypes.get(i));
                }
                int slot = 1;
                for (var param : samType.parameterList()) {
                    var kind = TypeKind.from(param);
                    code.loadLocal(kind, slot);
                    slot += kind.slotSize();
                }
                var implOwnerDesc = impl.owner();
                var implTypeDesc = MethodTypeDesc.ofDescriptor(impl.lookupDescriptor());
                switch (impl.kind()) {
                    case STATIC -> code.invokestatic(implOwnerDesc, impl.methodName(), implTypeDesc);
                    case VIRTUAL -> code.invokevirtual(implOwnerDesc, impl.methodName(), implTypeDesc);
                    case SPECIAL -> code.invokespecial(implOwnerDesc, impl.methodName(), implTypeDesc);
                    case INTERFACE_VIRTUAL -> code.invokeinterface(implOwnerDesc, impl.methodName(), implTypeDesc);
                    default -> throw new IllegalStateException("Unexpected impl kind: " + impl.kind());
                }
                code.return_(TypeKind.from(samType.returnType()));
            });
        });
        return new Site(
                lambdaName,
                callerOwner,
                ClassFile.of().parse(bytes),
                List.copyOf(captureFields),
                implMethod,
                samMethod);
    }

    /**
     * Deterministic fuel cost for allocating one closure instance and populating its captures.
     *
     * @param site synthesized lambda site
     * @return one instruction plus one per captured field
     */
    static long cost(Site site) {
        return 1L + site.captureFields().size();
    }

    /**
     * Allocates a modeled closure instance on the heap, populates its captured fields from the top
     * of the operand stack, and pushes the resulting {@link Ref}.
     *
     * @param program frozen program metadata
     * @param state owned execution state
     * @param execution active execution for resource accounting
     * @param frame caller frame containing captured arguments on top of its stack
     * @param owner allocation namespace
     * @param site synthesized lambda site
     * @return {@code true} if allocated and pushed, {@code false} on resource cutoff
     */
    static boolean allocate(
            BytecodeProgram program,
            BytecodeState state,
            Execution execution,
            BytecodeFrame frame,
            int owner,
            Site site) {
        var fields = site.captureFields();
        int cells = 1 + fields.size();
        if (!OpcodeExecutor.reserve(program, execution, frame, owner, cells)) return false;
        var reference = new Ref(owner, execution.nextSequence++);
        var object = new ObjectValue(site.internalName());
        object.initialized = true;
        object.shared = owner == SETUP;
        var captured = new Value[fields.size()];
        for (int i = fields.size() - 1; i >= 0; i--) {
            captured[i] = frame.pop();
        }
        for (int i = 0; i < fields.size(); i++) {
            object.fields.put(fields.get(i), captured[i]);
        }
        state.heap.put(reference, object);
        execution.allocations++;
        execution.cells += cells;
        frame.push(reference);
        return true;
    }
}
