/** Closed metadata discovery, reachable bodies and loader diagnostic context through the public loader. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.format.BytecodeProgramLoader.load;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.classfile.*;
import java.lang.classfile.attribute.CodeAttribute;
import java.lang.classfile.instruction.ExceptionCatch;
import java.lang.constant.ClassDesc;
import java.nio.file.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeMetadataDiscoveryTest {
    /** Reference-array components require application metadata even when the array field stays null.
     * @param directory isolated compiler workspace
     * @throws Exception for fixture generation failures */
    @Test
    void referenceArrayComponentsRequireMetadata(@TempDir Path directory) throws Exception {
        var trusted = BytecodeFixtures.compile(
                directory.resolve("trusted"),
                26,
                "@Model public class Fixture { int[][] numbers; Object[][] objects; public Fixture() {} @Actor(id=0) public void actor() {} }");
        assertDoesNotThrow(() -> load(trusted, "Fixture"));
        for (String suffix : List.of("[]", "[][]")) {
            var classes = BytecodeFixtures.compile(
                    directory.resolve("array" + suffix.length()),
                    26,
                    "@Model public class Fixture { Dependency" + suffix
                            + " values; public Fixture() {} @Actor(id=0) public void actor() {} } class Dependency {}");
            assertDoesNotThrow(() -> load(classes, "Fixture"));
            Files.delete(classes.resolve("Dependency.class"));
            var failure = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
            assertEquals("METADATA", failure.category());
            assertTrue(failure.getMessage().contains("Dependency"), failure.getMessage());
            assertNull(failure.location());
        }
    }

    /** Constructor lookup includes its descriptor and retains the complete missing-method identity.
     * @param directory isolated compiler workspace
     * @throws Exception for fixture generation failures */
    @Test
    void missingConstructorRetainsItsOverloadIdentity(@TempDir Path directory) throws Exception {
        var both = BytecodeFixtures.compile(
                directory.resolve("both"),
                26,
                "@Model public class Fixture { public Fixture() {} public Fixture(int ignored) {} @Actor(id=0) public void actor() {} }");
        assertDoesNotThrow(() -> load(both, "Fixture"));
        var missing = BytecodeFixtures.compile(
                directory.resolve("missing"),
                26,
                "@Model public class Fixture { public Fixture(int ignored) {} @Actor(id=0) public void actor() {} }");
        var failure = assertThrows(BytecodeLoadException.class, () -> load(missing, "Fixture"));
        assertEquals("LINKAGE", failure.category());
        for (String part : List.of("Fixture", "<init>", "()V"))
            assertTrue(failure.getMessage().contains(part), failure.getMessage());
        assertNull(failure.location());
    }

    /** Typed catch metadata must name a Throwable subtype before execution or fallback verification.
     * @param directory isolated compiler workspace
     * @throws Exception for fixture generation failures */
    @Test
    void catchTypesMustExtendThrowable(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture { int value; public Fixture() {}
              @Actor(id=0) public void actor() { try {value++;} catch(RuntimeException failure) {value=0;} } }
            """);
        assertDoesNotThrow(() -> load(classes, "Fixture"));
        var api = ClassFile.of();
        Path file = classes.resolve("Fixture.class");
        Files.write(
                file,
                api.transformClass(
                        api.parse(Files.readAllBytes(file)),
                        ClassTransform.transformingMethodBodies(
                                method -> method.methodName().equalsString("actor"), (code, item) -> {
                                    if (item instanceof ExceptionCatch handler)
                                        code.exceptionCatch(
                                                handler.tryStart(),
                                                handler.tryEnd(),
                                                handler.handler(),
                                                ClassDesc.of("java.lang.String"));
                                    else code.with(item);
                                })));
        var failure = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
        assertEquals("MALFORMED", failure.category());
        assertTrue(failure.getMessage().contains("Catch type must extend Throwable"), failure.getMessage());
        assertNull(failure.location());
    }

    /** Synchronized check rejection retains the actual check location rather than dropping it.
     * @param directory isolated compiler workspace
     * @throws Exception for fixture generation failures */
    @Test
    void synchronizedChecksRetainTheirLocation(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory,
                26,
                "@Model public class Fixture { public Fixture() {} @Actor(id=0) public void actor() {} @Check public synchronized boolean check() { return true; } }");
        var failure = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
        assertEquals("PURITY", failure.category());
        assertEquals(new BytecodeLocation("Fixture", "check", "()Z", 0), failure.location());
        assertTrue(failure.getMessage().contains("Checks cannot synchronize"), failure.getMessage());
    }

    /** A reachable ordinary actor without Code is unsupported metadata, not a raw Optional failure.
     * @param directory isolated compiler workspace
     * @throws Exception for fixture generation failures */
    @Test
    void reachableMethodsRequireCode(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory,
                26,
                "@Model public class Fixture { public Fixture() {} @Actor(id=0) public void actor() {} }");
        assertDoesNotThrow(() -> load(classes, "Fixture"));
        var api = ClassFile.of();
        Path file = classes.resolve("Fixture.class");
        Files.write(file, api.transformClass(api.parse(Files.readAllBytes(file)), (builder, element) -> {
            if (element instanceof MethodModel method && method.methodName().equalsString("actor"))
                builder.transformMethod(method, (out, item) -> {
                    if (!(item instanceof CodeAttribute)) out.with(item);
                });
            else builder.with(element);
        }));
        var failure = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
        assertEquals("UNSUPPORTED", failure.category());
        assertTrue(failure.getMessage().contains("Reachable native/abstract/bridge method"), failure.getMessage());
        assertNull(failure.location());
    }
}
