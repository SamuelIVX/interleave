/** A {@link SharedState} whose shape comes from a {@link StateDecl} rather than from Java fields. */
package dev.samhb.interleave.format.dsl;

import dev.samhb.interleave.core.SharedState;
import java.io.DataOutput;
import java.io.IOException;
import java.util.Arrays;

/**
 * A {@link SharedState} whose shape comes from a {@link StateDecl} rather than from Java fields.
 *
 * <p>Where a hand-written state class declares its fields, this one holds an {@code Object[]} parallel
 * to {@link StateDecl#fields()} plus a {@code Object[][]} of per-thread locals, so a program read from
 * JSON can be explored without a generated class per declaration.
 *
 * <p><b>Encoding contract.</b> {@link #encodeTo(DataOutput)} writes declared fields in declaration
 * order, each as a type ordinal followed by its value, then the locals grouped by thread id. Two
 * consequences follow, and both are load-bearing:
 *
 * <ul>
 *   <li>Because the type ordinal is written before the value, a field declared {@code BOOL} cannot
 *       alias one declared {@code INT} with the same underlying number.
 *   <li>Because {@code decl} and {@code threadCount} <em>are</em> written, two structurally different
 *       declarations no longer encode identically. They did until Spec 13.05: {@code equals} compared
 *       both while {@code encodeTo} wrote neither, which was tracked as a gap by Spec 12.07 and
 *       escalated here. It is closed, and
 *       {@code StateEncodingFidelityTest} now asserts the declaration and thread count reach the
 *       encoding rather than asserting they are absent from it.
 * </ul>
 *
 * <p>Arrays are written as a length followed by each element, and locals follow grouped by thread id.
 * The per-value length prefix was load-bearing under Spec 12.07, which had no declaration in the
 * encoding: two declarations of {@code [p=[2], q=[]]} and {@code [p=[], q=[2]]} were distinct states
 * under {@link #equals} that encoded identically without it, the lone element migrating across the
 * field boundary. It is no longer load-bearing, because the declaration written above already carries
 * every array's length. Verified by experiment — deleting the prefix leaves the suite green — so it is
 * kept as defence in depth, not necessity. See Spec 13.05.
 */
public final class DynamicState implements SharedState {
    /** Decl. */
    private final StateDecl decl;
    /** Thread count. */
    private final int threadCount;
    /** Field values. */
    private final Object[] fieldValues; // per field index: Integer, Boolean, or int[]
    /** Local values. */
    private final Object[][] localValues; // [tid][localIdx]: Integer or Boolean

    /**
     * Creates state with initial values from declaration.
     *
     * @param decl state declaration
     * @param threadCount number of threads
     */
    public DynamicState(StateDecl decl, int threadCount) {
        this.decl = decl;
        this.threadCount = threadCount;
        this.fieldValues = new Object[decl.fields().size()];
        for (int i = 0; i < decl.fields().size(); i++) {
            FieldDecl f = decl.fields().get(i);
            switch (f.type()) {
                case INT -> fieldValues[i] = f.intInit();
                case BOOL -> fieldValues[i] = f.boolInit();
                case INT_ARRAY -> fieldValues[i] = Arrays.copyOf(f.arrayInit(), f.arrayInit().length);
            }
        }
        this.localValues = new Object[threadCount][decl.locals().size()];
        for (int tid = 0; tid < threadCount; tid++) {
            for (int j = 0; j < decl.locals().size(); j++) {
                LocalDecl l = decl.locals().get(j);
                if (l.type() == FieldType.INT) {
                    localValues[tid][j] = l.intInit();
                } else if (l.type() == FieldType.BOOL) {
                    localValues[tid][j] = l.boolInit();
                } else {
                    localValues[tid][j] = Arrays.copyOf(l.arrayInit(), l.arrayInit().length);
                }
            }
        }
    }

    /**
     * Wraps already-populated storage without copying.
     *
     * <p>Takes ownership rather than copying, so every caller must pass storage it will not reuse. Used
     * only by {@link #deepCopy()}, which builds fresh arrays anyway; a public or general-purpose path
     * through this constructor would alias two states onto one grid and make {@code equals} compare
     * different configurations as equal.
     *
     * @param decl the declaration describing the field and local layout
     * @param threadCount number of threads the locals grid has a row for
     * @param fieldValues per-field storage, parallel to {@code decl.fields()}
     * @param localValues per-thread storage indexed {@code [tid][localIndex]}
     */
    private DynamicState(StateDecl decl, int threadCount, Object[] fieldValues, Object[][] localValues) {
        this.decl = decl;
        this.threadCount = threadCount;
        this.fieldValues = fieldValues;
        this.localValues = localValues;
    }

