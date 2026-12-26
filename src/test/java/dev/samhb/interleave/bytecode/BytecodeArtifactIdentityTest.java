/** Frozen external manifest vectors and public metadata/evidence identity contracts. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.format.BytecodeProgramLoader.load;
import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.InterleaveRunner;
import java.lang.classfile.*;
import java.lang.constant.ConstantDescs;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeArtifactIdentityTest {
    /** Frozen --release17 -g:none input; documented source and external oracle are in ledger113. */
    private static final String PLAIN_FIXTURE =
            "yv66vgAAAD0AEgoAAgADBwAEDAAFAAYBABBqYXZhL2xhbmcvT2JqZWN0AQAGPGluaXQ+AQADKClWBwAIAQAHRml4dHVyZQEABGRh"
                    + "dGEBAAxMRGVwZW5kZW5jeTsBAARDb2RlAQAFYWN0b3IBABtSdW50aW1lSW52aXNpYmxlQW5ub3RhdGlvbnMBACVMZGV2L3NhbWhi"
                    + "L2ludGVybGVhdmUvYnl0ZWNvZGUvQWN0b3I7AQACaWQDAAAAAAEAJUxkZXYvc2FtaGIvaW50ZXJsZWF2ZS9ieXRlY29kZS9Nb2Rl"
                    + "bDsAIQAHAAIAAAABAAAACQAKAAAAAgABAAUABgABAAsAAAARAAEAAQAAAAUqtwABsQAAAAAAAQAMAAYAAgALAAAADQAAAAEAAAAB"
                    + "sQAAAAAADQAAAAsAAQAOAAEAD0kAEAABAA0AAAAGAAEAEQAA";

    /** Frozen --release17 -g:none input; documented source and external oracle are in ledger113. */
    private static final String DEPENDENCY =
            "yv66vgAAAD0ADAoAAgADBwAEDAAFAAYBABBqYXZhL2xhbmcvT2JqZWN0AQAGPGluaXQ+AQADKClWBwAIAQAKRGVwZW5kZW5jeQEA"
                    + "Bm51bWJlcgEAAUkBAARDb2RlACAABwACAAAAAQAAAAkACgAAAAEAAAAFAAYAAQALAAAAEQABAAEAAAAFKrcAAbEAAAAAAAA=";

    /** Frozen --release17 -g:none input; documented source and external oracle are in ledger113. */
    private static final String ATOMIC_FIXTURE =
            "yv66vgAAAD0AGgoAAgADBwAEDAAFAAYBABBqYXZhL2xhbmcvT2JqZWN0AQAGPGluaXQ+AQADKClWCQAIAAkHAAoMAAsADAEAB0Zp"
                    + "eHR1cmUBAARjZWxsAQArTGphdmEvdXRpbC9jb25jdXJyZW50L2F0b21pYy9BdG9taWNJbnRlZ2VyOwoADgAPBwAQDAARABIBAClq"
                    + "YXZhL3V0aWwvY29uY3VycmVudC9hdG9taWMvQXRvbWljSW50ZWdlcgEAA2dldAEAAygpSQEABENvZGUBAAVhY3RvcgEAG1J1bnRp"
                    + "bWVJbnZpc2libGVBbm5vdGF0aW9ucwEAJUxkZXYvc2FtaGIvaW50ZXJsZWF2ZS9ieXRlY29kZS9BY3RvcjsBAAJpZAMAAAAAAQAl"
                    + "TGRldi9zYW1oYi9pbnRlcmxlYXZlL2J5dGVjb2RlL01vZGVsOwAhAAgAAgAAAAEAAAALAAwAAAACAAEABQAGAAEAEwAAABEAAQAB"
                    + "AAAABSq3AAGxAAAAAAABABQABgACABMAAAAVAAEAAQAAAAkqtAAHtgANV7EAAAAAABUAAAALAAEAFgABABdJABgAAQAVAAAABgAB"
                    + "ABkAAA==";

    /** SHA-256 derived outside Java and cross-checked against an independent manifest encoding. */
    private static final String PLAIN_DIGEST = "659ec84d56f7ce3cc2cdf399ca99af175ed8c1d6742be7724e1f41a951f2b8be";

    /** SHA-256 derived outside Java and cross-checked against an independent manifest encoding. */
    private static final String ATOMIC_DIGEST = "8a39a986972d4728c02d84998ed8e7605b665bbac55af659ca7bbf6810311181";

    /** The exact two-class manifest matches an externally encoded and hashed protocol vector.
     * @param directory isolated classpath
     * @throws Exception for fixture failures */
    @Test
    void frozenManifestMatchesTheProtocolVector(@TempDir Path directory) throws Exception {
        var program = accepted(plain(directory));
        assertEquals("BYTECODE-SC-5", program.profileVersion());
        assertEquals(PLAIN_DIGEST, program.artifactDigest());
    }

    /** Atomic admission authenticates the additive profile in the exact artifact digest.
     * @param directory isolated classpath
     * @throws Exception for fixture failures */
    @Test
    void atomicManifestMatchesItsProfileVector(@TempDir Path directory) throws Exception {
        Files.write(directory.resolve("Fixture.class"), Base64.getDecoder().decode(ATOMIC_FIXTURE));
        var program = accepted(directory);
        assertEquals("BYTECODE-SC-6", program.profileVersion());
        assertEquals(ATOMIC_DIGEST, program.artifactDigest());
    }

    /** Metadata-only dependency changes invalidate later identities without mutating an earlier program.
     * @param directory isolated classpath
     * @throws Exception for fixture failures */
    @Test
    void metadataByteChangesPreservePreviouslyFrozenIdentity(@TempDir Path directory) throws Exception {
        plain(directory);
        var original = accepted(directory);
        var api = ClassFile.of();
        var file = directory.resolve("Dependency.class");
        Files.write(
                file,
                api.transformClass(
                        api.parse(Files.readAllBytes(file)),
                        ClassTransform.endHandler(out -> out.withField("extra", ConstantDescs.CD_int, 0))));
        var changed = accepted(directory);
        assertNotEquals(PLAIN_DIGEST, changed.artifactDigest());
        assertEquals(PLAIN_DIGEST, original.artifactDigest());
        assertEquals(changed.artifactDigest(), accepted(directory).artifactDigest());
    }

    /** Paths, entry creation order and unreachable files do not alter the sorted admitted manifest.
     * @param directory isolated classpaths
     * @throws Exception for fixture failures */
    @Test
    void identityIgnoresPathsCreationOrderAndUnreachableFiles(@TempDir Path directory) throws Exception {
        var first = plain(Files.createDirectory(directory.resolve("first")));
        var second = Files.createDirectory(directory.resolve("second"));
        Files.write(second.resolve("Fixture.class"), Base64.getDecoder().decode(PLAIN_FIXTURE));
        Files.write(second.resolve("Dependency.class"), Base64.getDecoder().decode(DEPENDENCY));
        Files.write(second.resolve("Unreachable.class"), new byte[] {0});
        assertEquals(PLAIN_DIGEST, accepted(first).artifactDigest());
        assertEquals(PLAIN_DIGEST, accepted(second).artifactDigest());
    }

    /** A separate nest host is required metadata, participates in identity and stays frozen per load.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void metadataOnlyNestHostsJoinTheFrozenManifest(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory,
                26,
                "class Dependency{}class Host{Dependency required;static class Member{}}@Model public class Fixture{Host.Member item;public Fixture(){}@Actor(id=0)public void actor(){}}");
        var original = accepted(classes);
        String before = original.artifactDigest();
        var api = ClassFile.of();
        var host = classes.resolve("Host.class");
        Files.write(
                host,
                api.transformClass(
                        api.parse(Files.readAllBytes(host)),
                        ClassTransform.endHandler(out -> out.withField("extra", ConstantDescs.CD_int, 0))));
        assertNotEquals(before, accepted(classes).artifactDigest());
        assertEquals(before, original.artifactDigest());
        Files.delete(host);
        var failure = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
        assertEquals("METADATA", failure.category());
        assertTrue(failure.getMessage().contains("Missing application class Host"), failure.getMessage());
        assertNull(failure.location());
        assertEquals(before, original.artifactDigest());
    }

    /** The eight-byte version header reaches metadata preflight; shorter inputs fail the header check.
     * @param directory isolated classpath
     * @throws Exception for fixture failures */
    @Test
    void headerBoundaryRetainsTheCorrectDiagnostic(@TempDir Path directory) throws Exception {
        byte[] header = {(byte) 0xca, (byte) 0xfe, (byte) 0xba, (byte) 0xbe, 0, 0, 0, 61};
        for (int length : new int[] {7, 8, 9}) {
            Files.write(directory.resolve("Fixture.class"), Arrays.copyOf(header, length));
            var failure = assertThrows(BytecodeLoadException.class, () -> load(directory, "Fixture"));
            assertEquals("MALFORMED", failure.category());
            assertTrue(
                    failure.getMessage()
                            .contains(length == 7 ? "Invalid/truncated class header" : "Truncated class metadata"),
                    failure.getMessage());
            assertNull(failure.location());
        }
    }

    /** Numeric pool decoding succeeds for admitted straight-line initializers and still rejects calls cleanly.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void numericInitializersRetainTheirUnsupportedDiagnostic(@TempDir Path directory) throws Exception {
        for (String declaration : List.of("double value=9.25;", "long value=123456789L;")) {
            boolean isDouble = declaration.startsWith("double");
            var classes = BytecodeFixtures.compile(
                    directory.resolve(isDouble ? "double" : "long"),
                    26,
                    "@Model public class Fixture{static " + declaration
                            + "public Fixture(){}@Actor(id=0)public void actor(){}}");
            var program = load(classes, "Fixture");
            assertEquals("BYTECODE-SC-7", program.profileVersion());
            var fieldId = new BytecodeProgram.FieldId("Fixture", "value", isDouble ? "D" : "J");
            var decoded = program.initialState().statics.get(fieldId);
            if (isDouble) {
                var bits = assertInstanceOf(BytecodeState.DoubleBits.class, decoded);
                assertEquals(9.25, Double.longBitsToDouble(bits.bits()));
            } else {
                var val = assertInstanceOf(BytecodeState.LongValue.class, decoded);
                assertEquals(123456789L, val.value());
            }
        }
        var rejected = BytecodeFixtures.compile(
                directory.resolve("rejected"),
                26,
                "@Model public class Fixture{static double value=Math.sqrt(9.25);"
                        + "public Fixture(){}@Actor(id=0)public void actor(){}}");
        var failure = assertThrows(BytecodeLoadException.class, () -> load(rejected, "Fixture"));
        assertEquals("UNSUPPORTED", failure.category());
        assertTrue(failure.getMessage().contains("Executable application <clinit>"), failure.getMessage());
        assertEquals("Fixture", failure.location().owner());
        assertEquals("<clinit>", failure.location().name());
        assertEquals("()V", failure.location().descriptor());
        assertEquals(3, failure.location().bci());
    }

    /** Public evidence and the first failed check use canonical names, independently of declaration order.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void publicCheckIdentityUsesCanonicalNameOrder(@TempDir Path directory) throws Exception {
        for (String timing : List.of("ALWAYS", "FINAL")) {
            String annotation = "@Check(when=Check.When." + timing + ")";
            var classes = BytecodeFixtures.compile(
                    directory.resolve(timing),
                    26,
                    "@Model public class Fixture{public Fixture(){}@Actor(id=0)public void actor(){}"
                            + annotation + "public boolean zulu(){return false;}" + annotation
                            + "public boolean alpha(){return false;}"
                            + annotation + "public boolean middle(){return false;}}");
            var result = InterleaveRunner.builder().build().runBytecode(accepted(classes));
            assertTrue(result.hasViolation());
            assertFalse(result.hasIncomplete());
            assertEquals(
                    List.of("alpha", "middle", "zulu"),
                    result.bytecodeIdentity().checks().stream()
                            .map(check -> check.method().name())
                            .toList());
            var failure = result.failingTraces()
                    .getFirst()
                    .bytecodeEvidence()
                    .terminal()
                    .check();
            assertEquals("alpha", failure.check().name());
            assertEquals("()Z", failure.check().descriptor());
            assertEquals(new BytecodeLocation("Fixture", "alpha", "()Z", 1), failure.location());
        }
    }

    /** Requires successful public admission, reporting unexpected load errors as assertion failures.
     * @param directory immutable Fixture classpath
     * @return the admitted program */
    private static BytecodeProgram accepted(Path directory) {
        return assertDoesNotThrow(() -> load(directory, "Fixture"));
    }

    /** Materializes frozen Java17 fixture/dependency bytes without invoking a compiler.
     * @param directory existing writable classpath
     * @return the same classpath
     * @throws Exception for filesystem failures */
    private static Path plain(Path directory) throws Exception {
        Files.write(directory.resolve("Dependency.class"), Base64.getDecoder().decode(DEPENDENCY));
        Files.write(directory.resolve("Fixture.class"), Base64.getDecoder().decode(PLAIN_FIXTURE));
        return directory;
    }
}
