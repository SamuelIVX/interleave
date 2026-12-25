/** Regression fixtures for whole-program library admission and JVM method selection. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.format.BytecodeProgramLoader;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class BytecodeLibraryAdmissionTest {
    /** Registry admission rejects absent/user methods while retaining the supported Object operation.
     * This direct contract avoids compiling fixtures merely to detect a broken registry guard.
     */
    @Test
    void intrinsicRegistryDistinguishesAbsentAndSupportedMethods() {
        assertFalse(BytecodeIntrinsics.handles(null));
        assertTrue(BytecodeIntrinsics.handles(
                new BytecodeMethod.Id("java/lang/Object", "equals", "(Ljava/lang/Object;)Z")));
        assertFalse(BytecodeIntrinsics.handles(new BytecodeMethod.Id("Fixture", "equals", "(Ljava/lang/Object;)Z")));
    }
    /** Explicit private array initializers retain local rows; publishing the parent exposes them.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void explicitPrivateArrayInitializerRetainsCloneOwnership(@TempDir Path directory) throws Exception {
        for (boolean publish : new boolean[] {false, true}) {
            var classes = BytecodeFixtures.compile(
                    directory.resolve(Boolean.toString(publish)),
                    26,
                    "@Model public class Fixture {int[][] shared;public boolean correct;public Fixture(){}"
                            + "@Actor(id=0)public void first(){int[][] a={new int[1]};"
                            + (publish ? "shared=a;" : "")
                            + "a[0][0]=1;int[] copy=a[0].clone();copy[0]=2;correct=a[0][0]==1 && copy[0]==2;}"
                            + "@Actor(id=1)public void second(){if(shared!=null)shared[0][0]=3;}}");
            if (publish)
                assertEquals(
                        "UNSUPPORTED",
                        assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(classes, "Fixture"))
                                .category);
            else {
                assertEquals(
                        "true",
                        BytecodeFixtures.oracle(
                                directory, classes, "Fixture f=new Fixture();f.first();System.out.print(f.correct);"));
                var program = BytecodeProgramLoader.load(classes, "Fixture");
                assertEquals(
                        new BytecodeState.Int(1),
                        BytecodeFixtures.run(program, program.initialState(), 0).fixtureField("correct"));
            }
        }
    }

    /** Computed long arguments preserve the following builder's local slot and escape origin.
     * The constant0L case is the existing category-two control; the other expressions execute opcodes.
     * @param expression long-valued helper argument
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "0L",
                "(long)seed",
                "base+1L",
                "base-1L",
                "base*2L",
                "base/2L",
                "base%2L",
                "-base",
                "base<<1",
                "base>>>1",
                "base&1L",
                "(long)single",
                "(long)dual"
            })
    void computedLongHelperArgumentsRetainBuilderOrigins(String expression, @TempDir Path directory) throws Exception {
        for (boolean publish : new boolean[] {false, true}) {
            var classes = BytecodeFixtures.compile(
                    directory.resolve(Boolean.toString(publish)),
                    26,
                    "@Model public class Fixture {static StringBuilder shared;public String result;int seed;long base;float single;double dual;public Fixture(){}"
                            + "static String helper(long ignored,StringBuilder builder){"
                            + (publish ? "shared=builder;" : "") + "return builder.append('x').toString();}"
                            + "@Actor(id=0)public void actor(){result=helper("
                            + expression + ",new StringBuilder(1));}}");
            if (publish)
                assertEquals(
                        "UNSUPPORTED",
                        assertThrows(
                                        BytecodeLoadException.class,
                                        () -> BytecodeProgramLoader.load(classes, "Fixture"),
                                        expression)
                                .category);
            else {
                var program = BytecodeProgramLoader.load(classes, "Fixture");
                var state = BytecodeFixtures.run(program, program.initialState(), 0);
                assertEquals(BytecodeState.Phase.TERMINATED, state.executions.get(0).phase);
                assertEquals("x", BytecodeStrings.text(state, (BytecodeState.Ref) state.fixtureField("result")));
            }
        }
    }

    /** The same category-two transport must retain array writer origins used by clone admission.
     * @param expression long-valued helper argument
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @ParameterizedTest
    @ValueSource(strings = {"0L", "(long)seed", "base+1L"})
    void computedLongHelperArgumentsRetainCloneWriterOrigins(String expression, @TempDir Path directory)
            throws Exception {
        var classes = BytecodeFixtures.compile(
                directory,
                26,
                "@Model public class Fixture {int[] shared;int seed;long base;public Fixture(){shared=new int[1];}"
                        + "static void write(long ignored,int[] array){array[0]=1;}"
                        + "@Actor(id=0)public void writer(){write("
                        + expression + ",shared);}" + "@Actor(id=1)public void cloner(){int[] copy=shared.clone();}}");
        var failure = assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(classes, "Fixture"));
        assertEquals("UNSUPPORTED", failure.category);
        assertTrue(failure.getMessage().contains("concurrent mutation"));
    }
    /** Protected Object.clone cannot hide a public inherited interface declaration.
     * @param directory workspace
     * @throws Exception for fixture failures */
    @Test
    void inheritedInterfaceCloneSelectsPublicApplicationMethod(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            interface Parent {Object clone();}interface Child extends Parent {}
            class Box implements Child {public Object clone(){return this;}public int hashCode(){return 42;}}
            @Model public class Fixture {public boolean correct;public Fixture(){}
              @Actor(id=0)public void actor(){Child box=new Box();correct=box.clone()==box && box.hashCode()==42;}}
            """);
        assertEquals(
                "true",
                BytecodeFixtures.oracle(
                        directory, classes, "Fixture f=new Fixture();f.actor();System.out.print(f.correct);"));
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        assertEquals(
                new BytecodeState.Int(1),
                BytecodeFixtures.run(program, program.initialState(), 0).fixtureField("correct"));
    }
    /** An Object-typed observer call must inspect application overrides for effects.
     * @param directory workspace
     * @throws Exception for compiler failures */
    @Test
    void impureObjectOverrideCannotEnterCheck(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            class Box {static int effects;public int hashCode(){effects++;return 7;}}
            @Model public class Fixture {Object value;public Fixture(){value=new Box();}
              @Actor(id=0)public void actor(){}@Check public boolean check(){return value.hashCode()==7;}}
            """);
        assertEquals(
                "PURITY",
                assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(classes, "Fixture"))
                        .category);
    }
    /** Library observations and positive-fuel omitted calls preserve competing actor outcomes.
     * @param directory workspace
     * @throws Exception for fixture failures */
    @Test
    void libraryBatchingMatchesInstructionEnumeration(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {public int x,y;public Fixture(){}
              @Actor(id=0)public void first(){StringBuilder b=new StringBuilder(0);b.append(7);x=b.toString().length();}
              @Actor(id=1)public void second(){y="a".concat("b").length();}
              @Check(when=Check.When.ALWAYS)public boolean check(){return y!=2;}}
            """);
        for (int fuel : new int[] {16, 64}) {
            var limits = new BytecodeLimits(fuel, 128, 8192, 32, 64, 256, 4096, 128, 8192, 1024);
            BytecodeBatchingOracleTest.compare(BytecodeLoader.load(classes, "Fixture", limits));
        }
    }
    /** Array receivers inherit Object identity methods without declaring application metadata.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void arraysUseObjectIdentityMethods(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {public boolean correct;public int firstHash,thirdHash;public Fixture(){}
              @Actor(id=0)public void actor(){Object a=new int[1],b=new int[1];int[] typed=new int[1];
                firstHash=a.hashCode();thirdHash=typed.hashCode();
                correct=a.equals(a)&&!a.equals(b)&&a.hashCode()==a.hashCode() && typed.equals(typed) && typed.hashCode()==typed.hashCode();}
              @Check public boolean check(){return correct;}}
            """);
        assertEquals(
                "true",
                BytecodeFixtures.oracle(
                        directory, classes, "Fixture f=new Fixture();f.actor();System.out.print(f.correct);"));
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var state = BytecodeFixtures.run(program, program.initialState(), 0);
        assertEquals(new BytecodeState.Int(1), state.fixtureField("correct"));
        // Spec 97 actor-0 sequences 0 and 2, derived independently in Python with multiplication
        // and cross-checked by shift/add decomposition of the FNV prime over the 13-byte encoding.
        assertEquals(new BytecodeState.Int(-1560623668), state.fixtureField("firstHash"));
        assertEquals(new BytecodeState.Int(-1527068430), state.fixtureField("thirdHash"));
    }

    /** ACC_SUPER selects an intervening application override before considering Object intrinsics.
     * @param directory compiler workspace
     * @throws Exception for compiler/transform/JVM failures */
    @Test
    void specialObjectCallSelectsApplicationOverride(@TempDir Path directory) throws Exception {
        for (boolean override : new boolean[] {false, true}) {
            var work = directory.resolve(Boolean.toString(override));
            var classes = BytecodeFixtures.compile(
                    work, 17, "class Middle {" + (override ? "public int hashCode(){return 42;}" : "") + "}" + """
                class Leaf extends Middle {int read(){return super.hashCode();}}
                @Model public class Fixture {public int result;public Fixture(){}
                  @Actor(id=0)public void actor(){result=new Leaf().read();}}
                """);
            var parser = java.lang.classfile.ClassFile.of();
            var file = classes.resolve("Leaf.class");
            Files.write(
                    file,
                    parser.transformClass(
                            parser.parse(Files.readAllBytes(file)),
                            java.lang.classfile.ClassTransform.transformingMethodBodies(
                                    method -> method.methodName().equalsString("read"), (code, item) -> {
                                        if (item instanceof java.lang.classfile.instruction.InvokeInstruction call)
                                            code.invokespecial(
                                                    java.lang.constant.ClassDesc.of("java.lang.Object"),
                                                    "hashCode",
                                                    call.typeSymbol());
                                        else code.with(item);
                                    })));
            if (override)
                assertEquals(
                        "42",
                        BytecodeFixtures.oracle(
                                work, classes, "Fixture f=new Fixture();f.actor();System.out.print(f.result);"));
            var program = BytecodeProgramLoader.load(classes, "Fixture");
            assertEquals(
                    new BytecodeState.Int(override ? 42 : -1560623668),
                    BytecodeFixtures.run(program, program.initialState(), 0).fixtureField("result"));
        }
    }

    /** Publication of a multidimensional parent also publishes its implicitly allocated rows.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void publishedRowsCannotBeClonedWhileWritten(@TempDir Path directory) throws Exception {
        for (boolean publish : new boolean[] {false, true}) {
            var classes = BytecodeFixtures.compile(
                    directory.resolve(Boolean.toString(publish)),
                    26,
                    "@Model public class Fixture {int[][] shared;public Fixture(){}@Actor(id=0)public void first(){int[][] a=new int[1][1];"
                            + (publish ? "shared=a;" : "")
                            + "a[0][0]=1;int[] copy=a[0].clone();}@Actor(id=1)public void second(){if(shared!=null)shared[0][0]=2;}}");
            if (publish)
                assertEquals(
                        "UNSUPPORTED",
                        assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(classes, "Fixture"))
                                .category);
            else assertNotNull(BytecodeProgramLoader.load(classes, "Fixture"));
        }
    }
}
