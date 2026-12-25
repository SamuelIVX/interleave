/** Real javac template ownership and independent-oracle execution contracts. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeOracleCacheTest {
    /** Uses the real immutable annotation root.
     * @return isolated owner */
    private static BytecodeOracleCompiler compiler() {
        return new BytecodeOracleCompiler(BytecodeFixtures.classpath(Model.class));
    }
    /** Repeated immutable inputs compile once but materialize fresh files.
     * @param directory owned workspaces
     * @throws Exception for compiler/file failures */
    @Test
    void identicalInputsReuseOwnedOutput(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory.resolve("target"), 17, "public class Fixture {public static final int VALUE=7;}");
        var compiler = new BytecodeOracleCompiler(BytecodeFixtures.classpath(Model.class));
        var first = compiler.compile(directory.resolve("first"), classes, "System.out.print(Fixture.VALUE);");
        var second = compiler.compile(directory.resolve("second"), classes, "System.out.print(Fixture.VALUE);");
        assertArrayEquals(
                Files.readAllBytes(first.resolve("Oracle.class")), Files.readAllBytes(second.resolve("Oracle.class")));
        assertNotEquals(first, second);
        assertEquals(1, compiler.stats().compilerCalls());
        assertEquals(1, compiler.stats().hits());
    }

    /** Equal content hashes never replace byte equality, and keys own their arrays. */
    @Test
    void collidingKeysRemainDistinct() {
        byte[] first = {0, 31}, second = {1, 0};
        var a = new BytecodeOracleCompiler.Key(
                "source", List.of(new BytecodeOracleCompiler.Entry("Fixture.class", first)));
        var b = new BytecodeOracleCompiler.Key(
                "source", List.of(new BytecodeOracleCompiler.Entry("Fixture.class", second)));
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, b);
        var table = new HashMap<BytecodeOracleCompiler.Key, String>();
        table.put(a, "first");
        table.put(b, "second");
        first[0] = 99;
        a.targets().getFirst().bytes()[0] = 88;
        assertEquals(
                "first",
                table.get(new BytecodeOracleCompiler.Key(
                        "source", List.of(new BytecodeOracleCompiler.Entry("Fixture.class", new byte[] {0, 31})))));
        assertEquals("second", table.get(b));
        assertEquals(2, table.size());
    }

    /** Post-compile transformation changes inlined constants despite identical path and timestamp.
     * @param directory owned workspace
     * @throws Exception for compiler/transform/oracle failures */
    @Test
    void transformedBytesInvalidateConstantTemplates(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory.resolve("target"), 17, "public class Fixture {public static final int VALUE=7;}");
        var compiler = compiler();
        String statement = "System.out.print(Fixture.VALUE);";
        assertEquals("7", BytecodeFixtures.oracle(compiler, directory.resolve("one"), classes, statement));
        var file = classes.resolve("Fixture.class");
        FileTime timestamp = Files.getLastModifiedTime(file);
        var parser = java.lang.classfile.ClassFile.of();
        Files.write(
                file,
                parser.transformClass(
                        parser.parse(Files.readAllBytes(file)),
                        java.lang.classfile.ClassTransform.transformingFields((out, item) -> {
                            if (item instanceof java.lang.classfile.attribute.ConstantValueAttribute)
                                out.with(java.lang.classfile.attribute.ConstantValueAttribute.of(8));
                            else out.with(item);
                        })));
        Files.setLastModifiedTime(file, timestamp);
        assertEquals("8", BytecodeFixtures.oracle(compiler, directory.resolve("two"), classes, statement));
        assertEquals(2, compiler.stats().compilerCalls());
        assertEquals(0, compiler.stats().hits());
        var missing = BytecodeFixtures.compile(directory.resolve("missing"), 17, "public class Fixture {}");
        Files.copy(missing.resolve("Fixture.class"), file, StandardCopyOption.REPLACE_EXISTING);
        assertThrows(AssertionError.class, () -> compiler.compile(directory.resolve("bad"), classes, statement));
        assertEquals(2, compiler.stats().entries());
    }

    /** Hits still execute, and static state is fresh in each independent JVM.
     * @param directory marker/target/workspaces
     * @throws Exception for compiler or process failures */
    @Test
    void hitsNeverReuseExecutionOrAnswers(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory.resolve("target"), 17, "public class Fixture {public static int counter;}");
        var compiler = compiler();
        var marker = directory.resolve("marker");
        String path = marker.toString().replace("\\", "\\\\").replace("\"", "\\\"");
        String body = "try {var p=java.nio.file.Path.of(\"" + path
                + "\");java.nio.file.Files.writeString(p,\"x\",java.nio.file.StandardOpenOption.CREATE,java.nio.file.StandardOpenOption.APPEND);System.out.print(java.nio.file.Files.size(p)+\":\"+(++Fixture.counter));}catch(Exception e){throw new RuntimeException(e);}";
        assertEquals("1:1", BytecodeFixtures.oracle(compiler, directory.resolve("one"), classes, body));
        assertEquals("2:1", BytecodeFixtures.oracle(compiler, directory.resolve("two"), classes, body));
        assertEquals(1, compiler.stats().compilerCalls());
        assertEquals(1, compiler.stats().hits());
    }

    /** Every emitted file is retained, including auxiliary classes outside the Oracle prefix.
     * @param directory owned workspaces
     * @throws Exception for compiler/process/file failures */
    @Test
    void allOutputsArePrivateAndSourceParticipatesInIdentity(@TempDir Path directory) throws Exception {
        var a = BytecodeFixtures.compile(directory.resolve("a"), 21, "public class Fixture {}");
        var b = BytecodeFixtures.compile(directory.resolve("b"), 21, "public class Fixture {}");
        String body = "System.out.print(new Extra().value()); } } class Extra {int value(){class Local {}return 9;";
        var compiler = compiler();
        var first = compiler.compile(directory.resolve("one"), a, body);
        var second = compiler.compile(directory.resolve("two"), b, body);
        assertEquals(files(first), files(second));
        assertTrue(Files.exists(second.resolve("Extra.class")));
        assertTrue(Files.exists(second.resolve("Extra$1Local.class")));
        Files.write(first.resolve("Extra.class"), new byte[] {0});
        assertEquals("9", BytecodeFixtures.oracle(compiler, directory.resolve("three"), b, body));
        assertTrue(Files.readString(directory.resolve("three/Oracle.java")).contains(body));
        assertEquals("10", BytecodeFixtures.oracle(compiler, directory.resolve("four"), b, "System.out.print(10);"));
        assertEquals(2, compiler.stats().compilerCalls());
        assertEquals(2, compiler.stats().hits());
    }

    /** Warning and failed compiles never become silent hits.
     * @param directory source/output paths
     * @throws Exception for file/compiler failures */
    @Test
    void diagnosticsAndFailuresAreNotRetained(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("target"), 17, "public class Fixture {}");
        var compiler = compiler();
        for (int n = 0; n < 2; n++) {
            compiler.compile(
                    directory.resolve("warning" + n),
                    classes,
                    "java.util.List<String> values=new java.util.ArrayList();System.out.print(values.size());");
            int copy = n;
            assertThrows(
                    AssertionError.class,
                    () -> compiler.compile(directory.resolve("error" + copy), classes, "invalid syntax!"));
        }
        assertEquals(4, compiler.stats().compilerCalls());
        assertEquals(0, compiler.stats().entries());
        assertEquals(2L, compiler.stats().reasons().get("DIAGNOSTICS"));
    }

    /** Optional caching declines unsupported inputs and populated output without changing javac.
     * @param directory owned workspace
     * @throws Exception for filesystem/compiler failures */
    @Test
    void unsuitableInputsAndOutputsCompileNormally(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("target"), 17, "public class Fixture {}");
        var compiler = compiler();
        String body = "System.out.print(1);";
        compiler.compile(directory.resolve("warm"), classes, body);
        var output = directory.resolve("populated/oracle");
        Files.createDirectories(output);
        Files.writeString(output.resolve("owned.txt"), "keep");
        compiler.compile(directory.resolve("populated"), classes, body);
        assertEquals("keep", Files.readString(output.resolve("owned.txt")));
        Files.writeString(classes.resolve("unexpected.txt"), "owned");
        compiler.compile(directory.resolve("resource"), classes, body);
        Files.delete(classes.resolve("unexpected.txt"));
        var link = directory.resolve("linked/oracle");
        Files.createDirectories(link.getParent());
        Files.createSymbolicLink(link, output);
        compiler.compile(directory.resolve("linked"), classes, body);
        assertEquals(4, compiler.stats().compilerCalls());
        assertEquals(0, compiler.stats().hits());
        try (var zip = FileSystems.newFileSystem(
                java.net.URI.create("jar:" + directory.resolve("virtual.zip").toUri()), Map.of("create", "true"))) {
            assertThrows(
                    AssertionError.class,
                    () -> compiler.compile(
                            zip.getPath(directory.resolve("virtual").toString()), classes, body));
        }
        assertEquals(5, compiler.stats().compilerCalls());
    }

    /** Traversal accounts for directories; byte and entry bounds preserve real compilation.
     * @param directory owned workspace
     * @throws Exception for file/compiler failures */
    @Test
    void boundsPreserveCompilationAndExistingHits(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("target"), 17, "public class Fixture {}");
        String cp = BytecodeFixtures.classpath(Model.class);
        for (long bytes : new long[] {0, 128}) {
            var bounded = new BytecodeOracleCompiler(cp, 8, bytes, 256);
            for (int n = 0; n < 2; n++)
                bounded.compile(directory.resolve("bytes" + bytes + n), classes, "System.out.print(7);");
            assertEquals(2, bounded.stats().compilerCalls());
            assertEquals(0, bounded.stats().payloadBytes());
        }
        var entries = new BytecodeOracleCompiler(cp, 1, 65536, 256);
        entries.compile(directory.resolve("e0"), classes, "System.out.print(0);");
        entries.compile(directory.resolve("e1"), classes, "System.out.print(1);");
        entries.compile(directory.resolve("e2"), classes, "System.out.print(0);");
        assertEquals(2, entries.stats().compilerCalls());
        assertEquals(1, entries.stats().hits());
        assertEquals(1, entries.stats().entries());
        var traversal = new BytecodeOracleCompiler(cp, 8, 65536, 3);
        Files.createDirectories(classes.resolve("a/b/c"));
        traversal.compile(directory.resolve("dirs"), classes, "System.out.print(7);");
        assertEquals(0, traversal.stats().entries());
        var outputBound = new BytecodeOracleCompiler(cp, 8, 65536, 2);
        outputBound.compile(
                directory.resolve("out"),
                BytecodeFixtures.compile(directory.resolve("clean"), 17, "public class Fixture {}"),
                "class Local {}System.out.print(7);");
        assertEquals(0, outputBound.stats().entries());
        assertTrue(entries.stats().payloadBytes() <= 65536);
    }

    /** Processor-discoverable roots keep real compilation, including empty-provider service files.
     * @param directory owned roots
     * @throws Exception for file/compiler failures */
    @Test
    void processorRootsDeclineReuse(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("target"), 17, "public class Fixture {}");
        var root = directory.resolve("dependencies");
        var service = root.resolve("META-INF/services/javax.annotation.processing.Processor");
        Files.createDirectories(service.getParent());
        Files.writeString(service, "");
        var compiler = new BytecodeOracleCompiler(root.toString());
        for (int n = 0; n < 2; n++) compiler.compile(directory.resolve("call" + n), classes, "System.out.print(1);");
        assertEquals(2, compiler.stats().compilerCalls());
        assertEquals(0, compiler.stats().hits());
        assertEquals(2L, compiler.stats().reasons().get("CLASSPATH"));
    }

    /** Different immutable root contents belong to separate owners even with identical wrapper source.
     * @param directory owned dependency/target roots
     * @throws Exception for compiler/process failures */
    @Test
    void immutableRootContentsBelongToTheirOwner(@TempDir Path directory) throws Exception {
        var target = Files.createDirectories(directory.resolve("target"));
        for (int n = 1; n <= 2; n++) {
            var roots = BytecodeFixtures.compile(
                    directory.resolve("dependency" + n),
                    17,
                    "class Dependency {public static int value(){return " + n + ";}}public class Fixture {}");
            var compiler = new BytecodeOracleCompiler(roots.toString());
            assertEquals(
                    Integer.toString(n),
                    BytecodeFixtures.oracle(
                            compiler, directory.resolve("call" + n), target, "System.out.print(Dependency.value());"));
            assertEquals(1, compiler.stats().compilerCalls());
        }
    }

    /** Source-bearing roots retain javac's timestamp-based class/source selection, even for equal bytes.
     * @param directory owned roots and oracle workspaces
     * @throws Exception for compiler, timestamp, archive or process failures */
    @Test
    void sourceBearingRootsPreserveTimestampSelection(@TempDir Path directory) throws Exception {
        long epoch = 1577836800000L;
        String source = "public class Dependency {public static final int VALUE=2;}";
        for (boolean archive : new boolean[] {false, true}) {
            var work = directory.resolve(archive ? "jar" : "directory");
            var classes = BytecodeFixtures.compile(
                    work.resolve("target"),
                    17,
                    "class Dependency {public static final int VALUE=1;}public class Fixture {}");
            var target = classes.resolve("Dependency.class");
            byte[] original = Files.readAllBytes(target);
            Path root;
            if (archive) {
                root = work.resolve("source.jar");
                try (var out = new java.util.jar.JarOutputStream(Files.newOutputStream(root))) {
                    var entry = new java.util.jar.JarEntry("Dependency.java");
                    entry.setTime(epoch);
                    out.putNextEntry(entry);
                    out.write(source.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    out.closeEntry();
                }
            } else {
                root = Files.createDirectories(work.resolve("source"));
                Files.writeString(root.resolve("Dependency.java"), source);
                Files.setLastModifiedTime(root.resolve("Dependency.java"), FileTime.fromMillis(epoch));
            }
            var compiler = new BytecodeOracleCompiler(root.toString());
            String statement = "System.out.print(Dependency.VALUE);";
            Files.setLastModifiedTime(target, FileTime.fromMillis(epoch + 60000));
            assertEquals("1", BytecodeFixtures.oracle(compiler, work.resolve("newer-class"), classes, statement));
            Files.setLastModifiedTime(target, FileTime.fromMillis(epoch - 60000));
            assertArrayEquals(original, Files.readAllBytes(target));
            assertEquals("2", BytecodeFixtures.oracle(compiler, work.resolve("older-class"), classes, statement));
            assertEquals(2, compiler.stats().compilerCalls());
            assertEquals(0, compiler.stats().hits());
            assertEquals(0, compiler.stats().entries());
            assertEquals(2L, compiler.stats().reasons().get("CLASSPATH"));
        }
    }

    /** Independent callers serialize compilation only and receive isolated files.
     * @param directory owned workspaces
     * @throws Exception for worker/compiler failures */
    @Test
    void concurrentCallersOwnFiles(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory.resolve("target"), 17, "public class Fixture {}");
        var compiler = compiler();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> compiler.compile(directory.resolve("a"), classes, "System.out.print(1);"));
            var b = pool.submit(() -> compiler.compile(directory.resolve("b"), classes, "System.out.print(1);"));
            var first = a.get(10, TimeUnit.SECONDS);
            var second = b.get(10, TimeUnit.SECONDS);
            assertEquals(files(first), files(second));
            assertNotEquals(first, second);
        }
        assertEquals(1, compiler.stats().compilerCalls());
        assertEquals(1, compiler.stats().hits());
    }

    /** Invalid internal configuration rejects without compiler work. */
    @Test
    void invalidBoundsReject() {
        assertThrows(NullPointerException.class, () -> new BytecodeOracleCompiler(null));
        for (int slot = 0; slot < 3; slot++) {
            int selected = slot;
            assertThrows(
                    IllegalArgumentException.class,
                    () -> new BytecodeOracleCompiler(
                            "", selected == 0 ? -1 : 1, selected == 1 ? -1 : 128, selected == 2 ? -1 : 8));
        }
    }

    /** Compares complete output contents independently of the private key implementation.
     * @param directory compiler output
     * @return sorted names/base64 bytes
     * @throws Exception for file failures */
    private static Map<String, String> files(Path directory) throws Exception {
        var result = new TreeMap<String, String>();
        try (var paths = Files.walk(directory)) {
            for (var p : paths.filter(Files::isRegularFile).toList())
                result.put(
                        directory.relativize(p).toString(), Base64.getEncoder().encodeToString(Files.readAllBytes(p)));
        }
        return result;
    }
}
