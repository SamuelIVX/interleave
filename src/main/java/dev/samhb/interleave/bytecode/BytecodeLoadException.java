/**
 * Fail-closed loading diagnostics, distinct from interpreted actor failures.
 */
package dev.samhb.interleave.bytecode;

/**
 * Reports malformed/unsupported input, unavailable metadata, limits and interpreted setup failures.
 */
public final class BytecodeLoadException extends IllegalArgumentException {
    /**
     * Stable diagnostic family.
     */
    final String category;
    /**
     * Actual application location, or null for file/class-level diagnostics.
     */
    final BytecodeLocation location;

    /**
     * Stable catalog code for known UNSUPPORTED/LIMIT diagnostics, or null when uncataloged.
     */
    private final String code;
    /**
     * Concise one-line remedy for known UNSUPPORTED/LIMIT diagnostics, or null when uncataloged.
     */
    private final String hint;

    /**
     * Constructs an actionable diagnostic without executing or retaining a target throwable.
     * @param category stable diagnostic family
     * @param message problem description
     * @param location real bytecode position when available
     */
    BytecodeLoadException(String category, String message, BytecodeLocation location) {
        this(category, message, location, BytecodeDiagnostics.lookup(category, message));
    }

    /**
     * Internal constructor attaching an already-resolved catalog entry.
     *
     * @param category stable diagnostic family
     * @param message problem description
     * @param location real bytecode position when available
     * @param entry optional catalog entry supplying code and hint
     */
    private BytecodeLoadException(
            String category, String message, BytecodeLocation location, BytecodeDiagnostics.Entry entry) {
        super(category
                + ": "
                + message
                + (location == null ? "" : " at " + location)
                + (entry == null ? "" : " [" + entry.code() + ": " + entry.hint() + "]"));
        this.category = category;
        this.location = location;
        this.code = entry == null ? null : entry.code();
        this.hint = entry == null ? null : entry.hint();
    }

    /** Returns the stable diagnostic family, such as INPUT, MALFORMED, UNSUPPORTED or LIMIT.
     * @return diagnostic category */
    public String category() {
        return category;
    }

    /** Returns the actual interpreted location when available, without inventing a source span.
     * @return bytecode location, or null for file/class-level diagnostics */
    public BytecodeLocation location() {
        return location;
    }

    /** Returns the stable diagnostic code for cataloged UNSUPPORTED/LIMIT errors, or null.
     * @return diagnostic code, or null when uncataloged */
    public String code() {
        return code;
    }

    /** Returns a concise one-line remedy for cataloged UNSUPPORTED/LIMIT errors, or null.
     * @return actionable remedy hint, or null when uncataloged */
    public String hint() {
        return hint;
    }
}