    /**
     * Returns declaration.
     *
     * @return decl
     */
    public StateDecl decl() {
        return decl;
    }

    /**
     * Returns thread count.
     *
     * @return requested number of modeled threads
     */
    public int threadCount() {
        return threadCount;
    }

    /**
     * Reads a declared {@code INT} field.
     *
     * @param name the declared field name
     * @return its current value
     */
    public int getInt(String name) {
        int idx = indexOfField(name);
        return (Integer) fieldValues[idx];
    }

    /**
     * Writes a declared {@code INT} field.
     *
     * @param name the declared field name
     * @param value the value to store
     */
    public void setInt(String name, int value) {
        int idx = indexOfField(name);
        fieldValues[idx] = value;
    }

    /**
     * Reads a declared {@code BOOL} field.
     *
     * @param name the declared field name
     * @return its current value
     */
    public boolean getBool(String name) {
        int idx = indexOfField(name);
        return (Boolean) fieldValues[idx];
    }

    /**
     * Writes a declared {@code BOOL} field.
     *
     * @param name the declared field name
     * @param value the value to store
     */
    public void setBool(String name, boolean value) {
        int idx = indexOfField(name);
        fieldValues[idx] = value;
    }

    /**
     * Returns copy of array field.
     *
     * @param name field name
     * @return copy of array
     */
    public int[] getArray(String name) {
        int idx = indexOfField(name);
        int[] arr = (int[]) fieldValues[idx];
        return Arrays.copyOf(arr, arr.length);
    }

    /**
     * Returns direct array reference for internal use (no copy).
     *
     * @param name field name
     * @return array reference
     */
    int[] getArrayRef(String name) {
        int idx = indexOfField(name);
        return (int[]) fieldValues[idx];
    }

    /**
     * Sets array element.
     *
     * @param name array name
     * @param index element index
     * @param value value
     */
    public void setArrayElement(String name, int index, int value) {
        int[] arr = getArrayRef(name);
        arr[index] = value;
    }

    /**
     * Reads a thread's declared {@code INT} local.
     *
     * @param tid the thread id
     * @param name the declared local name
     * @return its current value
     */
    public int getLocalInt(int tid, String name) {
        int idx = indexOfLocal(name);
        return (Integer) localValues[tid][idx];
    }

    /**
     * Writes a thread's declared {@code INT} local.
     *
     * @param tid the thread id
     * @param name the declared local name
     * @param value the value to store
     */
    public void setLocalInt(int tid, String name, int value) {
        int idx = indexOfLocal(name);
        localValues[tid][idx] = value;
    }

    /**
     * Reads a thread's declared {@code BOOL} local.
     *
     * @param tid the thread id
     * @param name the declared local name
     * @return its current value
     */
    public boolean getLocalBool(int tid, String name) {
        int idx = indexOfLocal(name);
        return (Boolean) localValues[tid][idx];
    }

    /**
     * Writes a thread's declared {@code BOOL} local.
     *
     * @param tid the thread id
     * @param name the declared local name
     * @param value the value to store
     */
    public void setLocalBool(int tid, String name, boolean value) {
        int idx = indexOfLocal(name);
        localValues[tid][idx] = value;
    }

    /**
     * Returns a copy of a thread's declared {@code INT_ARRAY} local.
     *
     * @param tid the thread id
     * @param name the declared local name
     * @return copy of the array
     */
    public int[] getLocalArray(int tid, String name) {
        int idx = indexOfLocal(name);
        int[] arr = (int[]) localValues[tid][idx];
        return Arrays.copyOf(arr, arr.length);
    }

    /**
     * Returns direct array reference for internal use (no copy).
     *
     * @param tid the thread id
     * @param name the declared local name
     * @return array reference
     */
    int[] getLocalArrayRef(int tid, String name) {
        int idx = indexOfLocal(name);
        return (int[]) localValues[tid][idx];
    }

    /**
     * Sets a thread's local array element.
     *
     * @param tid the thread id
     * @param name the declared local name
     * @param index element index
     * @param value value to set
     */
    public void setLocalArrayElement(int tid, String name, int index, int value) {
        int[] arr = getLocalArrayRef(tid, name);
        arr[index] = value;
    }

    /**
     * Resolves a declared field name to its storage index.
     *
     * @param name the field name to resolve
     * @return the index into {@code fieldValues}
     * @throws IllegalArgumentException if no field is declared under that name
     */
    private int indexOfField(String name) {
        for (int i = 0; i < decl.fields().size(); i++)
            if (decl.fields().get(i).name().equals(name)) return i;
        throw new IllegalArgumentException("Unknown field: " + name);
    }

