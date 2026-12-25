/** PIT-only monotone-fact and bounded-payload assertions for finite library checker loops. */
package dev.samhb.mutationharness;

import static java.lang.constant.ConstantDescs.*;

import java.lang.classfile.*;
import java.lang.classfile.instruction.*;
import java.lang.constant.*;
import java.lang.instrument.*;
import java.security.ProtectionDomain;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Injects JDK-only assertions; neither production classes nor interpreted programs gain agent hooks. */
final class LibraryWorkBudget {
    /** Owned checker namespace; application model classes are never selected. */
    private static final String PACKAGE = "dev/samhb/interleave/bytecode/";
    /** Exact host checker definitions. */
    private static final String ANALYSIS = PACKAGE + "BytecodeLibraryAnalysis", BUILDERS = PACKAGE + "BytecodeBuilders";
    /** Expected entry descriptors, including static argument layout. */
    private static final String VALIDATE = "(L" + PACKAGE + "BytecodeProgram;)V",
            MERGE = "(Ljava/util/Map;Ljava/util/ArrayDeque;IL" + ANALYSIS + "$Frame;)V",
            EXECUTE =
                    "(L" + PACKAGE + "BytecodeProgram;L" + PACKAGE + "BytecodeState;L" + PACKAGE
                            + "BytecodeState$Execution;IL" + PACKAGE + "BytecodeIntrinsics$Call;)L" + PACKAGE
                            + "BytecodeState$Value;";
    /** JDK and owned types referenced by injected instructions. */
    private static final ClassDesc MAP = ClassDesc.of("java.util.Map"),
            SET = ClassDesc.of("java.util.Set"),
            LIST = ClassDesc.of("java.util.List"),
            ARRAY_LIST = ClassDesc.of("java.util.ArrayList"),
            COLLECTION = ClassDesc.of("java.util.Collection"),
            ITERABLE = ClassDesc.of("java.lang.Iterable"),
            ITERATOR = ClassDesc.of("java.util.Iterator"),
            OWNER = ClassDesc.of(ANALYSIS.replace('/', '.')),
            FRAME = ClassDesc.of((ANALYSIS + "$Frame").replace('/', '.')),
            VALUE = ClassDesc.of((ANALYSIS + "$Value").replace('/', '.')),
            ASSERTION = ClassDesc.of("java.lang.AssertionError");

    /** Prevents construction of this transformation utility. */
    private LibraryWorkBudget() {}

    /** Attaches narrow checker transformers to the existing PIT-only agent.
     * @param instrumentation host instrumentation service */
    static void install(Instrumentation instrumentation) {
        instrumentation.addTransformer(new Transformer(), true);
    }

