/** Interface resolution and special calls across valid and forged class files. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.format.BytecodeProgramLoader.load;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.classfile.*;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.ClassDesc;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeInterfaceDispatchTest {
    /** Both virtual selection and a class super call must prefer the subinterface default.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void inheritedDefaultBeatsItsAncestor(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            interface Root {default int read(){return 1;}}
            interface Child extends Root {default int read(){return 2;}}
            class Base implements Child {}
            @Model public class Fixture extends Base {
              public Fixture(){
                Root root=this;
                if(root.read()!=2 || super.read()!=2) throw new IllegalStateException();
              }
              @Actor(id=0) public void actor(){}
            }
            """);
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** Removing the explicit override leaves two unrelated defaults and no unique target.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void conflictingDefaultsIdentifyBothOwners(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            interface Left {default int read(){return 1;}}
            interface Right {default int read(){return 2;}}
            class Both implements Left,Right {public int read(){return 3;}}
            @Model public class Fixture {
              public Fixture(){}
              @Actor(id=0) public void actor(){new Both().read();}
            }
            """);
        removeOverride(classes);
        var message = linkage(classes, "Conflicting interface defaults");
        assertTrue(message.contains("Left") && message.contains("Right"), message);
    }

    /** An abstract redeclaration hides the inherited default, leaving no implementation.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void abstractRedeclarationSuppressesTheDefault(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            interface Root {default int read(){return 1;}}
            interface Child extends Root {int read();}
            class Both implements Child {public int read(){return 3;}}
            @Model public class Fixture {
              public Fixture(){}
              @Actor(id=0) public void actor(){Root root=new Both();root.read();}
            }
            """);
        removeOverride(classes);
        linkage(classes, "Missing concrete dispatch target for Both");
    }

    /** A direct superinterface call bypasses the override, an indirect owner is illegal.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void onlyDirectSuperinterfacesPermitSpecialCalls(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            interface Root {default int read(){return 1;}}
            interface Child extends Root {}
            @Model public class Fixture implements Child {
              public Fixture(){if(Child.super.read()!=1) throw new IllegalStateException();}
              public int read(){return 2;}
              @Actor(id=0) public void actor(){}
            }
            """);
        assertDoesNotThrow(() -> load(classes, "Fixture"));
        special(classes, "Fixture", "Root", true);
        linkage(classes, "Special interface call requires a direct superinterface");
    }

    /** Special selection may start in the current class but never in an unrelated class.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void classSpecialCallsRespectTheCallerChain(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            class Other {public int read(){return 3;}}
            @Model public class Fixture {
              public Fixture(){if(read()!=2) throw new IllegalStateException();}
              public int read(){return 2;}
              @Actor(id=0) public void actor(){}
            }
            """);
        special(classes, "Fixture", "Fixture", false);
        assertDoesNotThrow(() -> load(classes, "Fixture"));
        special(classes, "Fixture", "Other", false);
        linkage(classes, "Special call requires current class or superclass");
    }

    /** A maximally specific abstract peer does not compete with the sole default.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void oneConcreteDefaultWinsBesideAnAbstractPeer(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            interface AbstractPeer {int read();}
            interface ConcretePeer {default int read(){return 2;}}
            class Both implements AbstractPeer,ConcretePeer {public int read(){return 3;}}
            @Model public class Fixture {
              public Fixture(){if(new Both().read()!=2) throw new IllegalStateException();}
              @Actor(id=0) public void actor(){}
            }
            """);
        removeOverride(classes);
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** A private interface helper belongs to its caller and needs no superinterface.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void privateInterfaceCallsStayLocal(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            interface Local {
              private int read(){return 4;}
              default int value(){return read();}
            }
            @Model public class Fixture implements Local {
              public Fixture(){if(value()!=4) throw new IllegalStateException();}
              @Actor(id=0) public void actor(){}
            }
            """);
        special(classes, "Local", "Local", true);
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** Simulates a stale implementation after interface evolution.
     * @param classes compiled class root
     * @throws Exception for class file failures */
    private static void removeOverride(Path classes) throws Exception {
        var api = ClassFile.of();
        var file = classes.resolve("Both.class");
        Files.write(file, api.transformClass(api.parse(file), (out, item) -> {
            if (!(item instanceof MethodModel method && method.methodName().equalsString("read"))) out.with(item);
        }));
    }

    /** Retargets the caller's single read call without changing its descriptor or stack effect.
     * @param classes compiled class root
     * @param caller class containing the call
     * @param owner symbolic target
     * @param face whether to emit an interface reference
     * @throws Exception for class file failures */
    private static void special(Path classes, String caller, String owner, boolean face) throws Exception {
        var api = ClassFile.of();
        var file = classes.resolve(caller + ".class");
        Files.write(file, api.transformClass(api.parse(file), ClassTransform.transformingMethodBodies((out, item) -> {
            if (item instanceof InvokeInstruction call && call.name().equalsString("read"))
                out.invokespecial(ClassDesc.of(owner), "read", call.typeSymbol(), face);
            else out.with(item);
        })));
    }

    /** Checks the public rejection family and the reason for refusing the call.
     * @param classes compiled class root
     * @param reason expected diagnostic fragment
     * @return full diagnostic for owner checks */
    private static String linkage(Path classes, String reason) {
        var error = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
        assertEquals("LINKAGE", error.category());
        assertTrue(error.getMessage().contains(reason), error.getMessage());
        return error.getMessage();
    }
}
