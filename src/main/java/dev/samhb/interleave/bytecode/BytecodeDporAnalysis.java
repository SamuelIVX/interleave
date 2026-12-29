/** Conservative, metadata-only certificates for a deliberately narrow exact bytecode DPOR domain. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.bytecode.BytecodeState.*;

import java.lang.classfile.*;
import java.lang.classfile.instruction.*;
import java.util.*;

/** Unknown effects select exhaustive traversal; no target operation is executed by this analysis. */
final class BytecodeDporAnalysis {
    /** Stable fallback priority across JVMs, including mixed work-limit/cycle candidates. */
    private static final Comparator<BytecodeMethod.Id> METHOD_ORDER = Comparator.comparing(BytecodeMethod.Id::owner)
            .thenComparing(BytecodeMethod.Id::name)
            .thenComparing(BytecodeMethod.Id::descriptor);
    /** Proven receiver/value categories; reference transport is restricted to the shared fixture and final scalar atomics. */
    private sealed interface Slot {
        /** Fixture receiver or integer/boolean operand. */
        enum Kind implements Slot {
            THIS,
            INT
        }
        /** Final fixture scalar atomic field reference (or fresh unstored allocation during setup when field is null).
         * @param field resolved final fixture field, or null before PUTFIELD in setup */
        record Atomic(BytecodeProgram.FieldId field) implements Slot {}
    }
    /** Exact scalar atomic descriptors admitted by Spec 143 Stage 1 (AtomicReference stays deferred). */
    private static final Set<String> SCALAR_ATOMICS =
            Set.of("java/util/concurrent/atomic/AtomicInteger", "java/util/concurrent/atomic/AtomicBoolean");
    /** Descriptor forms corresponding to SCALAR_ATOMICS. */
    private static final Set<String> SCALAR_ATOMIC_DESCRIPTORS =
            Set.of("Ljava/util/concurrent/atomic/AtomicInteger;", "Ljava/util/concurrent/atomic/AtomicBoolean;");

    /** One field effect at a real opcode position.
     * @param field resolved physical slot (all instance receivers are the fixture)
     * @param write whether this is a write */
    record Access(BytecodeProgram.FieldId field, boolean write) {}

    /** Whole-method conservative demand and positioned effects.
     * @param fuel upper instruction demand, including both branch alternatives
     * @param accesses field effects keyed by actual BCI */
    record Summary(long fuel, Map<Integer, Access> accesses) {
        /** Owns immutable analysis containers. */
        Summary {
            accesses = Map.copyOf(accesses);
        }
    }

    /** Program-bound decision; a null reason means every certificate obligation passed.
     * @param program exact immutable metadata binding
     * @param reason specific exhaustive fallback, otherwise null
     * @param summaries conservative method summaries
     * @param observeAll whether ALWAYS checks require all actions to remain dependent */
    record Decision(
            BytecodeProgram program, String reason, Map<BytecodeMethod.Id, Summary> summaries, boolean observeAll) {
        /** Freezes summaries independently of analysis worklists. */
        Decision {
            summaries = Map.copyOf(summaries);
        }
        /** Reports proven admission, not merely requested strategy.
         * @return whether reduction is permitted */
        boolean admitted() {
            return reason == null;
        }
    }

    /** Immutable dynamic frame identity, including real continuation and local/operand values.
     * @param location real method/BCI
     * @param entered method entry status
     * @param locals owned local values
     * @param stack owned operand values */
    record FrameKey(BytecodeLocation location, boolean entered, Map<Integer, Value> locals, List<Value> stack) {
        /** Copies containers; values and locations are immutable. */
        FrameKey {
            locals = Collections.unmodifiableMap(new TreeMap<>(locals));
            stack = List.copyOf(stack);
        }
    }

