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

    @Test
    void stepBudgetExhaustionFailsClosed() throws Exception {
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
        var error = assertThrows(
                BytecodeLoadException.class,
                () -> BytecodeLibraryAnalysis.validate(program, 2, BytecodeLibraryAnalysis.MAX_JOIN_ORIGINS));
        assertEquals("LIMIT", error.category());
        assertEquals("BC-LIMIT-LIBRARY-ANALYSIS", error.code());
    }

    @Test
    void originBudgetExhaustionFailsClosed() throws Exception {
        Path dir = compile(temp.resolve("origin-budget"), """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    public final int[] a = new int[] {1};
                    public final int[] b = new int[] {2};
                    public int flag;
                    public int out;
                    public Fixture() {}
                    @Actor(id = 0)
                    public void first() {
                        int[] ref = flag == 0 ? a : b;
                        int[] copy = ref.clone();
                        out = copy[0];
                    }
                    @Actor(id = 1)
                    public void second() {}
                }
                """);
        BytecodeProgram program = BytecodeLoader.load(dir, "Fixture", BytecodeLimits.defaults());
        var error = assertThrows(
                BytecodeLoadException.class,
                () -> BytecodeLibraryAnalysis.validate(program, BytecodeLibraryAnalysis.MAX_WORKLIST_STEPS, 1));
        assertEquals("LIMIT", error.category());
        assertEquals("BC-LIMIT-LIBRARY-ANALYSIS", error.code());
    }

    @Test
    void frameSlotBudgetExhaustionFailsClosedForPrimitiveLocals() throws Exception {
        Path dir = compile(temp.resolve("slot-budget"), """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    public String text;
                    public Fixture() {}
                    @Actor(id = 0)
                    public void a() {
                        int x0 = 1, x1 = 2, x2 = 3, x3 = 4;
                        text = String.valueOf(x0 + x1 + x2 + x3);
                    }
                    @Actor(id = 1)
                    public void b() {
                        StringBuilder sb = new StringBuilder();
                        sb.append("ok");
                        text = sb.toString();
                    }
                }
                """);
        BytecodeProgram program = BytecodeLoader.load(dir, "Fixture", BytecodeLimits.defaults());
        var error = assertThrows(
                BytecodeLoadException.class,
                () -> BytecodeLibraryAnalysis.validate(
                        program,
                        BytecodeLibraryAnalysis.MAX_WORKLIST_STEPS,
                        BytecodeLibraryAnalysis.MAX_JOIN_ORIGINS,
                        5));
        assertEquals("LIMIT", error.category());
        assertEquals("BC-LIMIT-LIBRARY-ANALYSIS", error.code());
    }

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
        assertDoesNotThrow(() -> BytecodeLibraryAnalysis.validate(program, 0, 0));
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
