/** Public admission at array stores reached with different allocation histories. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.format.BytecodeProgramLoader.load;
import static java.lang.classfile.attribute.StackMapFrameInfo.SimpleVerificationTypeInfo.TOP;
import static java.lang.constant.ConstantDescs.*;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.classfile.*;
import java.lang.classfile.attribute.StackMapFrameInfo;
import java.lang.classfile.attribute.StackMapTableAttribute;
import java.lang.classfile.instruction.SwitchCase;
import java.lang.constant.*;
import java.nio.file.*;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeLibraryJoinTest {
    /** An increment on one arm leaves an unrelated private destination intact.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void incrementKeepsArrayPrivate(@TempDir Path directory) throws Exception {
        var classes = actor(directory, c -> {
            var first = c.newLabel();
            var increment = c.newLabel();
            var value = c.newLabel();
            var array = c.newLabel();
            var join = c.newLabel();
            c.iconst_0().istore(1);
            locals(c);
            // Separate the increment, source and destination arrivals by one instruction.
            c.iconst_1()
                    .tableswitch(
                            0,
                            2,
                            first,
                            List.of(SwitchCase.of(0, increment), SwitchCase.of(1, array), SwitchCase.of(2, value)))
                    .labelBinding(first)
                    .aconst_null()
                    .iconst_0()
                    .aconst_null()
                    .goto_(join)
                    .labelBinding(increment)
                    .iinc(1, 1)
                    .aconst_null()
                    .iconst_0()
                    .aconst_null()
                    .goto_(join)
                    .labelBinding(value)
                    .nop()
                    .aconst_null()
                    .iconst_0()
                    .aload(2)
                    .goto_(join)
                    .labelBinding(array)
                    .nop()
                    .nop()
                    .aload(3)
                    .iconst_0()
                    .aconst_null()
                    .goto_(join)
                    .labelBinding(join)
                    .aastore()
                    .return_();
        });
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** Primitive clone sources at one call site retain their component descriptors.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void primitiveCloneSourcesStayDistinct(@TempDir Path directory) throws Exception {
        checkCloneJoin(directory, true);
    }

    /** Reference clone sources at one call site retain their component descriptors.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void referenceCloneSourcesStayDistinct(@TempDir Path directory) throws Exception {
        checkCloneJoin(directory, false);
    }

    /** A later call can expose a builder even when the first argument was null.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void laterCallPublishesBuilder(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                Object published;
                public Fixture(){}
                void save(Object value){published=value;}
                @Actor(id=0) public void actor(){save(null); save(new StringBuilder());}
            }
            """);
        var error = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
        assertEquals("UNSUPPORTED", error.category(), error.getMessage());
        assertTrue(error.getMessage().contains("StringBuilder remains actor/setup-local"), error.getMessage());
        assertEquals(new BytecodeLocation("Fixture", "actor", "()V", 6), error.location());
    }

    /** An unrelated Math intrinsic must not subject a valid return to library analysis.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void ordinaryIntrinsicAcceptsDiscardedSlots(@TempDir Path directory) throws Exception {
        var classes = discardedSlots(directory, false);
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** Characterizes the current loader limitation for a verified check with mixed operand widths.
     * Revisit the expected rejection when library analysis supports discarded TOP slots.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void checkWithDiscardedSlotsExposesAnalysisLimit(@TempDir Path directory) throws Exception {
        var classes = discardedSlots(directory, true);
        var error = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
        assertEquals("MALFORMED", error.category(), error.getMessage());
        assertNull(error.location());
    }

    /** Merge one long and two ints into two unusable slots below the return value.
     * @param directory compiler workspace
     * @param check whether to exercise a check while an actor requires builder analysis
     * @return independently verified model classes
     * @throws Exception for fixture failures */
    private static Path discardedSlots(Path directory, boolean check) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                public Fixture(){}
                @Actor(id=0) public void actor(){%s}
                @Check public boolean valid(){return true;}
            }
            """.formatted(check ? "new StringBuilder();" : ""));
        var api = ClassFile.of(ClassFile.StackMapsOption.DROP_STACK_MAPS);
        replaceBody(classes, api, check ? "valid" : "actor", c -> {
            var pair = c.newLabel();
            var end = c.newLabel();
            // The two-int arm reaches the join first. Both arms leave two unused slots.
            c.iconst_0()
                    .invokestatic(ClassDesc.of("java.lang.Math"), "abs", MethodTypeDesc.of(CD_int, CD_int))
                    .ifeq(pair)
                    .lconst_0()
                    .nop()
                    .goto_(end)
                    .labelBinding(pair)
                    .iconst_0()
                    .iconst_0()
                    .labelBinding(end);
            if (check) c.iconst_1().ireturn();
            else c.return_();
            c.with(StackMapTableAttribute.of(List.of(
                    StackMapFrameInfo.of(pair, List.of(), List.of()),
                    StackMapFrameInfo.of(end, List.of(), List.of(TOP, TOP)))));
        });
        assertEquals(List.of(), ClassFile.of().verify(ClassFile.of().parse(classes.resolve("Fixture.class"))));
        return classes;
    }

    /** Check conservative publication when a clone join revisits a pending array store.
     * @param directory compiler workspace
     * @param primitive whether to merge primitive arrays instead of reference arrays
     * @throws Exception for fixture failures */
    private static void checkCloneJoin(Path directory, boolean primitive) throws Exception {
        var classes = actor(directory, c -> {
            var first = c.newLabel();
            var second = c.newLabel();
            var value = c.newLabel();
            var array = c.newLabel();
            var join = c.newLabel();
            var copy = c.newLabel();
            var target = (primitive ? CD_int : CD_Object).arrayType();
            locals(c);
            if (primitive)
                c.iconst_1()
                        .newarray(TypeKind.INT)
                        .astore(4)
                        .iconst_1()
                        .newarray(TypeKind.LONG)
                        .astore(5);
            else
                c.iconst_1()
                        .anewarray(CD_Object)
                        .astore(4)
                        .iconst_1()
                        .anewarray(CD_String)
                        .astore(5);
            // The selected arm stores null privately. Admission must also inspect untaken arms.
            c.iconst_1()
                    .tableswitch(
                            0,
                            2,
                            first,
                            List.of(SwitchCase.of(0, second), SwitchCase.of(1, array), SwitchCase.of(2, value)))
                    .labelBinding(first)
                    .aconst_null()
                    .iconst_0()
                    .aconst_null()
                    .aload(4)
                    .goto_(copy)
                    .labelBinding(second)
                    .nop()
                    .aconst_null()
                    .iconst_0()
                    .aconst_null()
                    .aload(5)
                    .goto_(copy)
                    .labelBinding(copy)
                    .checkcast(target)
                    .invokevirtual(target, "clone", MethodTypeDesc.of(CD_Object))
                    .astore(6)
                    .goto_(join)
                    .labelBinding(value);
            // The copy paths take 9 and 10 instructions. Match the latter with the value
            // and deliver the destination one instruction later to expose a lost revisit.
            for (int i = 0; i < 6; i++) c.nop();
            c.aconst_null().iconst_0().aload(2).goto_(join).labelBinding(array);
            for (int i = 0; i < 7; i++) c.nop();
            c.aload(3)
                    .iconst_0()
                    .aconst_null()
                    .goto_(join)
                    .labelBinding(join)
                    .aastore()
                    .return_();
        });
        var error = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
        assertEquals("UNSUPPORTED", error.category(), error.getMessage());
        assertTrue(error.getMessage().contains("StringBuilder remains actor/setup-local"), error.getMessage());
        assertEquals(new BytecodeLocation("Fixture", "actor", "()V", 0), error.location());
    }

    /** Save the builder and a new private one-element array in slots two and three.
     * @param c actor code */
    private static void locals(CodeBuilder c) {
        var type = ClassDesc.of("java.lang.StringBuilder");
        c.new_(type)
                .dup()
                .invokespecial(type, "<init>", MethodTypeDesc.of(CD_void))
                .astore(2)
                .iconst_1()
                .anewarray(CD_Object)
                .astore(3);
    }

    /** Compile an annotated model and replace its actor code with the supplied branches.
     * @param directory compiler workspace
     * @param body actor instructions
     * @return class directory
     * @throws Exception for fixture failures */
    private static Path actor(Path directory, Consumer<CodeBuilder> body) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
                public Fixture(){}
                @Actor(id=0) public void actor(){}
            }
            """);
        replaceBody(classes, ClassFile.of(), "actor", body);
        return classes;
    }

    /** Preserve annotations and method metadata while replacing the Code attribute.
     * @param classes compiled model directory
     * @param api class-file writer with the chosen stack-map policy
     * @param name unique fixture method name
     * @param body replacement instructions
     * @throws Exception for fixture failures */
    private static void replaceBody(Path classes, ClassFile api, String name, Consumer<CodeBuilder> body)
            throws Exception {
        var file = classes.resolve("Fixture.class");
        Files.write(file, api.transformClass(api.parse(file), (out, item) -> {
            if (item instanceof MethodModel method && method.methodName().equalsString(name))
                out.transformMethod(method, (builder, element) -> {
                    if (element instanceof CodeModel) builder.withCode(body);
                    else builder.with(element);
                });
            else out.with(item);
        }));
    }
}
