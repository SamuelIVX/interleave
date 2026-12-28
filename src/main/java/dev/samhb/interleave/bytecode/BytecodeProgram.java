/**
 * Immutable frozen bytecode artifact and interpreted setup snapshot.
 */
package dev.samhb.interleave.bytecode;

import java.util.*;

/**
 * Closed validated metadata, constructed only by the metadata-only loader.
 */
public final class BytecodeProgram {
    /**
     * Field identity.
     * @param owner declaring internal class
     * @param name field name
     * @param descriptor field type
     */
    record FieldId(String owner, String name, String descriptor) implements Comparable<FieldId> {
        /**
         * Stable field ordering without diagnostic string identity.
         * @param other another field
         * @return lexicographic identity ordering
         */
        @Override
        public int compareTo(FieldId other) {
            int order = owner.compareTo(other.owner);
            if (order == 0) order = name.compareTo(other.name);
            return order != 0 ? order : descriptor.compareTo(other.descriptor);
        }
    }
    /**
     * Field declaration.
     * @param id complete field identity
     * @param flags declaration flags, including volatile
     * @param initial typed initial value
     */
    record Field(FieldId id, int flags, BytecodeState.Value initial) {}
    /**
     * Declared observer metadata for separately budgeted pure execution.
     * @param method observer identity
     * @param always initial/transition versus final observation
     */
    record Check(BytecodeMethod.Id method, boolean always) {}
    /**
     * Validated model binary name in internal notation.
     */
    final String model;
    /**
     * Full reachable method metadata.
     */
    final Map<BytecodeMethod.Id, BytecodeMethod> methods;
    /**
     * Validated fields.
     */
    final Map<FieldId, Field> fields;
    /**
     * Dense original actor entry points.
     */
    final List<BytecodeMethod.Id> actors;
    /**
     * Deterministically ordered check declarations.
     */
    final List<Check> checks;
    /**
     * Class-monitor identity order.
     */
    final List<String> classes;
    /**
     * Immutable limits.
     */
    final BytecodeLimits limits;
    /**
     * Frozen exact-byte artifact identity.
     */
    private final String digest;
    /**
     * Never exposed directly; every execution receives its own copy.
     */
    private final BytecodeState setup;
    /** Frozen member resolution and reference assignability. */
    final BytecodeHierarchy hierarchy;
    /** Frozen admitted trusted targets, including inherited interface implementations. */
    final Set<BytecodeMethod.Id> intrinsics;
    /** Sorted deterministic literal identities in the constant namespace. */
    final Map<String, BytecodeState.Ref> strings;
    /** Synthesized lambda closure definitions keyed by callsite location. */
    final Map<BytecodeLocation, BytecodeLambda.Site> lambdaSites;

    /**
     * Freezes metadata and the optional construction-time snapshot.
     * @param model selected internal name
     * @param methods validated reachable methods
     * @param fields validated declarations
     * @param actors dense actor entries
     * @param checks ordered observer entries
     * @param classes sorted application names
     * @param limits immutable resource profile
     * @param digest exact artifact digest
     * @param intrinsics exact admitted trusted targets from closed dispatch validation
     * @param hierarchy frozen metadata-only resolution
     * @param setup interpreted setup snapshot, null only during private loading
     */
    BytecodeProgram(
            String model,
            Map<BytecodeMethod.Id, BytecodeMethod> methods,
            Map<FieldId, Field> fields,
            List<BytecodeMethod.Id> actors,
            List<Check> checks,
            List<String> classes,
            BytecodeLimits limits,
            String digest,
            BytecodeState setup,
            BytecodeHierarchy hierarchy,
            Set<BytecodeMethod.Id> intrinsics) {
        this(model, methods, fields, actors, checks, classes, limits, digest, setup, hierarchy, intrinsics, Map.of());
    }

    /**
     * Freezes metadata, synthesized lambda sites, and the optional construction-time snapshot.
     * @param model selected internal name
     * @param methods validated reachable methods
     * @param fields validated declarations
     * @param actors dense actor entries
     * @param checks ordered observer entries
     * @param classes sorted application names
     * @param limits immutable resource profile
     * @param digest exact artifact digest
     * @param intrinsics exact admitted trusted targets from closed dispatch validation
     * @param hierarchy frozen metadata-only resolution
     * @param setup interpreted setup snapshot, null only during private loading
     * @param lambdaSites synthesized lambda closure sites keyed by callsite location
     */
    BytecodeProgram(
            String model,
            Map<BytecodeMethod.Id, BytecodeMethod> methods,
            Map<FieldId, Field> fields,
            List<BytecodeMethod.Id> actors,
            List<Check> checks,
            List<String> classes,
            BytecodeLimits limits,
            String digest,
            BytecodeState setup,
            BytecodeHierarchy hierarchy,
            Set<BytecodeMethod.Id> intrinsics,
            Map<BytecodeLocation, BytecodeLambda.Site> lambdaSites) {
        this.hierarchy = hierarchy;
        this.intrinsics = Set.copyOf(intrinsics);
        this.strings = BytecodeStrings.identities(methods, fields, this.intrinsics);
        this.lambdaSites = Map.copyOf(lambdaSites);
        this.model = model;
        this.methods = Map.copyOf(methods);
        this.fields = Map.copyOf(fields);
        this.actors = List.copyOf(actors);
        this.checks = List.copyOf(checks);
        this.classes = List.copyOf(classes);
        this.limits = limits;
        this.digest = digest;
        this.setup = setup == null ? null : setup.copy();
    }

    /**
     * Returns the exact frozen manifest fingerprint.
     * @return exact frozen class-manifest digest
     */
    public String artifactDigest() {
        return digest;
    }

    /** Version of the admitted language, intrinsic costs and sequentially consistent execution profile. */
    static final String PROFILE_VERSION = "BYTECODE-SC-5";

    /** Returns the frozen execution-profile version used to authenticate evidence.
     * @return bounded sequentially consistent profile identifier */
    public String profileVersion() {
        return profileVersion(intrinsics, BytecodeClinit.hasExecutableClinit(methods));
    }

    /** Selects an additive atomic profile while preserving existing artifact fingerprints.
     * @param intrinsics closed admitted platform operations
     * @return exact semantic profile identifier */
    static String profileVersion(Set<BytecodeMethod.Id> intrinsics) {
        return intrinsics.stream().anyMatch(BytecodeAtomics::handles) ? "BYTECODE-SC-6" : PROFILE_VERSION;
    }

    /** Selects an additive profile when admitted executable static initializers are present.
     * @param intrinsics closed admitted platform operations
     * @param executableClinit whether at least one admitted non-empty {@code <clinit>} is loaded
     * @return exact semantic profile identifier */
    static String profileVersion(Set<BytecodeMethod.Id> intrinsics, boolean executableClinit) {
        return executableClinit ? "BYTECODE-SC-7" : profileVersion(intrinsics);
    }

    /** Returns the immutable selected execution allowances.
     * @return validated per-owner limits */
    public BytecodeLimits limits() {
        return limits;
    }

    /** Returns the selected model's binary class name, independent of the class-directory path.
     * @return selected fixture binary name */
    public String modelClass() {
        return model.replace('/', '.');
    }

    /**
     * Creates an isolated post-setup state with fresh actor frames.
     * @return isolated post-setup state with independent actor frames
     */
    BytecodeState initialState() {
        var state = Objects.requireNonNull(setup, "Setup is not complete").copy();
        for (int id = 0; id < actors.size(); id++)
            state.start(id, methods.get(actors.get(id)), List.of(BytecodeState.FIXTURE));
        return state;
    }
}
