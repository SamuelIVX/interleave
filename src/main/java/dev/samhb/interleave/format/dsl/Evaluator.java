/** Evaluates declarative expressions against a {@link DynamicState}. */
package dev.samhb.interleave.format.dsl;

import dev.samhb.interleave.core.FailureEvidence;
import dev.samhb.interleave.format.registry.RegistryException;

/**
 * Evaluates declarative expressions against a {@link DynamicState}.
 */
public final class Evaluator {

    /** Prevents instantiation of this utility class. */
    private Evaluator() {}

    /** Classifies evaluator failures consistently at step and property observation boundaries.
     * @param error non-null modeled evaluation failure; arbitrary messages are never exposed
     * @return stable category based on the exception type and evaluator-owned message prefixes
     */
    static FailureEvidence.Category failureCategory(RuntimeException error) {
        String message = error.getMessage() == null ? "" : error.getMessage();
        return message.startsWith("% by zero")
                ? FailureEvidence.Category.MODULO_BY_ZERO
                : error instanceof IndexOutOfBoundsException || message.startsWith("Array index out of bounds")
                        ? FailureEvidence.Category.ARRAY_BOUNDS
                        : FailureEvidence.Category.OTHER_EVALUATION_ERROR;
    }

    /**
     * Applies one type-checked assignment with the same RHS-before-index order as declarative steps.
     * @param effect validated assignment
     * @param state mutable execution scratch
     * @param owner owning thread
     * @throws EvalException for invalid modeled indices or arithmetic
     */
    public static void assign(Effect effect, DynamicState state, int owner) {
        Value value = eval(effect.rhs(), state, owner);
        switch (effect.lhs()) {
            case Lhs.FieldLhs f -> {
                if (state.decl().findField(f.name()).type() == FieldType.BOOL) state.setBool(f.name(), value.asBool());
                else state.setInt(f.name(), value.asInt());
            }
            case Lhs.LocalLhs l -> {
                if (state.decl().findLocal(l.name()).type() == FieldType.BOOL)
                    state.setLocalBool(owner, l.name(), value.asBool());
                else state.setLocalInt(owner, l.name(), value.asInt());
            }
            case Lhs.ArrayLhs a ->
                assignArray(
                        state.getArrayRef(a.arrayName()),
                        eval(a.index(), state, owner).asInt(),
                        value.asInt());
            case Lhs.LocalArrayLhs a ->
                assignArray(
                        state.getLocalArrayRef(owner, a.localName()),
                        eval(a.index(), state, owner).asInt(),
                        value.asInt());
        }
    }

    /** Writes a checked modeled array element, classifying bounds failures consistently.
     * @param array mutable modeled array owned by the supplied state
     * @param index evaluated target position
     * @param value already evaluated assignment value
     * @throws EvalException if the index lies outside the modeled array
     */
    private static void assignArray(int[] array, int index, int value) {
        if (index < 0 || index >= array.length) throw new EvalException("Array index out of bounds");
        array[index] = value;
    }

    /**
     * Evaluation result.
     */
    public sealed interface Value permits IntVal, BoolVal {
        /**
         * Returns int value if this is IntVal.
         * @return integer payload
         */
        int asInt();
        /**
         * Returns bool value if this is BoolVal.
         * @return boolean payload
         */
        boolean asBool();
        /**
         * Returns type.
         * @return INT or BOOL according to the represented payload
         */
        FieldType type();
    }

    /**
     * Integer value.
     * @param value literal payload
     */
    public record IntVal(int value) implements Value {
        /**
         * Returns the integer payload or rejects conversion from a boolean value.
         * @return integer payload
         */
        @Override
        public int asInt() {
            return value;
        }
        /**
         * Returns the boolean payload or rejects conversion from an integer value.
         * @return boolean payload
         * @throws IllegalStateException if the payload has the other DSL value category
         */
        @Override
        public boolean asBool() {
            throw new IllegalStateException("not bool");
        }
        /**
         * Returns type for this int val.
         * @return INT or BOOL according to the represented payload
         */
        @Override
        public FieldType type() {
            return FieldType.INT;
        }
    }

