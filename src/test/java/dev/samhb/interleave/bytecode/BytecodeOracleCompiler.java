/** Bounded oracle compilation templates; independent execution and answers remain uncached. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.jar.*;
import java.util.regex.Pattern;
import javax.tools.ToolProvider;

/** Owns exact target-byte keys and fresh output materialization for one immutable compiler profile. */
final class BytecodeOracleCompiler {
    /** One-time fixed-root metadata inspection bound; larger/unprovable roots use real javac. */
    private static final int MAX_DEPENDENCY_ENTRIES = 4096;
    /** Fixed dependency contents and current JDK are immutable for this owner. */
    private final String classpath;
    /** Retention and traversal ceilings, excluding JVM/container overhead. */
    private final int maxEntries, maxTreeEntries;
    /** Logical source/key/name/output payload ceiling. */
    private final long maxBytes;
    /** Whether fixed roots can be inspected and exclude automatic processors/transitive manifests. */
    private final boolean eligibleClasspath;
    /** Private successful output bytes; equality always checks complete target contents. */
    private final Map<Key, List<Entry>> compiled = new HashMap<>();
    /** Aggregate diagnostics, never execution results or per-call logs. */
    private final Map<String, Long> reasons = new TreeMap<>();
    /** Real compiler work and template reuse. */
    private long calls, hits, misses, payload, compileNanos, inspectionNanos, materializeNanos;

    /** Immutable privately owned file contents with collision-safe equality.
     * @param name relative name
     * @param bytes actual content */
    record Entry(String name, byte[] bytes) {
        /** Takes ownership without exposing the caller's mutable array. */
        Entry {
            Objects.requireNonNull(name);
            bytes = bytes.clone();
        }
        /** Returns a defensive copy.
         * @return isolated bytes */
        @Override
        public byte[] bytes() {
            return bytes.clone();
        }
        /** Compares full bytes, including when hashes collide.
         * @param other candidate
         * @return content equality */
        @Override
        public boolean equals(Object other) {
            return other instanceof Entry entry && name.equals(entry.name) && Arrays.equals(bytes, entry.bytes);
        }
        /** Filters candidates without replacing equality.
         * @return ordinary content hash */
        @Override
        public int hashCode() {
            return 31 * name.hashCode() + Arrays.hashCode(bytes);
        }
    }
    /** Complete variable inputs; fixed JDK/options/dependencies belong to the owner.
     * @param source complete generated Java
     * @param targets sorted privately owned target files */
    record Key(String source, List<Entry> targets) {
        /** Freezes the ordered file list. */
        Key {
            Objects.requireNonNull(source);
            targets = List.copyOf(targets);
        }
    }
    /** Immutable work observations, never oracle answers.
     * @param compilerCalls real javac invocations
     * @param hits materialized templates
     * @param misses eligible absent keys
     * @param entries retained templates
     * @param payloadBytes retained logical payload
     * @param compileNanos actual compiler time
     * @param inspectionNanos key/eligibility work
     * @param materializeNanos hit writes
     * @param reasons aggregate bypass/retention dispositions */
    record Stats(
            long compilerCalls,
            long hits,
            long misses,
            int entries,
            long payloadBytes,
            long compileNanos,
            long inspectionNanos,
            long materializeNanos,
            Map<String, Long> reasons) {}

    /** Uses the bounded profile defaults.
     * @param classpath immutable dependency contents */
    BytecodeOracleCompiler(String classpath) {
        this(classpath, 1024, 16L * 1024 * 1024, 256);
    }
    /** Creates an independently owned small/disabled cache for contract checks and measurements.
     * @param classpath immutable dependency contents
     * @param maxEntries retained template ceiling; zero disables reuse
     * @param maxBytes logical payload ceiling; zero disables reuse
     * @param maxTreeEntries visited entries per tree, including directories
     * @throws IllegalArgumentException for negative bounds
     * @throws NullPointerException for a null classpath */
    BytecodeOracleCompiler(String classpath, int maxEntries, long maxBytes, int maxTreeEntries) {
        this.classpath = Objects.requireNonNull(classpath);
        if (maxEntries < 0 || maxBytes < 0 || maxTreeEntries < 0)
            throw new IllegalArgumentException("Negative oracle cache bound");
        this.maxEntries = maxEntries;
        this.maxBytes = maxBytes;
        this.maxTreeEntries = maxTreeEntries;
        eligibleClasspath = processorFree(classpath);
    }
    /** Reports owned aggregate work without resetting global state.
     * @return immutable counters */
    synchronized Stats stats() {
        return new Stats(
                calls,
                hits,
                misses,
                compiled.size(),
                payload,
                compileNanos,
                inspectionNanos,
                materializeNanos,
                Map.copyOf(reasons));
    }

