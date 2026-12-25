/** Exact primitive-wrapper descriptors, deterministic caches and owned boxed payloads. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.bytecode.BytecodeState.*;

import java.util.*;

/** Models only valueOf, the matching getter, equals and hashCode; no target callbacks. */
final class BytecodeWrappers {
    /** Modeled single primitive payload field. */
    static final BytecodeProgram.FieldId VALUE = new BytecodeProgram.FieldId("@Wrapper", "value", "primitive");
    /** Exact wrapper declaration and cache namespace; a negative namespace means uncached.
     * @param name simple java.lang name
     * @param primitive exact descriptor
     * @param getter exact unboxing name
     * @param namespace permanent constant subnamespace
     * @param low inclusive cache lower bound
     * @param high inclusive cache upper bound */
    record Kind(String name, String primitive, String getter, int namespace, int low, int high) {
        /** Names the trusted declaring class.
         * @return exact JVM internal owner */
        String owner() {
            return "java/lang/" + name;
        }
    }
    /** Fixed cache ranges; extended host-JVM caches never participate. */
    static final List<Kind> KINDS = List.of(
            new Kind("Integer", "I", "intValue", 2, -128, 127),
            new Kind("Boolean", "Z", "booleanValue", 3, 0, 1),
            new Kind("Byte", "B", "byteValue", 4, -128, 127),
            new Kind("Short", "S", "shortValue", 5, -128, 127),
            new Kind("Long", "J", "longValue", 6, -128, 127),
            new Kind("Character", "C", "charValue", 7, 0, 127),
            new Kind("Float", "F", "floatValue", -1, 0, -1),
            new Kind("Double", "D", "doubleValue", -1, 0, -1));
    /** Prevents construction of the registry. */
    private BytecodeWrappers() {}
    /** Finds explicit wrapper metadata.
     * @param owner internal class
     * @return selected wrapper, or null */
    static Kind kind(String owner) {
        return KINDS.stream().filter(k -> k.owner().equals(owner)).findFirst().orElse(null);
    }
    /** Checks the complete descriptor, not merely a matching method name.
     * @param id resolved declaration
     * @return whether supported */
    static boolean handles(BytecodeMethod.Id id) {
        if (id == null) return false;
        var k = kind(id.owner());
        if (k == null) return false;
        return (id.name() + id.descriptor()).equals("valueOf(" + k.primitive() + ")L" + k.owner() + ";")
                || (id.name() + id.descriptor()).equals(k.getter() + "()" + k.primitive())
                || (id.name() + id.descriptor()).equals("equals(Ljava/lang/Object;)Z")
                || (id.name() + id.descriptor()).equals("hashCode()I");
    }
    /** Preinstalls every reachable fixed cache with setup cells, never actor allocation identities.
     * @param program exact admitted calls
     * @param state before interpreted setup */
    static void install(BytecodeProgram program, BytecodeState state) {
        var setup = state.executions.get(SETUP);
        for (var k : KINDS)
            if (k.namespace() >= 0
                    && program.intrinsics.stream()
                            .anyMatch(id ->
                                    id.owner().equals(k.owner()) && id.name().equals("valueOf"))) {
                int count = k.high() - k.low() + 1, cells = 2 * count;
                if (cells > program.limits.setupHeapCells() - setup.cells)
                    throw BytecodeLoader.problem("LIMIT", "Wrapper cache exceeds setup cell allowance", null);
                for (int value = k.low(); value <= k.high(); value++) {
                    var object = new ObjectValue(k.owner());
                    object.initialized = true;
                    object.shared = true;
                    object.fields.put(VALUE, k.primitive().equals("J") ? new LongValue(value) : new Int(value));
                    state.heap.put(identity(k, value), object);
                }
                setup.cells += cells;
            }
    }
    /** Names a cache entry without colliding with String or empty-Throwable constants.
     * @param kind exact cache
     * @param value cached primitive
     * @return immutable constant identity */
    private static Ref identity(Kind kind, long value) {
        return new Ref(8, ((long) kind.namespace() << 32) | (value - kind.low()));
    }
    /** Produces cache identity or an owned fresh box with permanent allocator charges.
     * @param program resource limits
     * @param state owned heap
     * @param execution selected allocator
     * @param owner selected namespace
     * @param k exact wrapper
     * @param raw computational primitive argument
     * @return box or null after a cutoff */
    static Ref box(BytecodeProgram program, BytecodeState state, Execution execution, int owner, Kind k, Value raw) {
        long value = raw instanceof LongValue n ? n.value() : raw instanceof Int n ? n.value() : Long.MIN_VALUE;
        if (k.primitive().equals("Z")) value = value == 0 ? 0 : 1;
        if (k.primitive().equals("B") && (value < -128 || value > 127)
                || k.primitive().equals("C") && value < 0)
            throw new OpcodeExecutor.Trap("java/lang/ArrayIndexOutOfBoundsException", null);
        if (k.namespace() >= 0 && value >= k.low() && value <= k.high()) return identity(k, value);
        if (!OpcodeExecutor.reserve(program, execution, execution.frames.getLast(), owner, 2)) return null;
        var reference = new Ref(owner, execution.nextSequence++);
        var object = new ObjectValue(k.owner());
        object.initialized = true;
        object.shared = owner == SETUP;
        object.fields.put(VALUE, BytecodePrimitives.narrow(k.primitive(), raw));
        state.heap.put(reference, object);
        execution.allocations++;
        execution.cells += 2;
        return reference;
    }
    /** Applies Java wrapper equality/hash rules, including canonical NaNs and distinct signed zero.
     * @param value typed payload
     * @return Java wrapper hash */
    static int hash(Value value) {
        return switch (value) {
            case Int n -> n.value();
            case LongValue n -> Long.hashCode(n.value());
            case FloatBits n -> Float.floatToIntBits(Float.intBitsToFloat(n.bits()));
            case DoubleBits n -> Long.hashCode(Double.doubleToLongBits(Double.longBitsToDouble(n.bits())));
            default -> throw new IllegalStateException("Invalid wrapper payload");
        };
    }
    /** Compares payloads without invoking target methods or conflating different primitive families.
     * @param a first payload
     * @param b second payload
     * @return value equality under wrapper semantics */
    static boolean equal(Value a, Value b) {
        return a instanceof FloatBits && b instanceof FloatBits || a instanceof DoubleBits && b instanceof DoubleBits
                ? hash(a) == hash(b) && (a instanceof FloatBits || canonicalDouble(a) == canonicalDouble(b))
                : a.equals(b);
    }
    /** Canonicalizes NaNs only for Java wrapper equality and hashing.
     * @param value double payload
     * @return canonical Java wrapper bits */
    private static long canonicalDouble(Value value) {
        return Double.doubleToLongBits(Double.longBitsToDouble(((DoubleBits) value).bits()));
    }
}
