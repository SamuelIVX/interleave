/** Conservative whole-program allocation flow for builder escape and array-clone admission. */
package dev.samhb.interleave.bytecode;

import static java.lang.classfile.ClassFile.*;

import java.lang.classfile.*;
import java.lang.classfile.instruction.*;
import java.util.*;

/** Finite allocation-site/actor abstraction; uncertainty never admits shared mutable library bodies. */
final class BytecodeLibraryAnalysis {
    /** Allocation identity abstraction, including root execution context and exact array type.
     * @param method allocating method
     * @param bci allocation/call BCI
     * @param owner setup/check/actor context
     * @param type allocated type */
    private record Origin(BytecodeMethod.Id method, int bci, int owner, String type) {}
    /** Logical value with tracked builder/array origins and verifier-proven slot width.
     * @param origins possible relevant allocations
     * @param width one or two slots */
    private record Value(Set<Origin> origins, int width) {
        /** Freezes a joined set before another flow state can modify it. */
        Value {
            origins = Set.copyOf(origins);
        }
    }
    /** One closed method/context product.
     * @param method application target
     * @param owner root execution context */
    private record Work(BytecodeMethod.Id method, int owner) {}
    /** A clone observation whose sources grow monotonically during fixed-point propagation.
     * @param owner cloning actor/setup
     * @param location actual invoke location */
    private record Clone(int owner, BytecodeLocation location) {}
    /** Primitive/untracked one-slot value. */
    private static final Value ONE = new Value(Set.of(), 1);
    /** Primitive two-slot value. */
    private static final Value TWO = new Value(Set.of(), 2);
    /** Input values by called method/context. */
    private final Map<Work, List<Value>> inputs = new LinkedHashMap<>();
    /** Monotone method return summaries. */
    private final Map<Work, Value> returns = new HashMap<>();
    /** Field flow is global and context-insensitive, deliberately conservative. */
    private final Map<BytecodeProgram.FieldId, Value> fields = new HashMap<>();
    /** Abstract array element reference flow, retaining shallow clone aliases. */
    private final Map<Origin, Value> elements = new HashMap<>();
    /** Any heap store conservatively marks a possibly published reference. */
    private final Set<Origin> escaped = new HashSet<>();
    /** Array store contexts, including writes through aliases and helper calls. */
    private final Map<Origin, Set<Integer>> writers = new HashMap<>();
    /** All clone source obligations. */
    private final Map<Clone, Set<Origin>> clones = new HashMap<>();
    /** Maximum worklist pops permitted during one whole-program allocation-flow validation. */
    static final int MAX_WORKLIST_STEPS = 200_000;
    /** Maximum cumulative origin entries produced by joins during one validation. */
    static final long MAX_JOIN_ORIGINS = 2_000_000L;
    /** Maximum cumulative frame slots (including primitive slots) copied during one validation. */
    static final long MAX_FRAME_SLOTS = 2_000_000L;
    /** Active thread-local budget so pinned static {@code merge} and {@code Frame.copy} share enforcement. */
    private static final ThreadLocal<Budget> ACTIVE_BUDGET = new ThreadLocal<>();
    /** Internal fail-closed budget tracker; never enters canonical state or modeled fuel. */
    private static final class Budget {
        /** Remaining worklist step ceiling. */
        private final int maxSteps;
        /** Remaining cumulative joined-origin ceiling. */
        private final long maxOrigins;
        /** Remaining cumulative frame-slot copy ceiling. */
        private final long maxSlots;
        /** Executed worklist pops. */
        private int steps;
        /** Cumulative joined origin count. */
        private long origins;
        /** Cumulative copied frame-slot count. */
        private long slots;
        /** Creates a fresh budget for one validation call.
         * @param maxSteps worklist step ceiling
         * @param maxOrigins cumulative joined-origin ceiling
         * @param maxSlots cumulative frame-slot copy ceiling */
        Budget(int maxSteps, long maxOrigins, long maxSlots) {
            this.maxSteps = maxSteps;
            this.maxOrigins = maxOrigins;
            this.maxSlots = maxSlots;
        }
        /** Charges one popped BCI worklist step. */
        void step() {
            if (++steps > maxSteps) throw limit();
        }
        /** Charges origin entries produced by a union join.
         * @param count non-negative joined origin count */
        void chargeOrigins(int count) {
            origins += count;
            if (origins > maxOrigins) throw limit();
        }
        /** Charges frame slots (including primitive slots) before copying a frame.
         * @param count non-negative local plus stack slot count */
        void chargeSlots(int count) {
            slots += count;
            if (slots > maxSlots) throw limit();
        }
        /** Builds the canonical fail-closed load diagnostic for budget exhaustion. */
        private static BytecodeLoadException limit() {
            return BytecodeLoader.problem("LIMIT", "Library allocation-flow analysis budget exceeded", null);
        }
    }
    /** Frozen interpreted methods and closed dispatch metadata. */
    private final BytecodeProgram program;
    /** Whether any cross-method/heap summary grew during the current pass. */
    private boolean changed;
    /** Internal worklist and origin budget for this validation pass. */
    private final Budget budget;
    /** Creates one isolated whole-program fixed-point computation.
     * @param program frozen metadata before setup
     * @param budget internal fail-closed analysis budget */
    private BytecodeLibraryAnalysis(BytecodeProgram program, Budget budget) {
        this.program = program;
        this.budget = budget;
    }

