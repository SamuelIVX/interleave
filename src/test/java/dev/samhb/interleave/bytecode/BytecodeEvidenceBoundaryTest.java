/** Checks the public evidence records at the boundary between trace producers and replay. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.core.BytecodeEvidence;
import dev.samhb.interleave.core.BytecodeEvidence.*;
import dev.samhb.interleave.core.BytecodeEvidence.Actor;
import dev.samhb.interleave.core.BytecodeEvidence.Check;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class BytecodeEvidenceBoundaryTest {
    private static final String DIGEST = "a".repeat(64);
    private static final BytecodeLocation SITE = new BytecodeLocation("Fixture", "run", "()V", 0);
    private static final Method RUN = new Method("Fixture", "run", "()V");
    private static final List<Actor> ACTORS = List.of(new Actor(0, RUN));
    private static final Snapshot ROOT = new Snapshot(DIGEST, Map.of(), Map.of(), List.of());
    private static final Terminal DONE = new Terminal("COMPLETED", -1, null, null, null, List.of(), null);

    /** A position needs every component of the method identity, including the overload descriptor. */
    @Test
    void locationRequiresCompleteIdentity() {
        assertThrows(NullPointerException.class, () -> new BytecodeLocation(null, "run", "()V", 0));
        assertThrows(NullPointerException.class, () -> new BytecodeLocation("Fixture", null, "()V", 0));
        assertThrows(NullPointerException.class, () -> new BytecodeLocation("Fixture", "run", null, 0));
        // Missing components take precedence over empty components.
        assertThrows(NullPointerException.class, () -> new BytecodeLocation("", null, "()V", 0));
        assertThrows(NullPointerException.class, () -> new BytecodeLocation("Fixture", "", null, 0));
        assertThrows(IllegalArgumentException.class, () -> new BytecodeLocation("", "run", "()V", 0));
        assertThrows(IllegalArgumentException.class, () -> new BytecodeLocation("Fixture", "", "()V", 0));
        assertThrows(IllegalArgumentException.class, () -> new BytecodeLocation("Fixture", "run", "", 0));
    }

    /** A missing entry method takes precedence over invalid actor numbering or observer timing. */
    @Test
    void declarationsRequireMethods() {
        assertThrows(IllegalArgumentException.class, () -> new Method("", "run", "()V"));
        assertThrows(IllegalArgumentException.class, () -> new Method("Fixture", "", "()V"));
        assertThrows(IllegalArgumentException.class, () -> new Method("Fixture", "run", ""));
        assertThrows(NullPointerException.class, () -> new Actor(-1, null));
        assertThrows(NullPointerException.class, () -> new Check(null, "NEVER"));
    }

    /** Preserve both strategy names so a fallback cannot masquerade as an admitted reduction.
     * @param requested chosen search
     * @param effective actual search
     * @param fallback explanation for a rejected reduction
     * @param bound CBS preemption allowance
     * @return current single-actor identity */
    private static Identity strategy(String requested, String effective, String fallback, Integer bound) {
        return new Identity(
                DIGEST,
                "BYTECODE-SC-6",
                "Fixture",
                ACTORS,
                List.of(),
                BytecodeLimits.defaults(),
                "BATCHED",
                requested,
                effective,
                fallback,
                bound);
    }

    /** Only dense actor lists with one to eight original declarations identify a program. */
    @Test
    void actorTableIsDenseAndBounded() {
        var eight = assertDoesNotThrow(() -> IntStream.range(0, 8)
                .mapToObj(i -> new Actor(i, new Method("Fixture", "run" + i, "()V")))
                .toList());
        var full = assertDoesNotThrow(
                () -> identity(DIGEST, "BYTECODE-SC-6", "Fixture", eight, BytecodeLimits.defaults()));
        assertEquals(eight, full.actors());
        assertThrows(IllegalArgumentException.class, () -> new Actor(8, RUN));
        for (var invalid :
                List.of(List.<Actor>of(), List.of(new Actor(1, RUN)), List.of(new Actor(0, RUN), new Actor(0, RUN)))) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> identity(DIGEST, "BYTECODE-SC-6", "Fixture", invalid, BytecodeLimits.defaults()));
        }
    }

    /** Construct a DFS identity with supplied artifact metadata.
     * @param digest artifact digest
     * @param profile bytecode model version
     * @param model selected model name
     * @param actors original declarations
     * @param limits execution allowances
     * @return validated identity */
    private static Identity identity(
            String digest, String profile, String model, List<Actor> actors, BytecodeLimits limits) {
        return new Identity(digest, profile, model, actors, List.of(), limits, "BATCHED", "DFS", "DFS", null);
    }

    /** Every trace identifies the artifact, model, profile and resource allowances. */
    @Test
    void identityRequiresArtifactMetadata() {
        var limits = BytecodeLimits.defaults();
        assertThrows(IllegalArgumentException.class, () -> identity("bad", "BYTECODE-SC-6", "Fixture", ACTORS, limits));
        assertThrows(IllegalArgumentException.class, () -> identity(DIGEST, "", "Fixture", ACTORS, limits));
        assertThrows(IllegalArgumentException.class, () -> identity(DIGEST, "BYTECODE-SC-6", "", ACTORS, limits));
        assertThrows(NullPointerException.class, () -> identity(DIGEST, "BYTECODE-SC-6", "Fixture", ACTORS, null));
        assertThrows(IllegalArgumentException.class, () -> strategy("DPOR", "DFS", "  ", null));
        assertThrows(IllegalArgumentException.class, () -> strategy("CONTEXT_BOUNDED", "CONTEXT_BOUNDED", null, -1));
    }

    /** A transition includes at least one real operation with a valid compiler line and opcode. */
    @Test
    void operationsRetainTheirSite() {
        var op = assertDoesNotThrow(() -> new Operation(SITE, 1, "RETURN", "OPCODE"));
        assertDoesNotThrow(() -> new Transition(7, List.of(op)));
        assertThrows(IllegalArgumentException.class, () -> new Transition(0, List.of()));
        assertThrows(NullPointerException.class, () -> new Operation(null, 1, "RETURN", "OPCODE"));
        assertThrows(IllegalArgumentException.class, () -> new Operation(SITE, 1, "UNKNOWN", "OPCODE"));
    }

    /** Snapshots distinguish missing text from valid raw values and identify every heap object. */
    @Test
    void snapshotsRejectMissingIdentity() {
        assertThrows(NullPointerException.class, () -> new Value("TEXT", null));
        assertThrows(IllegalArgumentException.class, () -> new Value("TEXT", ""));
        assertThrows(IllegalArgumentException.class, () -> new Snapshot("bad", Map.of(), Map.of(), List.of()));
        assertDoesNotThrow(() -> new ObjectState("object", "Fixture", true, true, 7, 1));
        assertDoesNotThrow(() -> new ObjectState("object", "Fixture", true, true, -2, 0));
        assertThrows(IllegalArgumentException.class, () -> new ObjectState("", "Fixture", true, true, -2, 0));
        assertThrows(IllegalArgumentException.class, () -> new ObjectState("object", "", true, true, -2, 0));
    }

    /** A failure needs its original frame and observers need a check declaration and location. */
    @Test
    void failuresRetainProvenance() {
        var check = new Method("Fixture", "valid", "()Z");
        assertThrows(IllegalArgumentException.class, () -> new Fault("", SITE, List.of(SITE)));
        assertThrows(IllegalArgumentException.class, () -> new Fault("Error", SITE, List.of()));
        assertThrows(NullPointerException.class, () -> new Fault("Error", null, List.of(SITE)));
        assertThrows(NullPointerException.class, () -> new CheckFailure("FALSE", null, SITE, null, null));
        assertThrows(NullPointerException.class, () -> new CheckFailure("FALSE", check, null, null, null));
    }

    /** Actor seven may own or wait for a monitor and may report a terminal fault. */
    @Test
    void finalActorIsRepresentable() {
        assertDoesNotThrow(() -> new Wait(7, 0, "lock", 1));
        assertDoesNotThrow(() -> new Wait(0, 7, "lock", 1));
        assertThrows(IllegalArgumentException.class, () -> new Wait(0, 1, "", 1));
        var fault = new Fault("Error", SITE, List.of(SITE));
        assertDoesNotThrow(() -> new Terminal("UNCAUGHT_EXCEPTION", 7, fault, null, null, List.of(), null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new Terminal("UNCAUGHT_EXCEPTION", 7, null, null, null, List.of(), null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new Terminal("COMPLETED", -1, null, null, null, List.of(), "MAX_TIME"));
    }

    /** The observer and setup owner codes are distinct from invalid negative actor IDs. */
    @Test
    void cutoffPreservesOwnerAndExactDemand() {
        for (int owner : List.of(-4, -1, 7)) {
            var cutoff = assertDoesNotThrow(() -> new Cutoff("HEAP_CELLS", SITE, 1, 9007199254740991L, 0, owner));
            assertEquals(owner, cutoff.budgetOwner());
        }
        for (int invalid : List.of(-5, -3, -2, 8)) {
            assertThrows(IllegalArgumentException.class, () -> new Cutoff("HEAP_CELLS", SITE, 1, 2, 0, invalid));
        }
        assertThrows(IllegalArgumentException.class, () -> new Cutoff("HEAP_CELLS", SITE, 1, 9007199254740992L, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new Cutoff("", SITE, 1, 1, 0, 0));
        assertThrows(NullPointerException.class, () -> new Cutoff("HEAP_CELLS", null, 1, 1, 0, 0));
    }

    /** A current trace requires its declared identity and primary observation. */
    @Test
    void evidenceRequiresIdentityAndVerdict() {
        var dfs = strategy("DFS", "DFS", null, null);
        assertThrows(
                NullPointerException.class, () -> new BytecodeEvidence(3, null, List.of(), List.of(ROOT), DONE, null));
        assertThrows(
                NullPointerException.class, () -> new BytecodeEvidence(3, dfs, List.of(), List.of(ROOT), null, null));
        var legacy = identity(DIGEST, "BYTECODE-SC-1", "Fixture", ACTORS, BytecodeLimits.defaults());
        assertThrows(
                NullPointerException.class,
                () -> new BytecodeEvidence(3, legacy, List.of(), List.of(ROOT), null, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new BytecodeEvidence(3, legacy, List.of(), List.of(ROOT), DONE, null));
    }

    /** Only admitted DPOR can report a certificate contradiction in either observation. */
    @Test
    void certificateAbortRequiresAdmittedDpor() {
        var abort = new Terminal("INTERRUPTED", -1, null, null, null, List.of(), "DPOR_CERTIFICATE_CONTRADICTION");
        var admitted = strategy("DPOR", "DPOR", null, null);
        var fallback = strategy("DPOR", "DFS", "CYCLIC_CALL_GRAPH", null);
        var dfs = strategy("DFS", "DFS", null, null);
        assertDoesNotThrow(() -> new BytecodeEvidence(5, admitted, List.of(), List.of(ROOT), abort, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new BytecodeEvidence(5, fallback, List.of(), List.of(ROOT), abort, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new BytecodeEvidence(3, dfs, List.of(), List.of(ROOT), DONE, abort));
    }

    /** A preemption cutoff occurs only after spending the full allowance. */
    @Test
    void cutoffRequiresExhaustedBound() {
        var cbs = strategy("CONTEXT_BOUNDED", "CONTEXT_BOUNDED", null, 1);
        var spent = new Cutoff("PREEMPTION_BOUND", SITE, 1, 1, 0, 0);
        var available = new Cutoff("PREEMPTION_BOUND", SITE, 1, 1, 1, 0);
        var stopped = new Terminal("CUTOFF", 0, null, spent, null, List.of(), null);
        var premature = new Terminal("CUTOFF", 0, null, available, null, List.of(), null);
        assertDoesNotThrow(() -> new BytecodeEvidence(4, cbs, List.of(), List.of(ROOT), stopped, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new BytecodeEvidence(4, cbs, List.of(), List.of(ROOT), premature, null));
    }

    /** Legacy evidence accepts ordinary instructions but cannot represent intrinsic execution. */
    @Test
    void legacyEventsRespectSchema() {
        var legacy = identity(DIGEST, "BYTECODE-SC-1", "Fixture", ACTORS, BytecodeLimits.defaults());
        var ordinary = new Transition(0, List.of(new Operation(SITE, 1, "RETURN", "OPCODE")));
        var intrinsic = new Transition(0, List.of(new Operation(SITE, 1, "INVOKEVIRTUAL", "INTRINSIC_BODY")));
        assertDoesNotThrow(() -> new BytecodeEvidence(1, legacy, List.of(ordinary), List.of(ROOT, ROOT), DONE, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new BytecodeEvidence(1, legacy, List.of(intrinsic), List.of(ROOT, ROOT), DONE, null));
    }
}
