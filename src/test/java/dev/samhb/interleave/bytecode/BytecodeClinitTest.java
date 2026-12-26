/** Tests for Spec 137 bounded straight-line <clinit> admission and deterministic setup execution. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.InterleaveRunner;
import dev.samhb.interleave.Strategy;
import dev.samhb.interleave.TestResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class BytecodeClinitTest {
    @TempDir
    Path temp;

    @Test
    void admitsStaticFinalObjectLockForSerializedPassAndDeadlock() throws Exception {
        Path passDir = compile(temp.resolve("lock-pass"), "Fixture", """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    private static final Object LOCK = new Object();
                    private int count;

                    @Actor(id = 0)
                    public void a() { synchronized (LOCK) { count = count + 1; } }

                    @Actor(id = 1)
                    public void b() { synchronized (LOCK) { count = count + 1; } }

                    @Check
                    public boolean ok() { return count == 2; }
                }
                """);
        BytecodeProgram passProgram = BytecodeLoader.load(passDir, "Fixture", BytecodeLimits.defaults());
        assertEquals("BYTECODE-SC-7", passProgram.profileVersion());
        TestResult passResult = InterleaveRunner.builder()
                .strategy(Strategy.DFS)
                .maxStates(50_000)
                .build()
                .runBytecode(passProgram);
        assertFalse(passResult.hasIncomplete());
        assertFalse(passResult.limitExceeded());
        assertFalse(passResult.hasViolation());
        assertTrue(passResult.deadlockedTraces().isEmpty());

        Path deadDir = compile(temp.resolve("lock-deadlock"), "Fixture", """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    private static final Object A = new Object();
                    private static final Object B = new Object();

                    @Actor(id = 0)
                    public void first() { synchronized (A) { synchronized (B) {} } }

                    @Actor(id = 1)
                    public void second() { synchronized (B) { synchronized (A) {} } }
                }
                """);
        BytecodeProgram deadProgram = BytecodeLoader.load(deadDir, "Fixture", BytecodeLimits.defaults());
        assertEquals("BYTECODE-SC-7", deadProgram.profileVersion());
        TestResult deadResult = InterleaveRunner.builder()
                .strategy(Strategy.DFS)
                .maxStates(50_000)
                .build()
                .runBytecode(deadProgram);
        assertFalse(deadResult.hasIncomplete());
        assertFalse(deadResult.limitExceeded());
        assertFalse(deadResult.deadlockedTraces().isEmpty());
    }

    @Test
    void admitsStaticFinalPrimitiveArrayReadByActors() throws Exception {
        Path dir = compile(temp.resolve("static-array"), "Fixture", """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    private static final int[] TABLE = {1, 2, 3};
                    private int sum;

                    @Actor(id = 0)
                    public void a() { sum = TABLE[0] + TABLE[1]; }

                    @Actor(id = 1)
                    public void b() { sum = TABLE[0] + TABLE[2]; }

                    @Check
                    public boolean ok() { return sum == 3 || sum == 4; }
                }
                """);
        BytecodeProgram program = BytecodeLoader.load(dir, "Fixture", BytecodeLimits.defaults());
        assertEquals("BYTECODE-SC-7", program.profileVersion());
        TestResult result = InterleaveRunner.builder()
                .strategy(Strategy.DFS)
                .maxStates(50_000)
                .build()
                .runBytecode(program);
        assertFalse(result.hasIncomplete());
        assertFalse(result.limitExceeded());
        assertFalse(result.hasViolation());
    }

    @Test
    void setupExhaustionInsideClinitFailsWithSetup() throws Exception {
        Path dir = compile(temp.resolve("setup-exhaust"), "Fixture", """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    private static final Object LOCK_A = new Object();
                    private static final Object LOCK_B = new Object();
                    private static final Object LOCK_C = new Object();
                    private static final int[] TABLE = {1, 2, 3, 4};

                    @Actor(id = 0)
                    public void a() { synchronized (LOCK_A) {} }

                    @Actor(id = 1)
                    public void b() { int x = TABLE[0]; synchronized (LOCK_B) { synchronized (LOCK_C) { if (x < 0) return; } } }
                }
                """);
        var tightInstructions = new BytecodeLimits(256, 128, 8192, 32, 64, 256, 3, 128, 8192, 1024);
        var instFailure =
                assertThrows(BytecodeLoadException.class, () -> BytecodeLoader.load(dir, "Fixture", tightInstructions));
        assertEquals("SETUP", instFailure.category());

        var tightAllocs = new BytecodeLimits(256, 128, 8192, 32, 64, 256, 4096, 2, 8192, 1024);
        var allocFailure =
                assertThrows(BytecodeLoadException.class, () -> BytecodeLoader.load(dir, "Fixture", tightAllocs));
        assertEquals("SETUP", allocFailure.category());

        var tightCells = new BytecodeLimits(256, 128, 8192, 32, 64, 256, 4096, 128, 10, 1024);
        var cellFailure =
                assertThrows(BytecodeLoadException.class, () -> BytecodeLoader.load(dir, "Fixture", tightCells));
        assertEquals("SETUP", cellFailure.category());
    }

    @Test
    void rejectsDisallowedClinitConstructs() throws Exception {
        assertRejectedClinit("branch", """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    private static final int X;
                    static { int y = 1; X = y == 1 ? 2 : 3; }
                    @Actor(id = 0) public void a() {}
                    @Actor(id = 1) public void b() {}
                }
                """);
        assertRejectedClinit("loop", """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    private static final int[] A = new int[4];
                    static { for (int i = 0; i < A.length; i++) A[i] = i; }
                    @Actor(id = 0) public void a() {}
                    @Actor(id = 1) public void b() {}
                }
                """);
        assertRejectedClinit("helper-call", """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    private static final int X = helper();
                    private static int helper() { return 42; }
                    @Actor(id = 0) public void a() {}
                    @Actor(id = 1) public void b() {}
                }
                """);
        assertRejectedClinit("custom-constructor", """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    private static final Helper H = new Helper();
                    static class Helper {}
                    @Actor(id = 0) public void a() {}
                    @Actor(id = 1) public void b() {}
                }
                """);
        assertRejectedClinit("try-catch", """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    private static final Object X;
                    static {
                        Object t;
                        try { t = new Object(); } catch (Exception e) { t = null; }
                        X = t;
                    }
                    @Actor(id = 0) public void a() {}
                    @Actor(id = 1) public void b() {}
                }
                """);
    }

    /**
     * Verifies {@code assert cond;} executes deterministically enabled ({@code -ea}), passing when
     * true and throwing a modeled {@code java/lang/AssertionError} when false (Spec 139 Stage 1).
     *
     * @throws Exception if compiling the test fixtures fails
     */
    @Test
    void admitsAssertStatementWhenTrueAndThrowsAssertionErrorWhenFalse() throws Exception {
        Path passDir = compile(temp.resolve("assert-pass"), "Fixture", """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    private int x = 1;
                    @Actor(id = 0) public void a() { assert x > 0; }
                    @Actor(id = 1) public void b() {}
                }
                """);
        BytecodeProgram passProgram = BytecodeLoader.load(passDir, "Fixture", BytecodeLimits.defaults());
        assertEquals("BYTECODE-SC-7", passProgram.profileVersion());
        TestResult passResult = InterleaveRunner.builder()
                .strategy(Strategy.DFS)
                .maxStates(50_000)
                .build()
                .runBytecode(passProgram);
        assertFalse(passResult.hasIncomplete());
        assertFalse(passResult.hasViolation());

        Path failDir = compile(temp.resolve("assert-fail"), "Fixture", """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    private int x = 0;
                    @Actor(id = 0) public void a() { assert x > 0; }
                    @Actor(id = 1) public void b() {}
                }
                """);
        BytecodeProgram failProgram = BytecodeLoader.load(failDir, "Fixture", BytecodeLimits.defaults());
        assertEquals("BYTECODE-SC-7", failProgram.profileVersion());
        TestResult failResult = InterleaveRunner.builder()
                .strategy(Strategy.DFS)
                .maxStates(50_000)
                .build()
                .runBytecode(failProgram);
        assertTrue(failResult.hasViolation());
        assertEquals(
                "java/lang/AssertionError",
                failResult
                        .failingTraces()
                        .getFirst()
                        .bytecodeEvidence()
                        .terminal()
                        .fault()
                        .type());
    }

    /**
     * Verifies an assertion-status {@code <clinit>} prefix followed by a straight-line
     * {@code static final Object LOCK = new Object();} both initializes cleanly and enforces mutual
     * exclusion (Spec 139 Stage 1).
     *
     * @throws Exception if compiling the test fixture fails
     */
    @Test
    void admitsAssertCombinedWithStaticFinalObjectLock() throws Exception {
        Path dir = compile(temp.resolve("assert-and-lock"), "Fixture", """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    private static final Object LOCK = new Object();
                    private int count;
                    @Actor(id = 0) public void a() { synchronized (LOCK) { count = count + 1; assert count >= 1; } }
                    @Actor(id = 1) public void b() { synchronized (LOCK) { count = count + 1; assert count >= 1; } }
                    @Check public boolean ok() { return count == 2; }
                }
                """);
        BytecodeProgram program = BytecodeLoader.load(dir, "Fixture", BytecodeLimits.defaults());
        assertEquals("BYTECODE-SC-7", program.profileVersion());
        TestResult result = InterleaveRunner.builder()
                .strategy(Strategy.DFS)
                .maxStates(50_000)
                .build()
                .runBytecode(program);
        assertFalse(result.hasIncomplete());
        assertFalse(result.hasViolation());
    }

    /**
     * Verifies a {@code <clinit>} calling {@code desiredAssertionStatus()} on another class or
     * writing a non-assertion field still rejects with {@code BC-UNSUPPORTED-CLINIT}.
     *
     * @throws Exception if compiling the test fixtures fails
     */
    @Test
    void rejectsSpoofedDesiredAssertionStatusClinit() throws Exception {
        Path dir = compileMultiple(
                temp.resolve("assert-spoof"),
                List.of(new Source("Other", "public class Other {}"), new Source("Fixture", """
                                import dev.samhb.interleave.bytecode.*;
                                @Model
                                public class Fixture {
                                    static final boolean $assertionsDisabled = !Other.class.desiredAssertionStatus();
                                    @Actor(id = 0) public void a() { if ($assertionsDisabled) return; }
                                    @Actor(id = 1) public void b() {}
                                }
                                """)));
        assertClinitRejected(dir);
    }

    /**
     * Verifies a nested helper class using {@code assert} (where {@code javac} emits
     * {@code LDC Fixture.class} for {@code Fixture$Helper}) is admitted and throws
     * {@code java/lang/AssertionError} when false.
     *
     * @throws Exception if compiling the test fixture fails
     */
    @Test
    void admitsNestedAssertionHelperUsingEnclosingClassLiteral() throws Exception {
        Path dir = compile(temp.resolve("nested-assert"), "Fixture", """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    static class Helper {
                        static void check(int x) { assert x > 0; }
                    }
                    private int x = 0;
                    @Actor(id = 0) public void a() { Helper.check(x); }
                    @Actor(id = 1) public void b() {}
                }
                """);
        BytecodeProgram program = BytecodeLoader.load(dir, "Fixture", BytecodeLimits.defaults());
        assertEquals("BYTECODE-SC-7", program.profileVersion());
        TestResult result = InterleaveRunner.builder()
                .strategy(Strategy.DFS)
                .maxStates(50_000)
                .build()
                .runBytecode(program);
        assertTrue(result.hasViolation());
        assertEquals(
                "java/lang/AssertionError",
                result.failingTraces()
                        .getFirst()
                        .bytecodeEvidence()
                        .terminal()
                        .fault()
                        .type());
    }

    /**
     * Verifies an ordinary (non-synthetic) {@code static final boolean $assertionsDisabled} field
     * initialized with own-class {@code desiredAssertionStatus()} is rejected with
     * {@code BC-UNSUPPORTED-CLINIT}.
     *
     * @throws Exception if compiling the test fixture fails
     */
    @Test
    void rejectsOwnClassNonSyntheticAssertionsDisabledField() throws Exception {
        Path dir = compile(temp.resolve("non-synthetic-assert-field"), "Fixture", """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    static final boolean $assertionsDisabled = !Fixture.class.desiredAssertionStatus();
                    @Actor(id = 0) public void a() { if ($assertionsDisabled) return; }
                    @Actor(id = 1) public void b() {}
                }
                """);
        assertClinitRejected(dir);
    }

    /**
     * Verifies a handcrafted {@code <clinit>} that overwrites {@code $assertionsDisabled} with
     * {@code iconst_1} after a valid assertion-status prefix is rejected with
     * {@code BC-UNSUPPORTED-CLINIT}.
     *
     * @throws Exception if compiling or transforming the test fixture fails
     */
    @Test
    void rejectsPostPrefixOverwriteOfAssertionsDisabled() throws Exception {
        Path dir = compile(temp.resolve("assert-overwrite"), "Fixture", """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    private int x = 0;
                    @Actor(id = 0) public void a() { assert x > 0; }
                    @Actor(id = 1) public void b() {}
                }
                """);
        var cf = java.lang.classfile.ClassFile.of();
        var fixtureDesc = java.lang.constant.ClassDesc.of("Fixture");
        var boolDesc = java.lang.constant.ConstantDescs.CD_boolean;
        var initDesc = java.lang.constant.MethodTypeDesc.ofDescriptor("()V");
        byte[] original = Files.readAllBytes(dir.resolve("Fixture.class"));
        byte[] transformed = cf.transformClass(
                cf.parse(original),
                java.lang.classfile.ClassTransform.transformingMethodBodies(
                        m -> m.methodName().equalsString("<clinit>"), (builder, element) -> {
                            if (element instanceof java.lang.classfile.instruction.ReturnInstruction) {
                                builder.iconst_1().putstatic(fixtureDesc, "$assertionsDisabled", boolDesc);
                            }
                            builder.with(element);
                        }));
        Files.write(dir.resolve("Fixture.class"), transformed);
        assertClinitRejected(dir);
    }

    @Test
    void rejectsCrossClassStaticAccessAndOversizedArray() throws Exception {
        Path crossRead = compileMultiple(
                temp.resolve("cross-read"),
                List.of(
                        new Source("Other", "public class Other { public static int V = 1; }"),
                        new Source("Fixture", """
                                import dev.samhb.interleave.bytecode.*;
                                @Model
                                public class Fixture {
                                    private static final int X = Other.V;
                                    @Actor(id = 0) public void a() { int y = X; if (y < 0) return; }
                                    @Actor(id = 1) public void b() {}
                                }
                                """)));
        assertClinitRejected(crossRead);

        Path crossWrite = compileMultiple(
                temp.resolve("cross-write"),
                List.of(
                        new Source("Other", "public class Other { public static int V; }"),
                        new Source("Fixture", """
                                import dev.samhb.interleave.bytecode.*;
                                @Model
                                public class Fixture {
                                    static { Other.V = 7; }
                                    @Actor(id = 0) public void a() {}
                                    @Actor(id = 1) public void b() {}
                                }
                                """)));
        assertClinitRejected(crossWrite);

        Path oversized = compile(temp.resolve("oversized-array"), "Fixture", """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    private static final int[] BIG = new int[100];
                    @Actor(id = 0) public void a() { int x = BIG[0]; if (x < 0) return; }
                    @Actor(id = 1) public void b() {}
                }
                """);
        var tightArray = new BytecodeLimits(256, 128, 8192, 32, 8, 256, 4096, 128, 8192, 1024);
        var error =
                assertThrows(BytecodeLoadException.class, () -> BytecodeLoader.load(oversized, "Fixture", tightArray));
        assertEquals("UNSUPPORTED", error.category());
        assertEquals("BC-UNSUPPORTED-CLINIT", error.code());
    }

    @Test
    void deterministicOrderRegardlessOfSourceCompilationOrder() throws Exception {
        Source alpha = new Source("Alpha", "public class Alpha { public static final Object L = new Object(); }");
        Source beta = new Source("Beta", "public class Beta { public static final Object L = new Object(); }");
        Source fixture = new Source("Fixture", """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    @Actor(id = 0) public void a() { synchronized (Alpha.L) { synchronized (Beta.L) {} } }
                    @Actor(id = 1) public void b() { synchronized (Beta.L) { synchronized (Alpha.L) {} } }
                }
                """);
        Path dir1 = compileMultiple(temp.resolve("order-1"), List.of(alpha, beta, fixture));
        Path dir2 = compileMultiple(temp.resolve("order-2"), List.of(beta, alpha, fixture));
        BytecodeProgram p1 = BytecodeLoader.load(dir1, "Fixture", BytecodeLimits.defaults());
        BytecodeProgram p2 = BytecodeLoader.load(dir2, "Fixture", BytecodeLimits.defaults());
        assertEquals(p1.artifactDigest(), p2.artifactDigest());
        assertArrayEquals(p1.initialState().canonicalBytes(), p2.initialState().canonicalBytes());
        var alphaRef = assertInstanceOf(
                BytecodeState.Ref.class,
                p1.initialState().statics.get(new BytecodeProgram.FieldId("Alpha", "L", "Ljava/lang/Object;")));
        var betaRef = assertInstanceOf(
                BytecodeState.Ref.class,
                p1.initialState().statics.get(new BytecodeProgram.FieldId("Beta", "L", "Ljava/lang/Object;")));
        assertTrue(alphaRef.sequence() < betaRef.sequence(), "Alpha.<clinit> must allocate before Beta.<clinit>");
    }

    @Test
    void nullReferenceArrayFieldsAreAdmitted() throws Exception {
        Path dir = compile(temp.resolve("null-ref-arrays"), "Fixture", """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    private static final Object[] NONE = null;
                    private static final int[][] MATRIX = null;

                    @Actor(id = 0)
                    public void a() { Object[] x = NONE; int[][] m = MATRIX; if (x != null || m != null) return; }

                    @Actor(id = 1)
                    public void b() {}
                }
                """);
        BytecodeProgram program = BytecodeLoader.load(dir, "Fixture", BytecodeLimits.defaults());
        assertEquals("BYTECODE-SC-7", program.profileVersion());
        assertEquals(
                BytecodeState.NULL,
                program.initialState()
                        .statics
                        .get(new BytecodeProgram.FieldId("Fixture", "NONE", "[Ljava/lang/Object;")));
        assertEquals(
                BytecodeState.NULL,
                program.initialState().statics.get(new BytecodeProgram.FieldId("Fixture", "MATRIX", "[[I")));
    }

    @Test
    void rejectsHandcraftedNonStandardObjectConstruction() throws Exception {
        var cf = java.lang.classfile.ClassFile.of();
        var objectDesc = java.lang.constant.ClassDesc.of("java.lang.Object");
        var initDesc = java.lang.constant.MethodTypeDesc.ofDescriptor("()V");
        for (int shape = 0; shape < 2; shape++) {
            int selected = shape;
            Path dir = compile(temp.resolve("bad-new-" + shape), "Fixture", """
                    import dev.samhb.interleave.bytecode.*;
                    @Model
                    public class Fixture {
                        @Actor(id = 0) public void a() {}
                        @Actor(id = 1) public void b() {}
                    }
                    """);
            byte[] original = Files.readAllBytes(dir.resolve("Fixture.class"));
            byte[] transformed = cf.transformClass(
                    cf.parse(original),
                    java.lang.classfile.ClassTransform.endHandler(builder -> builder.withMethodBody(
                            "<clinit>", initDesc, java.lang.classfile.ClassFile.ACC_STATIC, code -> {
                                code.new_(objectDesc);
                                if (selected == 0) {
                                    code.pop();
                                } else {
                                    code.invokespecial(objectDesc, "<init>", initDesc);
                                }
                                code.return_();
                            })));
            Files.write(dir.resolve("Fixture.class"), transformed);
            assertClinitRejected(dir);
        }
    }

    private void assertRejectedClinit(String label, String source) throws Exception {
        Path dir = compile(temp.resolve("reject-" + label), "Fixture", source);
        assertClinitRejected(dir);
    }

    private void assertClinitRejected(Path dir) {
        var error = assertThrows(
                BytecodeLoadException.class, () -> BytecodeLoader.load(dir, "Fixture", BytecodeLimits.defaults()));
        assertEquals("UNSUPPORTED", error.category());
        assertEquals("BC-UNSUPPORTED-CLINIT", error.code());
    }

    private record Source(String name, String code) {}

    private static Path compile(Path dir, String name, String code) throws Exception {
        return compileMultiple(dir, List.of(new Source(name, code)));
    }

    @Test
    void libraryAnalysisTracksStaticArrayOriginsForCloneChecks() throws Exception {
        Path racyDir = compile(temp.resolve("static-array-clone-racy"), "Fixture", """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    private static final int[] T = {0, 0};
                    private int observed;

                    @Actor(id = 0)
                    public void cloner() { int[] copy = T.clone(); observed = copy[0]; }

                    @Actor(id = 1)
                    public void writer() { T[0] = 1; }
                }
                """);
        var error = assertThrows(
                BytecodeLoadException.class, () -> BytecodeLoader.load(racyDir, "Fixture", BytecodeLimits.defaults()));
        assertEquals("UNSUPPORTED", error.category());
        assertEquals("BC-UNSUPPORTED-CLONE-SHARED", error.code());

        Path readOnlyDir = compile(temp.resolve("static-array-clone-readonly"), "Fixture", """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    private static final int[] T = {1, 2};
                    private int observed;

                    @Actor(id = 0)
                    public void cloner() { int[] copy = T.clone(); observed = copy[1]; }

                    @Actor(id = 1)
                    public void reader() { observed = T[0]; }

                    @Check
                    public boolean ok() { return observed == 0 || observed == 1 || observed == 2; }
                }
                """);
        BytecodeProgram readOnlyProgram = BytecodeLoader.load(readOnlyDir, "Fixture", BytecodeLimits.defaults());
        assertEquals("BYTECODE-SC-7", readOnlyProgram.profileVersion());
    }

    /**
     * Compiles one or more Java source strings into {@code dir/out} targeting Java 17.
     *
     * <p>Writes source files under {@code dir/src} and compiled class files under {@code dir/out},
     * resolving model annotations from the classpath provided by {@link BytecodeFixtures}.
     *
     * @param dir isolated workspace directory for generated source and class files
     * @param sources class names and Java compilation unit bodies to compile together
     * @return path to the compiled class output directory ({@code dir/out})
     * @throws Exception if creating directories or writing source files fails
     * @throws AssertionError if {@code javac} exits with a non-zero status
     */
    private static Path compileMultiple(Path dir, List<Source> sources) throws Exception {
        Path src = dir.resolve("src");
        Path out = dir.resolve("out");
        Files.createDirectories(src);
        Files.createDirectories(out);
        var args = new java.util.ArrayList<String>();
        args.add("--release");
        args.add("17");
        args.add("-cp");
        args.add(BytecodeFixtures.classpath(Model.class));
        args.add("-d");
        args.add(out.toString());
        for (Source s : sources) {
            Path file = src.resolve(s.name() + ".java");
            Files.writeString(file, s.code());
            args.add(file.toString());
        }
        int status = ToolProvider.getSystemJavaCompiler().run(null, null, null, args.toArray(String[]::new));
        assertEquals(0, status, "Compilation failed for " + dir);
        return out;
    }
}
