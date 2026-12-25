/** Minimal interned UTF-16 literals for exception messages, without host target callbacks. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.bytecode.BytecodeState.*;

import java.lang.classfile.instruction.ConstantInstruction;
import java.util.*;

/** Owns deterministic constant identities and setup-only cell charging. */
final class BytecodeStrings {
    /** Prevents construction of this constant utility. */
    private BytecodeStrings() {}

    /** Reads the immutable logical length without copying its payload.
     * @param state modeled heap
     * @param reference String identity
     * @return UTF-16 unit count
     * @throws OpcodeExecutor.Trap for null */
    static int length(BytecodeState state, Ref reference) {
        return ((Int) OpcodeExecutor.object(state, reference).fields.get(slot("length"))).value();
    }

    /** Reads one immutable UTF-16 unit without materializing the remaining payload.
     * @param state modeled heap
     * @param reference String identity
     * @param index zero-based UTF-16 unit index
     * @return unsigned character unit
     * @throws OpcodeExecutor.Trap for null or an out-of-range index */
    static int unit(BytecodeState state, Ref reference, int index) {
        var object = OpcodeExecutor.object(state, reference);
        int length = ((Int) object.fields.get(slot("length"))).value();
        if (index < 0 || index >= length)
            throw new OpcodeExecutor.Trap("java/lang/StringIndexOutOfBoundsException", null);
        return ((Int) object.fields.get(slot("unit" + index))).value();
    }

    /** Reads a modeled immutable UTF-16 payload, without target conversion callbacks.
     * @param state committed or owned heap
     * @param reference String identity
     * @return exact UTF-16 contents
     * @throws OpcodeExecutor.Trap for a null receiver */
    static String text(BytecodeState state, Ref reference) {
        var object = OpcodeExecutor.object(state, reference);
        int length = ((Int) object.fields.get(slot("length"))).value();
        var units = new char[length];
        for (int index = 0; index < length; index++)
            units[index] = (char) ((Int) object.fields.get(slot("unit" + index))).value();
        return new String(units);
    }

    /** Collects admitted reachable literals and String ConstantValue fields.
     * @param methods interpreted application methods
     * @param intrinsics exact trusted targets admitted by the loader
     * @param fields application field declarations
     * @return immutable sorted-content identity mapping */
    static Map<String, Ref> identities(
            Map<BytecodeMethod.Id, BytecodeMethod> methods,
            Map<BytecodeProgram.FieldId, BytecodeProgram.Field> fields,
            Set<BytecodeMethod.Id> intrinsics) {
        var texts = new TreeSet<String>();
        methods.values()
                .forEach(method -> method.ops.values().forEach(op -> {
                    if (op.instruction() instanceof ConstantInstruction constant
                            && constant.constantValue() instanceof String text) texts.add(text);
                }));
        fields.values().forEach(field -> {
            if (field.initial() instanceof Literal literal) texts.add(literal.text());
        });
        if (intrinsics.stream()
                .anyMatch(id -> id.owner().equals("java/lang/String")
                        && id.name().equals("valueOf")
                        && id.descriptor().equals("(Z)Ljava/lang/String;"))) {
            texts.add("true");
            texts.add("false");
        }
        if (intrinsics.stream()
                .anyMatch(id -> id.owner().equals("java/lang/StringBuilder")
                        && id.name().equals("toString"))) texts.add("");
        boolean suppression =
                intrinsics.stream().anyMatch(method -> method.name().equals("addSuppressed"));
        if (suppression) {
            texts.add(BytecodeThrowables.SELF_MESSAGE);
            texts.add(BytecodeThrowables.NULL_MESSAGE);
        }
        var result = new TreeMap<String, Ref>();
        long sequence = 1;
        for (String text : texts) result.put(text, new Ref(8, sequence++));
        return Collections.unmodifiableMap(result);
    }

