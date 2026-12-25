// Owns generated test evidence without changing ordinary browser-producer paths.
package dev.samhb.interleave;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Routes PIT outputs to an independently owned directory for each child JVM. */
public final class TestArtifacts {
    /** Per-process directory, created lazily only when the first artifact is requested. */
    private static Path mutationRoot;
    /** Prevents construction of this test-only utility. */
    private TestArtifacts() {}

    /** Resolves a build artifact, creating its parents; ordinary tests retain their browser paths.
     * @param name relative path below build
     * @return owned mutation path or the original ordinary-test path
     * @throws IllegalArgumentException when the name escapes build
     * @throws UncheckedIOException when evidence directories cannot be created
     */
    public static synchronized Path path(String name) {
        Path requested = Path.of(name).normalize();
        if (requested.isAbsolute() || !requested.startsWith("build") || requested.getNameCount() < 2)
            throw new IllegalArgumentException("Expected a relative artifact below build");
        try {
            Path result = requested;
            if (Boolean.getBoolean("interleave.mutationArtifacts")) {
                if (mutationRoot == null) {
                    Path parent = Files.createDirectories(Path.of("build/mutation-artifacts"));
                    mutationRoot = Files.createTempDirectory(parent, "minion-");
                }
                result = mutationRoot.resolve(Path.of("build").relativize(requested));
            }
            Files.createDirectories(result.getParent());
            return result;
        } catch (IOException failure) {
            throw new UncheckedIOException("Cannot create test evidence directory", failure);
        }
    }
}
