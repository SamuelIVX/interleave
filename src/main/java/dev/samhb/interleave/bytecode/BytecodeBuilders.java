/** Actor-exclusive StringBuilder payloads; admission proves absence of target publication. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.bytecode.BytecodeState.*;

import java.util.Set;

/** Models logical UTF-16 capacity, permanent allocator charging and immutable String results. */
final class BytecodeBuilders {
    /** Exact bounded builder descriptors, independent of host overloads. */
    private static final Set<String> METHODS = Set.of(
            "<init>()V",
            "<init>(I)V",
            "<init>(Ljava/lang/String;)V",
            "append(I)Ljava/lang/StringBuilder;",
            "append(J)Ljava/lang/StringBuilder;",
            "append(Z)Ljava/lang/StringBuilder;",
            "append(C)Ljava/lang/StringBuilder;",
            "append(Ljava/lang/String;)Ljava/lang/StringBuilder;",
            "length()I",
            "toString()Ljava/lang/String;");
    /** Prevents construction of this owned-payload utility. */
    private BytecodeBuilders() {}
    /** Checks the selected builder overloads.
     * @param id exact declaration
     * @return whether implemented */
    static boolean handles(BytecodeMethod.Id id) {
        return id != null
                && id.owner().equals("java/lang/StringBuilder")
                && METHODS.contains(id.name() + id.descriptor());
    }
    /** Names a logical UTF-16 builder payload field.
     * @param name internal payload member
     * @return deterministic synthetic field */
    private static BytecodeProgram.FieldId slot(String name) {
        return new BytecodeProgram.FieldId("@StringBuilder", name, "I");
    }
    /** Reads current UTF-16 units without target callbacks.
     * @param state modeled heap
     * @param reference initialized builder
     * @return exact contents */
    static String text(BytecodeState state, Ref reference) {
        var object = OpcodeExecutor.object(state, reference);
        int length = ((Int) object.fields.get(slot("length"))).value();
        var units = new char[length];
        for (int i = 0; i < length; i++) units[i] = (char) ((Int) object.fields.get(slot("unit" + i))).value();
        return new String(units);
    }
    /** Derives the exact construction/append result without committing payload or accounting.
     * @param state committed heap
     * @param call selected call
     * @return result text
     * @throws OpcodeExecutor.Trap for null String construction */
    static String result(BytecodeState state, BytecodeIntrinsics.Call call) {
        var id = call.method();
        var args = call.arguments();
        if (id.name().equals("<init>"))
            return id.descriptor().equals("(Ljava/lang/String;)V")
                    ? BytecodeStrings.text(state, (Ref) args.getFirst())
                    : "";
        String before = text(state, call.receiver());
        if (!id.name().equals("append")) return before;
        Value value = args.getFirst();
        String suffix = id.descriptor().startsWith("(L")
                ? value.equals(NULL) ? "null" : BytecodeStrings.text(state, (Ref) value)
                : BytecodeIntrinsics.converted(id.descriptor().charAt(1), value);
        return before + suffix;
    }

    /** Counts result units without concatenating the current contents and suffix.
     * @param state committed payloads
     * @param call selected operation
     * @return UTF-16 length after the operation
     * @throws OpcodeExecutor.Trap for null String construction */
    static int length(BytecodeState state, BytecodeIntrinsics.Call call) {
        var id = call.method();
        var args = call.arguments();
        if (id.name().equals("<init>"))
            return id.descriptor().equals("(Ljava/lang/String;)V")
                    ? BytecodeStrings.length(state, (Ref) args.getFirst())
                    : 0;
        int before = ((Int) OpcodeExecutor.object(state, call.receiver()).fields.get(slot("length"))).value();
        if (!id.name().equals("append")) return before;
        Value value = args.getFirst();
        return before
                + (id.descriptor().startsWith("(L")
                        ? value.equals(NULL) ? 4 : BytecodeStrings.length(state, (Ref) value)
                        : BytecodeIntrinsics.converted(id.descriptor().charAt(1), value)
                                .length());
    }
    /** Applies one local builder body only after the complete fuel preflight.
     * @param program resource limits/constants
     * @param state owned heap
     * @param execution selected caller
     * @param owner caller namespace
     * @param call selected operation
     * @return result or null for void/cutoff */
    static Value execute(
            BytecodeProgram program,
            BytecodeState state,
            Execution execution,
            int owner,
            BytecodeIntrinsics.Call call) {
        var object = OpcodeExecutor.object(state, call.receiver());
        String name = call.method().name();
        if (name.equals("length")) return object.fields.get(slot("length"));
        int length = length(state, call);
        if (name.equals("toString")) {
            if (length == 0) return program.strings.get("");
            if (!BytecodeStrings.reserve(program, execution, owner, length)) return null;
            return BytecodeStrings.allocate(program, state, execution, owner, text(state, call.receiver()));
        }
        int capacity;
        if (name.equals("<init>")) {
            capacity = switch (call.method().descriptor()) {
                case "()V" -> 16;
                case "(I)V" -> ((Int) call.arguments().getFirst()).value();
                default -> length + 16;
            };
            if (capacity < 0) throw new OpcodeExecutor.Trap("java/lang/NegativeArraySizeException", null);
        } else {
            int old = ((Int) object.fields.get(slot("capacity"))).value();
            capacity = length <= old ? old : Math.max(2 * old + 2, length);
        }
        int allocator = call.receiver().owner();
        var charged = state.executions.get(allocator);
        var frame = execution.frames.getLast();
        if (capacity > program.limits.maxStringLength()) {
            OpcodeExecutor.cutoff(
                    execution,
                    frame,
                    allocator,
                    "STRING_LENGTH",
                    program.limits.maxStringLength(),
                    capacity,
                    program.limits.maxStringLength());
            return null;
        }
        int old = name.equals("<init>") ? 0 : ((Int) object.fields.get(slot("capacity"))).value(),
                extra = capacity - old;
        int limit = allocator == SETUP ? program.limits.setupHeapCells() : program.limits.actorHeapCells();
        if (extra > limit - charged.cells) {
            OpcodeExecutor.cutoff(execution, frame, allocator, "HEAP_CELLS", limit, extra, limit - charged.cells);
            return null;
        }
        String value = result(state, call);
        charged.cells += extra;
        object.fields.put(slot("capacity"), new Int(capacity));
        object.fields.put(slot("length"), new Int(length));
        for (int i = old; i < capacity; i++) object.fields.put(slot("unit" + i), new Int(0));
        for (int i = 0; i < value.length(); i++) object.fields.put(slot("unit" + i), new Int(value.charAt(i)));
        object.initialized = true;
        return name.equals("<init>") ? null : call.receiver();
    }
}
