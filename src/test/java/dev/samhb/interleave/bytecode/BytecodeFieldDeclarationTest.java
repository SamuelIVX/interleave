/** Field identity, constant metadata and signature-only declaration contracts through public consumers. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.format.BytecodeProgramLoader.load;
import static java.lang.classfile.ClassFile.ACC_PUBLIC;
import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.InterleaveRunner;
import java.lang.classfile.*;
import java.lang.classfile.attribute.ConstantValueAttribute;
import java.lang.constant.ConstantDescs;
import java.nio.file.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeFieldDeclarationTest {
    /** ConstantValue on an instance field is ignored; the public execution evidence retains zero.
     * @param directory isolated compiler workspace
     * @throws Exception for fixture generation failures */
    @Test
    void instanceConstantValueDoesNotInitializeTheField(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture { public int value; public Fixture() {}
              @Actor(id=0) public void actor() {} @Check public boolean check() { return value==0; } }
            """);
        Path file = classes.resolve("Fixture.class");
        Files.write(file, withConstantValue(Files.readAllBytes(file), ConstantValueAttribute.of(7)));
        var result = InterleaveRunner.builder().build().runBytecode(load(classes, "Fixture"));
        assertFalse(result.hasViolation());
        assertFalse(result.hasIncomplete());
        assertEquals(1, result.completedTraces().size());
        var fields = result.completedTraces()
                .getFirst()
                .bytecodeEvidence()
                .snapshots()
                .getLast()
                .fields();
        var value = fields.get("setup:0.Fixture.value:I");
        assertNotNull(value);
        assertEquals("0", value.raw());
    }

    /** A static String constant is legal; the same tag on an Object field is unsupported metadata.
     * @param directory isolated compiler workspace
     * @throws Exception for fixture generation failures */
    @Test
    void rejectsUnsupportedConstantValueTypes(@TempDir Path directory) throws Exception {
        for (String type : List.of("String", "Object")) {
            var classes = BytecodeFixtures.compile(
                    directory.resolve(type),
                    26,
                    "@Model public class Fixture { public static " + type
                            + " value; public Fixture() {} @Actor(id=0) public void actor() {} }");
            Path file = classes.resolve("Fixture.class");
            Files.write(file, withConstantValue(Files.readAllBytes(file), ConstantValueAttribute.of("literal")));
            if (type.equals("String")) assertDoesNotThrow(() -> load(classes, "Fixture"));
            else {
                var failure = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
                assertEquals("UNSUPPORTED", failure.category());
                assertTrue(
                        failure.getMessage().contains("Unsupported executable ConstantValue type"),
                        failure.getMessage());
                assertNull(failure.location());
            }
        }
    }

    /** Field identity includes the descriptor; only an exact name/type duplicate is malformed.
     * @param directory isolated compiler workspace
     * @throws Exception for fixture generation failures */
    @Test
    void duplicateFieldsUseNameAndDescriptor(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory,
                26,
                "@Model public class Fixture { public int value; public Fixture() {} @Actor(id=0) public void actor() {} }");
        var api = ClassFile.of();
        Path file = classes.resolve("Fixture.class");
        byte[] original = Files.readAllBytes(file);
        Files.write(
                file,
                api.transformClass(
                        api.parse(original),
                        ClassTransform.endHandler(
                                builder -> builder.withField("value", ConstantDescs.CD_String, ACC_PUBLIC))));
        assertDoesNotThrow(() -> load(classes, "Fixture"));
        Files.write(
                file,
                api.transformClass(
                        api.parse(original),
                        ClassTransform.endHandler(
                                builder -> builder.withField("value", ConstantDescs.CD_int, ACC_PUBLIC))));
        var failure = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
        assertEquals("MALFORMED", failure.category());
        assertTrue(failure.getMessage().contains("Duplicate field"), failure.getMessage());
        assertNull(failure.location());
    }

    /** Void cannot be used as an application field computation type.
     * @param directory isolated compiler workspace
     * @throws Exception for fixture generation failures */
    @Test
    void rejectsVoidFieldDescriptors(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory,
                26,
                "@Model public class Fixture { public Fixture() {} @Actor(id=0) public void actor() {} }");
        var api = ClassFile.of();
        Path file = classes.resolve("Fixture.class");
        Files.write(
                file,
                api.transformClass(
                        api.parse(Files.readAllBytes(file)),
                        ClassTransform.endHandler(
                                builder -> builder.withField("invalid", ConstantDescs.CD_void, ACC_PUBLIC))));
        var failure = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
        assertEquals("UNSUPPORTED", failure.category());
        assertTrue(failure.getMessage().contains("Invalid computation type"), failure.getMessage());
        assertNull(failure.location());
    }

    /** A signature-only support class cannot claim the selected fixture's Model role.
     * @param directory isolated compiler workspace
     * @throws Exception for fixture generation failures */
    @Test
    void validatesModelRoleOnSignatureOnlyClasses(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture { Support value; public Fixture() {} @Actor(id=0) public void actor() {} }
            @Model class Support {}
            """);
        var failure = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
        assertEquals("DECLARATION", failure.category());
        assertTrue(failure.getMessage().contains("Annotation role on wrong declaration: Model"), failure.getMessage());
        assertNull(failure.location());
    }

    /** Adds ConstantValue metadata to the one named field, preserving all other declarations.
     * @param original pristine compiler output containing value
     * @param constant constant attribute attached by the adversarial fixture
     * @return transformed class bytes */
    private static byte[] withConstantValue(byte[] original, ConstantValueAttribute constant) {
        var api = ClassFile.of();
        return api.transformClass(api.parse(original), (builder, element) -> {
            if (element instanceof FieldModel field && field.fieldName().equalsString("value"))
                builder.transformField(field, FieldTransform.endHandler(out -> out.with(constant)));
            else builder.with(element);
        });
    }
}
