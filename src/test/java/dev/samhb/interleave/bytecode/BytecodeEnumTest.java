/** Tests for Spec 139 Stage 2 simple final Java enums. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.InterleaveRunner;
import dev.samhb.interleave.Strategy;
import dev.samhb.interleave.TestResult;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class BytecodeEnumTest {
    @TempDir
    Path temp;

    /**
     * Verifies simple enum constants, {@code ordinal()}, {@code name()}, identity comparison, and
     * {@code values()} execute accurately under the bounded SC interpreter.
     *
     * @throws Exception if compiling the test fixture fails
     */
    @Test
    void admitsSimpleEnumConstantsOrdinalNameAndValues() throws Exception {
        Path dir = compile(temp.resolve("simple-enum"), """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    enum State { IDLE, RUNNING, DONE }
                    public State state = State.IDLE;
                    public int ord;
                    public int count;
                    public boolean ordered;
                    public boolean copied;
                    public Fixture() {}
                    @Actor(id = 0)
                    public void a() {
                        state = State.RUNNING;
                        ord = state.ordinal();
                        State[] vals = State.values();
                        count = vals.length;
                        ordered = vals[0] == State.IDLE && vals[1] == State.RUNNING && vals[2] == State.DONE;
                        vals[0] = State.DONE;
                        copied = State.values()[0] == State.IDLE;
                    }
                    @Actor(id = 1)
                    public void b() {
                        if (state == State.RUNNING) {
                            state = State.DONE;
                        }
                    }
                    @Check(when = Check.When.FINAL)
                    public boolean ok() {
                        return (state == State.RUNNING || state == State.DONE)
                                && (ord == 1 || ord == 2)
                                && count == 3
                                && ordered
                                && copied
                                && State.IDLE.name().equals("IDLE");
                    }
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
        assertFalse(
                result.hasViolation(),
                () -> result.failingTraces()
                        .getFirst()
                        .bytecodeEvidence()
                        .terminal()
                        .toString());
    }

    /**
     * Verifies an enum with constant-specific subclass bodies (non-final {@code ACC_ENUM}) stays
     * rejected with {@code UNSUPPORTED}.
     *
     * @throws Exception if compiling the test fixture fails
     */
    @Test
    void rejectsEnumWithConstantSpecificBody() throws Exception {
        Path dir = compile(temp.resolve("complex-enum"), """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    enum Op {
                        INC { int apply(int x) { return x + 1; } };
                        abstract int apply(int x);
                    }
                    public int out;
                    public Fixture() {}
                    @Actor(id = 0) public void a() { out = Op.INC.apply(1); }
                    @Actor(id = 1) public void b() {}
                }
                """);
        var error = assertThrows(
                BytecodeLoadException.class, () -> BytecodeLoader.load(dir, "Fixture", BytecodeLimits.defaults()));
        assertEquals("UNSUPPORTED", error.category());
    }

    /**
     * Verifies setup allocation exhaustion while initializing a simple enum fails load with
     * {@code SETUP}.
     *
     * @throws Exception if compiling the test fixture fails
     */
    @Test
    void setupExhaustionWhileInitializingEnumFailsWithSetup() throws Exception {
        Path dir = compile(temp.resolve("enum-setup-exhaust"), """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    enum Four { A, B, C, D }
                    public Four value = Four.A;
                    public Fixture() {}
                    @Actor(id = 0) public void a() { value = Four.D; }
                    @Actor(id = 1) public void b() {}
                }
                """);
        var tightAllocs = new BytecodeLimits(256, 128, 8192, 32, 64, 256, 4096, 2, 8192, 1024);
        var error = assertThrows(BytecodeLoadException.class, () -> BytecodeLoader.load(dir, "Fixture", tightAllocs));
        assertEquals("SETUP", error.category());

        var tightInsts = new BytecodeLimits(256, 128, 8192, 32, 64, 256, 10, 128, 8192, 1024);
        var instError =
                assertThrows(BytecodeLoadException.class, () -> BytecodeLoader.load(dir, "Fixture", tightInsts));
        assertEquals("SETUP", instError.category());

        var tightArray = new BytecodeLimits(256, 128, 8192, 32, 1, 256, 4096, 128, 8192, 1024);
        var arrayError =
                assertThrows(BytecodeLoadException.class, () -> BytecodeLoader.load(dir, "Fixture", tightArray));
        assertEquals("UNSUPPORTED", arrayError.category());
    }

    /**
     * Verifies declared instance fields on a simple enum constant are initialized to their JVM
     * default values (e.g. {@code 0} for {@code int}) rather than leaving host {@code null}.
     *
     * @throws Exception if compiling the test fixture fails
     */
    @Test
    void initializesDeclaredInstanceFieldsOnEnumConstants() throws Exception {
        Path dir = compile(temp.resolve("enum-instance-field"), """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    enum E { A; int x; }
                    public int out = -1;
                    public Fixture() {}
                    @Actor(id = 0) public void a() { out = E.A.x; }
                    @Actor(id = 1) public void b() {}
                    @Check(when = Check.When.FINAL) public boolean ok() { return out == 0; }
                }
                """);
        BytecodeProgram program = BytecodeLoader.load(dir, "Fixture", BytecodeLimits.defaults());
        TestResult result = InterleaveRunner.builder()
                .strategy(Strategy.DFS)
                .maxStates(50_000)
                .build()
                .runBytecode(program);
        assertFalse(result.hasIncomplete());
        assertFalse(result.hasViolation());
    }

    /**
     * Verifies simple enums with nontrivial constructors (throwing or field initializers) reject
     * cleanly with {@code BC-UNSUPPORTED-CLINIT} instead of silently bypassing their bodies.
     *
     * @throws Exception if compiling the test fixtures fails
     */
    @Test
    void rejectsEnumWithNontrivialConstructorOrFieldInitializer() throws Exception {
        Path throwing = compile(temp.resolve("enum-throwing-ctor"), """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    enum E {
                        A;
                        E() { throw new IllegalStateException(); }
                    }
                    public E e;
                    public Fixture() {}
                    @Actor(id = 0) public void a() { e = E.A; }
                    @Actor(id = 1) public void b() {}
                }
                """);
        var throwError = assertThrows(
                BytecodeLoadException.class, () -> BytecodeLoader.load(throwing, "Fixture", BytecodeLimits.defaults()));
        assertEquals("UNSUPPORTED", throwError.category());
        assertEquals("BC-UNSUPPORTED-CLINIT", throwError.code());

        Path fieldInit = compile(temp.resolve("enum-field-init"), """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    enum Level { LOW; int weight = 7; }
                    public int out;
                    public Fixture() {}
                    @Actor(id = 0) public void a() { out = Level.LOW.weight; }
                    @Actor(id = 1) public void b() {}
                }
                """);
        var initError = assertThrows(
                BytecodeLoadException.class,
                () -> BytecodeLoader.load(fieldInit, "Fixture", BytecodeLimits.defaults()));
        assertEquals("UNSUPPORTED", initError.category());
        assertEquals("BC-UNSUPPORTED-CLINIT", initError.code());
    }

    /**
     * Verifies {@code javac}'s collision-adjusted {@code $VALUES$} synthetic field name is admitted
     * when an enum declares a constant literally named {@code $VALUES}.
     *
     * @throws Exception if compiling the test fixture fails
     */
    @Test
    void admitsCollisionAdjustedValuesFieldName() throws Exception {
        Path dir = compile(temp.resolve("enum-values-collision"), """
                import dev.samhb.interleave.bytecode.*;
                @Model
                public class Fixture {
                    enum E { $VALUES }
                    public int count;
                    public Fixture() {}
                    @Actor(id = 0) public void a() { count = E.values().length; }
                    @Actor(id = 1) public void b() {}
                    @Check(when = Check.When.FINAL) public boolean ok() { return count == 1; }
                }
                """);
        BytecodeProgram program = BytecodeLoader.load(dir, "Fixture", BytecodeLimits.defaults());
        TestResult result = InterleaveRunner.builder()
                .strategy(Strategy.DFS)
                .maxStates(50_000)
                .build()
                .runBytecode(program);
        assertFalse(result.hasIncomplete());
        assertFalse(result.hasViolation());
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