    /** Instruments original definitions or PIT redefinitions without adding fields/methods.
     * @param bytes trusted checker definition
     * @param redefinition whether one original call site may have been removed by PIT
     * @param loader checker loader for stack-map resolution
     * @return instrumented definition
     * @throws IllegalArgumentException for class, field, method or checkpoint drift */
    static byte[] instrument(byte[] bytes, boolean redefinition, ClassLoader loader) {
        var file =
                ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(ClassHierarchyResolver.ofClassLoading(loader)));
        var model = file.parse(bytes);
        String name = model.thisClass().asInternalName();
        if (name.equals(BUILDERS)) return builders(file, model, redefinition);
        if (!name.equals(ANALYSIS)) throw new IllegalArgumentException("Unexpected library checker class");
        requireMethod(model, "validate", VALIDATE);
        requireMethod(model, "merge", MERGE);
        for (String field : List.of("inputs", "returns", "fields", "elements", "writers", "clones"))
            requireField(model, field, "Ljava/util/Map;");
        requireField(model, "escaped", "Ljava/util/Set;");
        requireField(model, "changed", "Z");
        return merge(file, file.parse(outer(file, model)), redefinition);
    }

    /** Asserts strict growth whenever the actual fixed-point branch requests another pass.
     * Rank counts map/set entries and immutable origin memberships, not elapsed work. Each legitimate
     * repeated pass adds at least one fact; roots and all seven summaries participate.
     * @param file checker class-file service
     * @param model validated definition
     * @return definition with pass-progress assertions */
    private static byte[] outer(ClassFile file, ClassModel model) {
        int[] resets = {0}, checks = {0};
        var result = file.transformClass(
                model,
                ClassTransform.transformingMethodBodies(
                        m -> matches(m, "validate", VALIDATE), CodeTransform.ofStateful(() -> new CodeTransform() {
                            /** Invocation-local rank and checker reference; no fields are added. */
                            private int before, after, instance, flag;
                            /** The original convergence read must be followed by its conditional backedge. */
                            private boolean convergence;
                            /** Allocates scratch slots before the original first pass.
                             * @param code destination method */
                            @Override
                            public void atStart(CodeBuilder code) {
                                before = code.allocateLocal(TypeKind.LONG);
                                after = code.allocateLocal(TypeKind.LONG);
                                instance = code.allocateLocal(TypeKind.REFERENCE);
                                flag = code.allocateLocal(TypeKind.INT);
                                code.lconst_0().lstore(before);
                            }
                            /** Captures pass entry at changed=false and checks the actual taken convergence backedge.
                             * @param code destination method
                             * @param item original or singly mutated element */
                            @Override
                            public void accept(CodeBuilder code, CodeElement item) {
                                if (item instanceof FieldInstruction field
                                        && field.owner().asInternalName().equals(ANALYSIS)
                                        && field.name().equalsString("changed")
                                        && field.type().equalsString("Z")) {
                                    if (field.opcode() == Opcode.PUTFIELD) {
                                        resets[0]++;
                                        code.dup2().istore(flag).astore(instance);
                                        code.with(item);
                                        code.iload(flag)
                                                .ifThen(Opcode.IFEQ, reset -> analysisRank(reset, instance, before));
                                        return;
                                    }
                                    if (field.opcode() == Opcode.GETFIELD) {
                                        convergence = true;
                                        code.dup().astore(instance);
                                        code.with(item);
                                        return;
                                    }
                                }
                                if (convergence && item instanceof BranchInstruction branch) {
                                    if (branch.opcode() != Opcode.IFNE && branch.opcode() != Opcode.IFEQ)
                                        throw new IllegalArgumentException("Unexpected convergence branch");
                                    convergence = false;
                                    checks[0]++;
                                    // Follow the real branch, including PIT's negated condition. A stable false
                                    // flag can otherwise repeat forever without reaching the old true-only guard.
                                    code.ifThen(branch.opcode(), check -> {
                                        analysisRank(check, instance, after);
                                        check.lload(after)
                                                .lload(before)
                                                .lcmp()
                                                .ifThen(Opcode.IFLE, LibraryWorkBudget::progressFailure);
                                        check.goto_(branch.target());
                                    });
                                    return;
                                }
                                code.with(item);
                            }
                        })));
        if (resets[0] != 2 || checks[0] != 1)
            throw new IllegalArgumentException("Unexpected analysis pass checkpoints");
        return result;
    }

    /** Requires each frame enqueue to add a slot/origin fact at that BCI.
     * Duplicate pending entries remain valid when distinct merges each grew the stored frame.
     * @param file checker class-file service
     * @param model definition with outer assertions
     * @param redefinition whether a single enqueue call may have been removed
     * @return definition with CFG progress assertions */
    private static byte[] merge(ClassFile file, ClassModel model, boolean redefinition) {
        int[] sites = {0};
        var result = file.transformClass(
                model,
                ClassTransform.transformingMethodBodies(
                        m -> matches(m, "merge", MERGE), CodeTransform.ofStateful(() -> new CodeTransform() {
                            /** Before/after lattice ranks and reusable frame reference. */
                            private int before, after, frame;
                            /** Samples the independently read original frame at this BCI.
                             * @param code destination method */
                            @Override
                            public void atStart(CodeBuilder code) {
                                before = code.allocateLocal(TypeKind.LONG);
                                after = code.allocateLocal(TypeKind.LONG);
                                frame = code.allocateLocal(TypeKind.REFERENCE);
                                frameRank(code, frame, before);
                            }
                            /** Checks actual stored facts before each original queue insertion.
                             * @param code destination method
                             * @param item original or singly mutated element */
                            @Override
                            public void accept(CodeBuilder code, CodeElement item) {
                                if (item instanceof InvokeInstruction call
                                        && call.owner().asInternalName().equals("java/util/ArrayDeque")
                                        && call.name().equalsString("add")
                                        && call.type().equalsString("(Ljava/lang/Object;)Z")) {
                                    sites[0]++;
                                    frameRank(code, frame, after);
                                    code.lload(after)
                                            .lload(before)
                                            .lcmp()
                                            .ifThen(Opcode.IFLE, LibraryWorkBudget::progressFailure);
                                }
                                code.with(item);
                            }
                        })));
        if (sites[0] != 2 && !(redefinition && sites[0] == 1))
            throw new IllegalArgumentException("Unexpected frame enqueue checkpoints");
        return result;
    }

    /** Emits a complete finite-fact rank without copying mutable summaries or calling agent code.
     * @param code destination body
     * @param instance analysis reference local
     * @param rank long destination local */
    private static void analysisRank(CodeBuilder code, int instance, int rank) {
        code.lconst_0().lstore(rank);
        for (String name : List.of("inputs", "returns", "fields", "elements", "writers", "clones")) {
            code.aload(instance).getfield(OWNER, name, MAP).invokeinterface(MAP, "size", MethodTypeDesc.of(CD_int));
            add(code, rank);
            iterate(
                    code,
                    c -> c.aload(instance)
                            .getfield(OWNER, name, MAP)
                            .invokeinterface(MAP, "values", MethodTypeDesc.of(COLLECTION)),
                    (c, item) -> {
                        if (name.equals("inputs")) {
                            c.aload(item).checkcast(LIST).invokeinterface(LIST, "size", MethodTypeDesc.of(CD_int));
                            add(c, rank);
                            iterate(
                                    c,
                                    nested -> nested.aload(item).checkcast(LIST),
                                    (nested, value) -> originRank(nested, value, rank));
                        } else if (name.equals("writers") || name.equals("clones")) {
                            c.aload(item).checkcast(SET).invokeinterface(SET, "size", MethodTypeDesc.of(CD_int));
                            add(c, rank);
                        } else originRank(c, item, rank);
                    });
        }
        code.aload(instance).getfield(OWNER, "escaped", SET).invokeinterface(SET, "size", MethodTypeDesc.of(CD_int));
        add(code, rank);
    }

    /** Ranks the current merge method's states[bci], with -1 for an absent frame.
     * @param code destination body, preserving existing invocation operands
     * @param frame scratch reference local
     * @param rank long destination local */
    private static void frameRank(CodeBuilder code, int frame, int rank) {
        code.aload(0)
                .iload(2)
                .invokestatic(
                        ClassDesc.of("java.lang.Integer"),
                        "valueOf",
                        MethodTypeDesc.of(ClassDesc.of("java.lang.Integer"), CD_int))
                .invokeinterface(MAP, "get", MethodTypeDesc.of(CD_Object, CD_Object))
                .checkcast(FRAME)
                .astore(frame);
        code.ldc(-1L).lstore(rank);
        code.aload(frame).ifThen(Opcode.IFNONNULL, present -> {
            present.lconst_0()
                    .lstore(rank)
                    .aload(frame)
                    .getfield(FRAME, "locals", MAP)
                    .invokeinterface(MAP, "size", MethodTypeDesc.of(CD_int));
            add(present, rank);
            iterate(
                    present,
                    c -> c.aload(frame)
                            .getfield(FRAME, "locals", MAP)
                            .invokeinterface(MAP, "values", MethodTypeDesc.of(COLLECTION)),
                    (c, value) -> originRank(c, value, rank));
            present.aload(frame)
                    .getfield(FRAME, "stack", ARRAY_LIST)
                    .invokevirtual(ARRAY_LIST, "size", MethodTypeDesc.of(CD_int));
            add(present, rank);
            iterate(
                    present,
                    c -> c.aload(frame).getfield(FRAME, "stack", ARRAY_LIST),
                    (c, value) -> originRank(c, value, rank));
        });
    }

    /** Adds immutable allocation-origin memberships to a lattice rank.
     * @param code destination body
     * @param value abstract value local
     * @param rank long accumulator */
    private static void originRank(CodeBuilder code, int value, int rank) {
        code.aload(value)
                .checkcast(VALUE)
                .invokevirtual(VALUE, "origins", MethodTypeDesc.of(SET))
                .invokeinterface(SET, "size", MethodTypeDesc.of(CD_int));
        add(code, rank);
    }

    /** Widens and adds one nonnegative collection size, avoiding int overflow.
     * @param code destination body with a size operand
     * @param rank long accumulator */
    private static void add(CodeBuilder code, int rank) {
        code.i2l().lload(rank).ladd().lstore(rank);
    }

    /** Emits a JDK iterator loop in the transformed body, retaining its lower operand stack.
     * @param code destination body
     * @param source emitter that pushes the Iterable
     * @param body emitter consuming an item through its scratch local */
    private static void iterate(CodeBuilder code, Consumer<CodeBuilder> source, BiConsumer<CodeBuilder, Integer> body) {
        int iterator = code.allocateLocal(TypeKind.REFERENCE), item = code.allocateLocal(TypeKind.REFERENCE);
        source.accept(code);
        code.invokeinterface(ITERABLE, "iterator", MethodTypeDesc.of(ITERATOR)).astore(iterator);
        var start = code.newLabel();
        var end = code.newLabel();
        code.labelBinding(start)
                .aload(iterator)
                .invokeinterface(ITERATOR, "hasNext", MethodTypeDesc.of(CD_boolean))
                .ifeq(end);
        code.aload(iterator)
                .invokeinterface(ITERATOR, "next", MethodTypeDesc.of(CD_Object))
                .astore(item);
        body.accept(code, item);
        code.goto_(start).labelBinding(end);
    }

    /** Bounds payload writes by two scalar fields, capacity growth and copied units:2+2*maxLength.
     * @param file checker class-file service
     * @param model original or singly mutated builder definition
     * @param redefinition whether a single write checkpoint may be absent
     * @return builder with an invocation-local logical payload assertion */
    private static byte[] builders(ClassFile file, ClassModel model, boolean redefinition) {
        requireMethod(model, "execute", EXECUTE);
        int[] sites = {0};
        var result = file.transformClass(
                model,
                ClassTransform.transformingMethodBodies(
                        m -> matches(m, "execute", EXECUTE), CodeTransform.ofStateful(() -> new CodeTransform() {
                            /** Independent payload-write allowance. */
                            private int remaining;
                            /** Derives the allowance from the immutable selected String ceiling.
                             * @param code destination method */
                            @Override
                            public void atStart(CodeBuilder code) {
                                remaining = code.allocateLocal(TypeKind.INT);
                                var program = ClassDesc.of((PACKAGE + "BytecodeProgram").replace('/', '.'));
                                var limits = ClassDesc.of((PACKAGE + "BytecodeLimits").replace('/', '.'));
                                code.aload(0)
                                        .getfield(program, "limits", limits)
                                        .invokevirtual(limits, "maxStringLength", MethodTypeDesc.of(CD_int))
                                        .iconst_2()
                                        .imul()
                                        .iconst_2()
                                        .iadd()
                                        .istore(remaining);
                            }
                            /** Asserts before a corrupt loop can grow the field map without limit.
                             * @param code destination method
                             * @param item original or singly mutated element */
                            @Override
                            public void accept(CodeBuilder code, CodeElement item) {
                                if (item instanceof InvokeInstruction call
                                        && call.owner().asInternalName().equals("java/util/NavigableMap")
                                        && call.name().equalsString("put")
                                        && call.type()
                                                .equalsString(
                                                        "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;")) {
                                    sites[0]++;
                                    code.iinc(remaining, -1)
                                            .iload(remaining)
                                            .ifThen(
                                                    Opcode.IFLT,
                                                    bad -> failure(bad, "Builder payload work bound exceeded"));
                                }
                                code.with(item);
                            }
                        })));
        if (sites[0] != 4 && !(redefinition && sites[0] == 3))
            throw new IllegalArgumentException("Unexpected builder payload checkpoints");
        return result;
    }

    /** Emits the exact nonprogress assertion used by child oracles.
     * @param code destination failure branch */
    private static void progressFailure(CodeBuilder code) {
        failure(code, "Library analysis made no monotone progress");
    }
    /** Throws a plain assertion without a runtime agent dependency.
     * @param code destination failure branch
     * @param message fixed diagnostic */
    private static void failure(CodeBuilder code, String message) {
        code.new_(ASSERTION)
                .dup()
                .ldc(message)
                .invokespecial(ASSERTION, INIT_NAME, MethodTypeDesc.of(CD_void, CD_Object))
                .athrow();
    }

    /** Checks an exact static entry layout before adding scratch locals.
     * @param model owned definition
     * @param name method name
     * @param descriptor erased method descriptor */
    private static void requireMethod(ClassModel model, String name, String descriptor) {
        if (model.methods().stream().filter(m -> matches(m, name, descriptor)).count() != 1)
            throw new IllegalArgumentException("Unexpected library method binding");
    }
    /** Recognizes an implemented static entry.
     * @param method candidate declaration
     * @param name required name
     * @param descriptor required JVM descriptor
     * @return whether the signature and local layout match */
    private static boolean matches(MethodModel method, String name, String descriptor) {
        return method.methodName().equalsString(name)
                && method.methodType().equalsString(descriptor)
                && method.flags().has(java.lang.reflect.AccessFlag.STATIC)
                && method.code().isPresent();
    }
    /** Checks one independent fact-summary field.
     * @param model owned definition
     * @param name expected field
     * @param descriptor erased JVM type */
    private static void requireField(ClassModel model, String name, String descriptor) {
        if (model.fields().stream()
                        .filter(f -> f.fieldName().equalsString(name)
                                && f.fieldType().equalsString(descriptor)
                                && !f.flags().has(java.lang.reflect.AccessFlag.STATIC))
                        .count()
                != 1) throw new IllegalArgumentException("Unexpected library fact field binding");
    }

    /** Never transforms model programs and makes binding failures visible to the test JVM. */
    private static final class Transformer implements ClassFileTransformer {
        /** Restricts construction to the owning agent. */
        private Transformer() {}
        /** Handles initial definitions and PIT's redefinitions of the two owned checker classes.
         * @param module defining module
         * @param loader host checker loader
         * @param name internal checker name
         * @param redefining original definition for PIT, otherwise null
         * @param domain protection domain
         * @param bytes original or singly mutated bytes
         * @return null for unrelated classes, checked bytes, or invalid bytes on shape drift */
        @Override
        public byte[] transform(
                Module module,
                ClassLoader loader,
                String name,
                Class<?> redefining,
                ProtectionDomain domain,
                byte[] bytes) {
            if (!ANALYSIS.equals(name) && !BUILDERS.equals(name)) return null;
            try {
                return instrument(bytes, redefining != null, loader);
            } catch (RuntimeException failure) {
                System.err.println("Library mutation harness rejected " + name + ": " + failure.getMessage());
                return new byte[] {0};
            }
        }
    }
}