    /** Keeps the independent process bound to the same dependency roots as compilation.
     * @return immutable ordered dependency classpath */
    String dependencyClasspath() {
        return classpath;
    }

    /** Writes the source, then compiles or materializes fresh output. No subprocess runs under this lock.
     * @param directory exclusively owned workspace
     * @param classes target contents, immutable through the subsequent oracle execution
     * @param statement original main body
     * @return caller-owned output directory
     * @throws IOException for required source/output writes
     * @throws AssertionError for real compiler rejection */
    synchronized Path compile(Path directory, Path classes, String statement) throws IOException {
        Files.createDirectories(directory);
        Path source = directory.resolve("Oracle.java"), output = directory.resolve("oracle");
        Files.createDirectories(output);
        String text = "public class Oracle { public static void main(String[] args) { " + statement + " } }";
        Files.writeString(source, text);
        long started = System.nanoTime();
        Key key = null;
        if (maxEntries == 0 || maxBytes == 0 || maxTreeEntries == 0) reason("DISABLED");
        else if (!eligibleClasspath) reason("CLASSPATH");
        else if (!emptyOutput(output)) reason("OUTPUT");
        else if (2L * text.length() > maxBytes) reason("INPUT_LIMIT");
        else {
            var targets = snapshot(classes, true, maxBytes - 2L * text.length());
            if (targets == null) reason("INPUT_UNSUPPORTED_OR_LIMIT");
            else key = new Key(text, targets);
        }
        inspectionNanos += System.nanoTime() - started;
        var cached = key == null ? null : compiled.get(key);
        if (cached != null) {
            started = System.nanoTime();
            for (var entry : cached) {
                var target = output.resolve(entry.name);
                Files.createDirectories(target.getParent());
                Files.write(target, entry.bytes);
            }
            materializeNanos += System.nanoTime() - started;
            hits++;
            return output;
        }
        if (key != null) misses++;
        var out = new Forward(System.out);
        var err = new Forward(System.err);
        calls++;
        started = System.nanoTime();
        int result;
        try {
            result = ToolProvider.getSystemJavaCompiler()
                    .run(
                            null,
                            out,
                            err,
                            "--release",
                            "26",
                            "-classpath",
                            classes + File.pathSeparator + classpath,
                            "-d",
                            output.toString(),
                            source.toString());
        } finally {
            compileNanos += System.nanoTime() - started;
        }
        assertEquals(0, result);
        if (key != null) {
            if (out.written || err.written) reason("DIAGNOSTICS");
            else if (compiled.size() >= maxEntries) reason("ENTRY_LIMIT");
            else {
                long keyBytes = 2L * text.length() + bytes(key.targets);
                if (keyBytes > maxBytes - payload) reason("PAYLOAD_LIMIT");
                else {
                    var files = snapshot(output, false, maxBytes - payload - keyBytes);
                    if (files == null || files.isEmpty()) reason("OUTPUT_SNAPSHOT_OR_LIMIT");
                    else {
                        compiled.put(key, files);
                        payload += keyBytes + bytes(files);
                    }
                }
            }
        }
        return output;
    }

