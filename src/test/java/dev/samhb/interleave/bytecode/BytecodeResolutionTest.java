/** Public loader contracts for type relationships, declaration identity and trusted calls. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.format.BytecodeProgramLoader.load;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.classfile.*;
import java.lang.classfile.instruction.FieldInstruction;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeResolutionTest {
    /** Array covariance stops at primitive components and respects rank.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void arrayComponentsPreserveTypeAndRank(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            class Base {}
            class Child extends Base {}
            @Model public class Fixture {
              public Fixture(){
                Object ints=new int[1], refs=new Child[1], matrix=new int[1][1];
                if(!(ints instanceof int[]) || ints instanceof long[] || ints instanceof Object[]
                    || refs instanceof int[] || !(refs instanceof Base[]) || refs instanceof Fixture[]
                    || !(matrix instanceof Object[]) || matrix instanceof Object[][])
                  throw new IllegalStateException();
              }
              @Actor(id=0) public void actor(){}
            }
            """);
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** Interface constants take precedence over same-named superclass fields.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void inheritedInterfaceFieldPrecedesSuperclass(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            interface Constants {int value=7;}
            interface Child extends Constants {}
            class Base {static int value;}
            @Model public class Fixture extends Base implements Child {
              public Fixture(){if(Base.value!=7) throw new IllegalStateException();}
              @Actor(id=0) public void actor(){}
            }
            """);
        var api = ClassFile.of();
        var file = classes.resolve("Fixture.class");
        Files.write(file, api.transformClass(api.parse(file), ClassTransform.transformingMethodBodies((out, item) -> {
            if (item instanceof FieldInstruction field && field.name().equalsString("value"))
                out.getstatic(java.lang.constant.ClassDesc.of("Fixture"), "value", field.typeSymbol());
            else out.with(item);
        })));
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** A field descriptor distinguishes otherwise identical declared names in the heap.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void sameNameFieldsKeepIndependentValues(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
              int value; long wide;
              public Fixture(){
                value=3;wide=5L;
                if(value!=3 || wide!=5L)throw new IllegalStateException();
              }
              @Actor(id=0) public void actor(){}
            }
            """);
        var api = ClassFile.of();
        var file = classes.resolve("Fixture.class");
        Files.write(file, api.transformClass(api.parse(file), (out, item) -> {
            if (item instanceof FieldModel field && field.fieldName().equalsString("wide"))
                out.withField("value", field.fieldTypeSymbol(), field.flags().flagsMask());
            else if (item instanceof MethodModel method)
                out.transformMethod(method, MethodTransform.transformingCode((code, op) -> {
                    if (op instanceof FieldInstruction field && field.name().equalsString("wide"))
                        code.fieldAccess(field.opcode(), field.owner().asSymbol(), "value", field.typeSymbol());
                    else code.with(op);
                }));
            else out.with(item);
        }));
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** Wrappers can be referenced but explicit allocation is outside the profile.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void wrapperAllocationFailsBeforeConstructorLookup(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 17, """
            @Model public class Fixture {
              public Fixture(){}
              @SuppressWarnings("removal") @Actor(id=0) public void actor(){new Integer(42);}
            }
            """);
        reject(classes, "UNSUPPORTED", "Platform allocation is outside the exception profile");
    }

    /** Being a Throwable method does not make an arbitrary platform operation executable.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void throwableOperationsRequireAnExactSignature(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
              public Fixture(){}
              @Actor(id=0) public void actor(){new RuntimeException().printStackTrace();}
            }
            """);
        reject(classes, "UNSUPPORTED", "Unsupported platform operation");
    }

    /** Constructors are never inherited when an implementation changes after compilation.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void missingConstructorCannotResolveToObject(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            class Child {}
            @Model public class Fixture {
              public Fixture(){}
              @Actor(id=0) public void actor(){new Child();}
            }
            """);
        var api = ClassFile.of();
        var file = classes.resolve("Child.class");
        Files.write(file, api.transformClass(api.parse(file), (out, item) -> {
            if (!(item instanceof MethodModel method && method.methodName().equalsString("<init>"))) out.with(item);
        }));
        reject(classes, "LINKAGE", "Missing method Child.<init>()V");
    }

    /** Class method lookup includes protected Object members before platform policy applies.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void protectedObjectMethodResolvesOnClass(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
              public Fixture(){}
              @Actor(id=0) public void actor() throws CloneNotSupportedException {clone();}
            }
            """);
        reject(classes, "UNSUPPORTED", "Unsupported platform operation");
    }

    /** Only exact catch-all cleanup may transport a fault without exposing its message.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void monitorCleanupKeepsLockAndExceptionSlotsDistinct(@TempDir Path directory) throws Exception {
        for (int lock : new int[] {0, 1})
            for (boolean typed : new boolean[] {false, true}) {
                var classes = BytecodeFixtures.compile(directory.resolve(lock + "-" + typed), 26, """
                @Model public class Fixture {
                  public Fixture(){}
                  static void guard(Throwable error){}
                  @Actor(id=0) public void actor(){guard(new Throwable());}
                }
                """);
                var api = ClassFile.of();
                var file = classes.resolve("Fixture.class");
                Files.write(file, api.transformClass(api.parse(file), (out, item) -> {
                    if (item instanceof MethodModel method
                            && method.methodName().equalsString("guard"))
                        out.transformMethod(method, (body, element) -> {
                            if (element instanceof CodeModel)
                                body.withCode(code -> {
                                    var start = code.newLabel();
                                    var end = code.newLabel();
                                    var handler = code.newLabel();
                                    var throwable = java.lang.constant.ClassDesc.of("java.lang.Throwable");
                                    int saved = 1 - lock;
                                    code.aload(0)
                                            .invokevirtual(
                                                    throwable,
                                                    "getMessage",
                                                    java.lang.constant.MethodTypeDesc.of(
                                                            java.lang.constant.ConstantDescs.CD_String))
                                            .pop()
                                            .aload(0)
                                            .dup()
                                            .astore(lock)
                                            .monitorenter()
                                            .labelBinding(start)
                                            .aload(lock)
                                            .monitorexit()
                                            .labelBinding(end)
                                            .return_()
                                            .labelBinding(handler)
                                            .astore(saved)
                                            .aload(lock)
                                            .monitorexit()
                                            .aload(saved)
                                            .athrow();
                                    if (typed) code.exceptionCatch(start, end, handler, throwable);
                                    else code.exceptionCatchAll(start, end, handler);
                                });
                            else body.with(element);
                        });
                    else out.with(item);
                }));
                if (typed) reject(classes, "UNSUPPORTED", "Cannot prove implicit VM message unavailable");
                else assertDoesNotThrow(() -> load(classes, "Fixture"));
            }
    }

    /** A short finally handler that returns can consume an implicit fault.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void shortFinallyHandlerExposesImplicitExceptions(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
              Throwable error=new Throwable();
              public Fixture(){}
              @SuppressWarnings("finally") @Actor(id=0) public void actor(){
                try{error.getMessage();}finally{return;}
              }
            }
            """);
        reject(classes, "UNSUPPORTED", "Cannot prove implicit VM message unavailable");
    }

    /** The handler cannot see a builder first stored by the last protected instruction.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void protectedRangeEndsBeforeTheNextInstruction(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
              Object shared;
              public Fixture(){}
              @Actor(id=0) public void actor(){
                Object local=null;
                try{local=new StringBuilder();}catch(Throwable failure){shared=local;}
              }
            }
            """);
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** A later handler shadowed by Throwable cannot publish a local builder.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void universalHandlerHidesLaterPublication(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
              Object shared; int divisor;
              public Fixture(){}
              @Actor(id=0) public void actor(){
                Object local=new StringBuilder();
                try{int result=1/divisor;}catch(ArithmeticException first){return;}
                catch(Throwable other){shared=local;}
              }
            }
            """);
        var api = ClassFile.of();
        var file = classes.resolve("Fixture.class");
        Files.write(file, api.transformClass(api.parse(file), ClassTransform.transformingMethodBodies((out, item) -> {
            if (item instanceof java.lang.classfile.instruction.ExceptionCatch handler)
                out.exceptionCatch(
                        handler.tryStart(),
                        handler.tryEnd(),
                        handler.handler(),
                        java.lang.constant.ClassDesc.of("java.lang.Throwable"));
            else out.with(item);
        })));
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** Neither a missing declaration nor an earlier public ancestor widens the resolved method.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void overridingStartsAtTheResolvedDeclaration(@TempDir Path directory) throws Exception {
        var classes = Files.createDirectory(directory.resolve("classes"));
        var source = Files.createDirectory(directory.resolve("p"));
        var base = Files.writeString(source.resolve("Base.java"), """
            package p;
            class Earlier {public int value(){return 4;}}
            public class Base extends Earlier {public int value(){return 1;} public int call(){return value();}}
            """);
        var middle = Files.writeString(source.resolve("Middle.java"), """
            package p;
            public class Middle extends Base {}
            """);
        var fixture = Files.writeString(directory.resolve("Fixture.java"), """
            import dev.samhb.interleave.bytecode.*;
            @Model public class Fixture extends p.Middle {
              public Fixture(){if(call()!=1)throw new IllegalStateException();}
              public int value(){return 2;}
              @Actor(id=0) public void actor(){}
            }
            """);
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
                                middle.toString(),
                                fixture.toString()));
        // Simulate a binary that narrowed Base.value after the subclass was compiled.
        var api = ClassFile.of();
        var file = classes.resolve("p/Base.class");
        Files.write(file, api.transformClass(api.parse(file), (out, item) -> {
            if (item instanceof MethodModel method && method.methodName().equalsString("value"))
                out.transformMethod(method, MethodTransform.endHandler(body -> body.withFlags(0)));
            else out.with(item);
        }));
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** The verifier cannot infer an unknown superclass from a method outside discovery.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void verifierNeedsClosedMetadata(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            class Base {}
            class Child extends Base {}
            @Model public class Fixture {
              public Fixture(){}
              static Base convert(Child child){return child;}
              @Actor(id=0) public void actor(){}
            }
            """);
        reject(classes, "MALFORMED", "Unknown hierarchy type");
    }

    /** Removing access flags cannot silently resolve a conflict between stale defaults.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void malformedDefaultCannotHideAConflict(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            interface Parent {default int read(){return 1;}}
            interface Peer {default int read(){return 2;}}
            @Model public class Fixture implements Parent,Peer {
              public int read(){return 3;}
              public Fixture(){}
              @Actor(id=0) public void actor(){read();}
            }
            """);
        var api = ClassFile.of();
        var file = classes.resolve("Parent.class");
        Files.write(file, api.transformClass(api.parse(file), (out, item) -> {
            if (item instanceof MethodModel method)
                out.transformMethod(method, MethodTransform.endHandler(body -> body.withFlags(0)));
            else out.with(item);
        }));
        var fixture = classes.resolve("Fixture.class");
        Files.write(fixture, api.transformClass(api.parse(fixture), (out, item) -> {
            if (!(item instanceof MethodModel method && method.methodName().equalsString("read"))) out.with(item);
        }));
        reject(classes, "LINKAGE", "Conflicting interface defaults");
    }

    /** A present Code attribute must contain at least one instruction.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void emptyCodeFailsDuringDecoding(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
              public Fixture(){}
              @Actor(id=0) public void actor(){}
            }
            """, false);
        var file = classes.resolve("Fixture.class");
        byte[] original = Files.readAllBytes(file);
        // No debug tables. Match the complete Code body for a single RETURN and its length.
        byte[] pattern = {0, 0, 0, 13, 0, 0, 0, 1, 0, 0, 0, 1, (byte) 0xb1, 0, 0, 0, 0};
        int start = -1;
        for (int i = 0; i <= original.length - pattern.length; i++)
            if (java.util.Arrays.equals(original, i, i + pattern.length, pattern, 0, pattern.length)) {
                assertEquals(-1, start);
                start = i;
            }
        assertTrue(start >= 0);
        original[start + 3] = 12;
        original[start + 11] = 0;
        var empty = java.util.Arrays.copyOf(original, original.length - 1);
        System.arraycopy(original, start + 13, empty, start + 12, original.length - start - 13);
        Files.write(file, empty);
        reject(classes, "MALFORMED", "Invalid code length");
    }

    /** A public interface redeclaration can select the inherited Object implementation.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void interfaceEqualityUsesObjectIdentity(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            interface Identity {boolean equals(Object other);}
            @Model public class Fixture implements Identity {
              public Fixture(){
                Identity self=this;
                if(!self.equals(this) || self.equals(new Object()))throw new IllegalStateException();
              }
              @Actor(id=0) public void actor(){}
            }
            """);
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** A malformed interface superclass cannot contribute a class method as a default.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void interfaceLookupIgnoresUnrelatedClassMethods(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            class Other {public int read(){return 2;}}
            interface Parent {default int read(){return 1;}}
            @Model public class Fixture implements Parent {
              public Fixture(){}
              @Actor(id=0) public void actor(){read();}
            }
            """);
        var api = ClassFile.of();
        var file = classes.resolve("Parent.class");
        Files.write(file, api.transformClass(api.parse(file), (out, item) -> {
            if (item instanceof Superclass) out.withSuperclass(java.lang.constant.ClassDesc.of("Other"));
            else if (!(item instanceof MethodModel method && method.methodName().equalsString("read"))) out.with(item);
        }));
        reject(classes, "LINKAGE", "Missing method Fixture.read()I");
    }

    /** Requires the intended admission failure even if another check could reject later.
     * @param classes class root
     * @param category diagnostic family
     * @param message distinguishing fragment */
    private static void reject(Path classes, String category, String message) {
        var error = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
        assertEquals(category, error.category(), error.getMessage());
        assertTrue(error.getMessage().contains(message), error.getMessage());
    }
}
