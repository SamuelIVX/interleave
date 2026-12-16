/** JVM differential linkage and public-loader hierarchy/access admission regressions. */
package dev.samhb.interleave.bytecode;

import java.nio.file.*;
import java.lang.classfile.*;
import java.lang.constant.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static java.lang.classfile.ClassFile.*;
import static dev.samhb.interleave.format.BytecodeProgramLoader.load;
import static org.junit.jupiter.api.Assertions.*;
import static dev.samhb.interleave.bytecode.BytecodeState.*;

class BytecodeLinkageSelectionTest {
    /** Special selection skips static shadows and does not repeat resolution access checks.
     * @param directory compiler workspace
     * @throws Exception for compiler/oracle failures */
    @Test void specialSelectionUsesInstanceDeclarations(@TempDir Path directory) throws Exception {
        for(String variant:List.of("static","instance","package","inaccessible")) {
            var work=directory.resolve(variant);
            var classes=compile(work,Map.of(
                "a/A.java","package a;public class A{public int m(){return 1;}}",
                "b/B.java","package b;public class B extends a.A{public int m(){return 2;}}",
                "c/C.java","package c;public class C extends b.B{public int call(){return super.m();}}",
                "Fixture.java","import dev.samhb.interleave.bytecode.*;@Model public class Fixture{public int result;public Fixture(){}@Actor(id=0)public void actor(){result=new c.C().call();}}"));
            var parser=ClassFile.of();Path child=classes.resolve("c/C.class");
            Files.write(child,parser.transformClass(parser.parse(Files.readAllBytes(child)),ClassTransform.transformingMethodBodies(
                m->m.methodName().equalsString("call"),(code,item)->{
                    if(item instanceof java.lang.classfile.instruction.InvokeInstruction call)code.invokespecial(ClassDesc.of("a.A"),"m",call.typeSymbol());else code.with(item);
                })));
            if(!variant.equals("instance")) {
                Path target=classes.resolve(variant.equals("inaccessible") ? "a/A.class" : "b/B.class");
                Files.write(target,parser.transformClass(parser.parse(Files.readAllBytes(target)),(builder,item)->{
                    if(item instanceof MethodModel method && method.methodName().equalsString("m")) {
                        int flags=variant.equals("static") ? ACC_PUBLIC|ACC_STATIC : 0;
                        if(variant.equals("static"))builder.withMethod(method.methodName(),method.methodType(),flags,out->out.withCode(code->code.iconst_2().ireturn()));
                        else builder.transformMethod(method,MethodTransform.endHandler(out->out.withFlags(flags)));
                    }else builder.with(item);
                }));
            }
            String jvm=BytecodeFixtures.oracle(work,classes,"try{Fixture f=new Fixture();f.actor();System.out.print(f.result);}catch(LinkageError e){System.out.print(e.getClass().getName());}");
            if(variant.equals("inaccessible")) {
                assertEquals("java.lang.IllegalAccessError",jvm);
                assertEquals("LINKAGE",assertThrows(BytecodeLoadException.class,()->BytecodeLoader.load(classes,"Fixture",BytecodeLimits.defaults())).category);
            } else {
                int expected=variant.equals("static") ? 1 : 2;assertEquals(Integer.toString(expected),jvm);
                var program=BytecodeLoader.load(classes,"Fixture",BytecodeLimits.defaults());var state=BytecodeFixtures.run(program,program.initialState(),0);
                assertEquals(Phase.TERMINATED,state.executions.get(0).phase);assertEquals(new Int(expected),state.fixtureField("result"));
            }
        }
    }