    /** An actor's actual current continuation, not an ordinal or a source Step identity.
     * @param actor original identity
     * @param phase current implicit/opcode phase
     * @param instructions consumed fuel
     * @param allocations permanent allocation charge
     * @param cells permanent cell charge
     * @param sequence allocator sequence
     * @param event pending real event position
     * @param returned pending return value
     * @param frames complete admitted invocation frames */
    record Action(
            int actor,
            Phase phase,
            int instructions,
            int allocations,
            int cells,
            long sequence,
            BytecodeLocation event,
            Value returned,
            List<FrameKey> frames) {
        /** Freezes the continuation. */
        Action {
            frames = List.copyOf(frames);
        }
    }

    /** Prevents construction of the analysis namespace. */
    private BytecodeDporAnalysis() {}

    /** Checks all reachable application metadata, setup and observer demands before reduction.
     * Unsupported summaries are conservative fallbacks, never load-time rejection of valid programs.
     * @param program frozen model
     * @return program-bound exact admission or specific fallback */
    static Decision analyze(BytecodeProgram program) {
        var summaries = new TreeMap<BytecodeMethod.Id, Summary>(METHOD_ORDER);
        if (program.intrinsics.stream().anyMatch(id -> id.owner().equals("java/lang/Thread")))
            return new Decision(program, "DYNAMIC_THREADS", summaries, true);
        long work = 0;
        for (var method : program.methods.values()) {
            work = add(work, method.ops.size());
            if (work > 100000) return new Decision(program, "ANALYSIS_WORK_LIMIT", summaries, true);
        }
        String cycle = cycles(program);
        if (cycle != null) return new Decision(program, cycle, summaries, true);
        if (program.intrinsics.stream()
                .anyMatch(id -> id.owner().equals("java/util/concurrent/atomic/AtomicReference")))
            return new Decision(program, "UNSUMMARIZED_ATOMIC_EFFECTS", summaries, true);
        var fixtureFields = program.initialState().heap.get(FIXTURE).fields;
        var seenAtomics = new HashSet<Ref>();
        for (var entry : fixtureFields.entrySet()) {
            if (!SCALAR_ATOMIC_DESCRIPTORS.contains(entry.getKey().descriptor())) continue;
            if (entry.getValue().equals(NULL) || !(entry.getValue() instanceof Ref ref) || !seenAtomics.add(ref))
                return new Decision(program, "UNSUMMARIZED_ATOMIC_EFFECTS", summaries, true);
        }
        boolean observeAll = program.checks.stream().anyMatch(BytecodeProgram.Check::always);
        try {
            var constructor = new BytecodeMethod.Id(program.model, "<init>", "()V");
            var budget = new AnalysisBudget();
            var ordered = new TreeMap<BytecodeMethod.Id, BytecodeMethod>(summaries.comparator());
            ordered.putAll(program.methods);
            for (var method : ordered.values()) {
                boolean setup = method.id.equals(constructor);
                if (!setup
                        && !program.actors.contains(method.id)
                        && program.checks.stream().noneMatch(c -> c.method().equals(method.id)))
                    throw unsupported("UNSUMMARIZED_CALL_OR_DISPATCH", method.id);
                if ((method.flags & ClassFile.ACC_SYNCHRONIZED) != 0
                        || !method.code.exceptionHandlers().isEmpty())
                    throw unsupported("UNSUMMARIZED_MONITOR_OR_EXCEPTION", method.id);
                int allowance = setup
                        ? program.limits.setupInstructions()
                        : program.actors.contains(method.id)
                                ? program.limits.actorInstructions()
                                : program.limits.checkInstructions();
                if (method.ops.size() > allowance)
                    throw unsupported("RESOURCE_BOUND_UNPROVEN:INSTRUCTION_COUNT", method.id);
                summaries.put(method.id, summarize(program, method, setup, budget));
            }
            for (var actor : program.actors)
                if (summaries.get(actor).fuel() > program.limits.actorInstructions())
                    throw unsupported("RESOURCE_BOUND_UNPROVEN:ACTOR_INSTRUCTIONS", actor);
            for (var check : program.checks)
                if (summaries.get(check.method()).fuel() > program.limits.checkInstructions())
                    throw unsupported("RESOURCE_BOUND_UNPROVEN:CHECK_INSTRUCTIONS", check.method());
            if (summaries.get(constructor).fuel() > program.limits.setupInstructions())
                throw unsupported("RESOURCE_BOUND_UNPROVEN:SETUP_INSTRUCTIONS", constructor);
            // The fixture/class tables and bounded constant caches already exist at this immutable
            // successful setup snapshot. Admitted constructors allocate nothing further; actor/check
            // demand is zero allocations/cells, depth one, and Object.<init> is a two-unit intrinsic.
            var setup = program.initialState().executions.get(SETUP);
            if (setup.allocations > program.limits.setupAllocations() || setup.cells > program.limits.setupHeapCells())
                throw unsupported("RESOURCE_BOUND_UNPROVEN:SETUP_STORAGE", constructor);
            return new Decision(program, null, summaries, observeAll);
        } catch (Unproved unknown) {
            String reason = unknown.getMessage().startsWith("UNSUMMARIZED_ATOMIC_EFFECTS:")
                    ? "UNSUMMARIZED_ATOMIC_EFFECTS"
                    : unknown.getMessage();
            return new Decision(program, reason, summaries, observeAll);
        }
    }