    /** Proves local builders and non-racy clone sources before any setup/search execution.
     * @param program closed validated artifact
     * @throws BytecodeLoadException when escape, concurrent mutation, or budget exhaustion occurs */
    static void validate(BytecodeProgram program) {
        boolean needed = program.intrinsics.stream()
                .anyMatch(id -> BytecodeBuilders.handles(id) || id.owner().startsWith("["));
        if (!needed) return;
        var analysis =
                new BytecodeLibraryAnalysis(program, new Budget(MAX_WORKLIST_STEPS, MAX_JOIN_ORIGINS, MAX_FRAME_SLOTS));
        Budget previous = ACTIVE_BUDGET.get();
        ACTIVE_BUDGET.set(analysis.budget);
        try {
            analysis.seed();
            do {
                analysis.changed = false;
                for (var work : List.copyOf(analysis.inputs.keySet())) analysis.method(work);
                for (var origin : List.copyOf(analysis.escaped))
                    if (analysis.escaped.addAll(
                            analysis.elements.getOrDefault(origin, ONE).origins())) analysis.changed = true;
            } while (analysis.changed);
            analysis.verifyPostconditions();
        } finally {
            if (previous == null) ACTIVE_BUDGET.remove();
            else ACTIVE_BUDGET.set(previous);
        }
    }

    /** Proves local builders and non-racy clone sources under explicit internal budgets.
     * @param program closed validated artifact
     * @param maxSteps maximum worklist pops permitted
     * @param maxOrigins maximum cumulative joined origins permitted
     * @throws BytecodeLoadException when escape, concurrent mutation, or budget exhaustion occurs */
    static void validate(BytecodeProgram program, int maxSteps, long maxOrigins) {
        validate(program, maxSteps, maxOrigins, MAX_FRAME_SLOTS);
    }

    /** Proves local builders and non-racy clone sources under explicit internal budgets.
     * @param program closed validated artifact
     * @param maxSteps maximum worklist pops permitted
     * @param maxOrigins maximum cumulative joined origins permitted
     * @param maxSlots maximum cumulative copied frame slots permitted
     * @throws BytecodeLoadException when escape, concurrent mutation, or budget exhaustion occurs */
    static void validate(BytecodeProgram program, int maxSteps, long maxOrigins, long maxSlots) {
        boolean needed = program.intrinsics.stream()
                .anyMatch(id -> BytecodeBuilders.handles(id) || id.owner().startsWith("["));
        if (!needed) return;
        var analysis = new BytecodeLibraryAnalysis(program, new Budget(maxSteps, maxOrigins, maxSlots));
        Budget previous = ACTIVE_BUDGET.get();
        ACTIVE_BUDGET.set(analysis.budget);
        try {
            analysis.seed();
            do {
                analysis.changed = false;
                for (var work : List.copyOf(analysis.inputs.keySet())) analysis.method(work);
                for (var origin : List.copyOf(analysis.escaped))
                    if (analysis.escaped.addAll(
                            analysis.elements.getOrDefault(origin, ONE).origins())) analysis.changed = true;
            } while (analysis.changed);
            analysis.verifyPostconditions();
        } finally {
            if (previous == null) ACTIVE_BUDGET.remove();
            else ACTIVE_BUDGET.set(previous);
        }
    }

