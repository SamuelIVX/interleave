/** Malformed metadata is bounded and classified before recursive JDK annotation decoding. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.format.BytecodeProgramLoader.load;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.classfile.*;
import java.lang.classfile.attribute.RuntimeInvisibleAnnotationsAttribute;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.Arrays;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodePreflightContractTest {
    /** Nested annotation values share the inclusive depth bound with array values.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void nestedAnnotationsRetainTheInclusiveDepthBound(@TempDir Path directory) throws Exception {
        var classes = fixture(directory);
        var file = classes.resolve("Fixture.class");
        var api = ClassFile.of();
        var original = api.parse(Files.readAllBytes(file));
        for (int depth : new int[] {31, 32, 33}) {
            var attribute = new RawAttribute("RuntimeInvisibleAnnotations", 15 + 7 * depth, out -> {
                out.writeU2(2);
                header(out, "Ldev/samhb/interleave/bytecode/Model;", 0);
                header(out, "LUnrelated;", 1);
                utf(out, "value");
                for (int i = 0; i < depth; i++) {
                    out.writeU1('@');
                    header(out, "LUnrelated;", 1);
                    utf(out, "value");
                }
                out.writeU1('s');
                utf(out, "end");
            });
            Files.write(file, api.transformClass(original, (out, item) -> {
                if (item instanceof RuntimeInvisibleAnnotationsAttribute) out.with(attribute);
                else out.with(item);
            }));
            if (depth <= 32) assertDoesNotThrow(() -> load(classes, "Fixture"));
            else failure(classes, "LIMIT", "Annotation nesting exceeds32");
        }
    }

    /** Zero-length known and extension attributes are not negative extents.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void zeroLengthAttributesRemainAdmissible(@TempDir Path directory) throws Exception {
        for (String name : new String[] {"Deprecated", "FixtureMarker"}) {
            var classes = fixture(directory.resolve(name));
            append(classes, new RawAttribute(name, 0, out -> {}));
            assertDoesNotThrow(() -> load(classes, "Fixture"));
        }
    }

    /** Bad name indexes retain the name diagnostic, including the exact pool-count boundary.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void invalidAttributeNamesKeepTheirDiagnostic(@TempDir Path directory) throws Exception {
        var classes = fixture(directory);
        append(classes, new RawAttribute("FixtureMarker", 0, out -> {}));
        var file = classes.resolve("Fixture.class");
        byte[] original = Files.readAllBytes(file);
        assertEquals(0, ByteBuffer.wrap(original).getInt(original.length - 4));
        int count = Short.toUnsignedInt(ByteBuffer.wrap(original).getShort(8));
        for (int index : new int[] {0, count, count + 1}) {
            var input = original.clone();
            ByteBuffer.wrap(input).putShort(input.length - 6, (short) index);
            Files.write(file, input);
            failure(classes, "MALFORMED", "Invalid attribute name");
        }
    }

    /** Negative and oversized lengths fail before a body slice or JDK parser is created.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void invalidAttributeLengthsKeepTheirDiagnostic(@TempDir Path directory) throws Exception {
        for (int length : new int[] {-1, Integer.MAX_VALUE}) {
            var classes = fixture(directory.resolve("length" + length));
            append(classes, new RawAttribute("FixtureMarker", length, out -> {}));
            failure(classes, "MALFORMED", "Invalid attribute length");
        }
    }

    /** Recognized containers must consume their own declared body, even when their list is empty.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void recognizedMetadataCannotHideTrailingBytes(@TempDir Path directory) throws Exception {
        for (String name : new String[] {"RuntimeVisibleAnnotations", "RuntimeVisibleTypeAnnotations"}) {
            var classes = fixture(directory.resolve(name));
            append(classes, new RawAttribute(name, 3, out -> {
                out.writeU2(0);
                out.writeU1(127);
            }));
            failure(classes, "MALFORMED", "Trailing annotation/code metadata");
        }
    }

    /** Ordinary and default-value containers validate element tags before later metadata checks.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void invalidAnnotationValuesRetainTheirDiagnostic(@TempDir Path directory) throws Exception {
        var ordinary = fixture(directory.resolve("ordinary"));
        append(ordinary, new RawAttribute("RuntimeVisibleAnnotations", 9, out -> {
            out.writeU2(1);
            header(out, "LUnrelated;", 1);
            utf(out, "value");
            out.writeU1('?');
        }));
        failure(ordinary, "MALFORMED", "Invalid annotation value tag");
        var defaults = fixture(directory.resolve("default"));
        var api = ClassFile.of();
        var file = defaults.resolve("Fixture.class");
        Files.write(file, api.transformClass(api.parse(Files.readAllBytes(file)), (out, item) -> {
            if (item instanceof MethodModel method && method.methodName().equalsString("helper"))
                out.transformMethod(
                        method,
                        MethodTransform.endHandler(builder ->
                                builder.with(new RawAttribute("AnnotationDefault", 1, body -> body.writeU1('?')))));
            else out.with(item);
        }));
        failure(defaults, "MALFORMED", "Invalid annotation value tag");
    }

    /** A Code container outside a method rejects before attempting to decode its body.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void codeContainersRequireMethodPlacement(@TempDir Path directory) throws Exception {
        var classes = fixture(directory);
        append(classes, new RawAttribute("Code", 0, out -> {}));
        failure(classes, "MALFORMED", "Code attribute outside a method");
    }

    /** One-, two- and three-byte type targets retain all target information and valid context.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void typeAnnotationTargetsRetainCompleteOffsets(@TempDir Path directory) throws Exception {
        for (int target : new int[] {0x10, 0x16, 0x47}) {
            var classes = fixture(directory.resolve("target" + target));
            var api = ClassFile.of();
            var file = classes.resolve("Fixture.class");
            int targetBytes = target == 0x10 ? 2 : target == 0x16 ? 1 : 3;
            var attribute = new RawAttribute("RuntimeInvisibleTypeAnnotations", 8 + targetBytes, out -> {
                out.writeU2(1);
                out.writeU1(target);
                if (target == 0x10) out.writeU2(65535);
                else if (target == 0x16) out.writeU1(0);
                else {
                    out.writeU2(1);
                    out.writeU1(0);
                }
                out.writeU1(0);
                header(out, "LUnrelated;", 0);
            });
            var model = api.parse(Files.readAllBytes(file));
            if (target == 0x10)
                Files.write(file, api.transformClass(model, ClassTransform.endHandler(out -> out.with(attribute))));
            else if (target == 0x16)
                Files.write(file, api.transformClass(model, (out, item) -> {
                    if (item instanceof MethodModel method
                            && method.methodName().equalsString("helper"))
                        out.transformMethod(method, MethodTransform.endHandler(builder -> builder.with(attribute)));
                    else out.with(item);
                }));
            else
                Files.write(
                        file,
                        api.transformClass(
                                model,
                                ClassTransform.transformingMethodBodies(
                                        method -> method.methodName().equalsString("helper"),
                                        CodeTransform.endHandler(out -> out.with(attribute)))));
            assertDoesNotThrow(() -> load(classes, "Fixture"));
        }
    }

    /** Nonempty array-component paths consume both bytes of each path entry.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void typeAnnotationPathsRetainBothBytesPerEntry(@TempDir Path directory) throws Exception {
        var classes = fixture(directory);
        var api = ClassFile.of();
        var file = classes.resolve("Fixture.class");
        var attribute = new RawAttribute("RuntimeInvisibleTypeAnnotations", 10, out -> {
            out.writeU2(1);
            out.writeU1(0x13);
            out.writeU1(1);
            out.writeU1(0);
            out.writeU1(0);
            header(out, "LUnrelated;", 0);
        });
        Files.write(file, api.transformClass(api.parse(Files.readAllBytes(file)), (out, item) -> {
            if (item instanceof FieldModel field && field.fieldName().equalsString("items"))
                out.transformField(field, FieldTransform.endHandler(builder -> builder.with(attribute)));
            else out.with(item);
        }));
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** Unsupported type-target bytes fail at the target discriminator, not a later truncated field.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void invalidTypeTargetsRetainTheirDiagnostic(@TempDir Path directory) throws Exception {
        var classes = fixture(directory);
        append(classes, new RawAttribute("RuntimeVisibleTypeAnnotations", 3, out -> {
            out.writeU2(1);
            out.writeU1(255);
        }));
        failure(classes, "MALFORMED", "Invalid type-annotation target");
    }

    /** Pool tags and truncated UTF payloads retain the first bounded-preflight explanation.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void invalidPoolTagsAndExtentsRetainTheirDiagnostic(@TempDir Path directory) throws Exception {
        var classes = fixture(directory);
        var file = classes.resolve("Fixture.class");
        var original = Files.readAllBytes(file);
        for (int tag : new int[] {0, 255}) {
            var input = original.clone();
            input[10] = (byte) tag;
            Files.write(file, input);
            failure(classes, "MALFORMED", "Invalid constant-pool tag");
        }
        var input = original.clone();
        assertTrue(input.length < 65535);
        input[10] = 1;
        input[11] = (byte) 255;
        input[12] = (byte) 255;
        Files.write(file, input);
        failure(classes, "MALFORMED", "Invalid metadata extent");
    }

    /** The class container itself rejects bytes beyond its final attribute table.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void classContainersCannotHideTrailingBytes(@TempDir Path directory) throws Exception {
        var classes = fixture(directory);
        var file = classes.resolve("Fixture.class");
        var original = Files.readAllBytes(file);
        Files.write(file, Arrays.copyOf(original, original.length + 1));
        failure(classes, "MALFORMED", "Trailing class bytes");
    }

    /** Compiles an accepted model with the field, parameter and cast contexts used by metadata fixtures.
     * @param directory compiler workspace
     * @return immutable class directory before the explicit fixture edit
     * @throws Exception for fixture failures */
    private static Path fixture(Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory,
                26,
                "@Model public class Fixture{Object[] items;public Fixture(){}@Actor(id=0)public void actor(){}static void helper(Object value){String text=(String)value;}}");
        assertDoesNotThrow(() -> load(classes, "Fixture"));
        return classes;
    }

    /** Appends a test-owned class attribute without decoding or executing the target on the host.
     * @param classes fixture root
     * @param attribute exact container to emit
     * @throws Exception for fixture failures */
    private static void append(Path classes, RawAttribute attribute) throws Exception {
        var api = ClassFile.of();
        var file = classes.resolve("Fixture.class");
        Files.write(
                file,
                api.transformClass(
                        api.parse(Files.readAllBytes(file)), ClassTransform.endHandler(out -> out.with(attribute))));
    }

    /** Requires the public category, distinguishing explanation and absence of an invented position.
     * @param classes fixture root
     * @param category expected public classification
     * @param message preflight explanation */
    private static void failure(Path classes, String category, String message) {
        var error = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
        assertEquals(category, error.category());
        assertTrue(error.getMessage().contains(message), error.getMessage());
        assertNull(error.location());
    }

    /** Writes one annotation header using actual constant-pool references.
     * @param out fixture sink
     * @param descriptor annotation descriptor
     * @param pairs element/value pair count */
    private static void header(BufWriter out, String descriptor, int pairs) {
        utf(out, descriptor);
        out.writeU2(pairs);
    }

    /** Writes a UTF8 constant-pool reference, without assuming compiler index numbering.
     * @param out fixture sink
     * @param value entry content */
    private static void utf(BufWriter out, String value) {
        out.writeIndex(out.constantPool().utf8Entry(value));
    }

    /** Standard/custom container writer used only to construct public-loader inputs. */
    private static final class RawAttribute extends CustomAttribute<RawAttribute> {
        private final int length;
        private final Consumer<BufWriter> body;
        /** Defines explicit bytes and declared length, including intentionally malformed lengths.
         * @param name attribute discriminator
         * @param length declared body extent
         * @param body byte writer */
        private RawAttribute(String name, int length, Consumer<BufWriter> body) {
            super(mapper(name));
            this.length = length;
            this.body = body;
        }
        /** Supplies the existing Class-File API custom-attribute seam for one attribute name.
         * @param name attribute discriminator
         * @return writer with constant-pool reference stability */
        private static AttributeMapper<RawAttribute> mapper(String name) {
            return new AttributeMapper<>() {
                /** {@inheritDoc} */
                @Override
                public String name() {
                    return name;
                }
                /** Unused fixture read path: the public loader uses the JDK's standard mappers.
                 * @param enclosing unused
                 * @param reader unused
                 * @param offset unused
                 * @return no value
                 * @throws UnsupportedOperationException always, because this mapper only writes */
                @Override
                public RawAttribute readAttribute(AttributedElement enclosing, ClassReader reader, int offset) {
                    throw new UnsupportedOperationException();
                }
                /** Writes the declared header and bytes, including deliberately malformed test containers.
                 * @param out fixture sink
                 * @param attribute requested container */
                @Override
                public void writeAttribute(BufWriter out, RawAttribute attribute) {
                    out.writeIndex(attribute.attributeName());
                    out.writeInt(attribute.length);
                    attribute.body.accept(out);
                }
                /** {@inheritDoc} */
                @Override
                public AttributeStability stability() {
                    return AttributeStability.CP_REFS;
                }
            };
        }
    }
}
