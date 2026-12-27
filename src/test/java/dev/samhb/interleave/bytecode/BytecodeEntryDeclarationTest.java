/** Fixture and actor/check declaration contracts through the public loader, including forged protocol metadata. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.format.BytecodeProgramLoader.load;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.classfile.*;
import java.lang.classfile.attribute.*;
import java.lang.constant.ClassDesc;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeEntryDeclarationTest {
    /** Valid shared annotation protocol; each case receives private compiler output bytes. */
    private static final String MODEL = """
        @Model public class Fixture { public Fixture() {} @Actor(id=0) public void actor() {}
          @Check public boolean check() { return true; } }
        """;

    /** A concrete fixture and public no-argument constructor are separate admission requirements.
     * @param directory isolated compiler workspace
     * @throws Exception for fixture generation failures */
    @Test
    void requiresConcreteFixtureAndPublicConstructor(@TempDir Path directory) throws Exception {
        var valid = BytecodeFixtures.compile(directory.resolve("valid"), 26, MODEL);
        assertDoesNotThrow(() -> load(valid, "Fixture"));
        var abstractRoot = BytecodeFixtures.compile(
                directory.resolve("abstract"),
                26,
                MODEL.replace("public class Fixture", "public abstract class Fixture"));
        var abstractFailure = assertThrows(BytecodeLoadException.class, () -> load(abstractRoot, "Fixture"));
        assertEquals("DECLARATION", abstractFailure.category());
        assertTrue(
                abstractFailure.getMessage().contains("Model must be a concrete class"), abstractFailure.getMessage());
        var privateConstructor = BytecodeFixtures.compile(
                directory.resolve("private"), 26, MODEL.replace("public Fixture()", "private Fixture()"));
        var constructor = assertThrows(BytecodeLoadException.class, () -> load(privateConstructor, "Fixture"));
        assertEquals("DECLARATION", constructor.category());
        assertTrue(constructor.getMessage().contains("public ()V constructor"), constructor.getMessage());
    }

    /** Unsupported enum and annotation class kinds retain their useful admission explanation.
     * @param directory isolated compiler workspace
     * @throws Exception for fixture generation failures */
    @Test
    void rejectsUnsupportedApplicationClassKinds(@TempDir Path directory) throws Exception {
        int index = 0;
        for (String source : List.of(
                "@Model public enum Fixture { SINGLE { int v() { return 1; } }; abstract int v(); }",
                "@Model public @interface Fixture {}")) {
            var classes = BytecodeFixtures.compile(directory.resolve("kind" + index++), 26, source);
            var failure = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
            assertEquals("UNSUPPORTED", failure.category());
            assertTrue(failure.getMessage().contains("Unsupported application class kind"), failure.getMessage());
            assertNull(failure.location());
        }
    }

    /** Eight dense actor IDs are admitted; a ninth cannot hide behind the later density check.
     * @param directory isolated compiler workspace
     * @throws Exception for fixture generation failures */
    @Test
    void actorLimitIsIndependentOfDenseIds(@TempDir Path directory) throws Exception {
        for (int count : new int[] {8, 9}) {
            var source = new StringBuilder("@Model public class Fixture { public Fixture() {} ");
            for (int id = 0; id < count; id++)
                source.append("@Actor(id=")
                        .append(id)
                        .append(") public void actor")
                        .append(id)
                        .append("() {} ");
            source.append('}');
            var classes = BytecodeFixtures.compile(directory.resolve("actors" + count), 26, source.toString());
            if (count == 8) assertDoesNotThrow(() -> load(classes, "Fixture"));
            else {
                var failure = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
                assertEquals("DECLARATION", failure.category());
                assertTrue(failure.getMessage().contains("Invalid/duplicate actor id"), failure.getMessage());
            }
        }
    }

    /** Duplicate roles and mixed roles reject before their method shape can mask the error.
     * @param directory isolated compiler workspace
     * @throws Exception for fixture generation failures */
    @Test
    void rejectsDuplicateAndMixedMethodRoles(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, MODEL);
        Path file = classes.resolve("Fixture.class");
        byte[] original = Files.readAllBytes(file);
        var actor =
                Annotation.of(ClassDesc.of("dev.samhb.interleave.bytecode.Actor"), AnnotationElement.ofInt("id", 0));
        var check = Annotation.of(ClassDesc.of("dev.samhb.interleave.bytecode.Check"));
        for (int shape = 0; shape < 3; shape++) {
            String methodName = shape == 1 ? "check" : "actor";
            var roles = shape == 0 ? List.of(actor, actor) : shape == 1 ? List.of(check, check) : List.of(actor, check);
            Files.write(file, withMethodRoles(original, methodName, roles));
            var failure = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
            assertEquals("DECLARATION", failure.category());
            assertTrue(failure.getMessage().contains("Duplicate/mixed method roles"), failure.getMessage());
        }
    }

    /** Actor metadata requires exactly one integer element named id, even when Java source cannot forge it.
     * @param directory isolated compiler workspace
     * @throws Exception for fixture generation failures */
    @Test
    void actorMetadataRequiresOneIntegerId(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, MODEL);
        Path file = classes.resolve("Fixture.class");
        byte[] original = Files.readAllBytes(file);
        for (var elements : List.<List<AnnotationElement>>of(
                List.of(),
                List.of(AnnotationElement.ofInt("owner", 0)),
                List.of(AnnotationElement.ofString("id", "zero")),
                List.of(AnnotationElement.ofInt("id", 0), AnnotationElement.ofInt("extra", 1)))) {
            var role = Annotation.of(ClassDesc.of("dev.samhb.interleave.bytecode.Actor"), elements);
            Files.write(file, withMethodRoles(original, "actor", List.of(role)));
            var failure = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
            assertEquals("DECLARATION", failure.category());
            assertTrue(failure.getMessage().contains("Actor requires an integer id"), failure.getMessage());
        }
    }

    /** Explicit check timing accepts the declared enum values and rejects forged names, types and elements.
     * @param directory isolated compiler workspace
     * @throws Exception for fixture generation failures */
    @Test
    void validatesExplicitCheckTimingMetadata(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, MODEL);
        Path file = classes.resolve("Fixture.class");
        byte[] original = Files.readAllBytes(file);
        var timing = ClassDesc.of("dev.samhb.interleave.bytecode.Check$When");
        var cases = List.of(
                List.of(AnnotationElement.of("when", AnnotationValue.ofEnum(timing, "ALWAYS"))),
                List.of(AnnotationElement.of("when", AnnotationValue.ofEnum(timing, "FINAL"))),
                List.of(AnnotationElement.of("when", AnnotationValue.ofEnum(timing, "SOMETIMES"))),
                List.of(AnnotationElement.of(
                        "when", AnnotationValue.ofEnum(ClassDesc.of("java.lang.Thread$State"), "ALWAYS"))),
                List.of(AnnotationElement.of("later", AnnotationValue.ofEnum(timing, "FINAL"))),
                List.of(AnnotationElement.ofString("when", "FINAL")),
                List.of(
                        AnnotationElement.of("when", AnnotationValue.ofEnum(timing, "FINAL")),
                        AnnotationElement.ofInt("extra", 1)));
        for (int index = 0; index < cases.size(); index++) {
            var role = Annotation.of(ClassDesc.of("dev.samhb.interleave.bytecode.Check"), cases.get(index));
            Files.write(file, withMethodRoles(original, "check", List.of(role)));
            if (index < 2) assertDoesNotThrow(() -> load(classes, "Fixture"));
            else {
                var failure = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
                assertEquals("DECLARATION", failure.category());
                assertTrue(failure.getMessage().contains("Invalid check timing"), failure.getMessage());
            }
        }
    }

    /** Replaces a method's protocol attribute while retaining every other fixture declaration.
     * @param original pristine compiler output
     * @param methodName method whose existing roles are replaced
     * @param roles forged CLASS-retained protocol annotations
     * @return transformed class bytes */
    private static byte[] withMethodRoles(byte[] original, String methodName, List<Annotation> roles) {
        var parser = ClassFile.of();
        return parser.transformClass(parser.parse(original), (builder, element) -> {
            if (element instanceof MethodModel method && method.methodName().equalsString(methodName))
                builder.transformMethod(method, (out, item) -> {
                    if (item instanceof RuntimeInvisibleAnnotationsAttribute)
                        out.with(RuntimeInvisibleAnnotationsAttribute.of(roles));
                    else out.with(item);
                });
            else builder.with(element);
        });
    }
}