    /** One analysis-wide bound on copied operand slots, separate from target instruction fuel. */
    private static final class AnalysisBudget {
        /** Number of operand entries copied during forward transfer. */
        private long copied;
        /** Starts a fresh per-analysis counter. */
        AnalysisBudget() {}
        /** Charges before allocation so deep operand stacks cannot cause quadratic retained snapshots.
         * @param slots entries about to be copied
         * @param method diagnostic declaration */
        void charge(int slots, BytecodeMethod.Id method) {
            copied = add(copied, slots);
            if (copied > 100000) throw unsupported("ANALYSIS_WORK_LIMIT:STACK", method);
        }
    }

    /** Internal fail-closed analysis transfer, never a modeled target exception. */
    private static final class Unproved extends RuntimeException {
        /** Retains a stable reason without a host stack.
         * @param reason unavailable certificate obligation */
        Unproved(String reason) {
            super(reason, null, false, false);
        }
    }

    /** Names the exact unsupported obligation for report/replay binding.
     * @param reason reason category
     * @param method affected declaration
     * @return internal analysis transfer */
    private static Unproved unsupported(String reason, BytecodeMethod.Id method) {
        return new Unproved(reason + ":" + method.owner() + "." + method.name() + method.descriptor());
    }

    /** Rejects backward/possibly cyclic control and cyclic closed dispatch/call alternatives.
     * @param program frozen reachable metadata
     * @return uncertainty/cycle reason, otherwise null */
    private static String cycles(BytecodeProgram program) {
        var graph = new HashMap<BytecodeMethod.Id, Set<BytecodeMethod.Id>>();
        var signatures = new HashMap<Map.Entry<String, String>, List<BytecodeMethod.Id>>();
        for (var id : program.methods.keySet())
            signatures
                    .computeIfAbsent(Map.entry(id.name(), id.descriptor()), ignored -> new ArrayList<>())
                    .add(id);
        long work = 0;
        var ordered = new TreeMap<BytecodeMethod.Id, BytecodeMethod>(METHOD_ORDER);
        ordered.putAll(program.methods);
        for (var method : ordered.values()) {
            var edges = new HashSet<BytecodeMethod.Id>();
            graph.put(method.id, edges);
            for (var op : method.ops.values()) {
                var successors = BytecodeVerifier.successors(method, op);
                work = add(work, successors.size() + 1L);
                if (work > 100000) return "ANALYSIS_WORK_LIMIT";
                for (int next : successors) if (next <= op.bci()) return "CYCLIC_OR_BACKWARD_CONTROL_FLOW";
                if (op.instruction() instanceof InvokeInstruction call) {
                    var direct = new BytecodeMethod.Id(
                            call.owner().asInternalName(),
                            call.name().stringValue(),
                            call.type().stringValue());
                    if (call.opcode() == Opcode.INVOKESPECIAL || call.opcode() == Opcode.INVOKESTATIC) {
                        if (program.methods.containsKey(direct)) edges.add(direct);
                    } else {
                        var alternatives =
                                signatures.getOrDefault(Map.entry(direct.name(), direct.descriptor()), List.of());
                        work = add(work, alternatives.size());
                        if (work > 100000) return "ANALYSIS_WORK_LIMIT";
                        edges.addAll(alternatives);
                    }
                }
            }
        }
        var incoming = new HashMap<BytecodeMethod.Id, Integer>();
        graph.keySet().forEach(id -> incoming.put(id, 0));
        graph.values().forEach(edges -> edges.forEach(id -> incoming.merge(id, 1, Integer::sum)));
        var ready = new ArrayDeque<BytecodeMethod.Id>();
        incoming.forEach((id, count) -> {
            if (count == 0) ready.add(id);
        });
        int removed = 0;
        int remaining = graph.size();
        while (!ready.isEmpty()) {
            // An inconsistent queue must fail closed instead of trusting progress indefinitely.
            if (remaining-- <= 0) return "CYCLIC_CALL_GRAPH";
            var id = ready.removeFirst();
            removed++;
            for (var next : graph.get(id)) if (incoming.merge(next, -1, Integer::sum) == 0) ready.add(next);
        }
        return removed == graph.size() ? null : "CYCLIC_CALL_GRAPH";
    }

