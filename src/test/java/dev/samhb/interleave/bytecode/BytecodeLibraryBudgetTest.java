/** Tests for Spec 138 bounded library allocation-flow analysis (F05). */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class BytecodeLibraryBudgetTest {
    @TempDir
    Path temp;

    /**
     * Verifies ordinary builder and read-only array-clone fixtures remain admitted under default budgets.
     *
     * @throws Exception if compiling the test fixture fails
     */
    @Test
    void ordinaryBuilderAndCloneStayWithinDefaultBudget() throws Exception {
        Path dir = compile(temp.resolve("ordinary"), """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    public final int[] source = new int[] {1, 2};
                    public String text;
                    public int out;
                    public Fixture() {}
                    @Actor(id = 0)
                    public void a() {
                        StringBuilder sb = new StringBuilder();
                        sb.append("x").append("y");
                        text = sb.toString();
                    }
                    @Actor(id = 1)
                    public void b() {
                        int[] copy = source.clone();
                        out = copy[0];
                    }
                }
                """);
        BytecodeProgram program = BytecodeLoader.load(dir, "Fixture", BytecodeLimits.defaults());
        assertDoesNotThrow(() -> BytecodeLibraryAnalysis.validate(program));
    }

    /**
     * Verifies builder-escape and shared-writable array-clone rejections remain unchanged.
     *
     * @throws Exception if compiling the test fixtures fails
     */
    @Test
    void escapeAndRacyCloneRejectionsRemainIntact() throws Exception {
        Path escapingBuilder = compile(temp.resolve("escape"), """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    public StringBuilder leaked;
                    public Fixture() {}
                    @Actor(id = 0)
                    public void a() { leaked = new StringBuilder(); }
                    @Actor(id = 1)
                    public void b() {}
                }
                """);
        var escapeError = assertThrows(
                BytecodeLoadException.class,
                () -> BytecodeLoader.load(escapingBuilder, "Fixture", BytecodeLimits.defaults()));
        assertEquals("UNSUPPORTED", escapeError.category());
        assertEquals("BC-UNSUPPORTED-BUILDER-ESCAPE", escapeError.code());

        Path racyClone = compile(temp.resolve("racy-clone"), """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    public final int[] arr = new int[] {0, 0};
                    public int out;
                    public Fixture() {}
                    @Actor(id = 0)
                    public void a() { int[] copy = arr.clone(); out = copy[0]; }
                    @Actor(id = 1)
                    public void b() { arr[0] = 1; }
                }
                """);
        var cloneError = assertThrows(
                BytecodeLoadException.class,
                () -> BytecodeLoader.load(racyClone, "Fixture", BytecodeLimits.defaults()));
        assertEquals("UNSUPPORTED", cloneError.category());
        assertEquals("BC-UNSUPPORTED-CLONE-SHARED", cloneError.code());
    }

    /**
     * Verifies the step budget accepts at the exact minimum threshold and fails closed one step below.
     *
     * @throws Exception if compiling the test fixture fails
     */
    @Test
    void stepBudgetExhaustionFailsClosedAndAcceptsExactBoundary() throws Exception {
        Path dir = compile(temp.resolve("step-budget"), """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    public final int[] arr = new int[] {1, 2};
                    public int out;
                    public Fixture() {}
                    @Actor(id = 0)
                    public void a() {
                        int[] copy = arr.clone();
                        out = copy[0];
                    }
                    @Actor(id = 1)
                    public void b() {}
                }
                """);
        BytecodeProgram program = BytecodeLoader.load(dir, "Fixture", BytecodeLimits.defaults());
        int exact = findMinimum(
                1,
                500,
                limit -> passes(
                        program,
                        limit,
                        BytecodeLibraryAnalysis.MAX_JOIN_ORIGINS,
                        BytecodeLibraryAnalysis.MAX_FRAME_SLOTS));
        assertDoesNotThrow(() -> BytecodeLibraryAnalysis.validate(
                program, exact, BytecodeLibraryAnalysis.MAX_JOIN_ORIGINS, BytecodeLibraryAnalysis.MAX_FRAME_SLOTS));
        var error = assertThrows(
                BytecodeLoadException.class,
                () -> BytecodeLibraryAnalysis.validate(
                        program,
                        exact - 1,
                        BytecodeLibraryAnalysis.MAX_JOIN_ORIGINS,
                        BytecodeLibraryAnalysis.MAX_FRAME_SLOTS));
        assertEquals("LIMIT", error.category());
        assertEquals("BC-LIMIT-LIBRARY-ANALYSIS", error.code());
    }

    /**
     * Verifies local-only control-flow origin unions inside {@code merge} are charged against
     * {@code maxOrigins} and accepts at the exact boundary while failing closed one below.
     *
     * @throws Exception if compiling the test fixture fails
     */
    @Test
    void localOnlyControlFlowOriginJoinsRespectBudget() throws Exception {
        Path dir = compile(temp.resolve("local-merge-origins"), """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    public int flag;
                    public int out;
                    public Fixture() {}
                    @Actor(id = 0)
                    public void first() {
                        StringBuilder sb = new StringBuilder();
                        sb.append("x");
                        int[] a = new int[] {1};
                        int[] b = new int[] {2};
                        int[] ref = flag == 0 ? a : b;
                        out = ref.length + sb.length();
                    }
                    @Actor(id = 1)
                    public void second() {}
                }
                """);
        BytecodeProgram program = BytecodeLoader.load(dir, "Fixture", BytecodeLimits.defaults());
        var zeroError = assertThrows(
                BytecodeLoadException.class,
                () -> BytecodeLibraryAnalysis.validate(
                        program,
                        BytecodeLibraryAnalysis.MAX_WORKLIST_STEPS,
                        0,
                        BytecodeLibraryAnalysis.MAX_FRAME_SLOTS));
        assertEquals("LIMIT", zeroError.category());
        assertEquals("BC-LIMIT-LIBRARY-ANALYSIS", zeroError.code());
        long exact = findMinimum(
                0,
                500,
                limit -> passes(
                        program,
                        BytecodeLibraryAnalysis.MAX_WORKLIST_STEPS,
                        limit,
                        BytecodeLibraryAnalysis.MAX_FRAME_SLOTS));
        assertTrue(exact > 0, "Expected non-empty control-flow origin union to consume budget");
        assertDoesNotThrow(() -> BytecodeLibraryAnalysis.validate(
                program, BytecodeLibraryAnalysis.MAX_WORKLIST_STEPS, exact, BytecodeLibraryAnalysis.MAX_FRAME_SLOTS));
        var belowError = assertThrows(
                BytecodeLoadException.class,
                () -> BytecodeLibraryAnalysis.validate(
                        program,
                        BytecodeLibraryAnalysis.MAX_WORKLIST_STEPS,
                        exact - 1,
                        BytecodeLibraryAnalysis.MAX_FRAME_SLOTS));
        assertEquals("LIMIT", belowError.category());
        assertEquals("BC-LIMIT-LIBRARY-ANALYSIS", belowError.code());
    }

    /**
     * Verifies paired control vs extra-primitive-local fixtures so local-slot accounting itself
     * (not stack entries) determines whether {@code maxSlots} passes or fails closed.
     *
     * @throws Exception if compiling the test fixtures fails
     */
    @Test
    void frameSlotBudgetCountsPrimitiveLocalsAndRejectsFanOut() throws Exception {
        Path controlDir = compile(temp.resolve("slot-control"), """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    public String text;
                    public Fixture() {}
                    @Actor(id = 0)
                    public void a() { text = "ok"; }
                    @Actor(id = 1)
                    public void b() {
                        StringBuilder sb = new StringBuilder();
                        sb.append("ok");
                        text = sb.toString();
                    }
                }
                """);
        Path localsDir = compile(temp.resolve("slot-locals"), """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    public String text;
                    public Fixture() {}
                    @Actor(id = 0)
                    public void a() {
                        int x0 = 1, x1 = 2, x2 = 3, x3 = 4, x4 = 5, x5 = 6, x6 = 7, x7 = 8;
                        text = String.valueOf(x0 + x1 + x2 + x3 + x4 + x5 + x6 + x7);
                    }
                    @Actor(id = 1)
                    public void b() {
                        StringBuilder sb = new StringBuilder();
                        sb.append("ok");
                        text = sb.toString();
                    }
                }
                """);
        BytecodeProgram control = BytecodeLoader.load(controlDir, "Fixture", BytecodeLimits.defaults());
        BytecodeProgram withLocals = BytecodeLoader.load(localsDir, "Fixture", BytecodeLimits.defaults());
        long controlMin = findMinimum(
                0,
                2_000,
                limit -> passes(
                        control,
                        BytecodeLibraryAnalysis.MAX_WORKLIST_STEPS,
                        BytecodeLibraryAnalysis.MAX_JOIN_ORIGINS,
                        limit));
        long localsMin = findMinimum(
                0,
                2_000,
                limit -> passes(
                        withLocals,
                        BytecodeLibraryAnalysis.MAX_WORKLIST_STEPS,
                        BytecodeLibraryAnalysis.MAX_JOIN_ORIGINS,
                        limit));
        assertTrue(localsMin > controlMin, "Primitive locals must increase required frame-slot budget");
        assertDoesNotThrow(() -> BytecodeLibraryAnalysis.validate(
                control,
                BytecodeLibraryAnalysis.MAX_WORKLIST_STEPS,
                BytecodeLibraryAnalysis.MAX_JOIN_ORIGINS,
                controlMin));
        var error = assertThrows(
                BytecodeLoadException.class,
                () -> BytecodeLibraryAnalysis.validate(
                        withLocals,
                        BytecodeLibraryAnalysis.MAX_WORKLIST_STEPS,
                        BytecodeLibraryAnalysis.MAX_JOIN_ORIGINS,
                        controlMin));
        assertEquals("LIMIT", error.category());
        assertEquals("BC-LIMIT-LIBRARY-ANALYSIS", error.code());
    }

    /**
     * Verifies programs without {@code StringBuilder} or array-clone intrinsics skip analysis
     * cleanly even when all budget ceilings are zero.
     *
     * @throws Exception if compiling the test fixture fails
     */
    @Test
    void noIntrinsicsSkipsAnalysis() throws Exception {
        Path dir = compile(temp.resolve("no-intrinsics"), """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    public int value;
                    public Fixture() {}
                    @Actor(id = 0) public void a() { value = 1; }
                    @Actor(id = 1) public void b() { value = 2; }
                }
                """);
        BytecodeProgram program = BytecodeLoader.load(dir, "Fixture", BytecodeLimits.defaults());
        assertDoesNotThrow(() -> BytecodeLibraryAnalysis.validate(program, 0, 0, 0));
    }

    /** Returns {@code true} when validation succeeds under the supplied ceilings. */
    private static boolean passes(BytecodeProgram program, int steps, long origins, long slots) {
        try {
            BytecodeLibraryAnalysis.validate(program, steps, origins, slots);
            return true;
        } catch (BytecodeLoadException error) {
            if ("LIMIT".equals(error.category())) return false;
            throw error;
        }
    }

    /** Finds the smallest passing budget in {@code [lo, hi]} by binary search. */
    private static int findMinimum(int lo, int hi, java.util.function.IntPredicate ok) {
        assertTrue(ok.test(hi), "Expected upper bound " + hi + " to pass");
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (ok.test(mid)) hi = mid;
            else lo = mid + 1;
        }
        return lo;
    }

    /**
     * Compiles a single Java 17 {@code Fixture} source unit into {@code dir/out}.
     *
     * @param dir isolated workspace directory
     * @param source complete Java compilation unit text
     * @return output class directory
     * @throws Exception if creating directories or writing source files fails
     */
    private static Path compile(Path dir, String source) throws Exception {
        Path src = dir.resolve("src");
        Path out = dir.resolve("out");
        Files.createDirectories(src);
        Files.createDirectories(out);
        Path file = src.resolve("Fixture.java");
        Files.writeString(file, source);
        int status = ToolProvider.getSystemJavaCompiler()
                .run(
                        null,
                        null,
                        null,
                        "--release",
                        "17",
                        "-cp",
                        BytecodeFixtures.classpath(Model.class),
                        "-d",
                        out.toString(),
                        file.toString());
        assertEquals(0, status, "Compilation failed for " + dir);
        return out;
    }
}
