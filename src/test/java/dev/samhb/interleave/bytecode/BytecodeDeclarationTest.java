/** Protocol declaration ownership, retention and nonexecuting initializer admission through the public loader. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.format.BytecodeProgramLoader.load;
import static java.lang.classfile.ClassFile.ACC_STATIC;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.classfile.*;
import java.lang.classfile.attribute.*;
import java.lang.constant.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeDeclarationTest {
    /** Fields and support methods cannot acquire fixture roles through forged CLASS-retained metadata.
     * @param directory isolated compiler workspace
     * @throws Exception for fixture generation failures */
    @Test
    void rejectsProtocolRolesOnFieldsAndSupportMethods(@TempDir Path directory) throws Exception {
        Path classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture { @Deprecated int value; Support support;
              public Fixture() {} @Actor(id=0) public void actor() {} }
            class Support { @Deprecated void spare() {} }
            """);
        assertDoesNotThrow(() -> load(classes, "Fixture"));
        var parser = ClassFile.of();
        byte[] fixture = Files.readAllBytes(classes.resolve("Fixture.class"));
        byte[] support = Files.readAllBytes(classes.resolve("Support.class"));
        for (String role : java.util.List.of("Model", "Actor", "Check")) {
            var type = ClassDesc.of("dev.samhb.interleave.bytecode." + role);
            var annotation =
                    role.equals("Actor") ? Annotation.of(type, AnnotationElement.ofInt("id", 0)) : Annotation.of(type);
            var attribute = RuntimeInvisibleAnnotationsAttribute.of(annotation);
            Files.write(
                    classes.resolve("Fixture.class"),
                    parser.transformClass(parser.parse(fixture), (builder, element) -> {
                        if (element instanceof FieldModel field
                                && field.fieldName().equalsString("value"))
                            builder.transformField(field, FieldTransform.endHandler(out -> out.with(attribute)));
                        else builder.with(element);
                    }));
            var field = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"), role + " on field");
            assertEquals("DECLARATION", field.category());
            assertTrue(field.getMessage().contains(role), field.getMessage());
            Files.write(classes.resolve("Fixture.class"), fixture);
            Files.write(
                    classes.resolve("Support.class"),
                    parser.transformClass(parser.parse(support), (builder, element) -> {
                        if (element instanceof MethodModel method
                                && method.methodName().equalsString("spare"))
                            builder.transformMethod(method, MethodTransform.endHandler(out -> out.with(attribute)));
                        else builder.with(element);
                    }));
            var method = assertThrows(
                    BytecodeLoadException.class, () -> load(classes, "Fixture"), role + " on support method");
            assertEquals("DECLARATION", method.category());
            assertTrue(method.getMessage().contains(role), method.getMessage());
            Files.write(classes.resolve("Support.class"), support);
        }
    }

    /** Protocol roles require CLASS retention even when their declaration owner is otherwise valid.
     * @param directory isolated compiler workspace
     * @throws Exception for fixture generation failures */
    @Test
    void rejectsRuntimeVisibleProtocolRoles(@TempDir Path directory) throws Exception {
        Path classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture { public Fixture() {} @Actor(id=0) public void actor() {}
              @Check public boolean check() { return true; } }
            """);
        assertDoesNotThrow(() -> load(classes, "Fixture"));
        var parser = ClassFile.of();
        byte[] original = Files.readAllBytes(classes.resolve("Fixture.class"));
        for (String owner : java.util.List.of("Fixture", "actor", "check")) {
            byte[] forged = parser.transformClass(parser.parse(original), (builder, element) -> {
                if (owner.equals("Fixture") && element instanceof RuntimeInvisibleAnnotationsAttribute roles)
                    builder.with(RuntimeVisibleAnnotationsAttribute.of(roles.annotations()));
                else if (element instanceof MethodModel method
                        && method.methodName().equalsString(owner))
                    builder.transformMethod(method, (out, item) -> {
                        if (item instanceof RuntimeInvisibleAnnotationsAttribute roles)
                            out.with(RuntimeVisibleAnnotationsAttribute.of(roles.annotations()));
                        else out.with(item);
                    });
                else builder.with(element);
            });
            Files.write(classes.resolve("Fixture.class"), forged);
            var failure = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"), owner);
            assertEquals("DECLARATION", failure.category());
            assertTrue(failure.getMessage().contains("CLASS retention"), failure.getMessage());
        }
    }

    /** Only an empty return initializer is admitted; executable and looping metadata is rejected without execution.
     * @param directory isolated compiler workspace
     * @throws Exception for fixture generation failures */
    @Test
    void onlyEmptyClassInitializersAreAdmitted(@TempDir Path directory) throws Exception {
        Path classes = BytecodeFixtures.compile(
                directory,
                26,
                "@Model public class Fixture {public Fixture() {} @Actor(id=0) public void actor() {} }");
        var parser = ClassFile.of();
        byte[] original = Files.readAllBytes(classes.resolve("Fixture.class"));
        for (int shape = 0; shape < 3; shape++) {
            int selected = shape;
            byte[] input = parser.transformClass(
                    parser.parse(original),
                    ClassTransform.endHandler(builder ->
                            builder.withMethodBody("<clinit>", MethodTypeDesc.ofDescriptor("()V"), ACC_STATIC, code -> {
                                if (selected == 0) code.return_();
                                else if (selected == 1) code.nop().return_();
                                else {
                                    var loop = code.newLabel();
                                    code.labelBinding(loop).goto_(loop);
                                }
                            })));
            assertTrue(parser.verify(input).isEmpty(), "Initializer fixture must be valid bytecode");
            Files.write(classes.resolve("Fixture.class"), input);
            if (shape == 0) assertDoesNotThrow(() -> load(classes, "Fixture"));
            else {
                var failure = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
                assertEquals("UNSUPPORTED", failure.category());
                assertEquals(new BytecodeLocation("Fixture", "<clinit>", "()V", 0), failure.location());
            }
        }
    }

    /** An initializer lacking Code is malformed input rather than an uncategorized metadata failure.
     * @param directory isolated compiler workspace
     * @throws Exception for fixture generation failures */
    @Test
    void rejectsClassInitializerWithoutCode(@TempDir Path directory) throws Exception {
        Path classes = BytecodeFixtures.compile(
                directory,
                26,
                "@Model public class Fixture {public Fixture() {} @Actor(id=0) public void actor() {} }");
        var parser = ClassFile.of();
        byte[] original = Files.readAllBytes(classes.resolve("Fixture.class"));
        Files.write(
                classes.resolve("Fixture.class"),
                parser.transformClass(
                        parser.parse(original),
                        ClassTransform.endHandler(builder -> builder.withMethod(
                                "<clinit>", MethodTypeDesc.ofDescriptor("()V"), ACC_STATIC, method -> {}))));
        var failure = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
        assertEquals("MALFORMED", failure.category());
        assertTrue(failure.getMessage().contains("Initializer missing code"), failure.getMessage());
        assertNull(failure.location());
    }
}