    /** Proves stack receiver identity and safe int operations over forward control, bounding all paths.
     * @param program closed field resolution
     * @param method validated declaration
     * @param setup whether the one Object constructor intrinsic is permitted
     * @param budget shared operand-copy safety budget
     * @return conservative demand/effects */
    private static Summary summarize(
            BytecodeProgram program, BytecodeMethod method, boolean setup, AnalysisBudget budget) {
        var before = new HashMap<Integer, List<Slot>>();
        before.put(0, List.of());
        var effects = new TreeMap<Integer, Access>();
        long fuel = 0;
        for (var op : method.ops.values()) {
            fuel = add(fuel, 1);
            var instruction = op.instruction();
            var code = instruction.opcode();
            var incoming = before.remove(op.bci());
            if (incoming == null) throw unsupported("UNPROVEN_UNREACHABLE_CODE", method.id);
            budget.charge(incoming.size(), method.id);
            var stack = new ArrayList<>(incoming);
            if (instruction instanceof ConstantInstruction constant && constant.constantValue() instanceof Integer)
                stack.add(Slot.Kind.INT);
            else if (instruction instanceof LoadInstruction load) {
                if (load.typeKind() == TypeKind.REFERENCE && load.slot() == 0) stack.add(Slot.Kind.THIS);
                else if (load.typeKind() == TypeKind.INT) stack.add(Slot.Kind.INT);
                else throw unsupported("UNSUMMARIZED_REFERENCE_OR_PRIMITIVE", method.id);
            } else if (instruction instanceof StoreInstruction store
                    && store.typeKind() == TypeKind.REFERENCE
                    && store.slot() != 0
                    && !stack.isEmpty()
                    && stack.getLast() instanceof Slot.Atomic) {
                throw unsupported("UNSUMMARIZED_ATOMIC_EFFECTS", method.id);
            } else if (instruction instanceof StoreInstruction store
                    && store.typeKind() == TypeKind.INT
                    && store.slot() != 0) pop(stack, Slot.Kind.INT, method);
            else if (instruction instanceof IncrementInstruction increment && increment.slot() != 0) {
                /* int local only */
            } else if (instruction instanceof NewObjectInstruction allocation
                    && SCALAR_ATOMICS.contains(allocation.className().asInternalName())) {
                if (!setup) throw unsupported("UNSUMMARIZED_ATOMIC_EFFECTS", method.id);
                stack.add(new Slot.Atomic(null));
            } else if (instruction instanceof FieldInstruction field) {
                var id = program.hierarchy.field(new BytecodeProgram.FieldId(
                        field.owner().asInternalName(),
                        field.name().stringValue(),
                        field.type().stringValue()));
                if (id == null) throw unsupported("UNSUMMARIZED_PUBLICATION_OR_FIELD", method.id);
                boolean write = code == Opcode.PUTFIELD || code == Opcode.PUTSTATIC;
                if (SCALAR_ATOMIC_DESCRIPTORS.contains(id.descriptor())) {
                    var info = program.fields.get(id);
                    boolean isFinalInstance = info != null
                            && code != Opcode.GETSTATIC
                            && code != Opcode.PUTSTATIC
                            && (info.flags() & ClassFile.ACC_FINAL) != 0;
                    if (!isFinalInstance) throw unsupported("UNSUMMARIZED_ATOMIC_EFFECTS", method.id);
                    if (write) {
                        if (!setup) throw unsupported("UNSUMMARIZED_ATOMIC_EFFECTS", method.id);
                        popAtomic(stack, method);
                        pop(stack, Slot.Kind.THIS, method);
                        effects.put(op.bci(), new Access(id, true));
                    } else {
                        pop(stack, Slot.Kind.THIS, method);
                        stack.add(new Slot.Atomic(id));
                        effects.put(op.bci(), new Access(id, false));
                    }
                } else if (Set.of("I", "Z").contains(id.descriptor())) {
                    if (write) pop(stack, Slot.Kind.INT, method);
                    if (code == Opcode.GETFIELD || code == Opcode.PUTFIELD) pop(stack, Slot.Kind.THIS, method);
                    if (!write) stack.add(Slot.Kind.INT);
                    effects.put(op.bci(), new Access(id, write));
                } else throw unsupported("UNSUMMARIZED_PUBLICATION_OR_FIELD", method.id);
            } else if (instruction instanceof InvokeInstruction call) {
                String cOwner = call.owner().asInternalName();
                String cName = call.name().stringValue();
                String cDesc = call.type().stringValue();
                if (setup && cOwner.equals("java/lang/Object") && cName.equals("<init>") && cDesc.equals("()V")) {
                    pop(stack, Slot.Kind.THIS, method);
                    fuel = add(fuel, 1);
                } else if (setup
                        && SCALAR_ATOMICS.contains(cOwner)
                        && cName.equals("<init>")
                        && (cDesc.equals("()V") || cDesc.equals("(I)V") || cDesc.equals("(Z)V"))) {
                    if (!cDesc.equals("()V")) pop(stack, Slot.Kind.INT, method);
                    popAtomic(stack, method);
                    fuel = add(fuel, 1);
                } else if (SCALAR_ATOMICS.contains(cOwner) && code == Opcode.INVOKEVIRTUAL) {
                    var resolved = new BytecodeMethod.Id(cOwner, cName, cDesc);
                    if (!BytecodeAtomics.handles(resolved) || cName.equals("<init>"))
                        throw unsupported("UNSUMMARIZED_ATOMIC_EFFECTS", method.id);
                    if (cName.equals("compareAndSet")) {
                        pop(stack, Slot.Kind.INT, method);
                        pop(stack, Slot.Kind.INT, method);
                    } else if (cName.equals("set")
                            || cName.equals("getAndSet")
                            || cName.equals("getAndAdd")
                            || cName.equals("addAndGet")) {
                        pop(stack, Slot.Kind.INT, method);
                    }
                    var receiver = popAtomic(stack, method);
                    if (receiver.field() == null) throw unsupported("UNSUMMARIZED_ATOMIC_EFFECTS", method.id);
                    if (!cName.equals("set")) stack.add(Slot.Kind.INT);
                    fuel = add(fuel, 1);
                    effects.put(op.bci(), new Access(receiver.field(), !cName.equals("get")));
                } else throw unsupported("UNSUMMARIZED_INTRINSIC_OR_CALL", method.id);
            } else if (instruction instanceof BranchInstruction) {
                if (code.name().startsWith("IF_ICMP")) {
                    pop(stack, Slot.Kind.INT, method);
                    pop(stack, Slot.Kind.INT, method);
                } else if (Set.of(Opcode.IFEQ, Opcode.IFNE, Opcode.IFLT, Opcode.IFLE, Opcode.IFGT, Opcode.IFGE)
                        .contains(code)) pop(stack, Slot.Kind.INT, method);
                else if (code != Opcode.GOTO && code != Opcode.GOTO_W)
                    throw unsupported("UNSUMMARIZED_BRANCH", method.id);
            } else if (instruction instanceof LookupSwitchInstruction || instruction instanceof TableSwitchInstruction)
                pop(stack, Slot.Kind.INT, method);
            else
                switch (code) {
                    case NOP, RETURN -> {}
                    case IRETURN -> pop(stack, Slot.Kind.INT, method);
                    case DUP -> {
                        if (stack.isEmpty()) throw unsupported("UNPROVEN_STACK", method.id);
                        stack.add(stack.getLast());
                    }
                    case POP -> {
                        if (stack.isEmpty()) throw unsupported("UNPROVEN_STACK", method.id);
                        stack.removeLast();
                    }
                    case INEG, I2B, I2C, I2S -> {
                        pop(stack, Slot.Kind.INT, method);
                        stack.add(Slot.Kind.INT);
                    }
                    case IADD, ISUB, IMUL, IAND, IOR, IXOR, ISHL, ISHR, IUSHR -> {
                        pop(stack, Slot.Kind.INT, method);
                        pop(stack, Slot.Kind.INT, method);
                        stack.add(Slot.Kind.INT);
                    }
                    default -> throw unsupported("UNSUMMARIZED_OPCODE:" + code.name(), method.id);
                }
            for (int next : BytecodeVerifier.successors(method, op)) {
                var old = before.get(next);
                if (old == null) {
                    budget.charge(stack.size(), method.id);
                    before.put(next, List.copyOf(stack));
                } else if (!old.equals(stack)) {
                    boolean atomicMismatch = old.size() == stack.size();
                    if (atomicMismatch) {
                        boolean sawDiffAtomic = false;
                        for (int i = 0; i < old.size(); i++) {
                            var a = old.get(i);
                            var b = stack.get(i);
                            if (!a.equals(b) && (a instanceof Slot.Atomic || b instanceof Slot.Atomic)) {
                                sawDiffAtomic = true;
                                break;
                            }
                        }
                        if (sawDiffAtomic) throw unsupported("UNSUMMARIZED_ATOMIC_EFFECTS", method.id);
                    }
                    throw unsupported("UNPROVEN_RECEIVER_MERGE", method.id);
                }
            }
        }
        return new Summary(fuel, effects);
    }

