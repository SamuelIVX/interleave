/** Compiler-template ownership, input separation and fallback; mutation outcomes are never cached. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

/** Each check owns its compiler and cache; no global reset or test ordering is required. */
class BytecodeFixtureCacheTest {
    /** Compiler/materialization workspace. */
    @TempDir
    Path directory;
    /** Independently owned compiler and fixed classpath for this check. */
    private BytecodeFixtureCompiler compiler;
    /** Starts each check with its own bounded owner. */
    @BeforeEach
    void coldCache() {
        compiler = new BytecodeFixtureCompiler(BytecodeFixtures.classpath(Model.class));
    }

    /** Fresh files match a separate compilation and cannot mutate private cached bytes.
     * @throws Exception for fixture/oracle failures */
    @Test
    void snapshotsOwnBytesAndPreserveFreshCompilation() throws Exception {
        String source =
                "public class Fixture {static class Inner {int value=7;}public int value(){return new Inner().value;}}";
        var first = compiler.compile(directory.resolve("first"), 17, source, true);
        var expected = files(first);
        assertTrue(expected.containsKey("Fixture$Inner.class"));
        var second = compiler.compile(directory.resolve("second"), 17, source, true);
        assertEquals(expected, files(second));
        assertNotEquals(first, second);
        Files.write(second.resolve("Fixture$Inner.class"), new byte[] {0});
        var third = compiler.compile(directory.resolve("third"), 17, source, true);
        assertEquals(expected, files(third));
        assertEquals(expected, files(first));
        assertTrue(Files.readString(directory.resolve("third/sources/Fixture.java"))
                .endsWith(source));
        var stats = compiler.stats();
        assertEquals(1, stats.compilerCalls());
        assertEquals(2, stats.hits());
        assertEquals(1, stats.entries());
        assertTrue(stats.payloadBytes() > 0 && stats.payloadBytes() <= 16_777_216L);
        var independent = new BytecodeFixtureCompiler(BytecodeFixtures.classpath(Model.class));
        var fresh = independent.compile(directory.resolve("fresh"), 17, source, true);
        assertEquals(expected, files(fresh));
        var facade = BytecodeFixtures.compile(directory.resolve("facade"), 17, source);
        assertEquals(expected, files(facade));
        assertEquals(1, independent.stats().compilerCalls());
        assertEquals(0, independent.stats().hits());
        assertEquals("7", BytecodeFixtures.oracle(directory, fresh, "System.out.print(new Fixture().value());"));
    }

    /** Source, release and debug flags each retain their compiler semantics.
     * @throws Exception for fixture failures */
    @Test
    void compilerInputsRemainDistinct() throws Exception {
        String source = "public class Fixture {public int value(){return 7;}}";
        for (var item : Map.of(17, 61, 21, 65, 26, 70).entrySet()) {
            var classes = compiler.compile(directory.resolve("release" + item.getKey()), item.getKey(), source, true);
            var bytes = Files.readAllBytes(classes.resolve("Fixture.class"));
            assertEquals(item.getValue().intValue(), (bytes[6] & 255) * 256 + (bytes[7] & 255));
            assertTrue(new String(bytes, StandardCharsets.ISO_8859_1).contains("LineNumberTable"));
        }
        var noDebug = compiler.compile(directory.resolve("no-debug"), 17, source, false);
        assertFalse(new String(Files.readAllBytes(noDebug.resolve("Fixture.class")), StandardCharsets.ISO_8859_1)
                .contains("LineNumberTable"));
        var other = compiler.compile(directory.resolve("other"), 17, source.replace("return 7", "return 8"), true);
        assertEquals("8", BytecodeFixtures.oracle(directory, other, "System.out.print(new Fixture().value());"));
        assertEquals(5, compiler.stats().compilerCalls());
        assertEquals(0, compiler.stats().hits());
    }

    /** Owners bound to different immutable classpaths cannot share an inlined dependency value.
     * @throws Exception for compiler/oracle failures */
    @Test
    void classpathsBelongToTheirCompilerOwner() throws Exception {
        String source = "public class Fixture {public int value(){return Dep.VALUE;}}";
        for (var item : Map.of(3, "3", 4, "4").entrySet()) {
            var dependency = compiler.compile(
                    directory.resolve("dep" + item.getKey()),
                    17,
                    "class Dep {static final int VALUE=" + item.getKey() + ";}",
                    true);
            var owner = new BytecodeFixtureCompiler(
                    dependency + java.io.File.pathSeparator + BytecodeFixtures.classpath(Model.class));
            var output = owner.compile(directory.resolve("user" + item.getKey()), 17, source, true);
            assertEquals(
                    item.getValue(),
                    BytecodeFixtures.oracle(directory, output, "System.out.print(new Fixture().value());"));
            assertEquals(1, owner.stats().compilerCalls());
            assertEquals(0, owner.stats().hits());
        }
    }

