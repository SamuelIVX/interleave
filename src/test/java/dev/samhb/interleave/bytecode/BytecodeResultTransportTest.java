/** Tests exact bytecode text transport and ownership of result metadata. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import dev.samhb.interleave.Strategy;
import dev.samhb.interleave.TestResult;
import dev.samhb.interleave.TraceRecord;
import dev.samhb.interleave.core.BytecodeEvidence;
import dev.samhb.interleave.core.BytecodeEvidence.*;
import dev.samhb.interleave.core.BytecodeEvidence.Actor;
import dev.samhb.interleave.search.TraceOutcome;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BytecodeResultTransportTest {
    /** Builds a root-only trace with one tagged local.
     * @param text unmodified UTF-16 payload
     * @return a canonical trace for wire tests */
    private static TraceRecord trace(String text) {
        var digest = "a".repeat(64);
        var actor = new Actor(0, new Method("Fixture", "run", "()V"));
        var identity = new Identity(
                digest,
                "BYTECODE-SC-6",
                "Fixture",
                List.of(actor),
                List.of(),
                BytecodeLimits.defaults(),
                "BATCHED",
                "DFS",
                "DFS",
                null);
        var snapshot = new Snapshot(digest, Map.of(), Map.of("0", Map.of("name", new Value("TEXT", text))), List.of());
        var done = new Terminal("COMPLETED", -1, null, null, null, List.of(), null);
        var data = new BytecodeEvidence(3, identity, List.of(), List.of(snapshot), done, null);
        return new TraceRecord(
                List.of(),
                List.of(),
                TraceOutcome.COMPLETED,
                digest,
                List.of(BytecodeSnapshots.display(snapshot)),
                null,
                data);
    }

    /** The maximum input length is inclusive and counts trailing whitespace. */
    @Test
    void exactLength() {
        var json = trace("a").toJson();
        var full = json + " ".repeat(16_777_216 - json.length());
        assertDoesNotThrow(() -> TraceRecord.fromJson(full));
        assertThrows(IllegalArgumentException.class, () -> TraceRecord.fromJson(full + " "));
    }

    /** Each nested object or array consumes one level. At depth 64 the wrong profile is still diagnosed. */
    @Test
    void objectDepth() {
        var root = "{\"programKind\":\"SOURCE\",\"extra\":";
        var atLimit = root + "{\"x\":".repeat(63) + "true" + "}".repeat(64);
        var beyond = root + "{\"x\":".repeat(64) + "true" + "}".repeat(65);
        assertTrue(rejection(atLimit).contains("Expected one BYTECODE"));
        assertTrue(rejection(beyond).contains("nesting limit"));
        var array = root + "[".repeat(64) + "true" + "]".repeat(64) + "}";
        assertTrue(rejection(array).contains("nesting limit"));
    }

    /** Root, profile, array and 999,997 leaves fill the inclusive node budget. */
    @Test
    void objectMemberBudget() {
        var root = "{\"programKind\":\"SOURCE\",\"extra\":[" + "true,".repeat(999_996) + "true]";
        assertTrue(rejection(root + "}").contains("Expected one BYTECODE"));
        assertTrue(rejection(root + ",\"more\":false}").contains("node limit"));
    }

    /** Consuming a null member leaves the next duplicate visible to the strict reader. */
    @Test
    void nullBeforeDuplicate() {
        assertTrue(rejection("{\"a\":null,\"a\":1}").contains("Duplicate JSON member"));
    }

    /** Display locals reject untagged numbers even when the rest of the layout is valid. */
    @Test
    void typedLocals() {
        var json = trace("local").toJson().replace("\"text:local\"", "1");
        assertTrue(rejection(json).contains("display values"));
    }

    /** Gets the first validation diagnostic for malformed bytecode input.
     * @param json complete invalid record
     * @return underlying rejection reason */
    private static String rejection(String json) {
        var failure = assertThrows(IllegalArgumentException.class, () -> TraceRecord.fromJson(json));
        assertNotNull(failure.getCause());
        return failure.getCause().getMessage();
    }

    /** An exact legacy result can derive identity from traces. Approximation requires filter metadata. */
    @Test
    void traceOwnedIdentity() {
        var record = trace("root");
        var result = new TestResult(Strategy.DFS, 1, 0, 0, List.of(), List.of(), List.of(record), false);
        var exact = result.withRunMetadata(false, null, false);
        assertEquals(record.bytecodeEvidence().identity(), assertDoesNotThrow(exact::bytecodeIdentity));
        assertFalse(JsonParser.parseString(exact.toJson()).getAsJsonObject().has("bytecodeStorage"));
        assertThrows(
                IllegalArgumentException.class,
                () -> result.withRunMetadata(false, null, true).bytecodeIdentity());
    }

    /** A witness-free approximate run keeps occupancy and accepts an equal storage binding. */
    @Test
    void filterOwnership() {
        var identity = trace("root").bytecodeEvidence().identity();
        var result = new TestResult(Strategy.DFS, 1, 0, 0, List.of(), List.of(), List.of(), false)
                .withBytecodeStorage(new TestResult.BytecodeStorage(identity, 128, 2, 7));
        assertThrows(NullPointerException.class, () -> result.withBytecodeStorage(null));
        var copy = assertDoesNotThrow(
                () -> result.withBytecodeStorage(new TestResult.BytecodeStorage(identity, 128, 2, 7)));
        var json = JsonParser.parseString(copy.toJson()).getAsJsonObject();
        assertEquals("BITSTATE", json.get("storeType").getAsString());
        assertTrue(json.has("bytecodeStorage"));
        assertTrue(json.get("bytecodeStorage").isJsonObject());
        assertEquals(
                7, json.getAsJsonObject("bytecodeStorage").get("occupiedBits").getAsInt());
    }
}