    /** Checks an independently verified stack category without executing target values.
     * @param stack analysis operand categories
     * @param expected required category
     * @param method diagnostic declaration */
    private static void pop(List<Slot> stack, Slot expected, BytecodeMethod method) {
        if (stack.isEmpty() || !stack.removeLast().equals(expected))
            throw unsupported("UNPROVEN_RECEIVER_OR_STACK", method.id);
    }

    /** Pops a proven scalar atomic receiver slot.
     * @param stack analysis operand categories
     * @param method diagnostic declaration
     * @return popped atomic slot */
    private static Slot.Atomic popAtomic(List<Slot> stack, BytecodeMethod method) {
        if (stack.isEmpty() || !(stack.removeLast() instanceof Slot.Atomic atomic))
            throw unsupported("UNSUMMARIZED_ATOMIC_EFFECTS", method.id);
        return atomic;
    }

    /** Saturating resource arithmetic never turns uncertainty into a small demand.
     * @param left accumulated demand
     * @param right nonnegative additional demand
     * @return saturated sum */
    static long add(long left, long right) {
        return right > Long.MAX_VALUE - left ? Long.MAX_VALUE : left + right;
    }

    /** Captures the admitted dynamic continuation with owned value containers.
     * @param state committed state
     * @param actor selected actor
     * @return complete action identity for this certificate domain */
    static Action action(BytecodeState state, int actor) {
        var e = state.executions.get(actor);
        var frames = new ArrayList<FrameKey>();
        for (var f : e.frames) frames.add(new FrameKey(f.method.location(f.bci), f.entered, f.locals, f.stack));
        return new Action(
                actor,
                e.phase,
                e.instructions,
                e.allocations,
                e.cells,
                e.nextSequence,
                e.eventLocation,
                e.returned,
                frames);
    }

