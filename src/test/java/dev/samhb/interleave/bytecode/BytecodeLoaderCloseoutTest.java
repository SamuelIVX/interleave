/** Remaining public loader rejection and bounded-read contracts. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.format.BytecodeProgramLoader.load;
import static java.lang.classfile.ClassFile.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.lang.classfile.*;
import java.lang.classfile.attribute.SourceDebugExtensionAttribute;
import java.lang.reflect.*;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.nio.file.spi.FileSystemProvider;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeLoaderCloseoutTest {
    /** Constructors never become inherited overrides, even when malformed flags precede bad code.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void constructorsDoNotOverrideInheritedFinalMethods(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory,
                26,
                "class Base{public Base(){}}class Child extends Base{public Child(){}}"
                        + "@Model public class Fixture extends Child{public Fixture(){}@Actor(id=0)public void actor(){}}");
        assertDoesNotThrow(() -> load(classes, "Fixture"));
        var api = ClassFile.of();
        var file = classes.resolve("Base.class");
        Files.write(file, api.transformClass(api.parse(Files.readAllBytes(file)), (out, item) -> {
            if (item instanceof MethodModel method && method.methodName().equalsString("<init>"))
                out.withMethod(
                        method.methodName(),
                        method.methodType(),
                        method.flags().flagsMask() | ACC_FINAL,
                        builder -> builder.withCode(code -> code.iconst_0().ireturn()));
            else out.with(item);
        }));
        var error = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
        assertEquals("MALFORMED", error.category(), error.getMessage());
        assertNull(error.location());
        assertTrue(error.getMessage().contains("Method does not expect a return value"), error.getMessage());
        assertTrue(error.getMessage().contains("Base::<init>"), error.getMessage());
    }

    /** A failure beyond the aggregate read cap cannot replace LIMIT with an unrelated I/O error.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void aggregateReadStopsBeforeLaterIoFailures(@TempDir Path directory) throws Exception {
        var source = new StringBuilder(
                "@Model public class Fixture{public Fixture(){}@Actor(id=0)public void actor(){H0.call();}} ");
        for (int i = 0; i < 8; i++)
            source.append("class H")
                    .append(i)
                    .append("{static void call(){")
                    .append(i < 7 ? "H" + (i + 1) + ".call();" : "")
                    .append("}} ");
        var classes = BytecodeFixtures.compile(directory, 26, source.toString());
        for (String owner : List.of("Fixture", "H0", "H1", "H2", "H3", "H4", "H5"))
            pad(classes.resolve(owner + ".class"), 1_048_576);
        pad(classes.resolve("H6.class"), 1_046_528);
        pad(classes.resolve("H7.class"), 2_048);
        try (var boundary = new ReadFaultFileSystem(2_049)) {
            assertDoesNotThrow(() -> load(boundary.path(classes), "Fixture"));
            // The first extra byte proves the limit. A later external failure is irrelevant.
            pad(classes.resolve("H7.class"), 2_050);
            var error = assertThrows(BytecodeLoadException.class, () -> load(boundary.path(classes), "Fixture"));
            assertEquals("LIMIT", error.category(), error.getMessage());
            assertTrue(error.getMessage().contains("Class/aggregate input byte limit exceeded"), error.getMessage());
            assertNull(error.location());
        }
        try (var boundary = new ReadFaultFileSystem(2_047)) {
            var error = assertThrows(BytecodeLoadException.class, () -> load(boundary.path(classes), "Fixture"));
            assertEquals("IO", error.category(), error.getMessage());
            assertTrue(error.getMessage().contains("fixture read failure"), error.getMessage());
            assertNull(error.location());
        }
    }

    /** Pads real class files with an ignored debug attribute, retaining valid immutable metadata.
     * @param file compiled class file
     * @param size exact resulting byte count
     * @throws Exception for fixture failures */
    private static void pad(Path file, int size) throws Exception {
        var api = ClassFile.of();
        var model = api.parse(Files.readAllBytes(file));
        var clean = api.parse(api.transformClass(model, (out, item) -> {
            if (!(item instanceof SourceDebugExtensionAttribute)) out.with(item);
        }));
        var empty = api.transformClass(
                clean, ClassTransform.endHandler(out -> out.with(SourceDebugExtensionAttribute.of(new byte[0]))));
        assertTrue(size >= empty.length, "Padding cannot remove metadata");
        var bytes = api.transformClass(
                clean,
                ClassTransform.endHandler(
                        out -> out.with(SourceDebugExtensionAttribute.of(new byte[size - empty.length]))));
        assertEquals(size, bytes.length);
        Files.write(file, bytes);
    }

    /** Read-only NIO boundary over real secure directory handles; only H7 reads inject an I/O fault. */
    private static final class ReadFaultFileSystem extends FileSystem {
        private final Map<Path, Path> paths = new IdentityHashMap<>();
        private final int faultAfter;
        private boolean open = true;
        private final FileSystemProvider provider = new FileSystemProvider() {
            /** {@inheritDoc} */
            @Override
            public String getScheme() {
                return "read-fault";
            }
            /** {@inheritDoc} */
            @Override
            public FileSystem newFileSystem(URI uri, Map<String, ?> env) {
                throw new UnsupportedOperationException();
            }
            /** {@inheritDoc} */
            @Override
            public FileSystem getFileSystem(URI uri) {
                return ReadFaultFileSystem.this;
            }
            /** {@inheritDoc} */
            @Override
            public Path getPath(URI uri) {
                throw new UnsupportedOperationException();
            }
            /** {@inheritDoc} */
            @Override
            public SeekableByteChannel newByteChannel(
                    Path path, Set<? extends OpenOption> options, FileAttribute<?>... attrs) {
                throw new UnsupportedOperationException();
            }
            /** {@inheritDoc} */
            @Override
            public DirectoryStream<Path> newDirectoryStream(Path directory, DirectoryStream.Filter<? super Path> filter)
                    throws IOException {
                var stream = Files.newDirectoryStream(real(directory), filter);
                if (stream instanceof SecureDirectoryStream<Path> secure) return new ReadDirectory(secure, faultAfter);
                stream.close();
                throw new IOException("Fixture requires secure local directory handles");
            }
            /** {@inheritDoc} */
            @Override
            public void createDirectory(Path path, FileAttribute<?>... attrs) {
                throw new UnsupportedOperationException();
            }
            /** {@inheritDoc} */
            @Override
            public void delete(Path path) {
                throw new UnsupportedOperationException();
            }
            /** {@inheritDoc} */
            @Override
            public void copy(Path source, Path target, CopyOption... options) {
                throw new UnsupportedOperationException();
            }
            /** {@inheritDoc} */
            @Override
            public void move(Path source, Path target, CopyOption... options) {
                throw new UnsupportedOperationException();
            }
            /** {@inheritDoc} */
            @Override
            public boolean isSameFile(Path first, Path second) throws IOException {
                return Files.isSameFile(real(first), real(second));
            }
            /** {@inheritDoc} */
            @Override
            public boolean isHidden(Path path) throws IOException {
                return Files.isHidden(real(path));
            }
            /** {@inheritDoc} */
            @Override
            public FileStore getFileStore(Path path) throws IOException {
                return Files.getFileStore(real(path));
            }
            /** {@inheritDoc} */
            @Override
            public void checkAccess(Path path, AccessMode... modes) throws IOException {
                real(path).getFileSystem().provider().checkAccess(real(path), modes);
            }
            /** {@inheritDoc} */
            @Override
            public <V extends FileAttributeView> V getFileAttributeView(
                    Path path, Class<V> type, LinkOption... options) {
                return Files.getFileAttributeView(real(path), type, options);
            }
            /** {@inheritDoc} */
            @Override
            public <A extends BasicFileAttributes> A readAttributes(Path path, Class<A> type, LinkOption... options)
                    throws IOException {
                return Files.readAttributes(real(path), type, options);
            }
            /** {@inheritDoc} */
            @Override
            public Map<String, Object> readAttributes(Path path, String attributes, LinkOption... options)
                    throws IOException {
                return Files.readAttributes(real(path), attributes, options);
            }
            /** {@inheritDoc} */
            @Override
            public void setAttribute(Path path, String attribute, Object value, LinkOption... options) {
                throw new UnsupportedOperationException();
            }
        };

        /** Selects the count of H7 bytes readable before an external channel failure.
         * @param faultAfter successful byte allowance, independent of the loader's implementation */
        ReadFaultFileSystem(int faultAfter) {
            this.faultAfter = faultAfter;
        }

        /** Wraps a real Path solely to route Files operations through the external I/O boundary.
         * @param real immutable fixture path
         * @return path retaining real metadata and normalization */
        Path path(Path real) {
            var wrapped = Path.class.cast(Proxy.newProxyInstance(
                    Path.class.getClassLoader(), new Class<?>[] {Path.class}, (proxy, method, args) -> {
                        if (method.getName().equals("getFileSystem")) return this;
                        var result = invoke(method, real, args);
                        return result instanceof Path resolved ? path(resolved) : result;
                    }));
            paths.put(wrapped, real);
            return wrapped;
        }

        /** Resolves owned wrappers, leaving ordinary secure-handle relative paths untouched.
         * @param path supplied NIO path
         * @return real filesystem path */
        private Path real(Path path) {
            return paths.getOrDefault(path, path);
        }

        /** {@inheritDoc} */
        @Override
        public FileSystemProvider provider() {
            return provider;
        }
        /** {@inheritDoc} */
        @Override
        public void close() {
            open = false;
            paths.clear();
        }
        /** {@inheritDoc} */
        @Override
        public boolean isOpen() {
            return open;
        }
        /** {@inheritDoc} */
        @Override
        public boolean isReadOnly() {
            return true;
        }
        /** {@inheritDoc} */
        @Override
        public String getSeparator() {
            return FileSystems.getDefault().getSeparator();
        }
        /** {@inheritDoc} */
        @Override
        public Iterable<Path> getRootDirectories() {
            throw new UnsupportedOperationException();
        }
        /** {@inheritDoc} */
        @Override
        public Iterable<FileStore> getFileStores() {
            throw new UnsupportedOperationException();
        }
        /** {@inheritDoc} */
        @Override
        public Set<String> supportedFileAttributeViews() {
            return FileSystems.getDefault().supportedFileAttributeViews();
        }
        /** {@inheritDoc} */
        @Override
        public Path getPath(String first, String... more) {
            return path(Path.of(first, more));
        }
        /** {@inheritDoc} */
        @Override
        public PathMatcher getPathMatcher(String syntaxAndPattern) {
            throw new UnsupportedOperationException();
        }
        /** {@inheritDoc} */
        @Override
        public UserPrincipalLookupService getUserPrincipalLookupService() {
            throw new UnsupportedOperationException();
        }
        /** {@inheritDoc} */
        @Override
        public WatchService newWatchService() {
            throw new UnsupportedOperationException();
        }
    }

    /** Delegates real secure handles, replacing only the selected leaf's read channel. */
    private record ReadDirectory(SecureDirectoryStream<Path> delegate, int faultAfter)
            implements SecureDirectoryStream<Path> {
        /** {@inheritDoc} */
        @Override
        public Iterator<Path> iterator() {
            return delegate.iterator();
        }
        /** {@inheritDoc} */
        @Override
        public void close() throws IOException {
            delegate.close();
        }
        /** {@inheritDoc} */
        @Override
        public SecureDirectoryStream<Path> newDirectoryStream(Path path, LinkOption... options) throws IOException {
            return new ReadDirectory(delegate.newDirectoryStream(path, options), faultAfter);
        }
        /** {@inheritDoc} */
        @Override
        public SeekableByteChannel newByteChannel(
                Path path, Set<? extends OpenOption> options, FileAttribute<?>... attrs) throws IOException {
            var channel = delegate.newByteChannel(path, options, attrs);
            if (!path.endsWith("H7.class")) return channel;
            return SeekableByteChannel.class.cast(Proxy.newProxyInstance(
                    SeekableByteChannel.class.getClassLoader(),
                    new Class<?>[] {SeekableByteChannel.class},
                    (proxy, method, args) -> {
                        if (!method.getName().equals("read")) return invoke(method, channel, args);
                        var buffer = (ByteBuffer) args[0];
                        int limit = buffer.limit();
                        long available = faultAfter - channel.position();
                        if (available <= 0) throw new IOException("fixture read failure");
                        buffer.limit(buffer.position() + (int) Math.min(buffer.remaining(), available));
                        try {
                            return invoke(method, channel, args);
                        } finally {
                            buffer.limit(limit);
                        }
                    }));
        }
        /** {@inheritDoc} */
        @Override
        public void deleteFile(Path path) {
            throw new UnsupportedOperationException();
        }
        /** {@inheritDoc} */
        @Override
        public void deleteDirectory(Path path) {
            throw new UnsupportedOperationException();
        }
        /** {@inheritDoc} */
        @Override
        public void move(Path source, SecureDirectoryStream<Path> target, Path targetPath) {
            throw new UnsupportedOperationException();
        }
        /** {@inheritDoc} */
        @Override
        public <V extends FileAttributeView> V getFileAttributeView(Class<V> type) {
            return delegate.getFileAttributeView(type);
        }
        /** {@inheritDoc} */
        @Override
        public <V extends FileAttributeView> V getFileAttributeView(Path path, Class<V> type, LinkOption... options) {
            return delegate.getFileAttributeView(path, type, options);
        }
    }

    /** Unwraps reflected NIO calls so public I/O diagnostics retain the actual underlying failure.
     * @param method standard NIO interface method
     * @param target real NIO object
     * @param args supplied arguments
     * @return actual result
     * @throws Throwable for the actual underlying I/O/API failure */
    private static Object invoke(Method method, Object target, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException failure) {
            throw failure.getCause();
        }
    }
}