    /**
     * Boolean value.
     * @param value literal payload
     */
    public record BoolVal(boolean value) implements Value {
        /**
         * Returns the integer payload or rejects conversion from a boolean value.
         * @return integer payload
         * @throws IllegalStateException if the payload has the other DSL value category
         */
        @Override
        public int asInt() {
            throw new IllegalStateException("not int");
        }
        /**
         * Returns the boolean payload or rejects conversion from an integer value.
         * @return boolean payload
         */
        @Override
        public boolean asBool() {
            return value;
        }
        /**
         * Returns type for this bool val.
         * @return INT or BOOL according to the represented payload
         */
        @Override
        public FieldType type() {
            return FieldType.BOOL;
        }
    }

    /**
     * Thrown for runtime evaluation errors (OOB, % by zero) that should surface as VIOLATION.
     */
    public static final class EvalException extends RuntimeException {
        /**
         * Creates eval exception from the supplied values.
         * @param msg diagnostic explaining the failure
         */
        public EvalException(String msg) {
            super(msg);
        }
    }

    /**
     * Evaluates expression.
     *
     * @param expr expression
     * @param state dynamic state
     * @param tid owning thread id
     * @return value
     * @throws EvalException on OOB or % by zero
     */
    public static Value eval(Expr expr, DynamicState state, int tid) {
        if (expr instanceof Expr.IntLit i) return new IntVal(i.value());
        if (expr instanceof Expr.BoolLit b) return new BoolVal(b.value());
        if (expr instanceof Expr.TidRef) return new IntVal(tid);
        if (expr instanceof Expr.VarRef v) {
            FieldDecl f = state.decl().findField(v.name());
            if (f == null) throw new RegistryException("Unknown field '" + v.name() + "'");
            if (f.type() == FieldType.INT) return new IntVal(state.getInt(v.name()));
            if (f.type() == FieldType.BOOL) return new BoolVal(state.getBool(v.name()));
            throw new RegistryException("Field '" + v.name() + "' is array; use " + v.name() + "[index]");
        }
        if (expr instanceof Expr.LocalRef l) {
            LocalDecl ld = state.decl().findLocal(l.name());
            if (ld == null) throw new RegistryException("Unknown local '" + l.name() + "'");
            if (ld.type() == FieldType.INT) return new IntVal(state.getLocalInt(tid, l.name()));
            if (ld.type() == FieldType.BOOL) return new BoolVal(state.getLocalBool(tid, l.name()));
            throw new RegistryException("Local '" + l.name() + "' is array; use local." + l.name() + "[index]");
        }
        if (expr instanceof Expr.ArrayAccess a) {
            if (a.arrayName().startsWith("local.")) {
                String localName = a.arrayName().substring("local.".length());
                LocalDecl ld = state.decl().findLocal(localName);
                if (ld == null || ld.type() != FieldType.INT_ARRAY)
                    throw new RegistryException("Unknown local array '" + localName + "'");
                Value idxVal = eval(a.index(), state, tid);
                if (idxVal.type() != FieldType.INT) throw new RegistryException("Array index must be int");
                int idx = idxVal.asInt();
                int[] arr = state.getLocalArrayRef(tid, localName);
                if (idx < 0 || idx >= arr.length)
                    throw new EvalException(
                            "Array index out of bounds: " + a.arrayName() + "[" + idx + "] length " + arr.length);
                return new IntVal(arr[idx]);
            }
            FieldDecl f = state.decl().findField(a.arrayName());
            if (f == null || f.type() != FieldType.INT_ARRAY)
                throw new RegistryException("Unknown array field '" + a.arrayName() + "'");
            Value idxVal = eval(a.index(), state, tid);
            if (idxVal.type() != FieldType.INT) throw new RegistryException("Array index must be int");
            int idx = idxVal.asInt();
            int[] arr = state.getArray(a.arrayName());
            if (idx < 0 || idx >= arr.length)
                throw new EvalException(
                        "Array index out of bounds: " + a.arrayName() + "[" + idx + "] length " + arr.length);
            return new IntVal(arr[idx]);
        }
        if (expr instanceof Expr.UnaryOp u) {
            Value v = eval(u.operand(), state, tid);
            return switch (u.op()) {
                case "!" -> {
                    if (v.type() != FieldType.BOOL) throw new RegistryException("! requires bool");
                    yield new BoolVal(!v.asBool());
                }
                case "-" -> {
                    if (v.type() != FieldType.INT) throw new RegistryException("- requires int");
                    yield new IntVal(-v.asInt());
                }
                default -> throw new RegistryException("Unknown unary op " + u.op());
            };
        }
        if (expr instanceof Expr.BinaryOp b) {
            // short-circuit for && ||
            if ("&&".equals(b.op()) || "||".equals(b.op())) {
                Value left = eval(b.left(), state, tid);
                if (left.type() != FieldType.BOOL) throw new RegistryException(b.op() + " requires bool");
                boolean lv = left.asBool();
                if ("&&".equals(b.op()) && !lv) return new BoolVal(false);
                if ("||".equals(b.op()) && lv) return new BoolVal(true);
                Value right = eval(b.right(), state, tid);
                if (right.type() != FieldType.BOOL) throw new RegistryException(b.op() + " requires bool");
                boolean rv = right.asBool();
                return new BoolVal("&&".equals(b.op()) ? (lv && rv) : (lv || rv));
            }
            Value left = eval(b.left(), state, tid);
            Value right = eval(b.right(), state, tid);
            return switch (b.op()) {
                case "+" -> {
                    if (left.type() != FieldType.INT || right.type() != FieldType.INT)
                        throw new RegistryException("+ requires int");
                    yield new IntVal(left.asInt() + right.asInt());
                }
                case "-" -> {
                    if (left.type() != FieldType.INT || right.type() != FieldType.INT)
                        throw new RegistryException("- requires int");
                    yield new IntVal(left.asInt() - right.asInt());
                }
                case "*" -> {
                    if (left.type() != FieldType.INT || right.type() != FieldType.INT)
                        throw new RegistryException("* requires int");
                    yield new IntVal(left.asInt() * right.asInt());
                }
                case "%" -> {
                    if (left.type() != FieldType.INT || right.type() != FieldType.INT)
                        throw new RegistryException("% requires int");
                    int rv = right.asInt();
                    if (rv == 0) throw new EvalException("% by zero");
                    yield new IntVal(left.asInt() % rv);
                }
                case "==" -> {
                    if (left.type() != right.type()) throw new RegistryException("== requires same type");
                    if (left.type() == FieldType.INT) yield new BoolVal(left.asInt() == right.asInt());
                    yield new BoolVal(left.asBool() == right.asBool());
                }
                case "!=" -> {
                    if (left.type() != right.type()) throw new RegistryException("!= requires same type");
                    if (left.type() == FieldType.INT) yield new BoolVal(left.asInt() != right.asInt());
                    yield new BoolVal(left.asBool() != right.asBool());
                }
                case "<" -> {
                    if (left.type() != FieldType.INT || right.type() != FieldType.INT)
                        throw new RegistryException("< requires int");
                    yield new BoolVal(left.asInt() < right.asInt());
                }
                case "<=" -> {
                    if (left.type() != FieldType.INT || right.type() != FieldType.INT)
                        throw new RegistryException("<= requires int");
                    yield new BoolVal(left.asInt() <= right.asInt());
                }
                case ">" -> {
                    if (left.type() != FieldType.INT || right.type() != FieldType.INT)
                        throw new RegistryException("> requires int");
                    yield new BoolVal(left.asInt() > right.asInt());
                }
                case ">=" -> {
                    if (left.type() != FieldType.INT || right.type() != FieldType.INT)
                        throw new RegistryException(">= requires int");
                    yield new BoolVal(left.asInt() >= right.asInt());
                }
                default -> throw new RegistryException("Unknown binary op " + b.op());
            };
        }
        throw new RegistryException("Unknown expr type");
    }
}
