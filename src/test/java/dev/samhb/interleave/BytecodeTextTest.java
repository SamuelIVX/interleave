/** UTF-16 handling at the bytecode JSON transport boundary. */
package dev.samhb.interleave;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class BytecodeTextTest {
    /** Supplementary characters stay literal while isolated code units are escaped. */
    @Test
    void pairedAndIsolatedSurrogates() {
        var safe = assertDoesNotThrow(() -> ResultJson.bytecodeText("\ud83d\ude80A\ud800B\udc00C\ud800"));
        assertEquals("\ud83d\ude80A\\ud800B\\udc00C\\ud800", safe);
    }
}
