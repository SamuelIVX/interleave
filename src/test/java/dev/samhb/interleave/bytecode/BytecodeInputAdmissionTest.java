/** Input name bounds, provider capabilities and header diagnostics through the public loader. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.format.BytecodeProgramLoader.load;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.classfile.*;
import java.lang.constant.ClassDesc;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeInputAdmissionTest {
    /** Inclusive lexical bounds reach metadata resolution; names beyond either bound reject as input.
     * @param directory empty classpath with no first package component */
    @Test
    void binaryNameBoundsAreInclusive(@TempDir Path directory) {
        String lengthBoundary = "p." + "A".repeat(4094);
        String partBoundary = "p.".repeat(255) + "Fixture";
        assertEquals(
                "METADATA",
                assertThrows(BytecodeLoadException.class, () -> load(directory, lengthBoundary))
                        .category());
        assertEquals(
                "INPUT",
                assertThrows(BytecodeLoadException.class, () -> load(directory, lengthBoundary + "A"))
                        .category());
        assertEquals(
                "METADATA",
                assertThrows(BytecodeLoadException.class, () -> load(directory, partBoundary))
                        .category());
        assertEquals(
                "INPUT",
                assertThrows(BytecodeLoadException.class, () -> load(directory, "p." + partBoundary))
                        .category());
    }

    /** A directory root and secure directory provider are required independently of class availability.
     * @param directory isolated input workspace
     * @throws Exception for file or filesystem failures */
    @Test
    void rejectsNonDirectoryAndInsecureProviderRoots(@TempDir Path directory) throws Exception {
        Path file = Files.writeString(directory.resolve("ordinary-file"), "");
        var failure = assertThrows(BytecodeLoadException.class, () -> load(file, "Fixture"));
        assertEquals("INPUT", failure.category());
        assertTrue(failure.getMessage().contains("directory"), failure.getMessage());
        assertNull(failure.location());
        try (var archive = FileSystems.newFileSystem(directory.resolve("inputs.zip"), Map.of("create", "true"))) {
            var provider = assertThrows(BytecodeLoadException.class, () -> load(archive.getPath("/"), "Fixture"));
            assertEquals("UNSUPPORTED", provider.category());
            assertTrue(provider.getMessage().contains("secure directory access"), provider.getMessage());
            assertNull(provider.location());
        }
    }

    /** Unlisted platform names fail as unsupported metadata before application-file lookup.
     * @param directory empty classpath */
    @Test
    void rejectsUnknownPlatformMetadataBeforeFileLookup(@TempDir Path directory) {
        for (String prefix : List.of("java", "jdk", "sun")) {
            var failure = assertThrows(BytecodeLoadException.class, () -> load(directory, prefix + ".Unlisted"));
            assertEquals("UNSUPPORTED", failure.category());
            assertTrue(failure.getMessage().contains(prefix + "/Unlisted"), failure.getMessage());
            assertNull(failure.location());
        }
    }

    /** Referenced names must satisfy the same identifier policy as the selected fixture name.
     * @param directory isolated compiler workspace
     * @throws Exception for fixture generation failures */
    @Test
    void validatesReferencedBinaryNamesBeforeFileLookup(@TempDir Path directory) throws Exception {
        Path classes = BytecodeFixtures.compile(
                directory,
                26,
                "@Model public class Fixture { public Fixture() {} @Actor(id=0) public void actor() {} }");
        var parser = ClassFile.of();
        Path file = classes.resolve("Fixture.class");
        Files.write(
                file,
                parser.transformClass(
                        parser.parse(Files.readAllBytes(file)),
                        ClassTransform.endHandler(
                                builder -> builder.withField("support", ClassDesc.of("bad-name"), 0))));
        var failure = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
        assertEquals("INPUT", failure.category());
        assertTrue(failure.getMessage().contains("Invalid binary name"), failure.getMessage());
    }

    /** Both bytes of the class major version participate in unsupported-version classification.
     * @param directory isolated compiler workspace
     * @throws Exception for fixture generation failures */
    @Test
    void rejectsUnsupportedHighMajorBytes(@TempDir Path directory) throws Exception {
        Path classes = BytecodeFixtures.compile(
                directory,
                17,
                "@Model public class Fixture { public Fixture() {} @Actor(id=0) public void actor() {} }");
        Path file = classes.resolve("Fixture.class");
        byte[] original = Files.readAllBytes(file);
        assertDoesNotThrow(() -> load(classes, "Fixture"));
        for (int high : new int[] {1, 255}) {
            byte[] input = original.clone();
            input[6] = (byte) high;
            Files.write(file, input);
            var failure = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
            assertEquals("UNSUPPORTED", failure.category());
            assertNull(failure.location());
        }
    }
}