    /** Populated outputs compile normally and cannot contaminate future templates.
     * @throws Exception for fixture failures */
    @Test
    void populatedOutputBypassesTemplates() throws Exception {
        String source = "public class Fixture {}";
        var clean = compiler.compile(directory.resolve("clean"), 21, source, true);
        var output = directory.resolve("populated/classes");
        Files.createDirectories(output);
        Files.writeString(output.resolve("caller.txt"), "owned by caller");
        compiler.compile(directory.resolve("populated"), 21, source, true);
        assertEquals("owned by caller", Files.readString(output.resolve("caller.txt")));
        var next = compiler.compile(directory.resolve("next"), 21, source, true);
        assertEquals(files(clean), files(next));
        assertFalse(Files.exists(next.resolve("caller.txt")));
        assertEquals(2, compiler.stats().compilerCalls());
        assertEquals(1, compiler.stats().hits());
    }

    /** A warm template cannot turn a non-native javac source path into a successful compile.
     * @throws Exception for filesystem failures */
    @Test
    void nonNativePathsKeepCompilerFailure() throws Exception {
        String source = "public class Fixture {}";
        compiler.compile(directory.resolve("native"), 17, source, true);
        try (var archive = FileSystems.newFileSystem(
                java.net.URI.create("jar:" + directory.resolve("virtual.zip").toUri()), Map.of("create", "true"))) {
            // The virtual path string names a missing source in our owned native workspace.
            var virtual = archive.getPath(directory.resolve("virtual").toString());
            assertFalse(Files.exists(directory.resolve("virtual/sources/Fixture.java")));
            assertThrows(AssertionError.class, () -> compiler.compile(virtual, 17, source, true));
            assertEquals(2, compiler.stats().compilerCalls());
            assertEquals(0, compiler.stats().hits());
        }
    }

    /** Failed compiler attempts never become successful empty-output cache entries.
     * @throws Exception for file failures */
    @Test
    void failuresAreNotCached() throws Exception {
        for (int n = 0; n < 2; n++) {
            var path = directory.resolve("invalid" + n);
            assertThrows(AssertionError.class, () -> compiler.compile(path, 17, "public class Fixture {", true));
        }
        assertEquals(2, compiler.stats().compilerCalls());
        assertEquals(0, compiler.stats().entries());
    }

    /** Byte limits decline retention while preserving valid compiler output.
     * @throws Exception for compiler/file failures */
    @Test
    void oversizedOutputCompilesWithoutRetention() throws Exception {
        for (long bytes : new long[] {0, 128}) {
            var bounded = new BytecodeFixtureCompiler(BytecodeFixtures.classpath(Model.class), 8, bytes);
            for (int n = 0; n < 2; n++) {
                var output = bounded.compile(
                        directory.resolve("limit" + bytes + "-" + n), 17, "public class Fixture {}", true);
                assertTrue(Files.size(output.resolve("Fixture.class")) > 128);
            }
            var stats = bounded.stats();
            assertEquals(2, stats.compilerCalls());
            assertEquals(0, stats.hits());
            assertEquals(0, stats.entries());
            assertEquals(0, stats.payloadBytes());
        }
    }

    /** Entry bounds retain existing hits while declining additional templates.
     * @throws Exception for compiler/file failures */
    @Test
    void fullEntryCacheContinuesCompiling() throws Exception {
        var bounded = new BytecodeFixtureCompiler(BytecodeFixtures.classpath(Model.class), 2, 1_048_576);
        for (int n = 0; n < 4; n++)
            bounded.compile(
                    directory.resolve("entry" + n),
                    17,
                    "public class Fixture {public int value(){return " + Math.min(n, 2) + ";}}",
                    true);
        bounded.compile(directory.resolve("hit"), 17, "public class Fixture {public int value(){return 0;}}", true);
        assertEquals(4, bounded.stats().compilerCalls());
        assertEquals(1, bounded.stats().hits());
        assertEquals(2, bounded.stats().entries());
        assertTrue(bounded.stats().payloadBytes() <= 1_048_576);
    }

    /** Invalid internal bounds reject before compiler work. */
    @Test
    void negativeBoundsReject() {
        assertThrows(IllegalArgumentException.class, () -> new BytecodeFixtureCompiler("", -1, 8));
        assertThrows(IllegalArgumentException.class, () -> new BytecodeFixtureCompiler("", 1, -1));
        assertThrows(NullPointerException.class, () -> new BytecodeFixtureCompiler(null));
    }

    /** Concurrent callers share compiler work but own separate writable outputs.
     * @throws Exception for worker/compiler failures */
    @Test
    void concurrentCallersOwnTheirOutputs() throws Exception {
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(
                    () -> compiler.compile(directory.resolve("one"), 26, "public class Fixture {}", true));
            var second = workers.submit(
                    () -> compiler.compile(directory.resolve("two"), 26, "public class Fixture {}", true));
            var a = first.get(30, TimeUnit.SECONDS);
            var b = second.get(30, TimeUnit.SECONDS);
            assertNotEquals(a, b);
            assertEquals(files(a), files(b));
            assertEquals(1, compiler.stats().compilerCalls());
            assertEquals(1, compiler.stats().hits());
        }
    }

    /** Encodes complete file bytes for lossless directory comparisons.
     * @param root compiler output
     * @return relative paths and Base64 bytes
     * @throws IOException for file failures */
    private static Map<String, String> files(Path root) throws IOException {
        var result = new TreeMap<String, String>();
        try (var paths = Files.walk(root)) {
            for (var path : paths.filter(Files::isRegularFile).toList())
                result.put(
                        root.relativize(path).toString(), Base64.getEncoder().encodeToString(Files.readAllBytes(path)));
        }
        return result;
    }
}
