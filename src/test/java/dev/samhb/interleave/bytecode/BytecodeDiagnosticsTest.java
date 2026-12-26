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
    private static final Pattern ANY_CALL_PATTERN =
            Pattern.compile("\\b(?:BytecodeLoader\\.)?problem\\s*\\(\\s*([^,)]+)(?:,\\s*([^,)]+))?|"
                    + "\\bnew\\s+BytecodeLoadException\\s*\\(\\s*([^,)]+)(?:,\\s*([^,)]+))?");
    private static final Pattern STRING_LITERAL = Pattern.compile("^\"([^\"]*)\"");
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
                Matcher any = ANY_CALL_PATTERN.matcher(content);
                while (any.find()) {
                    String rawCat = (any.group(1) != null ? any.group(1) : any.group(3)).trim();
                    String rawMsg = any.group(2) != null ? any.group(2) : any.group(4);
                    // Skip BytecodeLoader.problem's own declaration and forwarding return.
                    if (file.getFileName().toString().equals("BytecodeLoader.java")
                            && (rawCat.equals("String category") || rawCat.equals("category"))) {
                        continue;
                    }
                    Matcher catLit = STRING_LITERAL.matcher(rawCat);
                    assertTrue(
                            catLit.find(), "Unclassified diagnostic category in " + file.getFileName() + ": " + rawCat);
                    String category = catLit.group(1);
                    if (!category.equals("UNSUPPORTED") && !category.equals("LIMIT")) {
                        continue;
                    }
                    assertNotNull(rawMsg, "Missing message argument in " + file.getFileName());
                    Matcher msgLit = STRING_LITERAL.matcher(rawMsg.trim());
                    assertTrue(
                            msgLit.find(),
                            "Unclassified " + category + " message in " + file.getFileName() + ": " + rawMsg.trim());
                    BytecodeDiagnostics.Entry entry = BytecodeDiagnostics.lookup(category, msgLit.group(1));
                    assertNotNull(
                            entry, "Uncataloged " + category + " in " + file.getFileName() + ": " + msgLit.group(1));
                    sites++;
                }
            }
        }
        assertTrue(sites >= 34, "Expected at least 34 cataloged diagnostic sites, found " + sites);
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
