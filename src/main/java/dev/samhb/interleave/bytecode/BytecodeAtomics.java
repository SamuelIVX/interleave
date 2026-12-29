/** Finite sequentially consistent atomic payloads; no target JDK method executes on the host. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.bytecode.BytecodeState.*;

/** Owns exact descriptor admission and indivisible primitive/reference compare-and-set semantics. */
final class BytecodeAtomics {
    /** Prevents construction of this intrinsic utility. */
    private BytecodeAtomics() {}

    /** Maps only selected atomic classes to their modeled payload descriptor.
     * @param owner exact declaring internal name
     * @return payload descriptor, or null for unsupported classes */
    static String descriptor(String owner) {
        return switch (owner) {
            case "java/util/concurrent/atomic/AtomicInteger" -> "I";
            case "java/util/concurrent/atomic/AtomicBoolean" -> "Z";
            case "java/util/concurrent/atomic/AtomicReference" -> "Ljava/lang/Object;";
            default -> null;
        };
    }

    /** Tests the closed constructor/get/set/strong-CAS surface independently of host overloads.
     * @param id resolved declaration
     * @return whether implemented */
    static boolean handles(BytecodeMethod.Id id) {
        String type = descriptor(id.owner());
        if (type == null) return false;
        return switch (id.name()) {
            case "<init>" -> id.descriptor().equals("()V") || id.descriptor().equals("(" + type + ")V");
            case "get" -> id.descriptor().equals("()" + type);
            case "set" -> id.descriptor().equals("(" + type + ")V");
            case "getAndSet" -> id.descriptor().equals("(" + type + ")" + type);
            case "compareAndSet" -> id.descriptor().equals("(" + type + type + ")Z");
            case "getAndAdd", "addAndGet" -> type.equals("I") && id.descriptor().equals("(I)I");
            case "getAndIncrement", "incrementAndGet", "getAndDecrement", "decrementAndGet" ->
                type.equals("I") && id.descriptor().equals("()I");
            default -> false;
        };
    }

    /** Finds the atomic base whose one payload cell an allocation must reserve.
     * @param hierarchy closed metadata
     * @param type concrete allocation type
     * @return base declaration, or null for a non-atomic object */
    static String base(BytecodeHierarchy hierarchy, String type) {
        return hierarchy.ancestors(type).stream()
                .filter(owner -> descriptor(owner) != null)
                .findFirst()
                .orElse(null);
    }

    /** Names an ordinary typed heap field so aliases, snapshots and keys use existing machinery.
     * @param owner selected atomic declaration
     * @return exact modeled payload identity */
    static BytecodeProgram.FieldId payload(String owner) {
        return new BytecodeProgram.FieldId("@" + owner, "value", descriptor(owner));
    }

    /** Executes one two-fuel invocation after preflight; reference equality is modeled identity.
     * @param state owned heap
     * @param call fully resolved invocation
     * @return typed result, or null for void */
    static Value execute(BytecodeState state, BytecodeIntrinsics.Call call) {
        var object = OpcodeExecutor.object(state, call.receiver());
        var id = call.method();
        var field = payload(id.owner());
        var args = call.arguments();
        String name = id.name();
        if (name.equals("get")) return object.fields.get(field);
        if (name.equals("getAndSet")) {
            var previous = object.fields.get(field);
            object.fields.put(field, BytecodePrimitives.narrow(field.descriptor(), args.getFirst()));
            return previous;
        }
        if (name.equals("getAndAdd")
                || name.equals("addAndGet")
                || name.equals("getAndIncrement")
                || name.equals("incrementAndGet")
                || name.equals("getAndDecrement")
                || name.equals("decrementAndGet")) {
            int previous = ((Int) object.fields.get(field)).value();
            int delta = switch (name) {
                case "getAndAdd", "addAndGet" -> ((Int) args.getFirst()).value();
                case "getAndIncrement", "incrementAndGet" -> 1;
                default -> -1;
            };
            int updated = previous + delta;
            object.fields.put(field, new Int(updated));
            return new Int(name.startsWith("getAnd") ? previous : updated);
        }
        if (name.equals("compareAndSet")) {
            var expected = BytecodePrimitives.narrow(field.descriptor(), args.getFirst());
            if (!object.fields.get(field).equals(expected)) return new Int(0);
            object.fields.put(field, BytecodePrimitives.narrow(field.descriptor(), args.get(1)));
            return new Int(1);
        }
        object.fields.put(
                field,
                args.isEmpty()
                        ? BytecodePrimitives.zero(field.descriptor())
                        : BytecodePrimitives.narrow(field.descriptor(), args.getFirst()));
        if (name.equals("<init>")) object.initialized = true;
        return null;
    }
}
