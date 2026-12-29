/** Stable diagnostic codes and actionable remedies for bytecode loader UNSUPPORTED/LIMIT rejections. */
package dev.samhb.interleave.bytecode;

import java.util.List;

/**
 * Maps known {@code UNSUPPORTED} and {@code LIMIT} loader messages to stable diagnostic codes
 * and concise remedies documented in {@code docs/diagnostics.md}.
 */
public final class BytecodeDiagnostics {
    /**
     * Immutable catalog entry for one diagnostic pattern.
     *
     * @param code stable identifier anchored in {@code docs/diagnostics.md}
     * @param category owning {@link BytecodeLoadException#category()} value
     * @param prefix leading message substring produced by the loader
     * @param hint concise one-line remedy, or an explicit no-workaround statement
     */
    public record Entry(String code, String category, String prefix, String hint) {}

    private static final List<Entry> ENTRIES = List.of(
            // UNSUPPORTED — concat & metadata
            new Entry(
                    "BC-UNSUPPORTED-INVOKEDYNAMIC",
                    "UNSUPPORTED",
                    "Only exact StringConcatFactory.makeConcatWithConstants recipes are supported",
                    "Replace lambdas or custom invokedynamic bootstraps with named methods or classes."),
            new Entry(
                    "BC-UNSUPPORTED-TYPE-SWITCH-LABEL",
                    "UNSUPPORTED",
                    "Unsupported SwitchBootstraps.typeSwitch label",
                    "Use Class, String, or Integer case labels in pattern switches; enum or custom dynamic constant labels are rejected."),
            new Entry(
                    "BC-UNSUPPORTED-LAMBDA",
                    "UNSUPPORTED",
                    "Unsupported LambdaMetafactory recipe",
                    "Use standard non-adapted LambdaMetafactory.metafactory lambdas or method references (no altMetafactory, constructor refs, or boxing adaptation)."),
            new Entry(
                    "BC-UNSUPPORTED-CONCAT-OPERAND",
                    "UNSUPPORTED",
                    "Concat accepts only primitive/String operands",
                    "Convert operands to String or primitive values before concatenation."),
            new Entry(
                    "BC-UNSUPPORTED-CONCAT-SLOTS",
                    "UNSUPPORTED",
                    "Concat exceeds StringConcatFactory's 200 parameter slots",
                    "Split the concatenation expression into smaller StringBuilder appends or multiple expressions."),
            new Entry(
                    "BC-UNSUPPORTED-CONCAT-CONST",
                    "UNSUPPORTED",
                    "Unsupported concat constant",
                    "Use only String or primitive constants in string concatenation recipes."),
            new Entry(
                    "BC-UNSUPPORTED-RECORD",
                    "UNSUPPORTED",
                    "Record metadata is outside the initial profile",
                    "Use a plain final class with explicit fields instead of a Java record."),
            // UNSUPPORTED — methods & platform calls
            new Entry(
                    "BC-UNSUPPORTED-METHOD-MODIFIER",
                    "UNSUPPORTED",
                    "Reachable native/abstract/bridge method",
                    "Replace with a concrete Java method body; native methods are not interpreted."),
            new Entry(
                    "BC-UNSUPPORTED-THREAD-SUBCLASS",
                    "UNSUPPORTED",
                    "Thread subclasses may not override start or join:",
                    "Pass a Runnable or lambda to new Thread(Runnable) instead of overriding start() or join()."),
            new Entry(
                    "BC-UNSUPPORTED-PLATFORM-ALLOC",
                    "UNSUPPORTED",
                    "Platform allocation is outside the exception profile",
                    "Allocate application classes, supported exception/atomic types, String, or actor-local StringBuilder."),
            new Entry(
                    "BC-UNSUPPORTED-ARRAY-OP",
                    "UNSUPPORTED",
                    "Unsupported array operation",
                    "Only primitive/reference array load/store/length and proven-local clone are supported."),
            new Entry(
                    "BC-UNSUPPORTED-INIT-CAUSE",
                    "UNSUPPORTED",
                    "Throwable.initCause may invoke unsupported target callbacks",
                    "Pass the cause to a supported exception constructor instead of calling initCause."),
            new Entry(
                    "BC-UNSUPPORTED-PLATFORM-OP",
                    "UNSUPPORTED",
                    "Unsupported platform operation",
                    "Replace with an application helper or a descriptor listed in Spec 97/100; no host fallback is allowed."),
            new Entry(
                    "BC-UNSUPPORTED-FILL-STACK-TRACE",
                    "UNSUPPORTED",
                    "Application Throwable fillInStackTrace override",
                    "Remove the fillInStackTrace override; stack-trace APIs are not modeled."),
            new Entry(
                    "BC-UNSUPPORTED-PLATFORM-META",
                    "UNSUPPORTED",
                    "Unknown platform metadata:",
                    "Remove references to unsupported JDK classes; only the closed java.base subset is loaded."),
            new Entry(
                    "BC-UNSUPPORTED-SECURE-DIR",
                    "UNSUPPORTED",
                    "Classpath provider lacks secure directory access",
                    "Use a local filesystem directory implementing SecureDirectoryStream."),
            new Entry(
                    "BC-UNSUPPORTED-CLASS-VERSION",
                    "UNSUPPORTED",
                    "Expected non-preview Java17–26 class file",
                    "Recompile without --enable-preview using javac --release 17 through 26."),
            new Entry(
                    "BC-UNSUPPORTED-CLASS-KIND",
                    "UNSUPPORTED",
                    "Unsupported application class kind",
                    "Use ordinary classes or interfaces; enums, records, and modules are outside this profile."),
            new Entry(
                    "BC-UNSUPPORTED-CONSTANT-VALUE",
                    "UNSUPPORTED",
                    "Unsupported executable ConstantValue type",
                    "Use primitive or String constants, or initialize the field inside the fixture constructor."),
            new Entry(
                    "BC-UNSUPPORTED-CLINIT",
                    "UNSUPPORTED",
                    "Executable application <clinit>",
                    "Only straight-line constants, plain new Object(), 1D primitive arrays, own-class PUTSTATIC (Spec 137), and synthetic $assertionsDisabled prefix (Spec 139) are admitted."),
            new Entry(
                    "BC-UNSUPPORTED-COMP-TYPE",
                    "UNSUPPORTED",
                    "Invalid computation type",
                    "No workaround in the current SC profile; ensure bytecode was emitted by javac 17–26."),
            // UNSUPPORTED — verifier & library analysis
            new Entry(
                    "BC-UNSUPPORTED-IMPLICIT-MESSAGE",
                    "UNSUPPORTED",
                    "Cannot prove implicit VM message unavailable to getMessage",
                    "Catch a statically typed application exception or avoid calling getMessage on implicit VM faults."),
            new Entry(
                    "BC-UNSUPPORTED-BUILDER-ESCAPE",
                    "UNSUPPORTED",
                    "Cannot prove StringBuilder remains actor/setup-local",
                    "Keep StringBuilder instances local to the creating actor and publish only the resulting String."),
            new Entry(
                    "BC-UNSUPPORTED-CLONE-SHARED",
                    "UNSUPPORTED",
                    "Cannot prove array clone source free of concurrent mutation",
                    "Clone only arrays proven actor-exclusive or unmodified after setup, or copy elements manually."),
            new Entry(
                    "BC-UNSUPPORTED-OPCODE",
                    "UNSUPPORTED",
                    "Unsupported reachable opcode",
                    "Rewrite using supported Java 17–26 constructs (avoid lambdas/invokedynamic outside concat)."),
            new Entry(
                    "BC-UNSUPPORTED-CLEANUP-ENTRY",
                    "UNSUPPORTED",
                    "Cleanup cannot have normal control-flow entry",
                    "Compile standard try/finally or synchronized blocks with javac; do not hand-craft monitor jumps."),
            new Entry(
                    "BC-UNSUPPORTED-MONITOR-SLOT",
                    "UNSUPPORTED",
                    "Monitor entry needs compiler lock-slot wiring",
                    "Use synchronized blocks or methods emitted by javac."),
            new Entry(
                    "BC-UNSUPPORTED-MONITOR-BRANCH",
                    "UNSUPPORTED",
                    "Branch bypasses compiler monitor wiring",
                    "Use structured synchronized blocks emitted by javac without jumping across lock boundaries."),
            // LIMIT
            new Entry(
                    "BC-LIMIT-ANNOTATION-DEPTH",
                    "LIMIT",
                    "Annotation nesting exceeds32",
                    "Flatten nested annotations to depth 32 or less."),
            new Entry(
                    "BC-LIMIT-CLASSES",
                    "LIMIT",
                    "More than64 application classes",
                    "Reduce the fixture's reachable class graph to 64 classes or fewer."),
            new Entry(
                    "BC-LIMIT-INPUT-BYTES",
                    "LIMIT",
                    "Class/aggregate input byte limit exceeded",
                    "Reduce class size (<= 1 MiB each, <= 8 MiB total); BytecodeLimits does not raise input ceilings."),
            new Entry(
                    "BC-LIMIT-SETUP-DEFAULT-CELLS",
                    "LIMIT",
                    "Setup default cells exceed allowance",
                    "Increase BytecodeLimits.setupHeapCells or shrink fixture setup state."),
            new Entry(
                    "BC-LIMIT-SUPPRESSION-CELLS",
                    "LIMIT",
                    "Empty suppression constant exceeds setup cell allowance",
                    "Increase BytecodeLimits.setupHeapCells."),
            new Entry(
                    "BC-LIMIT-STRING-CONSTANTS",
                    "LIMIT",
                    "String constants exceed String/setup cell allowance",
                    "Increase BytecodeLimits.maxStringLength or setupHeapCells, or shorten string literals."),
            new Entry(
                    "BC-LIMIT-WRAPPER-CACHE",
                    "LIMIT",
                    "Wrapper cache exceeds setup cell allowance",
                    "Increase BytecodeLimits.setupHeapCells."),
            new Entry(
                    "BC-LIMIT-LIBRARY-ANALYSIS",
                    "LIMIT",
                    "Library allocation-flow analysis budget exceeded",
                    "Simplify deep local/stack origin propagation or split large helper methods; see Spec 138."));

    /** Prevents instantiation of this static catalog. */
    private BytecodeDiagnostics() {}

    /**
     * Returns all registered diagnostic entries.
     *
     * @return immutable list of catalog entries
     */
    public static List<Entry> entries() {
        return ENTRIES;
    }

    /**
     * Looks up the first matching catalog entry for a loader diagnostic.
     *
     * @param category diagnostic category such as {@code UNSUPPORTED} or {@code LIMIT}
     * @param message raw loader diagnostic message
     * @return matching entry, or {@code null} when uncataloged
     */
    public static Entry lookup(String category, String message) {
        if (category == null || message == null) {
            return null;
        }
        for (Entry entry : ENTRIES) {
            if (entry.category().equals(category) && message.startsWith(entry.prefix())) {
                return entry;
            }
        }
        return null;
    }
}
