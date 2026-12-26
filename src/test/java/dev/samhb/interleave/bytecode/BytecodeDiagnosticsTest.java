/** Verifies BytecodeDiagnostics covers UNSUPPORTED/LIMIT codes and stays synced with docs/diagnostics.md. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Contract tests for stable bytecode diagnostic codes, remedies, and documentation sync. */
final class BytecodeDiagnosticsTest {
    private static final Pattern THROW_PATTERN =
            Pattern.compile("(?:BytecodeLoader\\.)?problem\\(\\s*\"(UNSUPPORTED|LIMIT)\",\\s*\"([^\"]+)\"|"
                    + "new BytecodeLoadException\\(\\s*\"(UNSUPPORTED|LIMIT)\",\\s*\"([^\"]+)\"");

    @Test
    void everyEntryHasUniqueCodeNonBlankHintAndDocReference() throws IOException {
        String docs = Files.readString(Path.of("docs/diagnostics.md"));
        Set<String> seen = new HashSet<>();
        for (BytecodeDiagnostics.Entry entry : BytecodeDiagnostics.entries()) {
            assertTrue(seen.add(entry.code()), "Duplicate diagnostic code: " + entry.code());
            assertTrue(
                    entry.code().startsWith("BC-" + entry.category() + "-"),
                    "Code prefix must match category: " + entry);
            assertTrue(entry.hint() != null && !entry.hint().isBlank(), "Missing hint for " + entry.code());
            assertTrue(docs.contains("`" + entry.code() + "`"), "Missing code in docs/diagnostics.md: " + entry.code());
        }
    }

    @Test
    void everySourceUnsupportedAndLimitSiteMatchesCatalog() throws IOException {
        Path sourceDir = Path.of("src/main/java/dev/samhb/interleave/bytecode");
        int sites = 0;
        try (Stream<Path> files = Files.list(sourceDir)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                String content = Files.readString(file);
                Matcher matcher = THROW_PATTERN.matcher(content);
                while (matcher.find()) {
                    String category = matcher.group(1) != null ? matcher.group(1) : matcher.group(3);
                    String message = matcher.group(2) != null ? matcher.group(2) : matcher.group(4);
                    BytecodeDiagnostics.Entry entry = BytecodeDiagnostics.lookup(category, message);
                    assertNotNull(entry, "Uncataloged " + category + " in " + file.getFileName() + ": " + message);
                    sites++;
                }
            }
        }
        assertTrue(sites >= 25, "Expected at least 25 cataloged diagnostic sites, found " + sites);
    }

    @Test
    void exceptionIncludesCodeAndHintForCatalogedDiagnosticsAndOmitsForOthers() {
        BytecodeLoadException clinit =
                new BytecodeLoadException("UNSUPPORTED", "Executable application <clinit>", null);
        assertEquals("BC-UNSUPPORTED-CLINIT", clinit.code());
        assertNotNull(clinit.hint());
        assertTrue(clinit.getMessage().contains("BC-UNSUPPORTED-CLINIT"));
        assertTrue(clinit.getMessage().contains("fixture constructor"));

        BytecodeLoadException malformed = new BytecodeLoadException("MALFORMED", "Bad class header", null);
        assertNull(malformed.code());
        assertNull(malformed.hint());
        assertEquals("MALFORMED: Bad class header", malformed.getMessage());

        BytecodeLoadException lambda = new BytecodeLoadException(
                "UNSUPPORTED", "Only exact StringConcatFactory.makeConcatWithConstants recipes are supported", null);
        assertEquals("BC-UNSUPPORTED-INVOKEDYNAMIC", lambda.code());
        assertTrue(lambda.hint().toLowerCase().contains("lambda"));
    }

    @Test
    void throwMatcherHandlesSingleLineAndMultilineCallsIdentically() {
        String single = "throw BytecodeLoader.problem(\"UNSUPPORTED\", \"Concat accepts only primitive/String\", loc);";
        String multi =
                "throw BytecodeLoader.problem(\n    \"UNSUPPORTED\",\n    \"Concat accepts only primitive/String\",\n    loc);";
        Matcher m1 = THROW_PATTERN.matcher(single);
        Matcher m2 = THROW_PATTERN.matcher(multi);
        assertTrue(m1.find());
        assertTrue(m2.find());
        assertEquals(m1.group(1), m2.group(1));
        assertEquals(m1.group(2), m2.group(2));
    }
}