    /**
     * Resolves a declared local name to its column in every thread's row.
     *
     * <p>Resolves a column rather than a cell, so the result is valid for any thread id.
     *
     * @param name the local name to resolve
     * @return the column index within {@code localValues[tid]}
     * @throws IllegalArgumentException if no local is declared under that name
     */
    private int indexOfLocal(String name) {
        for (int i = 0; i < decl.locals().size(); i++)
            if (decl.locals().get(i).name().equals(name)) return i;
        throw new IllegalArgumentException("Unknown local: " + name);
    }

    /**
     * Returns a copy sharing no mutable structure with this one.
     *
     * <p>Array-valued fields need an element-wise copy. Aliasing them would let the search mutate a
     * configuration already recorded as visited, so two genuinely different configurations would
     * compare equal and pruning would discard real branches.
     *
     * @return an independent deep copy
     */
    @Override
    public SharedState deepCopy() {
        Object[] fieldCopy = new Object[fieldValues.length];
        for (int i = 0; i < fieldValues.length; i++) {
            Object v = fieldValues[i];
            if (v instanceof int[] arr) fieldCopy[i] = Arrays.copyOf(arr, arr.length);
            else fieldCopy[i] = v;
        }
        Object[][] localCopy = new Object[threadCount][decl.locals().size()];
        for (int tid = 0; tid < threadCount; tid++) {
            for (int j = 0; j < decl.locals().size(); j++) {
                Object lv = localValues[tid][j];
                if (lv instanceof int[] arr) localCopy[tid][j] = Arrays.copyOf(arr, arr.length);
                else localCopy[tid][j] = lv;
            }
        }
        return new DynamicState(decl, threadCount, fieldCopy, localCopy);
    }

    /**
     * Writes the canonical encoding: declared fields in order, then locals grouped by thread.
     *
     * <p>Every field is written as a type ordinal followed by its value, so an {@code INT} and a
     * {@code BOOL} holding the same number do not alias. Arrays additionally carry a length prefix,
     * because fields are concatenated and an unprefixed array would let its elements blur into the
     * next field. Locals follow in {@code [tid][slot]} order, which preserves which thread holds which
     * value — a commutative summary such as a sum would collapse {@code [1,2]} onto {@code [2,1]}, two
     * configurations {@link #equals} distinguishes.
     *
     * <p><b>This encoding is now exactly as fine as {@link #equals}.</b> The thread count and the whole
     * declaration are written ahead of the values, so every component {@code equals} compares — field
     * name, type, initial value and array initial, local name, type and initial — reaches the byte
     * stream. That closes the tracked gap 12.07 opened here and escalated to Specs 09/10: two states
     * differing only in their declaration or thread count used to compare unequal yet encode
     * identically, which matters because this encoding <em>is</em> the stores' visited identity, so a
     * collision prunes states from the search rather than raising an error.
     *
     * <p>Names are written, not just structure. A declaration renaming a field is a different state to
     * {@code equals}, so a structure-only encoding would still have collapsed it.
     *
     * <p>The declaration carries each array's length, which makes the per-value length prefixes below
     * redundant for injectivity — two states whose arrays differ in length necessarily differ in their
     * declarations, and the declaration is written first. The prefixes are kept anyway: they are cheap,
     * they keep the value stream self-describing if the declaration is ever dropped, and removing them
     * would trade a defence-in-depth for tidiness.
     *
     * @param out the sink to write to
     * @throws IOException if the sink fails
     */
    @Override
    public void encodeTo(DataOutput out) throws IOException {
        // Thread count and declaration first. Both are compared by equals, so an encoding that omitted
        // either would map distinct states onto one visited key. Spec 13.05.
        out.writeInt(threadCount);
        out.writeInt(decl.fields().size());
        for (FieldDecl f : decl.fields()) {
            out.writeUTF(f.name());
            out.writeInt(f.type().ordinal());
            out.writeInt(f.intInit());
            out.writeBoolean(f.boolInit());
            int[] init = f.arrayInit();
            if (init == null) {
                out.writeInt(-1);
            } else {
                out.writeInt(init.length);
                for (int v : init) out.writeInt(v);
            }
        }
        out.writeInt(decl.locals().size());
        for (LocalDecl l : decl.locals()) {
            out.writeUTF(l.name());
            out.writeInt(l.type().ordinal());
            out.writeInt(l.intInit());
            out.writeBoolean(l.boolInit());
            int[] init = l.arrayInit();
            if (init == null) {
                out.writeInt(-1);
            } else {
                out.writeInt(init.length);
                for (int v : init) out.writeInt(v);
            }
        }

        // fields in declaration order: type ordinal, then value
        for (int i = 0; i < decl.fields().size(); i++) {
            FieldDecl f = decl.fields().get(i);
            out.writeInt(f.type().ordinal());
            switch (f.type()) {
                case INT -> out.writeInt((Integer) fieldValues[i]);
                case BOOL -> out.writeBoolean((Boolean) fieldValues[i]);
                case INT_ARRAY -> {
                    int[] arr = (int[]) fieldValues[i];
                    out.writeInt(arr.length);
                    for (int v : arr) out.writeInt(v);
                }
            }
        }
        // locals per tid
        for (int tid = 0; tid < threadCount; tid++) {
            for (int j = 0; j < decl.locals().size(); j++) {
                LocalDecl l = decl.locals().get(j);
                if (l.type() == FieldType.INT) {
                    out.writeInt((Integer) localValues[tid][j]);
                } else if (l.type() == FieldType.BOOL) {
                    out.writeBoolean((Boolean) localValues[tid][j]);
                } else {
                    int[] arr = (int[]) localValues[tid][j];
                    out.writeInt(arr.length);
                    for (int v : arr) out.writeInt(v);
                }
            }
        }
    }