    /** Seeds admitted initializers, constructor, actors, and checks for fixed-point analysis. */
    private void seed() {
        for (String name : program.classes) {
            var clinit = program.methods.get(new BytecodeMethod.Id(name, "<clinit>", "()V"));
            if (clinit != null) add(new Work(clinit.id, BytecodeState.SETUP), List.of());
        }
        add(new Work(new BytecodeMethod.Id(program.model, "<init>", "()V"), BytecodeState.SETUP), List.of(ONE));
        for (int actor = 0; actor < program.actors.size(); actor++)
            add(new Work(program.actors.get(actor), actor), List.of(ONE));
        for (var check : program.checks) add(new Work(check.method(), BytecodeState.OBSERVER), List.of(ONE));
    }

    /** Rejects escaped {@code StringBuilder} instances and shared-writable array clones after convergence. */
    private void verifyPostconditions() {
        for (var origin : escaped)
            if (origin.type().equals("java/lang/StringBuilder"))
                throw BytecodeLoader.problem(
                        "UNSUPPORTED",
                        "Cannot prove StringBuilder remains actor/setup-local",
                        program.methods.get(origin.method()).location(origin.bci()));
        clones.forEach((clone, sources) -> {
            for (var source : sources)
                if (!(source.owner() == clone.owner() && !escaped.contains(source))
                        && writers.getOrDefault(source, Set.of()).stream().anyMatch(owner -> owner >= 0))
                    throw BytecodeLoader.problem(
                            "UNSUPPORTED",
                            "Cannot prove array clone source free of concurrent mutation",
                            clone.location());
        });
    }

