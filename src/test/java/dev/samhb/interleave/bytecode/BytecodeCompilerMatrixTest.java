/** Explicit supported/rejected compiler constructs across non-preview Java17/21/26 targets. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.format.BytecodeProgramLoader;
import java.nio.file.*;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeCompilerMatrixTest {
    /** Selected compiler lowerings execute consistently at all three non-preview target releases.
     * @param directory compiler/oracle workspace
     * @throws Exception for fixture or JVM failures */
    @Test
    void supportedCompilerConstructsMatchJvm(@TempDir Path directory) throws Exception {
        var bodies = Map.of(
                "string-switch", "String s=\"two\";x=switch(s){case \"one\"->1;case \"two\"->7;default->0;};",
                "array-clone", "int[] a={7};int[] b=a.clone();a[0]=0;x=b[0];",
                "resources", "try(Resource resource=new Resource()){x=3;}x+=Resource.closed;");
        for (int release : new int[] {17, 21, 26})
            for (var entry : bodies.entrySet()) {
                var work = directory.resolve(entry.getKey() + release);
                var classes = BytecodeFixtures.compile(
                        work,
                        release,
                        "class Resource implements AutoCloseable {static int closed;public void close(){closed=4;}}"
                                + "@Model public class Fixture {public int x;public Fixture(){}@Actor(id=0)public void actor(){"
                                + entry.getValue() + "}}");
                assertEquals(
                        "7",
                        BytecodeFixtures.oracle(
                                work, classes, "Fixture f=new Fixture();f.actor();System.out.print(f.x);"));
                var program = BytecodeProgramLoader.load(classes, "Fixture");
                assertEquals(
                        new BytecodeState.Int(7),
                        BytecodeFixtures.run(program, program.initialState(), 0).fixtureField("x"));
            }
    }

    /** Class-file release acceptance never implies arbitrary compiler-generated library support.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void unsupportedCompilerConstructsStayRejected(@TempDir Path directory) throws Exception {
        var rejected = Map.of(
                "record-equals",
                "record Item(int x){} @Model public class Fixture {public boolean eq;public Fixture(){} @Actor(id=0)public void actor(){Item i=new Item(1);eq=i.equals(i);}}");
        for (int release : new int[] {17, 21, 26}) {
            var recordClasses = BytecodeFixtures.compile(
                    directory.resolve("record" + release),
                    release,
                    "record Item(int x){} @Model public class Fixture {public int val;public Fixture(){} @Actor(id=0)public void actor(){Item i=new Item(7);val=i.x();}}");
            var recordProgram = BytecodeProgramLoader.load(recordClasses, "Fixture");
            assertEquals(
                    new BytecodeState.Int(7),
                    BytecodeFixtures.run(recordProgram, recordProgram.initialState(), 0)
                            .fixtureField("val"));
            var enumClasses = BytecodeFixtures.compile(
                    directory.resolve("enum" + release),
                    release,
                    "enum Kind {A,B} @Model public class Fixture {public int ord;public Fixture(){} @Actor(id=0)public void actor(){ord=Kind.B.ordinal();}}");
            var enumProgram = BytecodeProgramLoader.load(enumClasses, "Fixture");
            assertEquals(
                    new BytecodeState.Int(1),
                    BytecodeFixtures.run(enumProgram, enumProgram.initialState(), 0)
                            .fixtureField("ord"));
            var assertClasses = BytecodeFixtures.compile(
                    directory.resolve("assertions" + release),
                    release,
                    "@Model public class Fixture {public Fixture(){} @Actor(id=0)public void actor(){assert false;}}");
            var assertProgram = BytecodeProgramLoader.load(assertClasses, "Fixture");
            assertEquals(
                    "java/lang/AssertionError",
                    BytecodeFixtures.run(assertProgram, assertProgram.initialState(), 0)
                            .executions
                            .get(0)
                            .fault
                            .type());
            for (var entry : rejected.entrySet()) {
                var classes = BytecodeFixtures.compile(
                        directory.resolve(entry.getKey() + release), release, entry.getValue());
                assertEquals(
                        "UNSUPPORTED",
                        assertThrows(
                                        BytecodeLoadException.class,
                                        () -> BytecodeProgramLoader.load(classes, "Fixture"),
                                        entry.getKey() + release)
                                .category);
            }
            if (release >= 21) {
                var classes = BytecodeFixtures.compile(directory.resolve("pattern" + release), release, """
                    @Model public class Fixture {public int x;public Fixture(){} @Actor(id=0)public void actor(){Object o=this;
                      x=switch(o){case String s->1;default->2;};}}
                    """);
                var patternProgram = BytecodeProgramLoader.load(classes, "Fixture");
                assertEquals(
                        new BytecodeState.Int(2),
                        BytecodeFixtures.run(patternProgram, patternProgram.initialState(), 0)
                                .fixtureField("x"));
            }
        }
    }

    /** Private nestmate callbacks remain interpreted at each supported compiler target.
     * @param directory compiler workspace
     * @throws Exception for compiler/JVM failures */
    @Test
    void nestmatesMatchJvmAcrossCompilerTargets(@TempDir Path directory) throws Exception {
        for (int release : new int[] {17, 21, 26}) {
            var work = directory.resolve("release" + release);
            var classes = BytecodeFixtures.compile(work, release, """
                @Model public class Fixture {public int x;public Fixture(){}
                  static class Nested {private static int read(){return 7;}}
                  @Actor(id=0)public void actor(){x=Nested.read();}}
                """);
            assertEquals(
                    "7",
                    BytecodeFixtures.oracle(work, classes, "Fixture f=new Fixture();f.actor();System.out.print(f.x);"));
            var program = BytecodeProgramLoader.load(classes, "Fixture");
            assertEquals(
                    new BytecodeState.Int(7),
                    BytecodeFixtures.run(program, program.initialState(), 0).fixtureField("x"));
        }
    }
}
