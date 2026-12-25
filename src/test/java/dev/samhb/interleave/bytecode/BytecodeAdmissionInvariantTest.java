/** Late metadata, closed dispatch and validation-order contracts at the public loader boundary. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.format.BytecodeProgramLoader.load;
import static java.lang.classfile.ClassFile.*;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.classfile.*;
import java.lang.classfile.attribute.RuntimeInvisibleAnnotationsAttribute;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeAdmissionInvariantTest {
    /** A constructor cannot become an ordinary actor merely by carrying an Actor annotation.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void constructorsCannotBecomeActorEntries(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory, 26, "@Model public class Fixture{public Fixture(){}@Actor(id=0)public void actor(){}}");
        assertDoesNotThrow(() -> load(classes, "Fixture"));
        var actor =
                Annotation.of(ClassDesc.of("dev.samhb.interleave.bytecode.Actor"), AnnotationElement.ofInt("id", 0));
        transform(classes, "Fixture", (out, item) -> {
            if (item instanceof MethodModel method && method.methodName().equalsString("actor")) return;
            if (item instanceof MethodModel method && method.methodName().equalsString("<init>"))
                out.transformMethod(
                        method,
                        MethodTransform.endHandler(
                                builder -> builder.with(RuntimeInvisibleAnnotationsAttribute.of(actor))));
            else out.with(item);
        });
        failure(classes, "DECLARATION", "Invalid actor/check method shape", null);
    }

    /** Even the trusted Object constructor requires a non-interface invocation owner.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void objectConstructorReferencesRetainOwnerKindChecks(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory, 26, "@Model public class Fixture{public Fixture(){}@Actor(id=0)public void actor(){}}");
        assertDoesNotThrow(() -> load(classes, "Fixture"));
        transform(
                classes,
                "Fixture",
                ClassTransform.transformingMethodBodies(
                        method -> method.methodName().equalsString("<init>"), (out, item) -> {
                            if (item instanceof InvokeInstruction call)
                                out.invoke(
                                        call.opcode(),
                                        call.owner().asSymbol(),
                                        call.name().stringValue(),
                                        call.typeSymbol(),
                                        true);
                            else out.with(item);
                        }));
        failure(
                classes,
                "LINKAGE",
                "Invocation owner kind mismatch",
                new BytecodeLocation("Fixture", "<init>", "()V", 1));
    }

    /** Late field discovery needs final validation; call discovery validates before admitting the body.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void lateMetadataCannotBypassHierarchyValidation(@TempDir Path directory) throws Exception {
        for (boolean call : new boolean[] {false, true}) {
            var classes = BytecodeFixtures.compile(
                    directory.resolve("call" + call),
                    26,
                    "class Base{}class Target extends Base{static int value;static void read(){Math.sin(1);}}"
                            + "@Model public class Fixture{public Fixture(){}@Actor(id=0)public void actor(){"
                            + (call ? "Target.read();" : "int observed=Target.value;") + "}}");
            if (call)
                failure(
                        classes,
                        "UNSUPPORTED",
                        "Unsupported platform operation",
                        new BytecodeLocation("Target", "read", "()V", 1));
            else assertDoesNotThrow(() -> load(classes, "Fixture"));
            var api = ClassFile.of();
            var type = api.parse(Files.readAllBytes(classes.resolve("Base.class")));
            transform(
                    classes,
                    "Base",
                    ClassTransform.endHandler(out -> out.withFlags(type.flags().flagsMask() | ACC_FINAL)));
            failure(classes, "LINKAGE", "Invalid superclass kind/finality", null);
        }
    }

    /** An Object call must report the resolved declaration rather than an overriding runtime method.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void unsupportedPlatformCallsNeedNoConcreteAlternative(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory,
                26,
                "abstract class Base{}@Model public class Fixture{Base item;public Fixture(){}@Actor(id=0)public void actor(){item.toString();}}");
        var error = failure(
                classes,
                "UNSUPPORTED",
                "Unsupported platform operation",
                new BytecodeLocation("Fixture", "actor", "()V", 4));
        for (String part : new String[] {"java/lang/Object", "toString", "()Ljava/lang/String;"})
            assertTrue(error.getMessage().contains(part), error.getMessage());
    }

    /** An unsupported inherited method must reject even when no concrete receiver can dispatch it.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void unsupportedInheritedCallRejectsBeforeDispatch(@TempDir Path directory) throws Exception {
        // Unlike Object.toString, javac names Base here. No concrete class is assignable to Base.
        var classes = BytecodeFixtures.compile(directory, 26, """
            abstract class Base extends RuntimeException {}
            @Model public class Fixture {
                Base item;
                public Fixture() {}
                @Actor(id=0) public void actor() { item.getLocalizedMessage(); }
            }
            """);
        var error = failure(
                classes,
                "UNSUPPORTED",
                "Unsupported platform operation",
                new BytecodeLocation("Fixture", "actor", "()V", 4));
        for (String part : new String[] {"java/lang/Throwable", "getLocalizedMessage", "()Ljava/lang/String;"})
            assertTrue(error.getMessage().contains(part), error.getMessage());
    }

    /** Missing dispatch targets identify the failing runtime class rather than an anonymous null.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void missingDispatchTargetsRetainRuntimeIdentity(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory,
                26,
                "interface Contract{void read();}class Good implements Contract{public void read(){}}class Bad implements Contract{public void read(){}}"
                        + "@Model public class Fixture{Contract item;Good good;Bad bad;public Fixture(){}@Actor(id=0)public void actor(){item.read();}}");
        assertDoesNotThrow(() -> load(classes, "Fixture"));
        transform(classes, "Bad", (out, item) -> {
            if (item instanceof MethodModel method && method.methodName().equalsString("read"))
                out.withMethod(method.methodName(), method.methodType(), ACC_PUBLIC | ACC_ABSTRACT, builder -> {});
            else out.with(item);
        });
        failure(
                classes,
                "LINKAGE",
                "Missing concrete dispatch target for Bad",
                new BytecodeLocation("Fixture", "actor", "()V", 4));
    }

    /** A malformed final interface instance member retains the early final-override diagnostic.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void finalInterfaceMethodsRetainOverrideDiagnostics(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory,
                26,
                "interface Contract{default int read(){return 1;}}class Child implements Contract{public int read(){return 2;}}"
                        + "@Model public class Fixture{Child item;public Fixture(){}@Actor(id=0)public void actor(){}}");
        assertDoesNotThrow(() -> load(classes, "Fixture"));
        transform(classes, "Contract", (out, item) -> {
            if (item instanceof MethodModel method && method.methodName().equalsString("read"))
                out.transformMethod(
                        method, MethodTransform.endHandler(builder -> builder.withFlags(ACC_PUBLIC | ACC_FINAL)));
            else out.with(item);
        });
        failure(classes, "LINKAGE", "Illegal final method override Child.read", null);
    }

    /** The closed Throwable receiver set includes the impure NPE message implementation.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void observerDispatchIncludesConstructibleNpeAlternatives(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory,
                26,
                "@Model public class Fixture{Throwable value;public Fixture(){}@Actor(id=0)public void actor(){}@Check public boolean check(){return value.getMessage()==null;}}");
        failure(
                classes,
                "PURITY",
                "Checks cannot allocate, mutate or synchronize through library operations",
                new BytecodeLocation("Fixture", "check", "()Z", 4));
    }

    /** Reference joins verify against real metadata parents without host reflection or parent loss.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void referenceJoinsUseCompleteApplicationParents(@TempDir Path directory) throws Exception {
        var joined = BytecodeFixtures.compile(
                directory.resolve("joined"),
                26,
                "class Base{int read(){return 1;}}class Left extends Base{}class Right extends Base{}"
                        + "@Model public class Fixture{boolean choose;int result;public Fixture(){}@Actor(id=0)public void actor(){Base value=choose ? new Left() : new Right();result=value.read();}}");
        assertDoesNotThrow(() -> load(joined, "Fixture"));
        var classes = BytecodeFixtures.compile(
                directory.resolve("argument"),
                26,
                "class Base{}class Left extends Base{}class Right extends Base{}@Model public class Fixture{public Fixture(){}static void take(Left value){}static void take(Right value){}@Actor(id=0)public void actor(){take(new Left());}}");
        assertDoesNotThrow(() -> load(classes, "Fixture"));
        transform(
                classes,
                "Fixture",
                ClassTransform.transformingMethodBodies(
                        method -> method.methodName().equalsString("actor"), (out, item) -> {
                            if (item instanceof InvokeInstruction call
                                    && call.name().equalsString("take"))
                                out.invokestatic(
                                        call.owner().asSymbol(),
                                        "take",
                                        MethodTypeDesc.of(ConstantDescs.CD_void, ClassDesc.of("Right")));
                            else out.with(item);
                        }));
        failure(classes, "MALFORMED", "Bad type on operand stack", null);
    }

    /** Intrinsic observer admission still applies when an abstract application receiver has no alternative.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void observerAdmissionNeedsNoConcreteReceiver(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory,
                26,
                "abstract class Base extends RuntimeException{}@Model public class Fixture{Base value;public Fixture(){}@Actor(id=0)public void actor(){}@Check public boolean check(){return value.getCause()==null;}}");
        failure(
                classes,
                "PURITY",
                "Checks cannot allocate, mutate or synchronize through library operations",
                new BytecodeLocation("Fixture", "check", "()Z", 4));
    }

    /** Applies one isolated metadata edit without loading or executing target classes on the host.
     * @param classes fixture class directory
     * @param owner internal class name
     * @param edit Class-File API transformation
     * @throws Exception for fixture failures */
    private static void transform(Path classes, String owner, ClassTransform edit) throws Exception {
        var api = ClassFile.of();
        var file = classes.resolve(owner + ".class");
        Files.write(file, api.transformClass(api.parse(Files.readAllBytes(file)), edit));
    }

    /** Requires the intended public rejection, including its actual or absent instruction position.
     * @param classes fixture class directory
     * @param category expected diagnostic category
     * @param explanation distinguishing explanation
     * @param location actual position, or null for metadata-only validation
     * @return failure for additional identity assertions */
    private static BytecodeLoadException failure(
            Path classes, String category, String explanation, BytecodeLocation location) {
        var error = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
        assertEquals(category, error.category());
        assertTrue(error.getMessage().contains(explanation), error.getMessage());
        assertEquals(location, error.location());
        return error;
    }
}