    /** Invokevirtual may select a nonpublic override of a default; invokeinterface may not.
     * @param directory compiler workspace
     * @throws Exception for compiler/oracle failures */
    @Test void selectedVisibilityDependsOnOpcode(@TempDir Path directory) throws Exception {
        for(boolean interfaceView:new boolean[]{false,true}) {
            var work=directory.resolve(interfaceView ? "interface" : "class");
            var classes=BytecodeFixtures.compile(work,26,"interface I{default int m(){return 1;}}class Base implements I{}class Child extends Base{public int m(){return 2;}}@Model public class Fixture{public int result;public Fixture(){}@Actor(id=0)public void actor(){"+(interfaceView ? "I" : "Base")+" value=new Child();result=value.m();}}");
            var parser=ClassFile.of();Path target=classes.resolve("Child.class");
            Files.write(target,parser.transformClass(parser.parse(Files.readAllBytes(target)),(builder,item)->{
                if(item instanceof MethodModel method && method.methodName().equalsString("m"))builder.transformMethod(method,MethodTransform.endHandler(out->out.withFlags(0)));
                else builder.with(item);
            }));
            String jvm=BytecodeFixtures.oracle(work,classes,"try{Fixture f=new Fixture();f.actor();System.out.print(f.result);}catch(LinkageError e){System.out.print(e.getClass().getName());}");
            if(interfaceView) {
                assertEquals("java.lang.IllegalAccessError",jvm);
                assertEquals("LINKAGE",assertThrows(BytecodeLoadException.class,()->BytecodeLoader.load(classes,"Fixture",BytecodeLimits.defaults())).category);
            } else {
                assertEquals("2",jvm);var program=BytecodeLoader.load(classes,"Fixture",BytecodeLimits.defaults());
                assertEquals(new Int(2),BytecodeFixtures.run(program,program.initialState(),0).fixtureField("result"));
            }
        }
    }

    /** Public permitted children may cross packages in the same unnamed module; nonpublic children may not.
     * @param directory compiler workspace
     * @throws Exception for compiler/oracle failures */
    @Test void sealedPublicCrossPackageSubtype(@TempDir Path directory) throws Exception {
        var classes=compile(directory,Map.of("a/Parent.java","package a;public class Parent{public int m(){return 7;}}",
            "b/Child.java","package b;public final class Child extends a.Parent{}",
            "b/Fixture.java","package b;import dev.samhb.interleave.bytecode.*;@Model public class Fixture{public int result;public Fixture(){}@Actor(id=0)public void actor(){result=new Child().m();}}"));
        var parser=ClassFile.of();Path parent=classes.resolve("a/Parent.class"),child=classes.resolve("b/Child.class");
        Files.write(parent,parser.transformClass(parser.parse(Files.readAllBytes(parent)),ClassTransform.endHandler(out->out.with(java.lang.classfile.attribute.PermittedSubclassesAttribute.ofSymbols(ClassDesc.of("b.Child"))))));
        assertEquals("7",BytecodeFixtures.oracle(directory,classes,"b.Fixture f=new b.Fixture();f.actor();System.out.print(f.result);"));
        var program=BytecodeLoader.load(classes,"b.Fixture",BytecodeLimits.defaults());assertEquals(new Int(7),BytecodeFixtures.run(program,program.initialState(),0).fixtureField("result"));
        Files.write(child,parser.transformClass(parser.parse(Files.readAllBytes(child)),ClassTransform.endHandler(out->out.withFlags(ACC_FINAL|ACC_SUPER))));
        assertEquals("java.lang.IncompatibleClassChangeError",BytecodeFixtures.oracle(directory,classes,"try{new b.Fixture().actor();}catch(LinkageError e){System.out.print(e.getClass().getName());}"));
        assertEquals("LINKAGE",assertThrows(BytecodeLoadException.class,()->BytecodeLoader.load(classes,"b.Fixture",BytecodeLimits.defaults())).category);
    }

