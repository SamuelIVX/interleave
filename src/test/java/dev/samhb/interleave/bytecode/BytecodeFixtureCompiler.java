/** Test-only javac output templates; no interpreted state, oracle execution or PIT result is reused. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import javax.tools.ToolProvider;

/** Owns bounded immutable bytes behind the existing fixture compilation seam. */
final class BytecodeFixtureCompiler {
    /** Immutable annotation/library roots for this fixed-JDK test process. */
    private final String classpath;
    /** Retained template count ceiling. */
    private final int maxFixtures;
    /** Conservative source/name UTF-16 and byte-array payload ceiling, excluding container overhead. */
    private final long maxBytes;
    /** Exact variable inputs; compiler/runtime and classpath are bound by this instance.
     * @param release target release
     * @param debug debug-table selection
     * @param body source after the fixed import */
    private record Key(int release, boolean debug, String body) {}
    /** Private snapshots; no caller receives these arrays. */
    private final Map<Key, Map<String, byte[]>> compiled = new HashMap<>();
    /** Charged retained payload. */
    private long compiledBytes;
    /** Fixture compiler attempts, excluding oracle compilation. */
    private long compilerCalls;
    /** Lookups satisfied by a template. */
    private long hits;

    /** Work and memory observations, never mutation results or model state.
     * @param compilerCalls real fixture compiler attempts
     * @param hits template hits
     * @param entries retained templates
     * @param payloadBytes source/name/byte-array payload, not total JVM heap */
    record Stats(long compilerCalls, long hits, int entries, long payloadBytes) {}

    /** Uses fixed bounded defaults for the shared test helper.
     * @param classpath immutable compiler roots */
    BytecodeFixtureCompiler(String classpath) {
        this(classpath, 1024, 16L * 1024 * 1024);
    }

    /** Allows small independently owned bounds for contract checks and controlled measurements.
     * Zero bounds disable retention without rejecting compilation.
     * @param classpath immutable compiler roots
     * @param maxFixtures maximum retained templates
     * @param maxBytes maximum retained payload
     * @throws NullPointerException for a null classpath
     * @throws IllegalArgumentException for negative bounds */
    BytecodeFixtureCompiler(String classpath, int maxFixtures, long maxBytes) {
        this.classpath = Objects.requireNonNull(classpath);
        if (maxFixtures < 0 || maxBytes < 0) throw new IllegalArgumentException("Negative fixture cache bound");
        this.maxFixtures = maxFixtures;
        this.maxBytes = maxBytes;
    }

    /** Reports owned compilation work and retained payload.
     * @return immutable measurements */
    synchronized Stats stats() {
        return new Stats(compilerCalls, hits, compiled.size(), compiledBytes);
    }

    /** Compiles normally or materializes isolated bytes into an empty writable native directory.
     * Populated, linked or unwritable outputs retain the original compiler path. Host compilation
     * serializes per instance; callers never share writable files. Failures are never retained.
     * @param directory workspace
     * @param release input release
     * @param body Java fixture
     * @param debug debug-table selection
     * @return caller-owned class directory
     * @throws IOException for source, directory or byte-file failures
     * @throws AssertionError when javac reports a rejected fixture */
    synchronized Path compile(Path directory, int release, String body, boolean debug) throws IOException {
        Path sources = directory.resolve("sources"), output = directory.resolve("classes");
        Files.createDirectories(sources);
        Files.createDirectories(output);
        Path source = sources.resolve("Fixture.java");
        Files.writeString(source, "import dev.samhb.interleave.bytecode.*;\n" + body, StandardCharsets.UTF_8);
        var key = new Key(release, debug, body);
        boolean cacheable = emptyOutput(output);
        var cached = cacheable ? compiled.get(key) : null;
        if (cached != null) {
            hits++;
            for (var entry : cached.entrySet()) {
                var target = output.resolve(entry.getKey());
                Files.createDirectories(target.getParent());
                Files.write(target, entry.getValue());
            }
            return output;
        }
        var diagnostics = new ByteArrayOutputStream();
        compilerCalls++;
        int result = ToolProvider.getSystemJavaCompiler()
                .run(
                        null,
                        diagnostics,
                        diagnostics,
                        "--release",
                        Integer.toString(release),
                        debug ? "-g" : "-g:none",
                        "-classpath",
                        classpath,
                        "-d",
                        output.toString(),
                        source.toString());
        assertEquals(0, result, diagnostics.toString(StandardCharsets.UTF_8));
        if (cacheable) remember(key, output);
        return output;
    }

    /** Preserves compiler behavior for outputs that may already contain caller-owned files.
     * @param output output directory
     * @return whether template use is safe
     * @throws IOException for inspection failures */
    private static boolean emptyOutput(Path output) throws IOException {
        if (output.getFileSystem() != FileSystems.getDefault()) return false;
        if (!Files.isDirectory(output, LinkOption.NOFOLLOW_LINKS) || !Files.isWritable(output)) return false;
        try (var entries = Files.list(output)) {
            return entries.findAny().isEmpty();
        }
    }

    /** Retains successful fresh outputs only when the complete entry fits both bounds.
     * Full caches and oversized inputs still compile normally; no output is rejected or evicted.
     * @param key exact inputs
     * @param output newly compiled files
     * @throws IOException for snapshot failures */
    private void remember(Key key, Path output) throws IOException {
        if (compiled.size() >= maxFixtures) return;
        long available = maxBytes - compiledBytes, payload = 2L * key.body().length();
        if (payload > available) return;
        var files = new HashMap<String, byte[]>();
        try (var paths = Files.walk(output)) {
            var iterator = paths.filter(Files::isRegularFile).iterator();
            while (iterator.hasNext()) {
                var file = iterator.next();
                String name = output.relativize(file).toString();
                if (2L * name.length() + Files.size(file) > available - payload) return;
                byte[] bytes = Files.readAllBytes(file);
                payload += 2L * name.length() + bytes.length;
                if (payload > available) return;
                files.put(name, bytes);
            }
        }
        compiled.put(key, Map.copyOf(files));
        compiledBytes += payload;
    }
}