    /** Installs immutable character-unit payloads, charging cells but no application allocations.
     * @param program frozen literals and limits
     * @param state setup state before its constructor
     * @throws BytecodeLoadException when literal storage exceeds String or setup cell bounds */
    static void install(BytecodeProgram program, BytecodeState state) {
        var setup = state.executions.get(SETUP);
        if (program.intrinsics.stream().anyMatch(method -> method.name().equals("getSuppressed"))) {
            if (setup.cells == program.limits.setupHeapCells())
                throw BytecodeLoader.problem("LIMIT", "Empty suppression constant exceeds setup cell allowance", null);
            var empty = new ObjectValue("[Ljava/lang/Throwable;");
            empty.initialized = true;
            empty.elements = new ArrayList<>();
            state.heap.put(BytecodeThrowables.EMPTY, empty);
            setup.cells++;
        }
        for (var entry : program.strings.entrySet()) {
            String text = entry.getKey();
            int cells = 2 + text.length();
            if (text.length() > program.limits.maxStringLength()
                    || cells > program.limits.setupHeapCells() - setup.cells)
                throw BytecodeLoader.problem("LIMIT", "String constants exceed String/setup cell allowance", null);
            var object = new ObjectValue("java/lang/String");
            object.initialized = true;
            object.fields.put(slot("length"), new Int(text.length()));
            for (int index = 0; index < text.length(); index++)
                object.fields.put(slot("unit" + index), new Int(text.charAt(index)));
            state.heap.put(entry.getValue(), object);
            setup.cells += cells;
        }
    }

    /** Writes exactly the modeled length and UTF-16 units after all resource checks.
     * @param object owned String object
     * @param text immutable host representation of interpreted units */
    static void payload(ObjectValue object, String text) {
        object.fields.put(slot("length"), new Int(text.length()));
        for (int i = 0; i < text.length(); i++) object.fields.put(slot("unit" + i), new Int(text.charAt(i)));
    }

    /** Allocates one target String, preserving allocator identity and omitted-operation state.
     * @param program selected limits
     * @param state owned successor
     * @param execution charged owner
     * @param owner allocator namespace
     * @param text exact result units
     * @return new identity or null after a modeled cutoff */
    static Ref allocate(BytecodeProgram program, BytecodeState state, Execution execution, int owner, String text) {
        if (!reserve(program, execution, owner, text.length())) return null;
        int cells = 2 + text.length();
        var reference = new Ref(owner, execution.nextSequence++);
        var object = new ObjectValue("java/lang/String");
        payload(object, text);
        object.initialized = true;
        object.shared = owner == SETUP;
        state.heap.put(reference, object);
        execution.allocations++;
        execution.cells += cells;
        return reference;
    }

    /** Checks result resources before concatenating or copying host representations; never charges them.
     * @param program selected limits
     * @param execution selected caller
     * @param owner allocator namespace
     * @param length exact logical result length
     * @return whether result construction may proceed */
    static boolean reserve(BytecodeProgram program, Execution execution, int owner, long length) {
        var frame = execution.frames.getLast();
        if (length > program.limits.maxStringLength()) {
            OpcodeExecutor.cutoff(
                    execution,
                    frame,
                    owner,
                    "STRING_LENGTH",
                    program.limits.maxStringLength(),
                    length,
                    program.limits.maxStringLength());
            return false;
        }
        return OpcodeExecutor.reserve(program, execution, frame, owner, 2 + (int) length);
    }

    /** Initializes an already allocated String; the length cell was charged by NEW.
     * @param program selected limits
     * @param state owned successor
     * @param execution selected caller
     * @param reference uninitialized String
     * @param text copied units
     * @return whether the payload committed */
    static boolean initialize(
            BytecodeProgram program, BytecodeState state, Execution execution, Ref reference, String text) {
        int allocator = reference.owner();
        var charged = state.executions.get(allocator);
        var frame = execution.frames.getLast();
        int limit = allocator == SETUP ? program.limits.setupHeapCells() : program.limits.actorHeapCells();
        if (text.length() > program.limits.maxStringLength()) {
            OpcodeExecutor.cutoff(
                    execution,
                    frame,
                    allocator,
                    "STRING_LENGTH",
                    program.limits.maxStringLength(),
                    text.length(),
                    program.limits.maxStringLength());
            return false;
        }
        if (text.length() > limit - charged.cells) {
            OpcodeExecutor.cutoff(
                    execution, frame, allocator, "HEAP_CELLS", limit, text.length(), limit - charged.cells);
            return false;
        }
        payload(state.heap.get(reference), text);
        state.heap.get(reference).initialized = true;
        charged.cells += text.length();
        return true;
    }

    /** Names an internal immutable String payload cell.
     * @param name length or UTF-16 unit member
     * @return stable internal identity */
    private static BytecodeProgram.FieldId slot(String name) {
        return new BytecodeProgram.FieldId("@String", name, "I");
    }
}