    /** Collects every possible remaining read/write, including unchosen forward branches.
     * @param decision current program certificate
     * @param state committed state
     * @param actor actor continuation
     * @return conservative remaining effects */
    private static Map<BytecodeProgram.FieldId, Boolean> future(Decision decision, BytecodeState state, int actor) {
        var e = state.executions.get(actor);
        if (e.phase != Phase.RUNNING) return Map.of();
        var frame = e.frames.getLast();
        var fields = new HashMap<BytecodeProgram.FieldId, Boolean>();
        for (var entry : decision.summaries().get(frame.method.id).accesses().entrySet())
            if (entry.getKey() >= frame.bci) {
                var access = entry.getValue();
                fields.merge(access.field(), access.write(), (left, right) -> left || right);
            }
        return fields;
    }

    /** Independence requires complete future effects, observation preservation and the resource certificate.
     * @param decision proved domain
     * @param state committed state
     * @param left first actor
     * @param right distinct competing actor
     * @return whether all remaining actions of these continuations commute */
    static boolean independent(Decision decision, BytecodeState state, int left, int right) {
        if (left == right || decision.observeAll()) return false;
        var a = future(decision, state, left);
        var b = future(decision, state, right);
        for (var access : a.entrySet())
            if (b.containsKey(access.getKey()) && (access.getValue() || b.get(access.getKey()))) return false;
        return true;
    }

