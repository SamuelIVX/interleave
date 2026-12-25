/** PIT-only finite-input assertion for CLI argument processing. */
package dev.samhb.mutationharness;

import static java.lang.constant.ConstantDescs.*;

import java.lang.classfile.*;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;
import java.util.List;

/** Stops reproduced argument-counter cycles without changing production parsing or deadlines. */
final class CliWorkBudget {
    /** Only the CLI definition is eligible for transformation. */
    private static final String TARGET = "dev/samhb/interleave/cli/Main";
    /** Three static argument processors share the same local-slot and return layout. */
    private static final List<String> METHODS = List.of("run", "handleGenerate", "handleBytecode");
    /** Exact argument-array, output and diagnostic signature. */
    private static final String TYPE = "([Ljava/lang/String;Ljava/io/PrintStream;Ljava/io/PrintStream;)I";
    /** Independently counted original argument reads, in method-ledger order. */
    private static final List<Integer> READS = List.of(16, 8, 3);
    /** Injected checks depend only on a JDK assertion type. */
    private static final ClassDesc ASSERTION = ClassDesc.of("java.lang.AssertionError");

    /** Prevents construction of this instrumentation utility. */
    private CliWorkBudget() {}

    /** Installs the guard for initial definitions and PIT redefinitions.
     * @param instrumentation JVM instrumentation service */
    static void install(Instrumentation instrumentation) {
        instrumentation.addTransformer(new Transformer(), true);
    }

    /** Adds an invocation-local argument-read bound after validating the binding shape.
     * Correct parsing consumes at least one token per iteration and reads at most three
     * argument elements per consumed token, plus the runner's initial mode selection and
     * terminal unknown-name diagnostic. The long counter starts at {@code 3*N+2},
     * where N is the argument-array length, with widening before arithmetic.
     * @param bytes original or single-mutant CLI definition
     * @param loader defining loader used to resolve application hierarchy metadata
     * @return guarded bytes with no new fields or application dependencies
     * @throws IllegalArgumentException if class, method or read checkpoints drift */
    static byte[] instrument(byte[] bytes, ClassLoader loader) {
        var file =
                ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(ClassHierarchyResolver.ofClassLoading(loader)));
        var model = file.parse(bytes);
        if (!model.thisClass().asInternalName().equals(TARGET))
            throw new IllegalArgumentException("Unexpected CLI class shape");
        int[] reads = new int[METHODS.size()];
        ClassTransform transform = ClassTransform.ACCEPT_ALL;
        for (int i = 0; i < METHODS.size(); i++) {
            String name = METHODS.get(i);
            if (model.methods().stream().filter(method -> matches(method, name)).count() != 1)
                throw new IllegalArgumentException("Unexpected CLI argument method shape");
            transform = transform.andThen(guard(name, i, reads));
        }
        byte[] result = file.transformClass(model, transform);
        for (int i = 0; i < reads.length; i++) {
            // Configured single-instruction mutants preserve AALOAD sites, including call removals.
            if (reads[i] != READS.get(i)) throw new IllegalArgumentException("Unexpected CLI argument-read shape");
        }
        return result;
    }

    /** Selects only the documented static argument processors.
     * @param method candidate method
     * @param name required method name
     * @return whether its name, descriptor and static local layout match */
    private static boolean matches(MethodModel method, String name) {
        return method.methodName().equalsString(name)
                && method.methodType().equalsString(TYPE)
                && method.flags().has(java.lang.reflect.AccessFlag.STATIC);
    }

    /** Charges argument array reads against a finite, invocation-local counter.
     * @param name argument-processing method
     * @param index method-ledger position
     * @param reads observed static checkpoint counts
     * @return method-body transform with a fresh long counter */
    private static ClassTransform guard(String name, int index, int[] reads) {
        return ClassTransform.transformingMethodBodies(
                method -> matches(method, name), CodeTransform.ofStateful(() -> new CodeTransform() {
                    /** Remaining reads for this invocation, independent of the mutated cursor. */
                    private int remaining;

                    /** Initializes the source-derived bound without int overflow.
                     * @param code destination method body */
                    @Override
                    public void atStart(CodeBuilder code) {
                        remaining = code.allocateLocal(TypeKind.LONG);
                        code.aload(0)
                                .arraylength()
                                .i2l()
                                .ldc(3L)
                                .lmul()
                                .ldc(2L)
                                .ladd()
                                .lstore(remaining);
                    }

                    /** Checks each original argument-element read before executing it.
                     * @param code destination method body
                     * @param element original bytecode element */
                    @Override
                    public void accept(CodeBuilder code, CodeElement element) {
                        if (element instanceof Instruction instruction && instruction.opcode() == Opcode.AALOAD) {
                            reads[index]++;
                            code.lload(remaining)
                                    .lconst_1()
                                    .lsub()
                                    .lstore(remaining)
                                    .lload(remaining)
                                    .lconst_0()
                                    .lcmp()
                                    .ifThen(
                                            Opcode.IFLT,
                                            bad -> bad.new_(ASSERTION)
                                                    .dup()
                                                    .ldc("CLI argument processing exceeded its finite input bound")
                                                    .invokespecial(
                                                            ASSERTION, INIT_NAME, MethodTypeDesc.of(CD_void, CD_Object))
                                                    .athrow());
                        }
                        code.with(element);
                    }
                }));
    }

    /** Restricts transformation to the CLI and makes shape drift fail class definition visibly. */
    private static final class Transformer implements ClassFileTransformer {
        /** Restricts construction to this guard. */
        private Transformer() {}

        /** Rewrites both original and PIT-mutated CLI definitions.
         * @param module defining module
         * @param loader defining class loader
         * @param name internal class name
         * @param redefining existing definition, or null on first load
         * @param domain defining protection domain
         * @param bytes incoming class bytes
         * @return null for unrelated classes, guarded bytes, or invalid bytes on drift */
        @Override
        public byte[] transform(
                Module module,
                ClassLoader loader,
                String name,
                Class<?> redefining,
                ProtectionDomain domain,
                byte[] bytes) {
            if (!TARGET.equals(name)) return null;
            try {
                return instrument(bytes, loader);
            } catch (RuntimeException failure) {
                // Transformer exceptions are ignored by the JVM; invalid bytes force a visible failure.
                System.err.println("CLI mutation harness rejected unexpected bytecode shape");
                return new byte[] {0};
            }
        }
    }
}
