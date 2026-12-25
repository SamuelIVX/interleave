/**
 * Owned invocation frame using real bytecode continuations, not source step ordinals.
 */
package dev.samhb.interleave.bytecode;

import java.util.*;

/**
 * Mutable only within an owned execution snapshot.
 */
final class BytecodeFrame {
    /**
     * Immutable interpreted method.
     */
    final BytecodeMethod method;
    /**
     * Local slots, with null denoting a verifier-uninitialized slot.
     */
    final NavigableMap<Integer, BytecodeState.Value> locals = new TreeMap<>();
    /**
     * Operand values; a category-two operand remains one value on this list.
     */
    final ArrayList<BytecodeState.Value> stack = new ArrayList<>();
    /**
     * Real current byte index.
     */
    int bci;
    /** Original constructor receiver, independent of verifier-legal overwrites of local zero. */
    final BytecodeState.Ref constructorReceiver;
    /**
     * Whether implicit synchronized entry has completed.
     */
    boolean entered;
    /**
     * Acquired method monitor, null when not synchronized/entered.
     */
    BytecodeState.Ref methodMonitor;

    /**
     * Starts an invocation.
     * @param method validated method
     * @param arguments receiver followed by declared arguments
     */
    BytecodeFrame(BytecodeMethod method, List<BytecodeState.Value> arguments) {
        this.method = method;
        constructorReceiver = method.id.name().equals("<init>") ? (BytecodeState.Ref) arguments.getFirst() : null;
        int slot = 0;
        for (var argument : arguments) {
            store(slot, argument);
            slot += width(argument);
        }
        entered = (method.flags & java.lang.classfile.ClassFile.ACC_SYNCHRONIZED) == 0;
    }

    /**
     * Copies a frame without aliasing operand/local containers.
     * @param original owned frame to copy
     */
    private BytecodeFrame(BytecodeFrame original) {
        method = original.method;
        locals.putAll(original.locals);
        stack.addAll(original.stack);
        bci = original.bci;
        entered = original.entered;
        methodMonitor = original.methodMonitor;
        constructorReceiver = original.constructorReceiver;
    }

    /**
     * Copies mutable containers while retaining immutable metadata and value identities.
     * @return isolated mutable frame
     */
    BytecodeFrame copy() {
        return new BytecodeFrame(this);
    }

    /**
     * Removes and returns the top modeled operand.
     * @return top operand, removing it
     */
    BytecodeState.Value pop() {
        return stack.removeLast();
    }

    /**
     * Appends operands in bottom-to-top order.
     * @param value next operand
     */
    void push(BytecodeState.Value value) {
        stack.add(value);
    }

    /** Returns JVM slot width without converting the value.
     * @param value operand or local
     * @return one or two JVM slots */
    static int width(BytecodeState.Value value) {
        return value instanceof BytecodeState.LongValue || value instanceof BytecodeState.DoubleBits ? 2 : 1;
    }

    /** Stores a local, invalidating either overlapping half of an earlier wide value.
     * @param slot first destination slot
     * @param value value to store */
    void store(int slot, BytecodeState.Value value) {
        if (locals.get(slot) == BytecodeState.Top.SLOT) locals.remove(slot - 1);
        if (width(locals.get(slot)) == 2) locals.remove(slot + 1);
        locals.put(slot, value);
        if (width(value) == 2) {
            if (width(locals.get(slot + 1)) == 2) locals.remove(slot + 2);
            locals.put(slot + 1, BytecodeState.Top.SLOT);
        }
    }
}