    /** Joins argument transport for one interpreted target/context.
     * @param work closed target
     * @param arguments logical receiver/arguments */
    private void add(Work work, List<Value> arguments) {
        var prior = inputs.get(work);
        if (prior == null) {
            inputs.put(work, List.copyOf(arguments));
            changed = true;
            return;
        }
        var joined = new ArrayList<Value>();
        for (int i = 0; i < prior.size(); i++) joined.add(join(prior.get(i), arguments.get(i), budget));
        if (!joined.equals(prior)) {
            inputs.put(work, List.copyOf(joined));
            changed = true;
        }
    }
    /** Joins possible allocations at an already verified computational width, charging the budget.
     * @param a first value
     * @param b second value
     * @param budget internal fail-closed analysis budget
     * @return union at the same verified width */
    private static Value join(Value a, Value b, Budget budget) {
        var set = new HashSet<>(a.origins());
        set.addAll(b.origins());
        if (budget != null && !set.isEmpty()) budget.chargeOrigins(set.size());
        return new Value(set, a.width());
    }
    /** Creates an untracked value with its verified computational width.
     * @param descriptor exact type
     * @return primitive width or untracked reference */
    private static Value type(String descriptor) {
        return descriptor.equals("J") || descriptor.equals("D") ? TWO : ONE;
    }
    /** Owns one abstract verified frame. */
    private static final class Frame {
        /** Local slot transport. */
        final Map<Integer, Value> locals = new HashMap<>();
        /** Bottom-to-top logical operands. */
        final ArrayList<Value> stack = new ArrayList<>();
        /** Starts an empty abstract frame before parameter seeding. */
        Frame() {}
        /** Copies transport state while sharing immutable abstract values.
         * @return isolated local/stack maps */
        Frame copy() {
            Budget active = ACTIVE_BUDGET.get();
            if (active != null) active.chargeSlots(locals.size() + stack.size());
            var result = new Frame();
            result.locals.putAll(locals);
            result.stack.addAll(stack);
            return result;
        }
        /** Consumes a verifier-proven logical operand.
         * @return top logical operand */
        Value pop() {
            return stack.removeLast();
        }
    }
    /** Joins a successor frame and queues it only when its finite origins grow.
     * @param states existing BCI states
     * @param queue pending BCIs
     * @param bci successor
     * @param incoming candidate frame */
    private static void merge(Map<Integer, Frame> states, ArrayDeque<Integer> queue, int bci, Frame incoming) {
        var prior = states.get(bci);
        if (prior == null) {
            states.put(bci, incoming.copy());
            queue.add(bci);
            return;
        }
        boolean grew = false;
        for (var entry : incoming.locals.entrySet()) {
            var old = prior.locals.get(entry.getKey());
            var next = old == null ? entry.getValue() : join(old, entry.getValue(), ACTIVE_BUDGET.get());
            if (!next.equals(old)) {
                prior.locals.put(entry.getKey(), next);
                grew = true;
            }
        }
        for (int i = 0; i < prior.stack.size(); i++) {
            var old = prior.stack.get(i);
            var next = join(old, incoming.stack.get(i), ACTIVE_BUDGET.get());
            if (!next.equals(old)) {
                prior.stack.set(i, next);
                grew = true;
            }
        }
        if (grew) queue.add(bci);
    }
    /** Runs normal and exceptional control flow for one method under current monotone summaries.
     * @param work closed target/context */
    private void method(Work work) {
        var method = program.methods.get(work.method());
        var states = new HashMap<Integer, Frame>();
        var queue = new ArrayDeque<Integer>();
        var initial = new Frame();
        int slot = 0;
        for (var argument : inputs.get(work)) {
            initial.locals.put(slot, argument);
            slot += argument.width();
        }
        merge(states, queue, BytecodeClinit.startBci(method, program.fields), initial);
        while (!queue.isEmpty()) {
            budget.step();
            int bci = queue.removeFirst();
            var before = states.get(bci);
            var frame = before.copy();
            var op = method.ops.get(bci);
            var instruction = op.instruction();
            var code = instruction.opcode();
            // Any handler may run; over-approximation cannot conceal an alias or escape.
            for (var handler : method.coveringHandlers(bci)) {
                var exception = before.copy();
                exception.stack.clear();
                exception.stack.add(ONE);
                merge(states, queue, method.target(handler.handler()), exception);
            }
            if (instruction instanceof ReturnInstruction returned) {
                if (returned.typeKind() != TypeKind.VOID) {
                    var value = frame.pop();
                    var prior = returns.get(work);
                    var next = prior == null ? value : join(prior, value, budget);
                    if (!next.equals(prior)) {
                        returns.put(work, next);
                        changed = true;
                    }
                }
                continue;
            }
            if (code == Opcode.ATHROW) continue;
            if (instruction instanceof LoadInstruction load)
                frame.stack.add(frame.locals.getOrDefault(load.slot(), ONE));
            else if (instruction instanceof StoreInstruction store) frame.locals.put(store.slot(), frame.pop());
            else if (instruction instanceof IncrementInstruction increment) frame.locals.put(increment.slot(), ONE);
            else if (instruction instanceof ConstantInstruction constant)
                frame.stack.add(
                        constant.constantValue() instanceof Long || constant.constantValue() instanceof Double
                                ? TWO
                                : ONE);
            else if (instruction instanceof NewObjectInstruction allocation) {
                String allocatedType = allocation.className().asInternalName();
                frame.stack.add(
                        allocatedType.equals("java/lang/StringBuilder")
                                        || program.hierarchy.assignable(allocatedType, "java/util/ArrayList")
                                        || program.hierarchy.assignable(allocatedType, "java/util/HashMap")
                                        || program.hierarchy.assignable(allocatedType, "java/util/ArrayDeque")
                                ? allocated(work, bci, allocatedType)
                                : ONE);
            } else if (instruction instanceof NewPrimitiveArrayInstruction array) {
                frame.pop();
                frame.stack.add(
                        allocated(work, bci, "[" + array.typeKind().upperBound().descriptorString()));
            } else if (instruction instanceof NewReferenceArrayInstruction array) {
                frame.pop();
                frame.stack.add(allocated(
                        work, bci, "[" + array.componentType().asSymbol().descriptorString()));
            } else if (instruction instanceof NewMultiArrayInstruction array) {
                for (int i = 0; i < array.dimensions(); i++) frame.pop();
                String name = array.arrayType().asInternalName();
                var root = allocated(work, bci, name);
                frame.stack.add(root);
                for (int i = 1; i < array.dimensions(); i++) {
                    var child = allocated(work, bci, name.substring(i));
                    for (var parent : root.origins()) element(parent, child);
                    root = child;
                }
            } else if (instruction instanceof FieldInstruction field) {
                var id = program.hierarchy.field(new BytecodeProgram.FieldId(
                        field.owner().asInternalName(),
                        field.name().stringValue(),
                        field.type().stringValue()));
                boolean write = code == Opcode.PUTFIELD || code == Opcode.PUTSTATIC;
                if (write) {
                    var value = frame.pop();
                    if (escaped.addAll(value.origins())) changed = true;
                    var prior = fields.getOrDefault(id, type(field.type().stringValue()));
                    var next = join(prior, value, budget);
                    if (!next.equals(prior)) {
                        fields.put(id, next);
                        changed = true;
                    }
                }
                if (code == Opcode.PUTFIELD || code == Opcode.GETFIELD) frame.pop();
                if (!write)
                    frame.stack.add(fields.getOrDefault(id, type(field.type().stringValue())));
            } else if (instruction instanceof ArrayStoreInstruction) {
                var value = frame.pop();
                frame.pop();
                var array = frame.pop();
                // Tracked arrays expose elements transitively when their parent escapes. Unknown
                // destinations still publish conservatively; a private initializer alone does not.
                if ((array.origins().isEmpty()
                                || array.origins().stream()
                                        .anyMatch(origin -> !origin.type().startsWith("[")))
                        && escaped.addAll(value.origins())) changed = true;
                for (var origin : array.origins()) {
                    if (writers.computeIfAbsent(origin, ignored -> new HashSet<>())
                            .add(work.owner())) changed = true;
                    element(origin, value);
                }
            } else if (instruction instanceof ArrayLoadInstruction array) {
                frame.pop();
                var source = frame.pop();
                var result = type(array.typeKind().upperBound().descriptorString());
                if (code == Opcode.AALOAD)
                    for (var origin : source.origins())
                        result = join(result, elements.getOrDefault(origin, ONE), budget);
                frame.stack.add(result);
            } else if (instruction instanceof TypeCheckInstruction) {
                if (code == Opcode.INSTANCEOF) {
                    frame.pop();
                    frame.stack.add(ONE);
                }
            } else if (instruction instanceof InvokeInstruction invoke) call(work, method, op, frame, invoke);
            else if (instruction instanceof InvokeDynamicInstruction invoke) {
                for (int i = 0; i < invoke.typeSymbol().parameterCount(); i++) frame.pop();
                frame.stack.add(ONE);
            } else if (instruction instanceof BranchInstruction) {
                if (code != Opcode.GOTO && code != Opcode.GOTO_W) {
                    frame.pop();
                    if (code.name().startsWith("IF_ICMP") || code.name().startsWith("IF_ACMP")) frame.pop();
                }
            } else if (instruction instanceof LookupSwitchInstruction || instruction instanceof TableSwitchInstruction)
                frame.pop();
            else if (BytecodePrimitives.OPCODES.contains(code)) {
                frame.pop();
                if (!code.name().endsWith("NEG") && !code.name().contains("2")) frame.pop();
                // Opcode names use L for long results; JVM type descriptors use J.
                String result = code.name().contains("2")
                        ? code.name().substring(2)
                        : code.name().substring(0, 1);
                frame.stack.add(
                        code.name().endsWith("CMP")
                                        || code.name().endsWith("CMPL")
                                        || code.name().endsWith("CMPG")
                                ? ONE
                                : type(result.equals("L") ? "J" : result));
            } else if (code == Opcode.ARRAYLENGTH) {
                frame.pop();
                frame.stack.add(ONE);
            } else if (code == Opcode.MONITORENTER || code == Opcode.MONITOREXIT) frame.pop();
            else if (code != Opcode.NOP) BytecodeStack.apply(frame.stack, code, Value::width);
            for (int next : BytecodeVerifier.successors(method, op)) merge(states, queue, next, frame);
        }
    }
    /** Names every execution instance of an allocation site conservatively.
     * @param work allocator context
     * @param bci allocation BCI
     * @param type exact tracked type
     * @return allocation abstract value */
    private Value allocated(Work work, int bci, String type) {
        return new Value(Set.of(new Origin(work.method(), bci, work.owner(), type)), 1);
    }
    /** Joins reference elements without assuming a particular runtime array index.
     * @param origin abstract array
     * @param value stored element */
    private void element(Origin origin, Value value) {
        var prior = elements.getOrDefault(origin, ONE);
        var next = join(prior, value, budget);
        if (!next.equals(prior)) {
            elements.put(origin, next);
            changed = true;
        }
    }
    /** Propagates every closed application target and the reference-preserving finite intrinsics.
     * @param work root context
     * @param method calling method
     * @param op call location
     * @param frame owned abstract operands
     * @param invoke exact invocation */
    private void call(Work work, BytecodeMethod method, BytecodeMethod.Op op, Frame frame, InvokeInstruction invoke) {
        int count = invoke.typeSymbol().parameterCount();
        boolean isStatic = invoke.opcode() == Opcode.INVOKESTATIC;
        var args = new ArrayList<Value>();
        for (int i = 0; i < count; i++) args.add(frame.pop());
        Collections.reverse(args);
        Value receiver = isStatic ? ONE : frame.pop();
        String owner = invoke.owner().asInternalName(),
                name = invoke.name().stringValue(),
                descriptor = invoke.type().stringValue();
        Value result = type(invoke.typeSymbol().returnType().descriptorString());
        if (owner.startsWith("[")) {
            var key = new Clone(work.owner(), method.location(op.bci()));
            if (clones.computeIfAbsent(key, ignored -> new HashSet<>()).addAll(receiver.origins())) changed = true;
            result = new Value(Set.of(), 1);
            for (var source : receiver.origins()) {
                var target = allocated(work, op.bci(), source.type());
                result = join(result, target, budget);
                for (var copy : target.origins()) element(copy, elements.getOrDefault(source, ONE));
            }
        } else {
            var resolved = program.hierarchy.method(owner, name, descriptor);
            if (BytecodeCollections.handles(resolved) && BytecodeCollections.isMutatingRefWrite(resolved)) {
                for (var arg : args) {
                    if (escaped.addAll(arg.origins())) changed = true;
                    for (var coll : receiver.origins()) element(coll, arg);
                }
            }
            if (resolved.owner().equals("java/lang/Thread") && resolved.name().equals("<init>")) {
                for (var arg : args) if (escaped.addAll(arg.origins())) changed = true;
            }
            if (BytecodeCollections.handles(resolved) && BytecodeCollections.isElementRead(resolved)) {
                for (var coll : receiver.origins()) {
                    result = join(result, elements.getOrDefault(coll, ONE), budget);
                }
            }
            if (resolved.owner().equals("java/util/concurrent/atomic/AtomicReference")) {
                var slot = BytecodeAtomics.payload(resolved.owner());
                if (name.equals("get")) result = join(result, fields.getOrDefault(slot, ONE), budget);
                else if (!args.isEmpty()) {
                    // Both CAS branches are possible statically; runtime publication stays success-only.
                    var value = args.getLast();
                    if (escaped.addAll(value.origins())) changed = true;
                    var prior = fields.getOrDefault(slot, ONE);
                    if (name.equals("getAndSet")) result = join(result, prior, budget);
                    var next = join(prior, value, budget);
                    if (!next.equals(prior)) {
                        fields.put(slot, next);
                        changed = true;
                    }
                }
            } else if (owner.equals("java/lang/StringBuilder") && name.equals("append")) result = receiver;
            else if (owner.equals("java/util/Objects") && name.equals("requireNonNull")) result = args.getFirst();
            else if (name.equals("getSuppressed") && BytecodePlatform.throwableIntrinsic(resolved))
                result = allocated(work, op.bci(), "[Ljava/lang/Throwable;");
            else {
                var targets = new HashSet<BytecodeMethod.Id>();
                if (isStatic
                        || invoke.opcode() == Opcode.INVOKESPECIAL
                        || (program.hierarchy.flags(resolved) & ACC_PRIVATE) != 0)
                    targets.add(
                            invoke.opcode() == Opcode.INVOKESPECIAL
                                    ? program.hierarchy.special(method.id.owner(), owner, resolved)
                                    : resolved);
                else
                    for (String runtime : program.hierarchy.types.keySet())
                        if ((program.hierarchy.metadata(runtime).flags().flagsMask() & (ACC_INTERFACE | ACC_ABSTRACT))
                                        == 0
                                && program.hierarchy.assignable(runtime, owner)) {
                            var target = program.hierarchy.dispatch(runtime, resolved);
                            if (target != null) targets.add(target);
                        }
                for (var target : targets) {
                    if (BytecodeCollections.handles(target) && BytecodeCollections.isMutatingRefWrite(target)) {
                        for (var arg : args) {
                            if (escaped.addAll(arg.origins())) changed = true;
                            for (var coll : receiver.origins()) element(coll, arg);
                        }
                    }
                    if (BytecodeCollections.handles(target) && BytecodeCollections.isElementRead(target)) {
                        for (var coll : receiver.origins()) {
                            result = join(result, elements.getOrDefault(coll, ONE), budget);
                        }
                    }
                    if (program.methods.containsKey(target)) {
                        var arguments = new ArrayList<Value>();
                        if (!isStatic) arguments.add(receiver);
                        arguments.addAll(args);
                        var called = new Work(target, work.owner());
                        add(called, arguments);
                        result = join(
                                result,
                                returns.getOrDefault(
                                        called,
                                        type(invoke.typeSymbol().returnType().descriptorString())),
                                budget);
                    }
                }
            }
        }
        if (!invoke.typeSymbol().returnType().descriptorString().equals("V")) frame.stack.add(result);
    }
}
