/** Registry of built-in invariant types. */
package dev.samhb.interleave.format.registry;

import com.google.gson.JsonObject;
import dev.samhb.interleave.core.CounterState;
import dev.samhb.interleave.core.DclState;
import dev.samhb.interleave.core.PairState;
import dev.samhb.interleave.core.PetersonState;
import dev.samhb.interleave.search.Invariant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Registry of built-in invariant types.
 * <p>
 * Maps invariant type names to factory functions that create the corresponding
 * {@link Invariant} lambdas. Each invariant type is tied to a specific state type.
 */
public final class InvariantRegistry {
    /** Factories. */
    private final Map<String, InvariantFactory> factories = new HashMap<>();
    /** Compat map. */
    private final Map<String, Set<String>> compatMap = new HashMap<>();

    /** Creates invariant registry from the supplied values. */
    public InvariantRegistry() {
        registerBuiltins();
    }

    /** Registers the supported built-in factories by their declarative names. */
    private void registerBuiltins() {
        // mutual_exclusion_peterson: cs_pcs (array of int) or thread0_cs_pc, thread1_cs_pc
        register(
                "mutual_exclusion_peterson",
                Set.of("peterson"),
                json -> {
                    int[] csPcs;
                    if (json.has("cs_pcs")) {
                        com.google.gson.JsonArray arr =
                                JsonHelper.getArray(json, "cs_pcs", "mutual_exclusion_peterson");
                        if (arr.size() < 2) {
                            throw new RegistryException(
                                    "Parameter 'cs_pcs' for mutual_exclusion_peterson must have at least 2 entries");
                        }
                        csPcs = new int[arr.size()];
                        for (int i = 0; i < arr.size(); i++) {
                            com.google.gson.JsonElement el = arr.get(i);
                            if (!el.isJsonPrimitive()
                                    || !el.getAsJsonPrimitive().isNumber()) {
                                throw new RegistryException("Entry in 'cs_pcs' must be an integer at index " + i);
                            }
                            try {
                                csPcs[i] = el.getAsJsonPrimitive()
                                        .getAsBigDecimal()
                                        .intValueExact();
                            } catch (ArithmeticException | NumberFormatException ex) {
                                throw new RegistryException(
                                        "Entry in 'cs_pcs' must be an in-range integer at index " + i, ex);
                            }
                        }
                    } else {
                        int t0Pc = JsonHelper.getInt(json, "thread0_cs_pc", "mutual_exclusion_peterson");
                        int t1Pc = JsonHelper.getInt(json, "thread1_cs_pc", "mutual_exclusion_peterson");
                        csPcs = new int[] {t0Pc, t1Pc};
                    }
                    return (state, config) -> {
                        PetersonState ps = (PetersonState) state;
                        List<Integer> pcs = config.programCounters();
                        if (csPcs.length != pcs.size() || csPcs.length != ps.threadCount()) {
                            throw new IllegalArgumentException("Thread count mismatch: invariant configured for "
                                    + csPcs.length + " thresholds, but configuration has " + pcs.size()
                                    + " program counters and state has " + ps.threadCount() + " threads");
                        }
                        int inCs = 0;
                        for (int i = 0; i < csPcs.length; i++) {
                            if (ps.flag(i) && pcs.get(i) >= csPcs[i]) {
                                inCs++;
                                if (inCs > 1) {
                                    return false;
                                }
                            }
                        }
                        return true;
                    };
                },
                "peterson");

        // counter_equals: expected int
        register(
                "counter_equals",
                Set.of("counter"),
                json -> {
                    int expected = JsonHelper.getInt(json, "expected", "counter_equals");
                    return (state, config) -> {
                        CounterState cs = (CounterState) state;
                        if (config.allTerminated()) {
                            return cs.counter() == expected;
                        }
                        return true;
                    };
                },
                "counter");

        // dcl_uninitialized_observed: no params
        register(
                "dcl_uninitialized_observed",
                Set.of("dcl"),
                json -> {
                    return (state, config) -> {
                        DclState ds = (DclState) state;
                        if (ds.observedInstance() != null && !ds.initialized()) {
                            return false;
                        }
                        return true;
                    };
                },
                "dcl");

        // torn_read: high_value, low_value
        register(
                "torn_read",
                Set.of("pair"),
                json -> {
                    int highValue = JsonHelper.getInt(json, "high_value", "torn_read");
                    int lowValue = JsonHelper.getInt(json, "low_value", "torn_read");
                    return (state, config) -> {
                        PairState ps = (PairState) state;
                        if (ps.hasObservation()) {
                            if (ps.observedHigh() == highValue && ps.observedLow() != lowValue) {
                                return false;
                            }
                        }
                        return true;
                    };
                },
                "pair");
    }

    /**
     * Registers an invariant type.
     *
     * @param typeName the invariant type name
     * @param compatibleStates the set of state types this invariant is compatible with
     * @param factory the factory function
     * @param primaryState the primary state type (for documentation)
     */
    public void register(String typeName, Set<String> compatibleStates, InvariantFactory factory, String primaryState) {
        factories.put(typeName, factory);
        compatMap.put(typeName, compatibleStates);
    }

    /**
     * Returns the set of registered invariant type names.
     * @return live mutable view of registered names; removals also remove their factories
     */
    public Set<String> typeNames() {
        return factories.keySet();
    }

    /**
     * Creates an invariant from the JSON object.
     *
     * @param invariantJson the JSON object containing {@code type} and type-specific params
     * @return the constructed {@link Invariant}
     * @throws RegistryException if the type is unknown or parameters are invalid
     */
    public Invariant create(JsonObject invariantJson) {
        if (invariantJson.get("type") == null || invariantJson.get("type").isJsonNull()) {
            throw new RegistryException("Invariant 'type' field is required");
        }
        if (!invariantJson.get("type").isJsonPrimitive()
                || !invariantJson.get("type").getAsJsonPrimitive().isString()) {
            throw new RegistryException("Invariant 'type' must be a string");
        }
        String type = invariantJson.get("type").getAsString();
        InvariantFactory factory = factories.get(type);
        if (factory == null) {
            throw new RegistryException(
                    "Unknown invariant type '" + type + "'. Registered types: " + factories.keySet());
        }
        return factory.create(invariantJson);
    }

    /**
     * Validates that the invariant type is compatible with the given state type.
     * @param invariantType registered invariant name
     * @param stateType expected shared-state implementation
     */
    public void validateCompatibility(String invariantType, String stateType) {
        Set<String> compat = compatMap.get(invariantType);
        if (compat == null) {
            throw new RegistryException("Unknown invariant type '" + invariantType + "'");
        }
        if (!compat.contains(stateType)) {
            throw new RegistryException("Invariant type '" + invariantType + "' (compatible with " + compat
                    + ") is not compatible with state type '" + stateType + "'");
        }
    }
}