    /** Counts bounded private content/name payload.
     * @param entries already bounded snapshot
     * @return logical bytes */
    private static long bytes(List<Entry> entries) {
        long result = 0;
        for (var entry : entries) result += 2L * entry.name.length() + entry.bytes.length;
        return result;
    }
    /** Records why optional reuse was declined.
     * @param reason bounded internal disposition */
    private void reason(String reason) {
        reasons.merge(reason, 1L, Long::sum);
    }
    /** Inspects only empty writable native directories; optional failures preserve javac behavior.
     * @param output existing output
     * @return whether hit writes are eligible */
    private static boolean emptyOutput(Path output) {
        if (output.getFileSystem() != FileSystems.getDefault()) return false;
        try {
            if (!Files.isDirectory(output, LinkOption.NOFOLLOW_LINKS) || !Files.isWritable(output)) return false;
            try (var entries = Files.list(output)) {
                return entries.findAny().isEmpty();
            }
        } catch (IOException | UncheckedIOException | SecurityException failure) {
            return false;
        }
    }
    /** Takes a bounded lazy snapshot or declines optional caching. The whole tree must fit.
     * @param root native directory
     * @param classesOnly reject nonclass target inputs
     * @param allowance remaining logical payload
     * @return sorted immutable files, or null when reuse is unsupported/unavailable */
    private List<Entry> snapshot(Path root, boolean classesOnly, long allowance) {
        if (root.getFileSystem() != FileSystems.getDefault() || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS))
            return null;
        try (var paths = Files.walk(root)) {
            var files = new ArrayList<Entry>();
            var iterator = paths.iterator();
            int visited = 0;
            while (iterator.hasNext()) {
                if (++visited > maxTreeEntries) return null;
                var path = iterator.next();
                var attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (attributes.isDirectory()) continue;
                if (!attributes.isRegularFile()) return null;
                String name = root.relativize(path).toString();
                long size = attributes.size(), names = 2L * name.length();
                if (classesOnly && !name.endsWith(".class")) return null;
                if (names > allowance || size < 0 || size > allowance - names || size >= Integer.MAX_VALUE) return null;
                byte[] contents;
                try (var input = Files.newInputStream(path)) {
                    contents = input.readNBytes((int) size + 1);
                }
                if (contents.length != size) return null;
                files.add(new Entry(name, contents));
                allowance -= names + contents.length;
            }
            files.sort(Comparator.comparing(Entry::name));
            return List.copyOf(files);
        } catch (IOException | UncheckedIOException | SecurityException failure) {
            return null;
        }
    }
    /** Excludes implicit sources, automatic processors and transitive manifests without changing flags.
     * @param classpath fixed ordered roots
     * @return whether this owner can safely reuse compilation */
    private static boolean processorFree(String classpath) {
        try {
            for (String name : classpath.split(Pattern.quote(File.pathSeparator), -1)) {
                if (name.isEmpty()) return false;
                var path = Path.of(name);
                if (Files.isSymbolicLink(path)) return false;
                if (Files.isDirectory(path)) {
                    if (!sourceFreeDirectory(path)) return false;
                    try {
                        Files.readAttributes(
                                path.resolve("META-INF/services/javax.annotation.processing.Processor"),
                                BasicFileAttributes.class);
                        return false;
                    } catch (NoSuchFileException absent) {
                        /* No provider: ordinary immutable annotation roots. */
                    }
                } else if (Files.isRegularFile(path)) {
                    try (var jar = new JarFile(path.toFile())) {
                        var entries = jar.entries();
                        int visited = 0;
                        while (entries.hasMoreElements())
                            if (++visited > MAX_DEPENDENCY_ENTRIES
                                    || entries.nextElement().getName().endsWith(".java")) return false;
                        if (jar.getJarEntry("META-INF/services/javax.annotation.processing.Processor") != null)
                            return false;
                        var manifest = jar.getManifest();
                        if (manifest != null
                                && manifest.getMainAttributes().getValue(Attributes.Name.CLASS_PATH) != null)
                            return false;
                    }
                } else return false;
            }
            return true;
        } catch (IOException | UncheckedIOException | IllegalArgumentException | SecurityException failure) {
            return false;
        }
    }
    /** Proves fixed directories contain no timestamp-sensitive implicit sources within a finite scan.
     * @param root immutable dependency directory
     * @return false for source files, symlinks or exhausted metadata inspection
     * @throws IOException for an optional inspection failure, handled by the caller */
    private static boolean sourceFreeDirectory(Path root) throws IOException {
        try (var entries = Files.walk(root)) {
            var iterator = entries.iterator();
            int visited = 0;
            while (iterator.hasNext()) {
                var path = iterator.next();
                if (++visited > MAX_DEPENDENCY_ENTRIES
                        || Files.isSymbolicLink(path)
                        || path.toString().endsWith(".java")) return false;
            }
            return true;
        }
    }
    /** Streams original diagnostics without retaining output or closing the caller's stream. */
    private static final class Forward extends OutputStream {
        /** Original compiler stream. */
        private final OutputStream target;
        /** Whether any diagnostic bytes were emitted. */
        private boolean written;
        /** Wraps a current stdout/stderr stream.
         * @param target original stream */
        Forward(OutputStream target) {
            this.target = target;
        }
        /** Forwards one diagnostic byte.
         * @param value byte
         * @throws IOException for output failure */
        @Override
        public void write(int value) throws IOException {
            written = true;
            target.write(value);
        }
        /** Forwards a diagnostic range without buffering.
         * @param bytes buffer
         * @param offset start
         * @param length count
         * @throws IOException for output failure */
        @Override
        public void write(byte[] bytes, int offset, int length) throws IOException {
            if (length > 0) written = true;
            target.write(bytes, offset, length);
        }
        /** Flushes the original stream.
         * @throws IOException for output failure */
        @Override
        public void flush() throws IOException {
            target.flush();
        }
        /** Keeps System.out/System.err owned by their caller.
         * @throws IOException for flush failure */
        @Override
        public void close() throws IOException {
            flush();
        }
    }
}
