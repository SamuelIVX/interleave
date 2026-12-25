/** Cold platform reads and publication of complete, immutable trusted metadata. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import org.junit.jupiter.api.Test;

class BytecodePlatformTest {
    /** The first result includes both superclass and interface dependencies of admitted roots. */
    @Test
    void firstLoadClosesTrustedHierarchy() {
        var platform = new BytecodePlatform();
        var types = assertDoesNotThrow(platform::load);
        assertNotNull(types);
        assertTrue(types.containsKey("java/lang/StringBuilder"));
        assertTrue(types.containsKey("java/lang/Object"));
        types.forEach((name, model) -> {
            assertEquals(name, model.thisClass().asInternalName());
            model.superclass().ifPresent(parent -> assertTrue(types.containsKey(parent.asInternalName()), name));
            model.interfaces().forEach(face -> assertTrue(types.containsKey(face.asInternalName()), name));
        });
        assertThrows(UnsupportedOperationException.class, types::clear);
    }

    /** Shared ancestors require one resource read per successful sequential bootstrap. */
    @Test
    void completedHierarchyNeedsNoFurtherReads() {
        var opened = new HashSet<String>();
        var platform = new BytecodePlatform(path -> {
            assertTrue(opened.add(path), "Repeated resource read " + path);
            return Object.class.getModule().getResourceAsStream(path);
        });
        var first = assertDoesNotThrow(platform::load);
        assertNotNull(first);
        assertTrue(first.containsKey("java/lang/Object"));
        assertEquals(first, assertDoesNotThrow(platform::load));
    }

    /** Neither a missing resource nor a failed read may publish a partial hierarchy. */
    @Test
    void failedBootstrapCanRetry() {
        for (boolean missing : new boolean[] {true, false}) {
            var attempted = new ArrayList<String>();
            var platform = new BytecodePlatform(path -> {
                attempted.add(path);
                if (attempted.size() == 2) {
                    if (missing) return null;
                    throw new IOException("Unavailable resource");
                }
                return Object.class.getModule().getResourceAsStream(path);
            });
            var error = assertThrows(BytecodeLoadException.class, platform::load);
            assertEquals("METADATA", error.category());
            assertEquals(2, attempted.size());
            String path = attempted.getLast();
            String failed = path.substring(0, path.length() - ".class".length());
            String reason = missing ? "Missing trusted platform type " : "Cannot read trusted platform type ";
            assertTrue(error.getMessage().contains(reason + failed), error.getMessage());
            var recovered = assertDoesNotThrow(platform::load);
            assertNotNull(recovered);
            assertTrue(recovered.containsKey(failed));
            assertTrue(recovered.containsKey("java/lang/Object"));
        }
    }
}
