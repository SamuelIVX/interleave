/** Public loader contracts for builder confinement and array clone admission. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.format.BytecodeProgramLoader.load;
import static java.lang.constant.ConstantDescs.*;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.classfile.*;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.*;
import java.nio.file.*;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeLibraryFlowTest {
    /** An append result still aliases the original builder.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void appendReturnsItsReceiver(@TempDir Path directory) throws Exception {
        var classes = model(directory, "published=new StringBuilder().append(1);");
        reject(classes, 1, "StringBuilder remains actor/setup-local");
    }

    /** A non-null check preserves the reference it validates.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void nonnullReturnsItsArgument(@TempDir Path directory) throws Exception {
        var classes = model(directory, "published=java.util.Objects.requireNonNull(new StringBuilder());");
        reject(classes, 1, "StringBuilder remains actor/setup-local");
    }

    /** An actor can write and clone its own unpublished array.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void secondActorOwnsLocalCopy(@TempDir Path directory) throws Exception {
        var classes = model(
                directory, 1, "int[] a=new int[1]; a[0]=7; published=a.clone();", "@Actor(id=0) public void first(){}");
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** A published array with an actor write cannot be cloned.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void sharedCloneNamesItsCall(@TempDir Path directory) throws Exception {
        var classes = model(directory, "int[] a=new int[1]; published=a; a[0]=7; a.clone();");
        reject(classes, 15, "array clone source free of concurrent mutation");
    }

    /** Publishing a shallow clone also exposes a builder in its source.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void copiedElementEscapes(@TempDir Path directory) throws Exception {
        var classes = model(directory, "Object[] a={new StringBuilder()}; published=a.clone();");
        reject(classes, 6, "StringBuilder remains actor/setup-local");
    }

    /** Publishing one copy cannot expose a separately cloned array.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void distinctCloneResultsRemainPrivate(@TempDir Path directory) throws Exception {
        var classes = model(directory, "int[] a={1}; published=a.clone(); int[] b=a.clone(); b[0]=3; b.clone();");
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** A shared source with no writers remains safe to clone.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void readOnlySourceMayBeShared(@TempDir Path directory) throws Exception {
        var classes = model(directory, "int[] a=new int[1]; published=a; a.clone();");
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** Successive suppressed arrays have independent write and escape histories.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void suppressedCopiesAreIndependent(@TempDir Path directory) throws Exception {
        var classes = model(
                directory,
                "Throwable t=new RuntimeException(); published=t.getSuppressed(); Throwable[] a=t.getSuppressed(); a[0]=null; a.clone();");
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** Publishing and writing one suppressed array rules out a concurrent clone.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void suppressedCopyCanEscape(@TempDir Path directory) throws Exception {
        var classes = model(
                directory, "Throwable[] a=new RuntimeException().getSuppressed(); published=a; a[0]=null; a.clone();");
        reject(classes, 21, "array clone source free of concurrent mutation");
    }

    /** A virtual target can publish an argument even when the base body ignores it.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void virtualOverridePublishes(@TempDir Path directory) throws Exception {
        var classes = model(directory, "Base b=new Child(); b.save(new StringBuilder());", """
            static class Base {void save(Object x){}}
            static class Child extends Base {Object saved; void save(Object x){saved=x;}}
            """);
        reject(classes, 9, "StringBuilder remains actor/setup-local");
    }

    /** A super call must use the selected parent body.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void specialCallPublishes(@TempDir Path directory) throws Exception {
        var classes = model(directory, "new Child().run(new StringBuilder());", """
            static class Base {Object saved; void save(Object x){saved=x;}}
            static class Child extends Base {void save(Object x){} void run(Object x){super.save(x);}}
            """);
        reject(classes, 7, "StringBuilder remains actor/setup-local");
    }

    /** A branch join includes the allocation on the longer path.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void conditionalStackCarriesBuilder(@TempDir Path directory) throws Exception {
        var classes = model(directory, "published=flag ? new StringBuilder() : null;");
        reject(classes, 8, "StringBuilder remains actor/setup-local");
    }

    /** A handler can publish a builder stored before the protected region.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void handlerPublishesLocal(@TempDir Path directory) throws Exception {
        var classes = model(
                directory,
                "Object b=new StringBuilder(); try { int x=1/n; } catch(ArithmeticException e){ published=b; }");
        reject(classes, 0, "StringBuilder remains actor/setup-local");
    }

    /** All return sites contribute to a helper result.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void laterReturnCarriesBuilder(@TempDir Path directory) throws Exception {
        var classes = model(
                directory,
                "published=choose(new StringBuilder());",
                "Object choose(Object x){if(flag)return x; return null;}");
        reject(classes, 2, "StringBuilder remains actor/setup-local");
    }

    /** An untracked destination cannot prove that an element stays private.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void unknownDestinationPublishes(@TempDir Path directory) throws Exception {
        var classes = model(directory, "Object[] a=null; a[0]=new StringBuilder();");
        reject(classes, 4, "StringBuilder remains actor/setup-local");
    }

    /** Incrementing an integer local leaves the builder in slot zero intact.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void incrementPreservesReceiver(@TempDir Path directory) throws Exception {
        var classes = model(
                directory,
                "save(new StringBuilder(),1);",
                "static void save(Object b,int i){i++; new Fixture().published=b;}");
        reject(classes, 0, "StringBuilder remains actor/setup-local");
    }

    /** A wide constant and a wide field occupy two slots before a builder argument.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void wideArgumentsKeepBuilder(@TempDir Path directory) throws Exception {
        var classes = model(
                directory,
                "save(1.0,amount,new StringBuilder());",
                "double amount; void save(double x,double y,Object b){published=b;}");
        reject(classes, 6, "StringBuilder remains actor/setup-local");
    }

    /** A reference array allocation consumes its length.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void referenceLengthPreservesAlias(@TempDir Path directory) throws Exception {
        var classes = model(
                directory,
                "published=keep(new StringBuilder(),new Object[n].length);",
                "static Object keep(Object b,int value){return b;}");
        reject(classes, 1, "StringBuilder remains actor/setup-local");
    }

    /** A multidimensional allocation consumes every supplied size.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void matrixLengthPreservesAlias(@TempDir Path directory) throws Exception {
        var classes = model(
                directory,
                "published=keep(new StringBuilder(),new int[n][n].length);",
                "static Object keep(Object b,int value){return b;}");
        reject(classes, 1, "StringBuilder remains actor/setup-local");
    }

    /** An instanceof result replaces its operand.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void instanceTestPreservesAlias(@TempDir Path directory) throws Exception {
        var classes = model(
                directory,
                "published=keep(new StringBuilder(),published instanceof String);",
                "static Object keep(Object b,boolean value){return b;}");
        reject(classes, 1, "StringBuilder remains actor/setup-local");
    }

    /** A concatenation consumes all dynamic arguments.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void concatPreservesAlias(@TempDir Path directory) throws Exception {
        var classes = model(
                directory,
                "published=keep(new StringBuilder(),\"n=\"+n+flag);",
                "static Object keep(Object b,String value){return b;}");
        reject(classes, 1, "StringBuilder remains actor/setup-local");
    }

    /** Both operands of an integer comparison leave the stack.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void integerBranchPreservesAlias(@TempDir Path directory) throws Exception {
        var classes = model(
                directory,
                "published=keep(new StringBuilder(),n==1 ? 3 : 4);",
                "static Object keep(Object b,int value){return b;}");
        reject(classes, 1, "StringBuilder remains actor/setup-local");
    }

    /** Both operands of a reference comparison leave the stack.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void referenceBranchPreservesAlias(@TempDir Path directory) throws Exception {
        var classes = model(
                directory,
                "published=keep(new StringBuilder(),published==this ? 3 : 4);",
                "static Object keep(Object b,int value){return b;}");
        reject(classes, 1, "StringBuilder remains actor/setup-local");
    }

    /** A switch consumes its selector on each normal edge.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void switchPreservesAlias(@TempDir Path directory) throws Exception {
        var classes = model(
                directory,
                "published=keep(new StringBuilder(),switch(n){case 1 -> 3; default -> 4;});",
                "static Object keep(Object b,int value){return b;}");
        reject(classes, 1, "StringBuilder remains actor/setup-local");
    }

    /** A binary operation replaces both operands.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void arithmeticPreservesAlias(@TempDir Path directory) throws Exception {
        var classes = model(
                directory,
                "published=keep(new StringBuilder(),n+1);",
                "static Object keep(Object b,int value){return b;}");
        reject(classes, 1, "StringBuilder remains actor/setup-local");
    }

    /** Distinct fields cannot conflate private snapshots and published sources.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void repeatedFieldUseRetainsIdentity(@TempDir Path directory) throws Exception {
        var classes =
                model(directory, "left=new int[1]; right=new int[1]; left[0]=1; right.clone();", "int[] left,right;");
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** An application method named append still passes its argument to its body.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void applicationAppendPublishes(@TempDir Path directory) throws Exception {
        var classes = model(directory, "append(new StringBuilder());", "void append(Object b){published=b;}");
        reject(classes, 1, "StringBuilder remains actor/setup-local");
    }

    /** An application method named requireNonNull still executes its own body.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void applicationNullCheckPublishes(@TempDir Path directory) throws Exception {
        var classes =
                model(directory, "requireNonNull(new StringBuilder());", "void requireNonNull(Object b){published=b;}");
        reject(classes, 1, "StringBuilder remains actor/setup-local");
    }

    /** A direct super call must bypass an override that publishes its argument.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void superBypassesOverride(@TempDir Path directory) throws Exception {
        var classes = model(directory, 1, "new Child().run(new StringBuilder());", """
            static class Base {void save(Object x){}}
            static class Child extends Base {Object saved; void save(Object x){saved=x;} void run(Object x){super.save(x);}}
            @Actor(id=0) public void first(){new Child().save(null);}
            """);
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** Private instance methods are direct calls even with invokevirtual.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void privateMethodPublishes(@TempDir Path directory) throws Exception {
        var classes = model(directory, "save(new StringBuilder());", "private void save(Object x){published=x;}");
        reject(classes, 1, "StringBuilder remains actor/setup-local");
    }

    /** An array allocated by a helper belongs to its calling actor.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void secondActorReceivesPrivateSource(@TempDir Path directory) throws Exception {
        var classes = model(
                directory,
                1,
                "int[] a=make(); a[0]=1; a.clone();",
                "@Actor(id=0) public void first(){} static int[] make(){return new int[1];}");
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** A longer branch can introduce an alias after the join was visited.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void lateJoinRevisitsSuccessor(@TempDir Path directory) throws Exception {
        var classes = model(directory, "Object b=null; if(flag){b=new StringBuilder(); n++; n++;} published=b;");
        reject(classes, 9, "StringBuilder remains actor/setup-local");
    }

    /** Unallocated leaves do not supply a private destination for a builder.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void partialArrayHasNoAllocatedLeaf(@TempDir Path directory) throws Exception {
        var classes = model(directory, "Object[][][] a=new Object[1][1][]; a[0][0][0]=new StringBuilder();");
        reject(classes, 13, "StringBuilder remains actor/setup-local");
    }

    /** A cast does not establish a private array allocation.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void castDoesNotProvePrivateArray(@TempDir Path directory) throws Exception {
        var classes = model(directory, "Object a=new StringBuilder(); ((Object[])a)[0]=new StringBuilder();");
        reject(classes, 13, "StringBuilder remains actor/setup-local");
    }

    /** An abstract base is not a runtime target of virtual dispatch.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void abstractClassIsNotAReceiver(@TempDir Path directory) throws Exception {
        var classes = model(directory, 1, "Base b=new Child(); b.save(new StringBuilder());", """
            static abstract class Base { Object saved; void save(Object x){saved=x;} }
            static class Child extends Base {void save(Object x){} void use(){super.save(null);} }
            @Actor(id=0) public void first(){new Child().use();}
            """);
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** A comparison produces a single int even for long and double inputs.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void comparisonWidthsPreserveBuilder(@TempDir Path directory) throws Exception {
        var classes = actor(directory, c -> {
            var builder = ClassDesc.of("java.lang.StringBuilder");
            c.aload(0)
                    .new_(builder)
                    .dup()
                    .invokespecial(builder, "<init>", MethodTypeDesc.of(CD_void))
                    .iconst_0()
                    .lconst_0()
                    .lconst_1()
                    .lcmp()
                    .pop2()
                    .iconst_0()
                    .dconst_0()
                    .dconst_1()
                    .dcmpl()
                    .pop2()
                    .iconst_0()
                    .dconst_0()
                    .dconst_1()
                    .dcmpg()
                    .pop2()
                    .putfield(ClassDesc.of("Fixture"), "published", CD_Object)
                    .return_();
        });
        reject(classes, 1, "StringBuilder remains actor/setup-local");
    }

    /** A protected region can start with pending operands that the handler discards.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void protectedDivisionClearsOperands(@TempDir Path directory) throws Exception {
        var classes = actor(directory, c -> {
            var builder = ClassDesc.of("java.lang.StringBuilder");
            var start = c.newLabel();
            var end = c.newLabel();
            var handler = c.newLabel();
            c.new_(builder)
                    .dup()
                    .invokespecial(builder, "<init>", MethodTypeDesc.of(CD_void))
                    .pop()
                    .iconst_1()
                    .iconst_0()
                    .labelBinding(start)
                    .idiv()
                    .pop()
                    .labelBinding(end)
                    .return_()
                    .labelBinding(handler)
                    .pop()
                    .return_()
                    .exceptionCatchAll(start, end, handler);
        });
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** Special invocation resolves the intermediate override even with an ancestor symbol.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void specialCallSelectsMiddleOverride(@TempDir Path directory) throws Exception {
        var classes = model(directory, "new Child().run(new StringBuilder());", """
            static class Base { void save(Object x){} }
            static class Middle extends Base { Object saved; void save(Object x){saved=x;} }
            static class Child extends Middle { void run(Object x){super.save(x);} }
            """);
        var api = ClassFile.of();
        var file = classes.resolve("Fixture$Child.class");
        Files.write(file, api.transformClass(api.parse(file), (out, item) -> {
            if (item instanceof MethodModel method && method.methodName().equalsString("run"))
                out.transformMethod(method, MethodTransform.transformingCode((code, element) -> {
                    if (element instanceof InvokeInstruction call && call.name().equalsString("save"))
                        code.invokespecial(ClassDesc.of("Fixture$Base"), "save", MethodTypeDesc.of(CD_void, CD_Object));
                    else code.with(element);
                }));
            else out.with(item);
        }));
        reject(classes, 7, "StringBuilder remains actor/setup-local");
    }

    /** Replaces the actor's code while retaining the annotated entry point.
     * @param directory workspace
     * @param body instruction emitter
     * @return transformed model directory
     * @throws Exception for fixture failures */
    private static Path actor(Path directory, Consumer<CodeBuilder> body) throws Exception {
        var classes = model(directory, "");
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

    /** Compiles the actor as the only entry point.
     * @param directory workspace
     * @param body actor statements
     * @param members supporting declarations
     * @return class directory
     * @throws Exception for fixture failures */
    private static Path model(Path directory, String body, String... members) throws Exception {
        return model(directory, 0, body, members);
    }

    /** Compiles an annotated actor with supporting declarations.
     * @param id actor index after any earlier actor
     * @param directory workspace
     * @param body actor statements
     * @param members supporting fields and methods
     * @return class directory
     * @throws Exception for compilation failures */
    private static Path model(Path directory, int id, String body, String... members) throws Exception {
        String declarations = String.join("\n", members);
        return BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                Object published;
                boolean flag;
                int n;
                public Fixture(){}
                %s
                @Actor(id=%d) public void actor(){%s}
            }
            """.formatted(declarations, id, body));
    }

    /** Checks which admission rule rejected the model.
     * @param classes class directory
     * @param reason distinguishing diagnostic fragment
     * @param bci actor instruction offset from the disassembled fixture */
    private static void reject(Path classes, int bci, String reason) {
        var error = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
        assertEquals("UNSUPPORTED", error.category(), error.getMessage());
        assertTrue(error.getMessage().contains(reason), error.getMessage());
        assertEquals(new BytecodeLocation("Fixture", "actor", "()V", bci), error.location());
    }
}