    /** Many repeated calls must not multiply whole-hierarchy validation cost.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test void repeatedCallsDoNotRepeatHierarchyValidation(@TempDir Path directory) throws Exception {
        var methods=new StringBuilder();for(int i=0;i<1500;i++)methods.append("public int m").append(i).append("(){return 0;}");
        var classes=BytecodeFixtures.compile(directory,26,"class Base{"+methods+"}class Child extends Base{"+methods.toString().replace("m","n")+"}@Model public class Fixture{Child item=new Child();public Fixture(){}static void helper(){}@Actor(id=0)public void actor(){"+"helper();".repeat(2000)+"}}");
        var program=assertTimeoutPreemptively(java.time.Duration.ofSeconds(20),()->BytecodeLoader.load(classes,"Fixture",BytecodeLimits.defaults()));
        assertEquals(3,program.classes.size());
    }

    /** Superclass cycles, interface parents and final parents fail at hierarchy validation, before execution.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test void superclassEdgesRejectCyclesAndFinalParents(@TempDir Path directory) throws Exception {
        for(String variant:List.of("cycle","final","interface")) {
            boolean cycle=variant.equals("cycle");
            var classes=BytecodeFixtures.compile(directory.resolve(variant),26,
                "class Base{}class Child extends Base{}@Model public class Fixture extends Child{public Fixture(){}@Actor(id=0)public void actor(){}}");
            assertDoesNotThrow(()->load(classes,"Fixture"));
            var api=ClassFile.of();var path=classes.resolve("Base.class");var type=api.parse(Files.readAllBytes(path));
            Files.write(path,api.transformClass(type,ClassTransform.endHandler(out->{
                if(cycle)out.withSuperclass(ClassDesc.of("Child"));
                else out.withFlags(variant.equals("final") ? type.flags().flagsMask()|ACC_FINAL : ACC_INTERFACE|ACC_ABSTRACT);
            })));
            hierarchyFailure(classes,"Fixture",cycle ? "Cyclic superclass hierarchy" : "Invalid superclass kind/finality");
        }
    }

    /** Each inherited instance visibility forbids overriding a final declaration.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test void finalInstanceOverridesRejectAcrossVisibilities(@TempDir Path directory) throws Exception {
        for(String visibility:List.of("public ","protected ","")) {
            var classes=BytecodeFixtures.compile(directory.resolve("visibility"+visibility.length()),26,
                "class Base{"+visibility+"int read(){return 1;}}class Child extends Base{public int read(){return 2;}}"
                +"@Model public class Fixture extends Child{public Fixture(){}@Actor(id=0)public void actor(){}}");
            assertDoesNotThrow(()->load(classes,"Fixture"));
            methodFlags(classes,"Base","read",visibility.equals("public ") ? ACC_PUBLIC|ACC_FINAL : visibility.equals("protected ") ? ACC_PROTECTED|ACC_FINAL : ACC_FINAL);
            hierarchyFailure(classes,"Fixture","Illegal final method override Child.read");
        }
    }

    /** Private and static declarations do not establish an instance override relationship.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test void finalNamesWithoutOverrideRemainAdmissible(@TempDir Path directory) throws Exception {
        for(String variant:List.of("private-parent","private-child","static-parent","static-child")) {
            var classes=BytecodeFixtures.compile(directory.resolve(variant),26,
                "class Base{public int read(){return 1;}}class Child extends Base{public int read(){return 2;}}"
                +"@Model public class Fixture{Child item;public Fixture(){}@Actor(id=0)public void actor(){}}");
            int parent=ACC_PUBLIC|ACC_FINAL,child=ACC_PUBLIC;
            if(variant.equals("private-parent"))parent=ACC_PRIVATE|ACC_FINAL;
            if(variant.equals("private-child"))child=ACC_PRIVATE;
            if(variant.equals("static-parent"))parent|=ACC_STATIC;
            if(variant.equals("static-child"))child|=ACC_STATIC;
            methodFlags(classes,"Base","read",parent);methodFlags(classes,"Child","read",child);
            assertDoesNotThrow(()->load(classes,"Fixture"),variant);
        }
    }

    /** A package-private final ancestor does not forbid an unrelated declaration in another package.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test void packagePrivateFinalMethodDoesNotCrossPackageBoundary(@TempDir Path directory) throws Exception {
        var classes=compile(directory,Map.of(
            "a/Base.java","package a;public class Base{final int read(){return 1;}}",
            "b/Child.java","package b;public class Child extends a.Base{public int read(){return 2;}}",
            "b/Fixture.java","package b;import dev.samhb.interleave.bytecode.*;@Model public class Fixture extends Child{public Fixture(){}@Actor(id=0)public void actor(){}}"));
        assertDoesNotThrow(()->load(classes,"b.Fixture"));
    }

    /** A sealed interface validates its permitted direct implementer even without an interface call.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test void sealedInterfaceChecksItsDirectImplementer(@TempDir Path directory) throws Exception {
        var classes=BytecodeFixtures.compile(directory,26,
            "interface Contract{}@Model public final class Fixture implements Contract{public Fixture(){}@Actor(id=0)public void actor(){}}");
        var api=ClassFile.of();var path=classes.resolve("Contract.class");var type=api.parse(Files.readAllBytes(path));
        for(String permitted:List.of("Fixture","Other")) {
            Files.write(path,api.transformClass(type,ClassTransform.endHandler(out->out.with(
                java.lang.classfile.attribute.PermittedSubclassesAttribute.ofSymbols(ClassDesc.of(permitted))))));
            if(permitted.equals("Fixture"))assertDoesNotThrow(()->load(classes,"Fixture"));
            else hierarchyFailure(classes,"Fixture","Subtype is not permitted by sealed parent Contract");
        }
    }

    /** The host must list its member; a different listed member does not grant nest access.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test void nestMembershipRequiresReciprocalHostEntry(@TempDir Path directory) throws Exception {
        for(boolean missing:new boolean[]{false,true}) {
            var classes=BytecodeFixtures.compile(directory.resolve(missing ? "missing" : "other"),26,
                "@Model public class Fixture{Nested item;public Fixture(){}@Actor(id=0)public void actor(){}static class Nested{}}");
            assertDoesNotThrow(()->load(classes,"Fixture"));
            var api=ClassFile.of();var path=classes.resolve("Fixture.class");
            Files.write(path,api.transformClass(api.parse(Files.readAllBytes(path)),(out,item)->{
                if(item instanceof java.lang.classfile.attribute.NestMembersAttribute) {
                    if(!missing)out.with(java.lang.classfile.attribute.NestMembersAttribute.ofSymbols(ClassDesc.of("Unrelated")));
                }else out.with(item);
            }));
            hierarchyFailure(classes,"Fixture","Invalid nest membership");
        }
    }

    /** A nest host cannot itself delegate to another host, even when both lists are reciprocal.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test void nestHostsCannotFormAChain(@TempDir Path directory) throws Exception {
        var classes=BytecodeFixtures.compile(directory,26,
            "class Root{}@Model public class Fixture{Nested item;public Fixture(){}@Actor(id=0)public void actor(){}static class Nested{}}");
        assertDoesNotThrow(()->load(classes,"Fixture"));
        var api=ClassFile.of();Path root=classes.resolve("Root.class"),host=classes.resolve("Fixture.class");
        Files.write(root,api.transformClass(api.parse(Files.readAllBytes(root)),ClassTransform.endHandler(out->out.with(
            java.lang.classfile.attribute.NestMembersAttribute.ofSymbols(ClassDesc.of("Fixture"))))));
        Files.write(host,api.transformClass(api.parse(Files.readAllBytes(host)),ClassTransform.endHandler(out->out.with(
            java.lang.classfile.attribute.NestHostAttribute.of(ClassDesc.of("Root"))))));
        hierarchyFailure(classes,"Fixture","Invalid nest membership");
    }

    /** Members in the same named package can use package and protected fields and methods.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test void sameNamedPackageGrantsMemberAccess(@TempDir Path directory) throws Exception {
        for(String visibility:List.of("","protected ")) {
            var classes=compile(directory.resolve("visibility"+visibility.length()),Map.of(
                "p/Box.java","package p;public class Box{"+visibility+"int value;"+visibility+"void read(){}}",
                "p/Fixture.java","package p;import dev.samhb.interleave.bytecode.*;@Model public class Fixture{public Fixture(){}@Actor(id=0)public void actor(){Box box=new Box();box.value=7;box.read();}}"));
            assertDoesNotThrow(()->load(classes,"p.Fixture"));
        }
    }

    /** Cross-package private, protected and package access reject at the real field or call reference.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test void unrelatedPackagesCannotUseNonpublicMembers(@TempDir Path directory) throws Exception {
        for(boolean field:new boolean[]{false,true})for(int visibility:new int[]{0,ACC_PRIVATE,ACC_PROTECTED}) {
            var classes=compile(directory.resolve((field ? "field" : "method")+visibility),Map.of(
                "a/Box.java","package a;public class Box{public int value;public void read(){}}",
                "b/Fixture.java","package b;import dev.samhb.interleave.bytecode.*;@Model public class Fixture{public Fixture(){}@Actor(id=0)public void actor(){a.Box box=new a.Box();"+(field ? "box.value=7;" : "box.read();")+"}}"));
            assertDoesNotThrow(()->load(classes,"b.Fixture"));
            if(field) {
                var api=ClassFile.of();var path=classes.resolve("a/Box.class");
                Files.write(path,api.transformClass(api.parse(Files.readAllBytes(path)),(out,item)->{
                    if(item instanceof FieldModel member && member.fieldName().equalsString("value"))
                        out.transformField(member,FieldTransform.endHandler(builder->builder.withFlags(visibility)));
                    else out.with(item);
                }));
            }else methodFlags(classes,"a/Box","read",visibility);
            var failure=assertThrows(BytecodeLoadException.class,()->load(classes,"b.Fixture"));
            assertEquals("LINKAGE",failure.category());assertTrue(failure.getMessage().contains("Inaccessible member"),failure.getMessage());
            assertEquals(new BytecodeLocation("b/Fixture","actor","()V",field ? 11 : 9),failure.location());
        }
    }

    /** Direct superclass/interface access fails with its symbolic-class diagnostic, before fallback verification.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test void directSupertypesRetainAccessDiagnostics(@TempDir Path directory) throws Exception {
        for(boolean face:new boolean[]{false,true}) {
            var classes=compile(directory.resolve(face ? "interface" : "superclass"),Map.of(
                "a/Parent.java","package a;public "+(face ? "interface Parent{}" : "class Parent{}"),
                "b/Fixture.java","package b;import dev.samhb.interleave.bytecode.*;@Model public class Fixture "+(face ? "implements" : "extends")+" a.Parent{public Fixture(){}@Actor(id=0)public void actor(){}}"));
            assertDoesNotThrow(()->load(classes,"b.Fixture"));
            var api=ClassFile.of();var path=classes.resolve("a/Parent.class");var type=api.parse(Files.readAllBytes(path));
            Files.write(path,api.transformClass(type,ClassTransform.endHandler(out->out.withFlags(type.flags().flagsMask()&~ACC_PUBLIC))));
            hierarchyFailure(classes,"b.Fixture","Inaccessible symbolic class");
        }
    }

    /** An implements edge requires interface metadata even when no interface method executes.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test void implementedTypesMustBeInterfaces(@TempDir Path directory) throws Exception {
        var classes=BytecodeFixtures.compile(directory,26,
            "interface Contract{}@Model public class Fixture implements Contract{public Fixture(){}@Actor(id=0)public void actor(){}}");
        assertDoesNotThrow(()->load(classes,"Fixture"));
        var api=ClassFile.of();var path=classes.resolve("Contract.class");
        Files.write(path,api.transformClass(api.parse(Files.readAllBytes(path)),ClassTransform.endHandler(out->out.withFlags(ACC_SUPER))));
        hierarchyFailure(classes,"Fixture","Invalid/cyclic interface hierarchy");
    }

    /** Reciprocal nest lists do not grant membership across package boundaries.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test void nestMembersMustShareTheirHostsPackage(@TempDir Path directory) throws Exception {
        var classes=compile(directory,Map.of(
            "a/Member.java","package a;public class Member{}",
            "b/Host.java","package b;public class Host{}",
            "Fixture.java","import dev.samhb.interleave.bytecode.*;@Model public class Fixture{a.Member item;public Fixture(){}@Actor(id=0)public void actor(){}}"));
        assertDoesNotThrow(()->load(classes,"Fixture"));
        var api=ClassFile.of();Path member=classes.resolve("a/Member.class"),host=classes.resolve("b/Host.class");
        Files.write(member,api.transformClass(api.parse(Files.readAllBytes(member)),ClassTransform.endHandler(out->out.with(
            java.lang.classfile.attribute.NestHostAttribute.of(ClassDesc.of("b.Host"))))));
        Files.write(host,api.transformClass(api.parse(Files.readAllBytes(host)),ClassTransform.endHandler(out->out.with(
            java.lang.classfile.attribute.NestMembersAttribute.ofSymbols(ClassDesc.of("a.Member"))))));
        hierarchyFailure(classes,"Fixture","Invalid nest membership");
    }

    /** Rewrites an unused metadata method's flags without changing its body or descriptor.
     * @param classes application class directory
     * @param owner internal declaring class
     * @param name method name
     * @param flags replacement flags
     * @throws Exception for fixture failures */
    private static void methodFlags(Path classes,String owner,String name,int flags) throws Exception {
        var api=ClassFile.of();var path=classes.resolve(owner+".class");
        Files.write(path,api.transformClass(api.parse(Files.readAllBytes(path)),(out,item)->{
            if(item instanceof MethodModel method && method.methodName().equalsString(name)) {
                if(((method.flags().flagsMask()^flags)&ACC_STATIC)!=0)
                    out.withMethod(method.methodName(),method.methodType(),flags,builder->method.forEach(element->{if(!(element instanceof AccessFlags))builder.with(element);}));
                else out.transformMethod(method,MethodTransform.endHandler(builder->builder.withFlags(flags)));
            }
            else out.with(item);
        }));
    }

