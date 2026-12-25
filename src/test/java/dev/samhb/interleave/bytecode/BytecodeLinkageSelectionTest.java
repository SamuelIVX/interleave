/** JVM differential linkage and public-loader hierarchy/access admission regressions. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.bytecode.BytecodeState.*;
import static dev.samhb.interleave.format.BytecodeProgramLoader.load;
import static java.lang.classfile.ClassFile.*;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.classfile.*;
import java.lang.constant.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeLinkageSelectionTest {
    /** Special selection skips static shadows and does not repeat resolution access checks.
     * @param directory compiler workspace
     * @throws Exception for compiler/oracle failures */
    @Test
    void specialSelectionUsesInstanceDeclarations(@TempDir Path directory) throws Exception {
        for (String variant : List.of("static", "instance", "package", "inaccessible")) {
            var work = directory.resolve(variant);
            var classes = compile(
                    work,
                    Map.of(
                            "a/A.java", "package a;public class A{public int m(){return 1;}}",
                            "b/B.java", "package b;public class B extends a.A{public int m(){return 2;}}",
                            "c/C.java", "package c;public class C extends b.B{public int call(){return super.m();}}",
                            "Fixture.java",
                                    "import dev.samhb.interleave.bytecode.*;@Model public class Fixture{public int result;public Fixture(){}@Actor(id=0)public void actor(){result=new c.C().call();}}"));
            var parser = ClassFile.of();
            Path child = classes.resolve("c/C.class");
            Files.write(
                    child,
                    parser.transformClass(
                            parser.parse(Files.readAllBytes(child)),
                            ClassTransform.transformingMethodBodies(
                                    m -> m.methodName().equalsString("call"), (code, item) -> {
                                        if (item instanceof java.lang.classfile.instruction.InvokeInstruction call)
                                            code.invokespecial(ClassDesc.of("a.A"), "m", call.typeSymbol());
                                        else code.with(item);
                                    })));
            if (!variant.equals("instance")) {
                Path target = classes.resolve(variant.equals("inaccessible") ? "a/A.class" : "b/B.class");
                Files.write(target, parser.transformClass(parser.parse(Files.readAllBytes(target)), (builder, item) -> {
                    if (item instanceof MethodModel method
                            && method.methodName().equalsString("m")) {
                        int flags = variant.equals("static") ? ACC_PUBLIC | ACC_STATIC : 0;
                        if (variant.equals("static"))
                            builder.withMethod(
                                    method.methodName(),
                                    method.methodType(),
                                    flags,
                                    out -> out.withCode(code -> code.iconst_2().ireturn()));
                        else builder.transformMethod(method, MethodTransform.endHandler(out -> out.withFlags(flags)));
                    } else builder.with(item);
                }));
            }
            String jvm = BytecodeFixtures.oracle(
                    work,
                    classes,
                    "try{Fixture f=new Fixture();f.actor();System.out.print(f.result);}catch(LinkageError e){System.out.print(e.getClass().getName());}");
            if (variant.equals("inaccessible")) {
                assertEquals("java.lang.IllegalAccessError", jvm);
                assertEquals(
                        "LINKAGE",
                        assertThrows(
                                        BytecodeLoadException.class,
                                        () -> BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults()))
                                .category);
            } else {
                int expected = variant.equals("static") ? 1 : 2;
                assertEquals(Integer.toString(expected), jvm);
                var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
                var state = BytecodeFixtures.run(program, program.initialState(), 0);
                assertEquals(Phase.TERMINATED, state.executions.get(0).phase);
                assertEquals(new Int(expected), state.fixtureField("result"));
            }
        }
    }

    /** Invokevirtual may select a nonpublic override of a default; invokeinterface may not.
     * @param directory compiler workspace
     * @throws Exception for compiler/oracle failures */
    @Test
    void selectedVisibilityDependsOnOpcode(@TempDir Path directory) throws Exception {
        for (boolean interfaceView : new boolean[] {false, true}) {
            var work = directory.resolve(interfaceView ? "interface" : "class");
            var classes = BytecodeFixtures.compile(
                    work,
                    26,
                    "interface I{default int m(){return 1;}}class Base implements I{}class Child extends Base{public int m(){return 2;}}@Model public class Fixture{public int result;public Fixture(){}@Actor(id=0)public void actor(){"
                            + (interfaceView ? "I" : "Base") + " value=new Child();result=value.m();}}");
            var parser = ClassFile.of();
            Path target = classes.resolve("Child.class");
            Files.write(target, parser.transformClass(parser.parse(Files.readAllBytes(target)), (builder, item) -> {
                if (item instanceof MethodModel method && method.methodName().equalsString("m"))
                    builder.transformMethod(method, MethodTransform.endHandler(out -> out.withFlags(0)));
                else builder.with(item);
            }));
            String jvm = BytecodeFixtures.oracle(
                    work,
                    classes,
                    "try{Fixture f=new Fixture();f.actor();System.out.print(f.result);}catch(LinkageError e){System.out.print(e.getClass().getName());}");
            if (interfaceView) {
                assertEquals("java.lang.IllegalAccessError", jvm);
                assertEquals(
                        "LINKAGE",
                        assertThrows(
                                        BytecodeLoadException.class,
                                        () -> BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults()))
                                .category);
            } else {
                assertEquals("2", jvm);
                var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
                assertEquals(
                        new Int(2),
                        BytecodeFixtures.run(program, program.initialState(), 0).fixtureField("result"));
            }
        }
    }

    /** Public permitted children may cross packages in the same unnamed module; nonpublic children may not.
     * @param directory compiler workspace
     * @throws Exception for compiler/oracle failures */
    @Test
    void sealedPublicCrossPackageSubtype(@TempDir Path directory) throws Exception {
        var classes = compile(
                directory,
                Map.of(
                        "a/Parent.java",
                        "package a;public class Parent{public int m(){return 7;}}",
                        "b/Child.java",
                        "package b;public final class Child extends a.Parent{}",
                        "b/Fixture.java",
                        "package b;import dev.samhb.interleave.bytecode.*;@Model public class Fixture{public int result;public Fixture(){}@Actor(id=0)public void actor(){result=new Child().m();}}"));
        var parser = ClassFile.of();
        Path parent = classes.resolve("a/Parent.class"), child = classes.resolve("b/Child.class");
        Files.write(
                parent,
                parser.transformClass(
                        parser.parse(Files.readAllBytes(parent)),
                        ClassTransform.endHandler(
                                out -> out.with(java.lang.classfile.attribute.PermittedSubclassesAttribute.ofSymbols(
                                        ClassDesc.of("b.Child"))))));
        assertEquals(
                "7",
                BytecodeFixtures.oracle(
                        directory, classes, "b.Fixture f=new b.Fixture();f.actor();System.out.print(f.result);"));
        var program = BytecodeLoader.load(classes, "b.Fixture", BytecodeLimits.defaults());
        assertEquals(
                new Int(7),
                BytecodeFixtures.run(program, program.initialState(), 0).fixtureField("result"));
        Files.write(
                child,
                parser.transformClass(
                        parser.parse(Files.readAllBytes(child)),
                        ClassTransform.endHandler(out -> out.withFlags(ACC_FINAL | ACC_SUPER))));
        assertEquals(
                "java.lang.IncompatibleClassChangeError",
                BytecodeFixtures.oracle(
                        directory,
                        classes,
                        "try{new b.Fixture().actor();}catch(LinkageError e){System.out.print(e.getClass().getName());}"));
        assertEquals(
                "LINKAGE",
                assertThrows(
                                BytecodeLoadException.class,
                                () -> BytecodeLoader.load(classes, "b.Fixture", BytecodeLimits.defaults()))
                        .category);
    }

    /** Many repeated calls must not multiply whole-hierarchy validation cost.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void repeatedCallsDoNotRepeatHierarchyValidation(@TempDir Path directory) throws Exception {
        var methods = new StringBuilder();
        for (int i = 0; i < 1500; i++) methods.append("public int m").append(i).append("(){return 0;}");
        var classes = BytecodeFixtures.compile(
                directory,
                26,
                "class Base{" + methods + "}class Child extends Base{"
                        + methods.toString().replace("m", "n")
                        + "}@Model public class Fixture{Child item=new Child();public Fixture(){}static void helper(){}@Actor(id=0)public void actor(){"
                        + "helper();".repeat(2000) + "}}");
        var program = assertTimeoutPreemptively(
                java.time.Duration.ofSeconds(20),
                () -> BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults()));
        assertEquals(3, program.classes.size());
    }

    /** Superclass cycles, interface parents and final parents fail at hierarchy validation, before execution.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void superclassEdgesRejectCyclesAndFinalParents(@TempDir Path directory) throws Exception {
        for (String variant : List.of("cycle", "final", "interface")) {
            boolean cycle = variant.equals("cycle");
            var classes = BytecodeFixtures.compile(
                    directory.resolve(variant),
                    26,
                    "class Base{}class Child extends Base{}@Model public class Fixture extends Child{public Fixture(){}@Actor(id=0)public void actor(){}}");
            assertDoesNotThrow(() -> load(classes, "Fixture"));
            var api = ClassFile.of();
            var path = classes.resolve("Base.class");
            var type = api.parse(Files.readAllBytes(path));
            Files.write(path, api.transformClass(type, ClassTransform.endHandler(out -> {
                if (cycle) out.withSuperclass(ClassDesc.of("Child"));
                else
                    out.withFlags(
                            variant.equals("final")
                                    ? type.flags().flagsMask() | ACC_FINAL
                                    : ACC_INTERFACE | ACC_ABSTRACT);
            })));
            hierarchyFailure(
                    classes, "Fixture", cycle ? "Cyclic superclass hierarchy" : "Invalid superclass kind/finality");
        }
    }

    /** Each inherited instance visibility forbids overriding a final declaration.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void finalInstanceOverridesRejectAcrossVisibilities(@TempDir Path directory) throws Exception {
        for (String visibility : List.of("public ", "protected ", "")) {
            var classes = BytecodeFixtures.compile(
                    directory.resolve("visibility" + visibility.length()),
                    26,
                    "class Base{" + visibility
                            + "int read(){return 1;}}class Child extends Base{public int read(){return 2;}}"
                            + "@Model public class Fixture extends Child{public Fixture(){}@Actor(id=0)public void actor(){}}");
            assertDoesNotThrow(() -> load(classes, "Fixture"));
            methodFlags(
                    classes,
                    "Base",
                    "read",
                    visibility.equals("public ")
                            ? ACC_PUBLIC | ACC_FINAL
                            : visibility.equals("protected ") ? ACC_PROTECTED | ACC_FINAL : ACC_FINAL);
            hierarchyFailure(classes, "Fixture", "Illegal final method override Child.read");
        }
    }

    /** Private and static declarations do not establish an instance override relationship.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void finalNamesWithoutOverrideRemainAdmissible(@TempDir Path directory) throws Exception {
        for (String variant : List.of("private-parent", "private-child", "static-parent", "static-child")) {
            var classes = BytecodeFixtures.compile(
                    directory.resolve(variant),
                    26,
                    "class Base{public int read(){return 1;}}class Child extends Base{public int read(){return 2;}}"
                            + "@Model public class Fixture{Child item;public Fixture(){}@Actor(id=0)public void actor(){}}");
            int parent = ACC_PUBLIC | ACC_FINAL, child = ACC_PUBLIC;
            if (variant.equals("private-parent")) parent = ACC_PRIVATE | ACC_FINAL;
            if (variant.equals("private-child")) child = ACC_PRIVATE;
            if (variant.equals("static-parent")) parent |= ACC_STATIC;
            if (variant.equals("static-child")) child |= ACC_STATIC;
            methodFlags(classes, "Base", "read", parent);
            methodFlags(classes, "Child", "read", child);
            assertDoesNotThrow(() -> load(classes, "Fixture"), variant);
        }
    }

    /** A package-private final ancestor does not forbid an unrelated declaration in another package.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void packagePrivateFinalMethodDoesNotCrossPackageBoundary(@TempDir Path directory) throws Exception {
        var classes = compile(
                directory,
                Map.of(
                        "a/Base.java", "package a;public class Base{final int read(){return 1;}}",
                        "b/Child.java", "package b;public class Child extends a.Base{public int read(){return 2;}}",
                        "b/Fixture.java",
                                "package b;import dev.samhb.interleave.bytecode.*;@Model public class Fixture extends Child{public Fixture(){}@Actor(id=0)public void actor(){}}"));
        assertDoesNotThrow(() -> load(classes, "b.Fixture"));
    }

    /** A sealed interface validates its permitted direct implementer even without an interface call.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void sealedInterfaceChecksItsDirectImplementer(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory,
                26,
                "interface Contract{}@Model public final class Fixture implements Contract{public Fixture(){}@Actor(id=0)public void actor(){}}");
        var api = ClassFile.of();
        var path = classes.resolve("Contract.class");
        var type = api.parse(Files.readAllBytes(path));
        for (String permitted : List.of("Fixture", "Other")) {
            Files.write(
                    path,
                    api.transformClass(
                            type,
                            ClassTransform.endHandler(out ->
                                    out.with(java.lang.classfile.attribute.PermittedSubclassesAttribute.ofSymbols(
                                            ClassDesc.of(permitted))))));
            if (permitted.equals("Fixture")) assertDoesNotThrow(() -> load(classes, "Fixture"));
            else hierarchyFailure(classes, "Fixture", "Subtype is not permitted by sealed parent Contract");
        }
    }

    /** The host must list its member; a different listed member does not grant nest access.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void nestMembershipRequiresReciprocalHostEntry(@TempDir Path directory) throws Exception {
        for (boolean missing : new boolean[] {false, true}) {
            var classes = BytecodeFixtures.compile(
                    directory.resolve(missing ? "missing" : "other"),
                    26,
                    "@Model public class Fixture{Nested item;public Fixture(){}@Actor(id=0)public void actor(){}static class Nested{}}");
            assertDoesNotThrow(() -> load(classes, "Fixture"));
            var api = ClassFile.of();
            var path = classes.resolve("Fixture.class");
            Files.write(path, api.transformClass(api.parse(Files.readAllBytes(path)), (out, item) -> {
                if (item instanceof java.lang.classfile.attribute.NestMembersAttribute) {
                    if (!missing)
                        out.with(java.lang.classfile.attribute.NestMembersAttribute.ofSymbols(
                                ClassDesc.of("Unrelated")));
                } else out.with(item);
            }));
            hierarchyFailure(classes, "Fixture", "Invalid nest membership");
        }
    }

    /** A nest host cannot itself delegate to another host, even when both lists are reciprocal.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void nestHostsCannotFormAChain(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory,
                26,
                "class Root{}@Model public class Fixture{Nested item;public Fixture(){}@Actor(id=0)public void actor(){}static class Nested{}}");
        assertDoesNotThrow(() -> load(classes, "Fixture"));
        var api = ClassFile.of();
        Path root = classes.resolve("Root.class"), host = classes.resolve("Fixture.class");
        Files.write(
                root,
                api.transformClass(
                        api.parse(Files.readAllBytes(root)),
                        ClassTransform.endHandler(
                                out -> out.with(java.lang.classfile.attribute.NestMembersAttribute.ofSymbols(
                                        ClassDesc.of("Fixture"))))));
        Files.write(
                host,
                api.transformClass(
                        api.parse(Files.readAllBytes(host)),
                        ClassTransform.endHandler(out ->
                                out.with(java.lang.classfile.attribute.NestHostAttribute.of(ClassDesc.of("Root"))))));
        hierarchyFailure(classes, "Fixture", "Invalid nest membership");
    }

    /** Members in the same named package can use package and protected fields and methods.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void sameNamedPackageGrantsMemberAccess(@TempDir Path directory) throws Exception {
        for (String visibility : List.of("", "protected ")) {
            var classes = compile(
                    directory.resolve("visibility" + visibility.length()),
                    Map.of(
                            "p/Box.java",
                            "package p;public class Box{" + visibility + "int value;" + visibility + "void read(){}}",
                            "p/Fixture.java",
                            "package p;import dev.samhb.interleave.bytecode.*;@Model public class Fixture{public Fixture(){}@Actor(id=0)public void actor(){Box box=new Box();box.value=7;box.read();}}"));
            assertDoesNotThrow(() -> load(classes, "p.Fixture"));
        }
    }

    /** Cross-package private, protected and package access reject at the real field or call reference.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void unrelatedPackagesCannotUseNonpublicMembers(@TempDir Path directory) throws Exception {
        for (boolean field : new boolean[] {false, true})
            for (int visibility : new int[] {0, ACC_PRIVATE, ACC_PROTECTED}) {
                var classes = compile(
                        directory.resolve((field ? "field" : "method") + visibility),
                        Map.of(
                                "a/Box.java",
                                "package a;public class Box{public int value;public void read(){}}",
                                "b/Fixture.java",
                                "package b;import dev.samhb.interleave.bytecode.*;@Model public class Fixture{public Fixture(){}@Actor(id=0)public void actor(){a.Box box=new a.Box();"
                                        + (field ? "box.value=7;" : "box.read();") + "}}"));
                assertDoesNotThrow(() -> load(classes, "b.Fixture"));
                if (field) {
                    var api = ClassFile.of();
                    var path = classes.resolve("a/Box.class");
                    Files.write(path, api.transformClass(api.parse(Files.readAllBytes(path)), (out, item) -> {
                        if (item instanceof FieldModel member
                                && member.fieldName().equalsString("value"))
                            out.transformField(
                                    member, FieldTransform.endHandler(builder -> builder.withFlags(visibility)));
                        else out.with(item);
                    }));
                } else methodFlags(classes, "a/Box", "read", visibility);
                var failure = assertThrows(BytecodeLoadException.class, () -> load(classes, "b.Fixture"));
                assertEquals("LINKAGE", failure.category());
                assertTrue(failure.getMessage().contains("Inaccessible member"), failure.getMessage());
                assertEquals(new BytecodeLocation("b/Fixture", "actor", "()V", field ? 11 : 9), failure.location());
            }
    }

    /** Direct superclass/interface access fails with its symbolic-class diagnostic, before fallback verification.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void directSupertypesRetainAccessDiagnostics(@TempDir Path directory) throws Exception {
        for (boolean face : new boolean[] {false, true}) {
            var classes = compile(
                    directory.resolve(face ? "interface" : "superclass"),
                    Map.of(
                            "a/Parent.java", "package a;public " + (face ? "interface Parent{}" : "class Parent{}"),
                            "b/Fixture.java",
                                    "package b;import dev.samhb.interleave.bytecode.*;@Model public class Fixture "
                                            + (face ? "implements" : "extends")
                                            + " a.Parent{public Fixture(){}@Actor(id=0)public void actor(){}}"));
            assertDoesNotThrow(() -> load(classes, "b.Fixture"));
            var api = ClassFile.of();
            var path = classes.resolve("a/Parent.class");
            var type = api.parse(Files.readAllBytes(path));
            Files.write(
                    path,
                    api.transformClass(
                            type,
                            ClassTransform.endHandler(
                                    out -> out.withFlags(type.flags().flagsMask() & ~ACC_PUBLIC))));
            hierarchyFailure(classes, "b.Fixture", "Inaccessible symbolic class");
        }
    }

    /** An implements edge requires interface metadata even when no interface method executes.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void implementedTypesMustBeInterfaces(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory,
                26,
                "interface Contract{}@Model public class Fixture implements Contract{public Fixture(){}@Actor(id=0)public void actor(){}}");
        assertDoesNotThrow(() -> load(classes, "Fixture"));
        var api = ClassFile.of();
        var path = classes.resolve("Contract.class");
        Files.write(
                path,
                api.transformClass(
                        api.parse(Files.readAllBytes(path)),
                        ClassTransform.endHandler(out -> out.withFlags(ACC_SUPER))));
        hierarchyFailure(classes, "Fixture", "Invalid/cyclic interface hierarchy");
    }

    /** Reciprocal nest lists do not grant membership across package boundaries.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void nestMembersMustShareTheirHostsPackage(@TempDir Path directory) throws Exception {
        var classes = compile(
                directory,
                Map.of(
                        "a/Member.java", "package a;public class Member{}",
                        "b/Host.java", "package b;public class Host{}",
                        "Fixture.java",
                                "import dev.samhb.interleave.bytecode.*;@Model public class Fixture{a.Member item;public Fixture(){}@Actor(id=0)public void actor(){}}"));
        assertDoesNotThrow(() -> load(classes, "Fixture"));
        var api = ClassFile.of();
        Path member = classes.resolve("a/Member.class"), host = classes.resolve("b/Host.class");
        Files.write(
                member,
                api.transformClass(
                        api.parse(Files.readAllBytes(member)),
                        ClassTransform.endHandler(out ->
                                out.with(java.lang.classfile.attribute.NestHostAttribute.of(ClassDesc.of("b.Host"))))));
        Files.write(
                host,
                api.transformClass(
                        api.parse(Files.readAllBytes(host)),
                        ClassTransform.endHandler(
                                out -> out.with(java.lang.classfile.attribute.NestMembersAttribute.ofSymbols(
                                        ClassDesc.of("a.Member"))))));
        hierarchyFailure(classes, "Fixture", "Invalid nest membership");
    }

    /** Missing field diagnostics retain the requested name and actual getfield position.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void missingFieldsRetainReferenceDiagnostics(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory,
                26,
                "@Model public class Fixture{int value;public Fixture(){}@Actor(id=0)public void actor(){int observed=value;}}");
        assertDoesNotThrow(() -> load(classes, "Fixture"));
        var api = ClassFile.of();
        var file = classes.resolve("Fixture.class");
        Files.write(file, api.transformClass(api.parse(Files.readAllBytes(file)), (out, item) -> {
            if (!(item instanceof FieldModel)) out.with(item);
        }));
        referenceFailure(
                classes,
                "Fixture",
                "LINKAGE",
                "Missing field value",
                new BytecodeLocation("Fixture", "actor", "()V", 1));
    }

    /** Reads and writes require field declarations with matching staticness in both directions.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void fieldReferencesRequireMatchingStaticness(@TempDir Path directory) throws Exception {
        for (boolean statik : new boolean[] {false, true})
            for (boolean write : new boolean[] {false, true}) {
                String expression = statik ? "Box.value" : "new Box().value";
                var classes = BytecodeFixtures.compile(
                        directory.resolve("case" + statik + write),
                        26,
                        "class Box{" + (statik ? "static " : "")
                                + "int value;}@Model public class Fixture{public Fixture(){}@Actor(id=0)public void actor(){"
                                + (write ? expression + "=1;" : "int observed=" + expression + ";") + "}}");
                assertDoesNotThrow(() -> load(classes, "Fixture"));
                fieldFlags(classes, "Box", "value", statik ? 0 : ACC_STATIC);
                referenceFailure(
                        classes,
                        "Fixture",
                        "LINKAGE",
                        "Field staticness mismatch",
                        new BytecodeLocation("Fixture", "actor", "()V", statik ? write ? 1 : 0 : write ? 8 : 7));
            }
    }

    /** Final fields allow own instance construction, but reject actor, inherited and static writes.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void finalFieldWritesRequireTheOwningInstanceConstructor(@TempDir Path directory) throws Exception {
        var own = BytecodeFixtures.compile(
                directory.resolve("own"),
                26,
                "@Model public class Fixture{int value;public Fixture(){value=1;}@Actor(id=0)public void actor(){}}");
        fieldFlags(own, "Fixture", "value", ACC_FINAL);
        assertDoesNotThrow(() -> load(own, "Fixture"));
        for (String variant : List.of("actor", "inherited", "static")) {
            String source = variant.equals("inherited")
                    ? "class Base{int value;}class Child extends Base{Child(){value=1;}}@Model public class Fixture extends Child{public Fixture(){}@Actor(id=0)public void actor(){}}"
                    : "@Model public class Fixture{" + (variant.equals("static") ? "static " : "")
                            + "int value;public Fixture(){" + (variant.equals("static") ? "value=1;" : "")
                            + "}@Actor(id=0)public void actor(){" + (variant.equals("actor") ? "value=1;" : "") + "}}";
            var classes = BytecodeFixtures.compile(directory.resolve(variant), 26, source);
            assertDoesNotThrow(() -> load(classes, "Fixture"));
            fieldFlags(
                    classes,
                    variant.equals("inherited") ? "Base" : "Fixture",
                    "value",
                    ACC_FINAL | (variant.equals("static") ? ACC_STATIC : 0));
            referenceFailure(
                    classes,
                    "Fixture",
                    "LINKAGE",
                    "Illegal final field write",
                    new BytecodeLocation(
                            variant.equals("inherited") ? "Child" : "Fixture",
                            variant.equals("actor") ? "actor" : "<init>",
                            "()V",
                            variant.equals("actor") ? 2 : variant.equals("inherited") ? 6 : 5));
        }
    }

    /** Allocation rejects abstract and interface metadata at the new instruction.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void allocationsRequireConcreteClasses(@TempDir Path directory) throws Exception {
        for (boolean face : new boolean[] {false, true}) {
            var classes = BytecodeFixtures.compile(
                    directory.resolve("kind" + face),
                    26,
                    "class Target{}@Model public class Fixture{public Fixture(){}@Actor(id=0)public void actor(){new Target();}}");
            assertDoesNotThrow(() -> load(classes, "Fixture"));
            var api = ClassFile.of();
            var file = classes.resolve("Target.class");
            var type = api.parse(Files.readAllBytes(file));
            Files.write(
                    file,
                    api.transformClass(
                            type,
                            ClassTransform.endHandler(
                                    out -> out.withFlags(ACC_ABSTRACT | (face ? ACC_INTERFACE : ACC_SUPER)))));
            referenceFailure(
                    classes,
                    "Fixture",
                    "LINKAGE",
                    "Cannot instantiate abstract/interface type",
                    new BytecodeLocation("Fixture", "actor", "()V", 0));
        }
    }

    /** Trusted metadata does not grant allocation outside the supported exception profile.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void platformAllocationsRetainTheirProfileDiagnostic(@TempDir Path directory) throws Exception {
        for (String type : List.of("RuntimeException", "Error", "LinkageError")) {
            var classes = BytecodeFixtures.compile(
                    directory.resolve(type),
                    26,
                    "@Model public class Fixture{public Fixture(){}@Actor(id=0)public void actor(){new " + type
                            + "();}}");
            if (type.equals("RuntimeException")) assertDoesNotThrow(() -> load(classes, "Fixture"));
            else
                referenceFailure(
                        classes,
                        "Fixture",
                        "UNSUPPORTED",
                        "Platform allocation is outside the exception profile",
                        new BytecodeLocation("Fixture", "actor", "()V", 0));
        }
    }

    /** Field, allocation and call references each retain their own symbolic-class access location.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void symbolicReferencesRetainClassAccessDiagnostics(@TempDir Path directory) throws Exception {
        for (String reference : List.of("field", "allocation", "call")) {
            String body = reference.equals("field")
                    ? "int observed=a.Target.value;"
                    : reference.equals("allocation") ? "new a.Target();" : "a.Target.read();";
            var classes = compile(
                    directory.resolve(reference),
                    Map.of(
                            "a/Target.java",
                            "package a;public class Target{public static int value;public static void read(){}}",
                            "b/Fixture.java",
                            "package b;import dev.samhb.interleave.bytecode.*;@Model public class Fixture{public Fixture(){}@Actor(id=0)public void actor(){"
                                    + body + "}}"));
            assertDoesNotThrow(() -> load(classes, "b.Fixture"));
            var api = ClassFile.of();
            var file = classes.resolve("a/Target.class");
            var type = api.parse(Files.readAllBytes(file));
            Files.write(
                    file,
                    api.transformClass(
                            type,
                            ClassTransform.endHandler(
                                    out -> out.withFlags(type.flags().flagsMask() & ~ACC_PUBLIC))));
            referenceFailure(
                    classes,
                    "b.Fixture",
                    "LINKAGE",
                    "Inaccessible symbolic class",
                    new BytecodeLocation("b/Fixture", "actor", "()V", 0));
        }
    }

    /** Reference/multi arrays, array casts and clone owners all check the accessible leaf class.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void arrayAndCastReferencesRequireAccessibleLeaves(@TempDir Path directory) throws Exception {
        for (String reference : List.of("array", "multi", "cast", "clone")) {
            String body = switch (reference) {
                case "array" -> "Object observed=new a.Element[1];";
                case "multi" -> "Object observed=new a.Element[1][1];";
                case "cast" -> "Object value=null;a.Element[][] observed=(a.Element[][])value;";
                default -> "values.clone();";
            };
            var classes = compile(
                    directory.resolve(reference),
                    Map.of(
                            "a/Element.java",
                            "package a;public class Element{}",
                            "b/Fixture.java",
                            "package b;import dev.samhb.interleave.bytecode.*;@Model public class Fixture{a.Element[][] values;public Fixture(){}@Actor(id=0)public void actor(){"
                                    + body + "}}"));
            assertDoesNotThrow(() -> load(classes, "b.Fixture"));
            var api = ClassFile.of();
            var file = classes.resolve("a/Element.class");
            var type = api.parse(Files.readAllBytes(file));
            Files.write(
                    file,
                    api.transformClass(
                            type,
                            ClassTransform.endHandler(
                                    out -> out.withFlags(type.flags().flagsMask() & ~ACC_PUBLIC))));
            int bci = switch (reference) {
                case "array" -> 1;
                case "multi" -> 2;
                case "cast" -> 3;
                default -> 4;
            };
            referenceFailure(
                    classes,
                    "b.Fixture",
                    "LINKAGE",
                    "Inaccessible symbolic class",
                    new BytecodeLocation("b/Fixture", "actor", "()V", bci));
        }
    }

    /** Array execution admits only the exact virtual, non-interface clone operation.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void arrayCallsRequireTheExactCloneShape(@TempDir Path directory) throws Exception {
        for (String variant : List.of("name", "opcode", "interface")) {
            var classes = BytecodeFixtures.compile(
                    directory.resolve(variant),
                    26,
                    "@Model public class Fixture{int[] values;public Fixture(){}@Actor(id=0)public void actor(){values.clone();}}");
            assertDoesNotThrow(() -> load(classes, "Fixture"));
            var api = ClassFile.of();
            var file = classes.resolve("Fixture.class");
            Files.write(
                    file,
                    api.transformClass(
                            api.parse(Files.readAllBytes(file)),
                            ClassTransform.transformingMethodBodies(
                                    method -> method.methodName().equalsString("actor"), (out, item) -> {
                                        if (item instanceof java.lang.classfile.instruction.InvokeInstruction call)
                                            out.invoke(
                                                    variant.equals("opcode")
                                                            ? Opcode.INVOKESTATIC
                                                            : Opcode.INVOKEVIRTUAL,
                                                    call.owner().asSymbol(),
                                                    variant.equals("name") ? "missing" : "clone",
                                                    call.typeSymbol(),
                                                    variant.equals("interface"));
                                        else out.with(item);
                                    })));
            var failure = referenceFailure(
                    classes,
                    "Fixture",
                    "UNSUPPORTED",
                    "Unsupported array operation",
                    new BytecodeLocation("Fixture", "actor", "()V", 4));
            for (String part : List.of("[I", variant.equals("name") ? "missing" : "clone", "()Ljava/lang/Object;"))
                assertTrue(failure.getMessage().contains(part), failure.getMessage());
        }
    }

    /** Throwable initCause callbacks are unsupported, but a non-Throwable namesake stays admissible.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void initCauseAdmissionDependsOnTheThrowableHierarchy(@TempDir Path directory) throws Exception {
        for (String variant : List.of("ordinary", "platform", "application")) {
            String dependency = variant.equals("ordinary")
                    ? "class Target{Throwable initCause(Throwable value){return value;}}"
                    : "class Target extends RuntimeException{}";
            String receiver = variant.equals("platform") ? "RuntimeException" : "Target";
            var classes = BytecodeFixtures.compile(
                    directory.resolve(variant),
                    26,
                    dependency + "@Model public class Fixture{public Fixture(){}@Actor(id=0)public void actor(){new "
                            + receiver + "().initCause(null);}}");
            if (variant.equals("ordinary")) assertDoesNotThrow(() -> load(classes, "Fixture"));
            else
                referenceFailure(
                        classes,
                        "Fixture",
                        "UNSUPPORTED",
                        "Throwable.initCause may invoke unsupported target callbacks",
                        new BytecodeLocation("Fixture", "actor", "()V", 8));
        }
    }

    /** Unsupported direct and virtual platform calls retain the complete resolved method identity.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void unsupportedPlatformCallsRetainTheirTargets(@TempDir Path directory) throws Exception {
        for (boolean direct : new boolean[] {false, true}) {
            var classes = BytecodeFixtures.compile(
                    directory.resolve("direct" + direct),
                    26,
                    "@Model public class Fixture{String text;public Fixture(){}@Actor(id=0)public void actor(){"
                            + (direct ? "Math.sin(1);" : "text.indexOf(1);") + "}}");
            var failure = referenceFailure(
                    classes,
                    "Fixture",
                    "UNSUPPORTED",
                    "Unsupported platform operation",
                    new BytecodeLocation("Fixture", "actor", "()V", direct ? 1 : 5));
            for (String part :
                    direct ? List.of("java/lang/Math", "sin", "(D)D") : List.of("java/lang/String", "indexOf", "(I)I"))
                assertTrue(failure.getMessage().contains(part), failure.getMessage());
        }
    }

    /** The trusted AutoCloseable interface still admits a closed application callback.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void autoCloseableCallsAdmitApplicationImplementations(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory,
                26,
                "class Resource implements AutoCloseable{public void close(){}}@Model public class Fixture{public Fixture(){}@Actor(id=0)public void actor()throws Exception{AutoCloseable value=new Resource();value.close();}}");
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** Static class/interface calls require the corresponding constant-pool owner kind.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void invocationsRequireMatchingOwnerKinds(@TempDir Path directory) throws Exception {
        for (boolean face : new boolean[] {false, true}) {
            var classes = BytecodeFixtures.compile(
                    directory.resolve("kind" + face),
                    26,
                    (face ? "interface Target{static void read(){}}" : "class Target{static void read(){}}")
                            + "@Model public class Fixture{public Fixture(){}@Actor(id=0)public void actor(){Target.read();}}");
            assertDoesNotThrow(() -> load(classes, "Fixture"));
            var api = ClassFile.of();
            var file = classes.resolve("Fixture.class");
            Files.write(
                    file,
                    api.transformClass(
                            api.parse(Files.readAllBytes(file)),
                            ClassTransform.transformingMethodBodies(
                                    method -> method.methodName().equalsString("actor"), (out, item) -> {
                                        if (item instanceof java.lang.classfile.instruction.InvokeInstruction call)
                                            out.invoke(
                                                    call.opcode(),
                                                    call.owner().asSymbol(),
                                                    call.name().stringValue(),
                                                    call.typeSymbol(),
                                                    !face);
                                        else out.with(item);
                                    })));
            referenceFailure(
                    classes,
                    "Fixture",
                    "LINKAGE",
                    "Invocation owner kind mismatch",
                    new BytecodeLocation("Fixture", "actor", "()V", 0));
        }
    }

    /** Missing call targets retain the owner, name, descriptor and actual invocation position.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void missingCallsRetainTheirReferenceIdentity(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory,
                26,
                "class Target{static void read(){}}@Model public class Fixture{public Fixture(){}@Actor(id=0)public void actor(){Target.read();}}");
        assertDoesNotThrow(() -> load(classes, "Fixture"));
        var api = ClassFile.of();
        var file = classes.resolve("Target.class");
        Files.write(file, api.transformClass(api.parse(Files.readAllBytes(file)), (out, item) -> {
            if (!(item instanceof MethodModel method && method.methodName().equalsString("read"))) out.with(item);
        }));
        referenceFailure(
                classes,
                "Fixture",
                "LINKAGE",
                "Missing method Target.read()V",
                new BytecodeLocation("Fixture", "actor", "()V", 0));
    }

    /** Both staticness directions and explicit initializer names reject at the invocation check.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void directCallsRequireMatchingStaticnessAndNames(@TempDir Path directory) throws Exception {
        for (String variant : List.of("static", "instance", "initializer", "constructor")) {
            String body = variant.equals("instance")
                    ? "Target value=null;value.read();"
                    : variant.equals("constructor") ? "new Target();" : "Target.read();";
            var classes = BytecodeFixtures.compile(
                    directory.resolve(variant),
                    26,
                    "class Target{static{}" + (variant.equals("instance") ? "" : "static ")
                            + "void read(){}}@Model public class Fixture{public Fixture(){}@Actor(id=0)public void actor(){"
                            + body + "}}");
            assertDoesNotThrow(() -> load(classes, "Fixture"));
            if (variant.equals("static") || variant.equals("instance"))
                methodFlags(classes, "Target", "read", variant.equals("static") ? 0 : ACC_STATIC);
            else {
                var api = ClassFile.of();
                var file = classes.resolve("Fixture.class");
                Files.write(
                        file,
                        api.transformClass(
                                api.parse(Files.readAllBytes(file)),
                                ClassTransform.transformingMethodBodies(
                                        method -> method.methodName().equalsString("actor"), (out, item) -> {
                                            if (item instanceof java.lang.classfile.instruction.InvokeInstruction call)
                                                out.invoke(
                                                        variant.equals("constructor")
                                                                ? Opcode.INVOKEVIRTUAL
                                                                : call.opcode(),
                                                        call.owner().asSymbol(),
                                                        variant.equals("initializer")
                                                                ? "<clinit>"
                                                                : call.name().stringValue(),
                                                        call.typeSymbol(),
                                                        false);
                                            else out.with(item);
                                        })));
            }
            referenceFailure(
                    classes,
                    "Fixture",
                    "LINKAGE",
                    "Invocation staticness/name mismatch",
                    new BytecodeLocation(
                            "Fixture",
                            "actor",
                            "()V",
                            variant.equals("instance") ? 3 : variant.equals("constructor") ? 4 : 0));
        }
    }

    /** Direct abstract declarations and abstract special selections retain distinct linkage diagnostics.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void specialCallsRequireConcreteSelectedTargets(@TempDir Path directory) throws Exception {
        for (boolean selected : new boolean[] {false, true}) {
            var classes = BytecodeFixtures.compile(
                    directory.resolve("selected" + selected),
                    26,
                    "class A{public void read(){}}class B extends A{public void read(){}}class C extends B{void call(){super.read();}}"
                            + "@Model public class Fixture{public Fixture(){}@Actor(id=0)public void actor(){new C().call();}}");
            assertDoesNotThrow(() -> load(classes, "Fixture"));
            var api = ClassFile.of();
            var file = classes.resolve("B.class");
            var type = api.parse(Files.readAllBytes(file));
            Files.write(file, api.transformClass(type, (out, item) -> {
                if (item instanceof AccessFlags) out.withFlags(type.flags().flagsMask() | ACC_ABSTRACT);
                else if (item instanceof MethodModel method
                        && method.methodName().equalsString("read"))
                    out.withMethod(
                            method.methodName(), method.methodType(), ACC_PUBLIC | ACC_ABSTRACT, methodOut -> {});
                else out.with(item);
            }));
            if (selected) {
                var child = classes.resolve("C.class");
                Files.write(
                        child,
                        api.transformClass(
                                api.parse(Files.readAllBytes(child)),
                                ClassTransform.transformingMethodBodies(
                                        method -> method.methodName().equalsString("call"), (out, item) -> {
                                            if (item instanceof java.lang.classfile.instruction.InvokeInstruction call)
                                                out.invokespecial(ClassDesc.of("A"), "read", call.typeSymbol());
                                            else out.with(item);
                                        })));
            }
            referenceFailure(
                    classes,
                    "Fixture",
                    "LINKAGE",
                    selected ? "Invalid selected special target" : "Abstract direct invocation",
                    new BytecodeLocation("C", "call", "()V", 1));
        }
    }

    /** Even an interface call with no concrete target requires its parameter metadata.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void callDescriptorsRequireCompleteMetadata(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(
                directory,
                26,
                "class Dependency{}interface Contract{void read(Dependency value);}@Model public class Fixture{Contract item;public Fixture(){}@Actor(id=0)public void actor(){item.read(null);}}");
        assertDoesNotThrow(() -> load(classes, "Fixture"));
        Files.delete(classes.resolve("Dependency.class"));
        referenceFailure(classes, "Fixture", "METADATA", "Missing application class Dependency", null);
    }

    /** Rewrites one fixture field's flags while retaining its descriptor and attributes.
     * @param classes application class directory
     * @param owner internal declaring class
     * @param name field name
     * @param flags replacement flags
     * @throws Exception for fixture failures */
    private static void fieldFlags(Path classes, String owner, String name, int flags) throws Exception {
        var api = ClassFile.of();
        var file = classes.resolve(owner + ".class");
        Files.write(file, api.transformClass(api.parse(Files.readAllBytes(file)), (out, item) -> {
            if (item instanceof FieldModel field && field.fieldName().equalsString(name))
                out.transformField(field, FieldTransform.endHandler(builder -> builder.withFlags(flags)));
            else out.with(item);
        }));
    }

    /** Asserts a public load rejection at the actual reference rather than a later fallback error.
     * @param classes application class directory
     * @param model model binary name
     * @param category expected category
     * @param explanation distinguishing diagnostic text
     * @param location actual instruction position, or null for metadata discovery
     * @return the failure for additional target-identity assertions */
    private static BytecodeLoadException referenceFailure(
            Path classes, String model, String category, String explanation, BytecodeLocation location) {
        var failure = assertThrows(BytecodeLoadException.class, () -> load(classes, model));
        assertEquals(category, failure.category());
        assertTrue(failure.getMessage().contains(explanation), failure.getMessage());
        assertEquals(location, failure.location());
        return failure;
    }

    /** Rewrites an unused metadata method's flags without changing its body or descriptor.
     * @param classes application class directory
     * @param owner internal declaring class
     * @param name method name
     * @param flags replacement flags
     * @throws Exception for fixture failures */
    private static void methodFlags(Path classes, String owner, String name, int flags) throws Exception {
        var api = ClassFile.of();
        var path = classes.resolve(owner + ".class");
        Files.write(path, api.transformClass(api.parse(Files.readAllBytes(path)), (out, item) -> {
            if (item instanceof MethodModel method && method.methodName().equalsString(name)) {
                if (((method.flags().flagsMask() ^ flags) & ACC_STATIC) != 0)
                    out.withMethod(
                            method.methodName(),
                            method.methodType(),
                            flags,
                            builder -> method.forEach(element -> {
                                if (!(element instanceof AccessFlags)) builder.with(element);
                            }));
                else out.transformMethod(method, MethodTransform.endHandler(builder -> builder.withFlags(flags)));
            } else out.with(item);
        }));
    }

    /** Asserts the intended metadata rejection, rather than accepting any later verifier failure.
     * @param classes application class directory
     * @param model model binary name
     * @param explanation distinguishing hierarchy diagnostic */
    private static void hierarchyFailure(Path classes, String model, String explanation) {
        var failure = assertThrows(BytecodeLoadException.class, () -> load(classes, model));
        assertEquals("LINKAGE", failure.category());
        assertTrue(failure.getMessage().contains(explanation), failure.getMessage());
        assertNull(failure.location());
    }

    /** Compiles named application files without executing the target classes.
     * @param directory isolated workspace
     * @param sources relative filenames and source texts
     * @return class directory
     * @throws Exception for compiler/filesystem failures */
    private static Path compile(Path directory, Map<String, String> sources) throws Exception {
        Path classes = directory.resolve("classes");
        Files.createDirectories(classes);
        var arguments = new ArrayList<String>(List.of(
                "--release", "26", "-classpath", BytecodeFixtures.classpath(Model.class), "-d", classes.toString()));
        for (var entry : sources.entrySet()) {
            Path source = directory.resolve("sources").resolve(entry.getKey());
            Files.createDirectories(source.getParent());
            Files.writeString(source, entry.getValue());
            arguments.add(source.toString());
        }
        assertEquals(
                0,
                javax.tools.ToolProvider.getSystemJavaCompiler()
                        .run(null, null, null, arguments.toArray(String[]::new)));
        return classes;
    }
}