    /**
     * Compares by declared layout, thread count, field values, and locals.
     *
     * <p>Field values are compared per declared name and locals per {@code [tid][slot]}, using array
     * equality for array fields rather than reference equality. Every field and local that appears
     * here also participates in {@link #encodeTo}, which is what makes a
     * {@link dev.samhb.interleave.core.SharedState} encoding contract satisfiable: no state
     * {@code equals} distinguishes may be omitted from the encoding.
     *
     * @param o the object to compare against
     * @return true if both describe the same configuration
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof DynamicState that)) return false;
        if (threadCount != that.threadCount) return false;
        if (!decl.equals(that.decl)) return false;
        // compare field values
        for (int i = 0; i < fieldValues.length; i++) {
            Object a = fieldValues[i];
            Object b = that.fieldValues[i];
            if (a instanceof int[] arrA && b instanceof int[] arrB) {
                if (!Arrays.equals(arrA, arrB)) return false;
            } else if (!a.equals(b)) return false;
        }
        for (int tid = 0; tid < threadCount; tid++) {
            for (int j = 0; j < localValues[tid].length; j++) {
                Object a = localValues[tid][j];
                Object b = that.localValues[tid][j];
                if (a instanceof int[] arrA && b instanceof int[] arrB) {
                    if (!Arrays.equals(arrA, arrB)) return false;
                } else if (!a.equals(b)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Hashes consistently with {@link #equals}.
     *
     * <p>Arrays hash by content, matching the content comparison in {@link #equals}; hashing an array
     * by identity would separate two states the contract requires to be equal.
     *
     * @return a hash consistent with {@link #equals}
     */
    @Override
    public int hashCode() {
        int h = decl.hashCode() * 31 + threadCount;
        for (Object v : fieldValues) {
            if (v instanceof int[] arr) h = h * 31 + Arrays.hashCode(arr);
            else h = h * 31 + v.hashCode();
        }
        for (Object[] row : localValues) {
            for (Object v : row) {
                if (v instanceof int[] arr) h = h * 31 + Arrays.hashCode(arr);
                else h = h * 31 + v.hashCode();
            }
        }
        return h;
    }

    /**
     * Renders every declared field and local by name, for failure messages and oracle traces.
     *
     * <p>Not part of any contract — unlike {@link #hashCode()}, this may change freely. It must not be
     * used to key a store or explorer result map: configuration value identity comes from
     * {@link dev.samhb.interleave.state.CanonicalEncoder#configurationKey(Configuration)}, which
     * snapshots the canonical state payload rather than this diagnostic rendering.
     *
     * @return a human-readable rendering of the configuration
     */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("DynamicState{");
        for (int i = 0; i < decl.fields().size(); i++) {
            FieldDecl f = decl.fields().get(i);
            sb.append(f.name()).append("=");
            Object v = fieldValues[i];
            if (v instanceof int[] arr) sb.append(Arrays.toString(arr));
            else sb.append(v);
            if (i < decl.fields().size() - 1) sb.append(", ");
        }
        if (!decl.locals().isEmpty()) {
            if (!decl.fields().isEmpty()) sb.append(", ");
            for (int tid = 0; tid < threadCount; tid++) {
                for (int j = 0; j < decl.locals().size(); j++) {
                    LocalDecl l = decl.locals().get(j);
                    sb.append("t").append(tid).append(".").append(l.name()).append("=");
                    Object lv = localValues[tid][j];
                    if (lv instanceof int[] arr) sb.append(Arrays.toString(arr));
                    else sb.append(lv);
                    if (tid != threadCount - 1 || j != decl.locals().size() - 1) sb.append(", ");
                }
            }
        }
        sb.append("}");
        return sb.toString();
    }
}
