/** Explicit trusted platform metadata for the exception profile; never loads target classes. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.bytecode.BytecodeLoader.problem;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.*;
import java.util.*;

/** Parses java.base resources only; metadata availability does not admit arbitrary JDK execution. */
final class BytecodePlatform {
    /** Types whose references are admitted by the current profile. */
    private static final Set<String> ADMITTED = Set.of(
            "java/util/concurrent/atomic/AtomicInteger",
            "java/util/concurrent/atomic/AtomicBoolean",
            "java/util/concurrent/atomic/AtomicReference",
            "java/lang/StringBuilder",
            "java/lang/Object",
            "java/lang/Enum",
            "java/lang/Record",
            "java/lang/Integer",
            "java/lang/Boolean",
            "java/lang/Byte",
            "java/lang/Short",
            "java/lang/Long",
            "java/lang/Character",
            "java/lang/Float",
            "java/lang/Double",
            "java/lang/Math",
            "java/util/Objects",
            "java/util/List",
            "java/util/ArrayList",
            "java/util/Map",
            "java/util/HashMap",
            "java/util/Queue",
            "java/util/Deque",
            "java/util/ArrayDeque",
            "java/util/NoSuchElementException",
            "java/lang/Throwable",
            "java/lang/Exception",
            "java/lang/RuntimeException",
            "java/lang/NullPointerException",
            "java/lang/ArithmeticException",
            "java/lang/IllegalMonitorStateException",
            "java/lang/ClassCastException",
            "java/lang/NegativeArraySizeException",
            "java/lang/ArrayIndexOutOfBoundsException",
            "java/lang/ArrayStoreException",
            "java/lang/IndexOutOfBoundsException",
            "java/lang/IllegalArgumentException",
            "java/lang/IllegalStateException",
            "java/lang/IllegalThreadStateException",
            "java/lang/InterruptedException",
            "java/lang/Thread",
            "java/lang/Runnable",
            "java/lang/Error",
            "java/lang/AssertionError",
            "java/lang/LinkageError",
            "java/lang/IncompatibleClassChangeError",
            "java/lang/String",
            "java/lang/StringIndexOutOfBoundsException",
            "java/lang/AutoCloseable");
    /** Only this java.base reader supplies production metadata. */
    private static final BytecodePlatform SHARED = new BytecodePlatform();
    /** Resource access for one independent bootstrap. */
    private final Resources resources;
    /** Published only after the entire hierarchy has been read and frozen. */
    private volatile Map<String, ClassModel> bootstrap;

    /** Opens class resources by module-relative path. */
    @FunctionalInterface
    interface Resources {
        /** Opens a resource for the caller to close.
         * @param path class resource including the .class suffix
         * @return input stream or null for a missing resource
         * @throws IOException if the resource cannot be opened */
        InputStream open(String path) throws IOException;
    }

    /** Creates an independent reader for the trusted java.base module. */
    BytecodePlatform() {
        this(path -> Object.class.getModule().getResourceAsStream(path));
    }

    /** Creates an isolated bootstrap that cannot replace or populate the shared cache.
     * @param resources source of class files for this reader only */
    BytecodePlatform(Resources resources) {
        this.resources = resources;
    }

    /** Tests explicit reference admission, independently of the broader metadata-only ancestor closure.
     * @param name JVM internal type
     * @return whether the selected profile admits this platform reference */
    static boolean admitted(String name) {
        return ADMITTED.contains(name);
    }

    /** Resolves frozen platform metadata without application class loading or reflection.
     * @return immutable java.base hierarchy closure
     * @throws BytecodeLoadException for unavailable trusted bootstrap metadata */
    static Map<String, ClassModel> metadata() {
        return SHARED.load();
    }

    /** Reads the hierarchy once per cold caller. Concurrent first reads may race harmlessly.
     * A failed read leaves the next caller free to retry.
     * @return immutable closure of the admitted types and their ancestors
     * @throws BytecodeLoadException for a missing or unreadable class resource */
    Map<String, ClassModel> load() {
        var cached = bootstrap;
        if (cached != null) return cached;
        var types = new TreeMap<String, ClassModel>();
        var pending = new ArrayDeque<>(ADMITTED);
        while (!pending.isEmpty()) {
            String name = pending.removeFirst();
            if (types.containsKey(name)) continue;
            try (var input = resources.open(name + ".class")) {
                if (input == null) throw problem("METADATA", "Missing trusted platform type " + name, null);
                var model = ClassFile.of().parse(input.readAllBytes());
                types.put(name, model);
                model.superclass().ifPresent(parent -> pending.add(parent.asInternalName()));
                model.interfaces().forEach(face -> pending.add(face.asInternalName()));
            } catch (IOException failure) {
                throw problem("METADATA", "Cannot read trusted platform type " + name, null);
            }
        }
        cached = Map.copyOf(types);
        bootstrap = cached;
        return cached;
    }
    /** Distinguishes supported construction from metadata-only ancestors and reference types.
     * @param name trusted internal type
     * @return whether this profile models allocation and declared constructors */
    static boolean constructible(String name) {
        return ADMITTED.contains(name)
                && BytecodeWrappers.kind(name) == null
                && !Set.of(
                                "java/lang/Math",
                                "java/util/Objects",
                                "java/util/List",
                                "java/util/Map",
                                "java/util/Queue",
                                "java/util/Deque",
                                "java/lang/AutoCloseable",
                                "java/lang/Runnable",
                                "java/lang/Record",
                                "java/lang/Error",
                                "java/lang/LinkageError")
                        .contains(name);
    }

    /** Tests exact declared trusted operations; metadata alone never permits execution.
     * @param id resolved declaration
     * @return whether the exception profile supplies this operation */
    static boolean intrinsic(BytecodeMethod.Id id) {
        return BytecodeIntrinsics.handles(id) || throwableIntrinsic(id);
    }

    /** Tests the existing exception-only protocol independently of general library intrinsics.
     * @param id resolved target
     * @return whether the Throwable interpreter owns this exact operation */
    static boolean throwableIntrinsic(BytecodeMethod.Id id) {
        if (id == null || !ADMITTED.contains(id.owner()) || !throwable(id.owner())) return false;
        if (id.name().equals("<init>"))
            return constructible(id.owner())
                    && (Set.of("()V", "(Ljava/lang/String;)V", "(Ljava/lang/String;Ljava/lang/Throwable;)V")
                                    .contains(id.descriptor())
                            || id.owner().equals("java/lang/Throwable")
                                    && id.descriptor().equals("(Ljava/lang/String;Ljava/lang/Throwable;ZZ)V"));
        return id.owner().equals("java/lang/Throwable")
                        && Set.of(
                                        "getMessage()Ljava/lang/String;",
                                        "getCause()Ljava/lang/Throwable;",
                                        "addSuppressed(Ljava/lang/Throwable;)V",
                                        "getSuppressed()[Ljava/lang/Throwable;")
                                .contains(id.name() + id.descriptor())
                || id.owner().equals("java/lang/NullPointerException")
                        && id.name().equals("getMessage")
                        && id.descriptor().equals("()Ljava/lang/String;");
    }

    /** Separates exception constructors from newly admitted non-Throwable platform constructors.
     * @param owner trusted platform type
     * @return whether it derives from Throwable */
    private static boolean throwable(String owner) {
        for (String next = owner;
                next != null;
                next = metadata()
                        .get(next)
                        .superclass()
                        .map(c -> c.asInternalName())
                        .orElse(null)) if (next.equals("java/lang/Throwable")) return true;
        return false;
    }
}