    /** Asserts the intended metadata rejection, rather than accepting any later verifier failure.
     * @param classes application class directory
     * @param model model binary name
     * @param explanation distinguishing hierarchy diagnostic */
    private static void hierarchyFailure(Path classes,String model,String explanation) {
        var failure=assertThrows(BytecodeLoadException.class,()->load(classes,model));
        assertEquals("LINKAGE",failure.category());assertTrue(failure.getMessage().contains(explanation),failure.getMessage());
        assertNull(failure.location());
    }

    /** Compiles named application files without executing the target classes.
     * @param directory isolated workspace
     * @param sources relative filenames and source texts
     * @return class directory
     * @throws Exception for compiler/filesystem failures */
    private static Path compile(Path directory,Map<String,String> sources) throws Exception {
        Path classes=directory.resolve("classes");Files.createDirectories(classes);
        var arguments=new ArrayList<String>(List.of("--release","26","-classpath",BytecodeFixtures.classpath(Model.class),"-d",classes.toString()));
        for(var entry:sources.entrySet()){Path source=directory.resolve("sources").resolve(entry.getKey());Files.createDirectories(source.getParent());Files.writeString(source,entry.getValue());arguments.add(source.toString());}
        assertEquals(0,javax.tools.ToolProvider.getSystemJavaCompiler().run(null,null,null,arguments.toArray(String[]::new)));return classes;
    }
}
