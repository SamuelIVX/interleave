/** Public admission checks for protected receivers and exception-message provenance. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.format.BytecodeProgramLoader.load;
import static java.lang.constant.ConstantDescs.*;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.classfile.*;
import java.lang.constant.*;
import java.nio.file.*;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeAccessVerificationTest {
    /** Current subclass for protected field and constructor references. */
    private static final ClassDesc FIXTURE = ClassDesc.of("Fixture");

    /** A method that became protected cannot be invoked on an arbitrary base instance.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void narrowedMethodRejectsBaseReceiver(@TempDir Path directory) throws Exception {
        var classes = compile(directory, "if(other==0)new p.Base().read();");
        var api = ClassFile.of();
        var file = classes.resolve("p/Base.class");
        Files.write(file, api.transformClass(api.parse(file), (out, item) -> {
            if (item instanceof MethodModel method && method.methodName().equalsString("read"))
                out.transformMethod(
                        method, MethodTransform.endHandler(body -> body.withFlags(ClassFile.ACC_PROTECTED)));
            else out.with(item);
        }));
        reject(classes, "LINKAGE", "Protected receiver must be current class or subtype", 14);
    }

    /** Explicit allocations retain their class across constructor calls and field writes.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void freshSubclassMayWriteInheritedField(@TempDir Path directory) throws Exception {
        accept(compile(directory, "new Fixture().secret=1;"));
    }

    /** A receiver below a field increment survives both the read and write.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void incrementPreservesOuterReceiver(@TempDir Path directory) throws Exception {
        accept(compile(directory, "secret=++other;"));
    }

    /** A concatenation consumes its arguments without hiding the pending write.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void concatenationPreservesOuterReceiver(@TempDir Path directory) throws Exception {
        accept(compile(directory, "text=\"value=\"+other;"));
    }

    /** A call consumes its own arguments and receiver, leaving the pending write intact.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void callPreservesOuterReceiver(@TempDir Path directory) throws Exception {
        accept(compile(directory, "secret=new p.Base().read();"));
    }

    /** Both array dimensions and indexes must leave the component's static type available.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void arrayComponentMayWriteInheritedField(@TempDir Path directory) throws Exception {
        accept(compile(directory, "Fixture[][] grid=new Fixture[1][1]; grid[0][0]=this; grid[0][0].secret=2;"));
    }

    /** A new reference array supplies the static receiver type even before initialization.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void referenceArrayKeepsComponentType(@TempDir Path directory) throws Exception {
        accept(compile(directory, "(new Fixture[1])[0].secret=2;"));
    }

    /** Primitive and reference array lengths can be stored through the same receiver.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void arrayLengthsPreserveOuterReceiver(@TempDir Path directory) throws Exception {
        accept(compile(
                directory, "secret=new int[1].length; secret=new Fixture[1].length; secret=new int[1][2].length;"));
    }

    /** A checked downcast narrows the static receiver to the current class.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void checkedCastNarrowsReceiver(@TempDir Path directory) throws Exception {
        accept(compile(directory, "p.Base b=this; ((Fixture)b).secret=1;"));
    }

    /** Explicit exceptions have known messages and a null receiver cannot expose a message.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void explicitAndNullMessagesAreAdmissible(@TempDir Path directory) throws Exception {
        accept(compile(directory, """
            try {
                new ArithmeticException().getMessage();
                ArithmeticException absent=null;
                absent.getMessage();
            } catch(ArithmeticException ignored) {}
            """));
    }

    /** An implicit exception's message is rejected at the invocation itself.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void implicitMessagePointsToCall(@TempDir Path directory) throws Exception {
        reject(
                compile(directory, "try { int n=1/0; } catch(ArithmeticException e) { e.getMessage(); }"),
                "UNSUPPORTED",
                "Cannot prove implicit VM message unavailable",
                9);
    }

    /** Null is a valid receiver type even though the actor would fault when run.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void nullReceiverIsAdmissible(@TempDir Path directory) throws Exception {
        accept(actor(
                directory,
                c -> c.aconst_null().getfield(FIXTURE, "secret", CD_int).pop().return_()));
    }

    /** Fallthrough consumes both operands of comparisons but only one for a zero test.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void comparisonsKeepPendingReceiver(@TempDir Path directory) throws Exception {
        accept(actor(directory, c -> {
            var done = c.newLabel();
            c.aload(0)
                    .iconst_0()
                    .ifeq(done)
                    .iconst_1()
                    .iconst_2()
                    .if_icmpeq(done)
                    .ldc("first")
                    .ldc("second")
                    .if_acmpne(done)
                    .getfield(FIXTURE, "secret", CD_int)
                    .pop()
                    .return_()
                    .labelBinding(done)
                    .pop()
                    .return_();
        }));
    }

    /** Object methods remain available on an ordinary application instance.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void objectCallPreservesOuterReceiver(@TempDir Path directory) throws Exception {
        accept(compile(directory, "secret=new Object().hashCode();"));
    }

    /** A void call must not introduce a fictitious receiver on the stack.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void voidCallLeavesNoResult(@TempDir Path directory) throws Exception {
        accept(actor(
                directory,
                c -> c.aload(0)
                        .iconst_1()
                        .invokestatic(FIXTURE, "consume", MethodTypeDesc.of(CD_void, CD_int))
                        .getfield(FIXTURE, "secret", CD_int)
                        .pop()
                        .return_()));
    }

    /** Conversions change operand width and comparisons reduce two numbers to one int.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void numericConversionsKeepReceiver(@TempDir Path directory) throws Exception {
        accept(actor(
                directory,
                c -> c.aload(0)
                        .lconst_1()
                        .pop2()
                        .dconst_1()
                        .pop2()
                        .fconst_1()
                        .pop()
                        .iconst_1()
                        .i2l()
                        .l2f()
                        .f2d()
                        .d2i()
                        .pop()
                        .lconst_0()
                        .lconst_1()
                        .lcmp()
                        .pop()
                        .getfield(FIXTURE, "secret", CD_int)
                        .pop()
                        .return_()));
    }

    /** A discarded cast result must not shadow an earlier reference.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void discardedCastRestoresReceiver(@TempDir Path directory) throws Exception {
        accept(actor(
                directory,
                c -> c.aload(0)
                        .ldc("text")
                        .checkcast(CD_String)
                        .pop()
                        .getfield(FIXTURE, "secret", CD_int)
                        .pop()
                        .return_()));
    }

    /** Loading from a null array yields the verifier null type on the normal edge.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void nullArrayLoadKeepsNullType(@TempDir Path directory) throws Exception {
        accept(actor(
                directory,
                c -> c.aconst_null()
                        .iconst_0()
                        .aaload()
                        .getfield(FIXTURE, "secret", CD_int)
                        .pop()
                        .return_()));
    }

    /** Array loads replace the array and index with one value of the correct width.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void primitiveArrayLoadsKeepReceiver(@TempDir Path directory) throws Exception {
        accept(actor(
                directory,
                c -> c.aload(0)
                        .iconst_1()
                        .newarray(TypeKind.LONG)
                        .iconst_0()
                        .laload()
                        .pop2()
                        .iconst_1()
                        .newarray(TypeKind.DOUBLE)
                        .iconst_0()
                        .daload()
                        .pop2()
                        .iconst_1()
                        .newarray(TypeKind.FLOAT)
                        .iconst_0()
                        .faload()
                        .pop()
                        .getfield(FIXTURE, "secret", CD_int)
                        .pop()
                        .return_()));
    }

    /** An array write consumes the value, index and array but leaves the earlier receiver.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void arrayWriteKeepsReceiver(@TempDir Path directory) throws Exception {
        accept(actor(
                directory,
                c -> c.aload(0)
                        .iconst_1()
                        .newarray(TypeKind.INT)
                        .iconst_0()
                        .iconst_1()
                        .iastore()
                        .getfield(FIXTURE, "secret", CD_int)
                        .pop()
                        .return_()));
    }

    /** A forward jump during allocation preserves the type used after initialization.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void allocationSurvivesStackMap(@TempDir Path directory) throws Exception {
        accept(actor(directory, c -> {
            var init = c.newLabel();
            c.new_(FIXTURE)
                    .dup()
                    .goto_(init)
                    .labelBinding(init)
                    .invokespecial(FIXTURE, "<init>", MethodTypeDesc.of(CD_void))
                    .getfield(FIXTURE, "secret", CD_int)
                    .pop()
                    .return_();
        }));
    }

    /** A forward join in super arguments retains the uninitialized receiver.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void constructorJoinKeepsReceiver(@TempDir Path directory) throws Exception {
        accept(compile(directory, "new Fixture(true);"));
    }

    /** Replace only the actor instructions while retaining the public annotation.
     * @param directory compiler workspace
     * @param body instructions to emit
     * @return compiled classes
     * @throws Exception for fixture failures */
    private static Path actor(Path directory, Consumer<CodeBuilder> body) throws Exception {
        var classes = compile(directory, "");
        var api = ClassFile.of();
        var file = classes.resolve("Fixture.class");
        Files.write(file, api.transformClass(api.parse(file), (out, item) -> {
            if (item instanceof MethodModel method && method.methodName().equalsString("actor"))
                out.transformMethod(method, (builder, element) -> {
                    if (element instanceof CodeModel) builder.withCode(body);
                    else builder.with(element);
                });
            else out.with(item);
        }));
        return classes;
    }

    /** Compiles the caller and a member owner in a different package.
     * @param directory workspace
     * @param body actor statements
     * @return class root
     * @throws Exception for fixture failures */
    private static Path compile(Path directory, String body) throws Exception {
        var classes = Files.createDirectories(directory.resolve("classes"));
        var base = Files.writeString(directory.resolve("Base.java"), """
            package p;
            public class Base {
              public Base(){}
              protected Base(int n){secret=n;}
              protected int secret;
              protected String text;
              public int read(){return 1;}
            }
            """);
        var fixture = Files.writeString(directory.resolve("Fixture.java"), """
            import dev.samhb.interleave.bytecode.*;
            @Model public class Fixture extends p.Base {
              public int other;
              static void consume(int n){}
              public Fixture(){}
              Fixture(boolean flag){super(flag ? 1 : 2);}
              @Actor(id=0) public void actor(){%s}
            }
            """.formatted(body));
        assertEquals(
                0,
                javax.tools.ToolProvider.getSystemJavaCompiler()
                        .run(
                                null,
                                null,
                                null,
                                "--release",
                                "26",
                                "-classpath",
                                BytecodeFixtures.classpath(Model.class),
                                "-d",
                                classes.toString(),
                                base.toString(),
                                fixture.toString()));
        return classes;
    }

    /** Checks public admission without running an actor that may fault at runtime.
     * @param classes class root */
    private static void accept(Path classes) {
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** Pins the rejection to the actual member reference.
     * @param classes class root
     * @param category diagnostic family
     * @param reason specific contract
     * @param bci actor instruction offset */
    private static void reject(Path classes, String category, String reason, int bci) {
        var error = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
        assertEquals(category, error.category(), error.getMessage());
        assertTrue(error.getMessage().contains(reason), error.getMessage());
        assertEquals(new BytecodeLocation("Fixture", "actor", "()V", bci), error.location());
    }
}