    /** Builds a dynamic persistent component; outside continuations commute with its entire future.
     * @param decision proved summaries
     * @param state committed state
     * @param enabled all enabled actors, including sleeping choices
     * @return deterministic persistent enabled subset */
    static List<Integer> persistent(Decision decision, BytecodeState state, List<Integer> enabled) {
        if (enabled.isEmpty()) return enabled;
        var selected = new LinkedHashSet<Integer>();
        selected.add(enabled.getFirst());
        // A component has at most enabled.size() vertices, hence that many closure passes suffice.
        for (int ignored : enabled)
            for (int actor : enabled)
                if (!selected.contains(actor))
                    for (int member : List.copyOf(selected))
                        if (!independent(decision, state, actor, member)) {
                            selected.add(actor);
                            break;
                        }
        return enabled.stream().filter(selected::contains).toList();
    }

    /** Rejects a runtime contradiction before reducing any unexpected operation or pending failure.
     * @param decision admitted metadata
     * @param state actual state
     * @return whether all admitted actor/resource invariants still hold */
    static boolean runtimeSafe(Decision decision, BytecodeState state) {
        for (int actor = 0; actor < decision.program().actors.size(); actor++) {
            var e = state.executions.get(actor);
            var summary = decision.summaries().get(decision.program().actors.get(actor));
            if (!Set.of(Phase.RUNNING, Phase.RETURNING, Phase.TERMINATION_PENDING, Phase.TERMINATED)
                            .contains(e.phase)
                    || e.fault != null
                    || e.throwable != null
                    || e.faultPayload != null
                    || e.cutoff != null
                    || e.intrinsic != null
                    || e.allocations != 0
                    || e.cells != 0
                    || e.frames.size() > 1
                    || e.instructions > summary.fuel()
                    || e.frames.stream().anyMatch(f -> f.methodMonitor != null || f.constructorReceiver != null))
                return false;
        }
        return true;
    }
}
