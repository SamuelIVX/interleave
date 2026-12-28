/** Public evidence-constructor ownership contracts, without compilation, search or host clocks. */
package dev.samhb.interleave.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.bytecode.BytecodeLimits;
import dev.samhb.interleave.bytecode.BytecodeLocation;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Synthetic DTO fixtures test transport validation; they are not authenticated replay witnesses. */
class BytecodeEvidenceOwnershipTest {
    /** New schemas require observer ownership in both original and replay terminal payloads.
     * @param version supported owner-aware schema */
    @ParameterizedTest
    @ValueSource(ints = {2, 3, 4})
    void observerCutoffsRequireObserverOwnership(int version) {
        var valid = observer(-4);
        assertDoesNotThrow(() -> evidence(version, valid, valid));
        for (Integer owner : new Integer[] {null, -1, 0, 1, 7}) {
            var invalid = observer(owner);
            assertThrows(
                    IllegalArgumentException.class, () -> evidence(version, invalid, null), "Original owner=" + owner);
            assertThrows(
                    IllegalArgumentException.class, () -> evidence(version, valid, invalid), "Replay owner=" + owner);
        }
    }

    /** Actor stops retain allocator/setup/dynamic-thread ownership (0..7 or -1) while excluding absent, observer, and out-of-range owners.
     * @param version supported owner-aware schema */
    @ParameterizedTest
    @ValueSource(ints = {2, 3, 4})
    void actorCutoffsRequireDeclaredOrSetupOwnership(int version) {
        var valid = actor(0);
        for (Integer owner : new Integer[] {null, -4}) {
            var invalid = actor(owner);
            assertThrows(
                    IllegalArgumentException.class, () -> evidence(version, invalid, null), "Original owner=" + owner);
            assertThrows(
                    IllegalArgumentException.class, () -> evidence(version, valid, invalid), "Replay owner=" + owner);
        }
        assertThrows(IllegalArgumentException.class, () -> actor(8));
    }

    /** Valid ownership stays accepted across legacy and current public constructor shapes.
     * @param version supported schema */
    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4})
    void validCutoffOwnersRemainAccepted(int version) {
        for (var terminal : List.of(observer(-4), actor(0), actor(-1), actor(1), actor(7))) {
            var original = assertDoesNotThrow(() -> evidence(version, terminal, null));
            var replayed = assertDoesNotThrow(() -> evidence(version, terminal, terminal));
            assertEquals(terminal, original.terminal());
            assertEquals(terminal, replayed.replayObservation());
        }
    }

    /** Schema1's absent owner remains compatible; no owner is invented for legacy payloads. */
    @Test
    void legacyOwnerOmissionRemainsCompatible() {
        for (var terminal : List.of(observer(null), actor(null))) {
            var evidence = assertDoesNotThrow(() -> evidence(1, terminal, terminal));
            var cutoff = terminal.cutoff() != null
                    ? terminal.cutoff()
                    : terminal.check().cutoff();
            assertNull(cutoff.budgetOwner());
            assertEquals(terminal, evidence.replayObservation());
        }
    }

    /** Ordinary completion and observer values/errors without cutoffs require no resource owner.
     * @param version supported schema */
    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4})
    void nonCutoffTerminalsDoNotRequireOwners(int version) {
        var location = new BytecodeLocation("Fixture", "check", "()Z", 0);
        var method = new BytecodeEvidence.Method("Fixture", "check", "()Z");
        var falseCheck = new BytecodeEvidence.CheckFailure("FALSE", method, location, null, null);
        var fault = new BytecodeEvidence.Fault("java/lang/ArithmeticException", location, List.of(location));
        var errorCheck = new BytecodeEvidence.CheckFailure("ERROR", method, location, fault, null);
        var completed = new BytecodeEvidence.Terminal("COMPLETED", -1, null, null, null, List.of(), null);
        var failed = new BytecodeEvidence.Terminal("CHECK_FALSE", -1, null, null, falseCheck, List.of(), null);
        var error = new BytecodeEvidence.Terminal("OBSERVER_ERROR", -1, null, null, errorCheck, List.of(), null);
        for (var terminal : List.of(completed, failed, error))
            assertDoesNotThrow(() -> evidence(version, terminal, terminal));
    }

    /** Constructs an actor cutoff with separate permanent budget ownership.
     * @param owner allocator/setup/observer owner, or absent legacy owner
     * @return otherwise valid actor-limit payload */
    private static BytecodeEvidence.Terminal actor(Integer owner) {
        var location = new BytecodeLocation("Fixture", "actor", "()V", 0);
        var cutoff = new BytecodeEvidence.Cutoff("HEAP_CELLS", location, 1, 1, 0, owner);
        return new BytecodeEvidence.Terminal("CUTOFF", 0, null, cutoff, null, List.of(), null);
    }

    /** Constructs an observer resource stop; the enclosing constructor enforces owner compatibility.
     * @param owner explicit observer/actor/setup owner, or absent legacy owner
     * @return otherwise valid observer-limit payload */
    private static BytecodeEvidence.Terminal observer(Integer owner) {
        var location = new BytecodeLocation("Fixture", "check", "()Z", 0);
        var method = new BytecodeEvidence.Method("Fixture", "check", "()Z");
        var cutoff = new BytecodeEvidence.Cutoff("INSTRUCTION_FUEL", location, 1, 1, 0, owner);
        var check = new BytecodeEvidence.CheckFailure("LIMIT", method, location, null, cutoff);
        return new BytecodeEvidence.Terminal("OBSERVER_LIMIT", -1, null, null, check, List.of(), null);
    }

    /** Builds schema-compatible container metadata independently of target execution.
     * @param version supported legacy/owner-aware schema
     * @param terminal original terminal under validation
     * @param replay optional independent replay terminal under validation
     * @return validated evidence container
     * @throws IllegalArgumentException for invalid ownership */
    private static BytecodeEvidence evidence(
            int version, BytecodeEvidence.Terminal terminal, BytecodeEvidence.Terminal replay) {
        String profile = version == 1 ? "BYTECODE-SC-2" : version == 2 ? "BYTECODE-SC-4" : "BYTECODE-SC-5";
        String strategy = version == 4 ? "CONTEXT_BOUNDED" : "DFS";
        var actor = new BytecodeEvidence.Actor(0, new BytecodeEvidence.Method("Fixture", "actor", "()V"));
        var check = new BytecodeEvidence.Check(new BytecodeEvidence.Method("Fixture", "check", "()Z"), "ALWAYS");
        var identity = new BytecodeEvidence.Identity(
                "0".repeat(64),
                profile,
                "Fixture",
                List.of(actor),
                List.of(check),
                BytecodeLimits.defaults(),
                "BATCHED",
                strategy,
                strategy,
                null,
                version == 4 ? 0 : null);
        var snapshot = new BytecodeEvidence.Snapshot("0".repeat(64), Map.of(), Map.of(), List.of());
        return new BytecodeEvidence(version, identity, List.of(), List.of(snapshot), terminal, replay);
    }
}
