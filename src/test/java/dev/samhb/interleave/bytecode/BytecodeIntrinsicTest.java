/** Public loading, execution and replay contracts for the finite core-library profile. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.InterleaveRunner;
import dev.samhb.interleave.TraceRecord;
import dev.samhb.interleave.format.BytecodeProgramLoader;
import dev.samhb.interleave.search.TraceReplayer;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeIntrinsicTest {
    /** Scalar overloads, String construction and every builder append use literal JVM observations.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void remainingScalarAndBuilderDescriptorsMatchJvm(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {public boolean correct;public Fixture(){}
              @Actor(id=0)public void actor(){
                String empty=new String(),copy=new String("xy");
                StringBuilder a=new StringBuilder(),b=new StringBuilder("x"),c=new StringBuilder(0);
                boolean same=a.append(-12)==a && a.append(13L)==a && a.append(false)==a && a.append('!')==a && a.append((String)null)==a;
                b.append("y");c.append(7);
                Object object=new Object();
                correct=empty.isEmpty() && empty.length()==0 && copy.equals("xy") && copy!="xy" && copy.toString()==copy
                  && same && a.length()==15 && a.toString().equals("-1213false!null")
                  && b.toString().equals("xy") && c.toString().equals("7") && c.length()==1
                  && String.valueOf(-12).equals("-12") && String.valueOf(-9223372036854775808L).equals("-9223372036854775808")
                  && String.valueOf('\\ud800').charAt(0)=='\\ud800' && String.valueOf(false)=="false"
                  && Math.abs(-2147483648)==-2147483648 && Math.abs(-9223372036854775808L)==-9223372036854775808L
                  && Math.min(-3,2)==-3 && Math.max(-3,2)==2 && Math.min(-3L,2L)==-3L && Math.max(-3L,2L)==2L
                  && java.util.Objects.requireNonNull(object)==object && java.util.Objects.requireNonNull(object,"why")==object
                  && java.util.Objects.isNull(null) && !java.util.Objects.isNull(object) && java.util.Objects.nonNull(object) && !java.util.Objects.nonNull(null);}
            }
            """);
        assertEquals(
                "true",
                BytecodeFixtures.oracle(
                        directory, classes, "Fixture f=new Fixture();f.actor();System.out.print(f.correct);"));
        var d = BytecodeLimits.defaults();
        var limits = new BytecodeLimits(
                4096,
                d.actorAllocations(),
                d.actorHeapCells(),
                d.maxCallDepth(),
                d.maxArrayLength(),
                d.maxStringLength(),
                d.setupInstructions(),
                d.setupAllocations(),
                d.setupHeapCells(),
                d.checkInstructions());
        var program = BytecodeProgramLoader.load(classes, "Fixture", limits);
        var state = BytecodeFixtures.run(program, program.initialState(), 0);
        assertEquals(BytecodeState.Phase.TERMINATED, state.executions.get(0).phase);
        assertEquals(new BytecodeState.Int(1), state.fixtureField("correct"));
    }
    /** Immutable UTF-16 operations execute through the public interpreter and pure-check seams.
     * The hash literal is 97*31^2 + 98*31 + 99; a separate JVM confirms the observation.
     * @param directory compiler/oracle workspace
     * @throws Exception for fixture failures */
    @Test
    void stringScalarsAndPureChecksMatchJvm(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 17, """
            @Model public class Fixture {
              public int count,hash,unit;public boolean equal;public Fixture(){}
              @Actor(id=0) public void actor(){count="abc".length();hash="abc".hashCode();
                unit="abc".charAt(1);equal="abc".equals("abc");}
              @Check public boolean check(){return "abc".length()==3 && "abc".equals("abc");}
            }
            """);
        assertEquals(
                "3:96354:98:true",
                BytecodeFixtures.oracle(
                        directory,
                        classes,
                        "Fixture f=new Fixture();f.actor();System.out.print(f.count+\":\"+f.hash+\":\"+f.unit+\":\"+f.equal);"));
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var result = InterleaveRunner.builder().build().runBytecode(program);
        assertFalse(result.hasIncomplete());
        assertFalse(result.hasViolation());
        assertEquals(1, result.completedTraces().size());
        var trace = result.completedTraces().getFirst();
        var fields = trace.bytecodeEvidence().snapshots().getLast().fields();
        assertEquals("3", fields.get("setup:0.Fixture.count:I").raw());
        assertEquals("96354", fields.get("setup:0.Fixture.hash:I").raw());
        assertEquals("98", fields.get("setup:0.Fixture.unit:I").raw());
        assertEquals("1", fields.get("setup:0.Fixture.equal:Z").raw());
        assertEquals(
                trace.states(),
                new TraceReplayer()
                        .replayBytecode(program, TraceRecord.fromJson(trace.toJson()))
                        .states());
    }
    /** Cache edges, immutable copies and exact overloads retain Java identity/value behavior.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void wrappersCopiesAndScalarHelpers(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 21, """
            @Model public class Fixture {
              public boolean cached,uncached,copy,fresh,truth;public int number,minimum;public Fixture(){}
              @Actor(id=0) public void actor(){
                cached=Integer.valueOf(127)==Integer.valueOf(127);
                uncached=Integer.valueOf(128)!=Integer.valueOf(128);
                Integer box=Integer.valueOf(-128);number=box.intValue();minimum=Math.min(-7,Math.abs(-3));
                String a=new String("abc");copy=a.equals("abc");fresh=a!="abc";
                truth=String.valueOf(true)=="true" && java.util.Objects.nonNull(a)
                  && java.util.Objects.requireNonNull(a)==a && a.concat("")==a;
              }
              @Check public boolean check(){return cached && uncached && copy && fresh && truth && number==-128 && minimum==-7;}
            }
            """);
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var result = InterleaveRunner.builder().build().runBytecode(program);
        assertFalse(result.hasViolation());
        assertFalse(result.hasIncomplete());
        assertEquals(1, result.completedTraces().size());
        var trace = result.completedTraces().getFirst();
        assertEquals(
                trace.states(),
                new TraceReplayer()
                        .replayBytecode(program, TraceRecord.fromJson(trace.toJson()))
                        .states());
    }

    /** Local builders and safe shallow clones retain aliases; concat uses only primitive/String conversion.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void localBuilderCloneAndConcat(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {public boolean correct;public Fixture(){}
              static String build(int value){StringBuilder b=new StringBuilder();return b.append(value).append(':').append((String)null).toString();}
              @Actor(id=0)public void actor(){int[] source=new int[2];source[0]=7;
                int[] copy=source.clone();copy[0]=9;
                String text=build(42);String joined="x="+copy[0]+":"+true;
                correct=source[0]==7 && copy[0]==9 && text.equals("42:null") && joined.equals("x=9:true");}
              @Check public boolean check(){return correct;}}
            """);
        var program = BytecodeProgramLoader.load(classes, "Fixture");
        var result = InterleaveRunner.builder().build().runBytecode(program);
        assertFalse(result.hasViolation());
        assertFalse(result.hasIncomplete());
        assertEquals(1, result.completedTraces().size());
        var trace = result.completedTraces().getFirst();
        assertEquals(
                trace.states(),
                new TraceReplayer()
                        .replayBytecode(program, TraceRecord.fromJson(trace.toJson()))
                        .states());
    }

    /** Shared builders and possibly racy clone reads reject before exploration, including helper aliases.
     * @param directory compiler workspaces @throws Exception for fixture failures */
    @Test
    void sharedMutableLibraryOperationsReject(@TempDir Path directory) throws Exception {
        var bodies = java.util.List.of(
                "StringBuilder b;public Fixture(){b=new StringBuilder();}@Actor(id=0)public void a(){b.append(1);}@Actor(id=1)public void z(){b.append(2);}",
                "static Object leak;public Fixture(){}static void publish(Object v){leak=v;}@Actor(id=0)public void a(){StringBuilder b=new StringBuilder();publish(b);}",
                "int[] a;public Fixture(){a=new int[2];}@Actor(id=0)public void write(){a[0]=1;a[1]=2;}@Actor(id=1)public void copy(){a.clone();}",
                "int[] a;public Fixture(){a=new int[1];}static void change(int[] x){x[0]=1;}@Actor(id=0)public void write(){change(a);}@Actor(id=1)public void copy(){int[] alias=a;alias.clone();}");
        for (int n = 0; n < bodies.size(); n++) {
            var classes = BytecodeFixtures.compile(
                    directory.resolve("bad" + n), 26, "@Model public class Fixture {" + bodies.get(n) + "}");
            var error = assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(classes, "Fixture"));
            assertEquals("UNSUPPORTED", error.category);
            assertNotNull(error.location);
        }
    }

    /** Readonly published arrays and local builder helpers satisfy the conservative proof.
     * @param directory workspace @throws Exception for fixture failures */
    @Test
    void readonlyCloneAndBuilderAliasesSucceed(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 17, """
            @Model public class Fixture {int[] source;public boolean good;public Fixture(){source=new int[2];source[0]=7;}
              static StringBuilder append(StringBuilder b){StringBuilder alias=b;return alias.append(42);}
              @Actor(id=0)public void a(){int[] copy=source.clone();StringBuilder b=append(new StringBuilder(1));
                good=copy!=source && copy[0]==7 && b.length()==2 && b.toString().equals("42");}
              @Actor(id=1)public void reader(){int value=source[0];}
              @Check public boolean check(){return good;}}
            """);
        var result = InterleaveRunner.builder().build().runBytecode(BytecodeProgramLoader.load(classes, "Fixture"));
        assertFalse(result.hasViolation());
        assertFalse(result.hasIncomplete());
        assertFalse(result.completedTraces().isEmpty());
    }

    /** String equality has literal full costs, including identity/length mismatch and fault cases.
     * @param directory fixture workspace @throws Exception for fixture failures */
    @Test
    void stringEqualsFuelBoundaries(@TempDir Path directory) throws Exception {
        String[][] cases = {
            {"\"abc\"", "\"abc\"", "4", "1"},
            {"\"ab\"", "\"ac\"", "3", "0"},
            {"\"ab\"", "\"abcd\"", "5", "0"},
            {"\"abcd\"", "\"ab\"", "5", "0"},
            {"\"\"", "\"\"", "2", "1"},
            {"\"abc\"", "null", "2", "0"},
            {"\"abc\"", "new Object()", "2", "0"},
            {"null", "\"abc\"", "2", "fault"}
        };
        for (int n = 0; n < cases.length; n++) {
            var row = cases[n];
            int cost = Integer.parseInt(row[2]);
            var classes = BytecodeFixtures.compile(
                    directory.resolve("cost" + n),
                    26,
                    "@Model public class Fixture {public Fixture(){}@Actor(id=0)public void actor(){String a=" + row[0]
                            + ";Object b=" + row[1] + ";boolean equal=a.equals(b);}}");
            var program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
            var state = program.initialState();
            for (int step = 0; step < 32; step++) {
                var frame = state.frame(0);
                var op = frame.method.ops.get(frame.bci);
                if (op.instruction() instanceof java.lang.classfile.instruction.InvokeInstruction call
                        && call.name().equalsString("equals")) break;
                state = OpcodeExecutor.step(program, state, 0).state();
                assertTrue(step < 31);
            }
            state.executions.get(0).instructions = 256 - cost;
            byte[] before = state.canonicalBytes();
            assertFalse(OpcodeExecutor.probe(program, state, 0).exhausted());
            assertArrayEquals(before, state.canonicalBytes());
            var full = OpcodeExecutor.step(program, state, 0).state();
            assertEquals(256, full.executions.get(0).instructions);
            if (row[3].equals("fault"))
                assertEquals(
                        "java/lang/NullPointerException",
                        full.executions.get(0).fault.type());
            else
                assertEquals(
                        new BytecodeState.Int(Integer.parseInt(row[3])),
                        full.frame(0).stack.getLast());
            state.executions.get(0).instructions = 257 - cost;
            before = state.canonicalBytes();
            assertTrue(OpcodeExecutor.probe(program, state, 0).exhausted());
            assertArrayEquals(before, state.canonicalBytes());
            var omitted = OpcodeExecutor.step(program, state, 0).state();
            var cutoff = omitted.executions.get(0).cutoff;
            assertEquals("INSTRUCTION_FUEL", cutoff.reason());
            assertEquals(cost, cutoff.required());
            assertEquals(cost - 1, cutoff.remaining());
            assertEquals(state.frame(0).bci, omitted.frame(0).bci);
            assertEquals(state.frame(0).stack, omitted.frame(0).stack);
            assertEquals(state.executions.get(0).instructions, omitted.executions.get(0).instructions);
        }
    }

    /** Every wrapper family preserves selected cache edges, primitive values and Java equality/hash.
     * @param directory workspace @throws Exception for fixture failures */
    @Test
    void everyWrapperCacheAndHashMatchesJvm(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {public boolean correct;public Fixture(){}
              @Actor(id=0) public void actor(){
                correct=Byte.valueOf((byte)-128)==Byte.valueOf((byte)-128) && Byte.valueOf((byte)127).byteValue()==127
                  && Short.valueOf((short)-128)==Short.valueOf((short)-128) && Short.valueOf((short)128)!=Short.valueOf((short)128)
                  && Long.valueOf(-128L)==Long.valueOf(-128L) && Long.valueOf(128L)!=Long.valueOf(128L) && Long.valueOf(-7L).longValue()==-7L
                  && Character.valueOf((char)127)==Character.valueOf((char)127) && Character.valueOf((char)128)!=Character.valueOf((char)128)
                  && Character.valueOf('x').charValue()=='x' && Short.valueOf((short)-7).shortValue()==-7
                  && Boolean.valueOf(true)==Boolean.valueOf(true) && Boolean.valueOf(false).hashCode()==1237 && Boolean.valueOf(true).booleanValue()
                  && Float.valueOf(1.5f).floatValue()==1.5f && Float.valueOf(1.5f)!=Float.valueOf(1.5f)
                  && Float.valueOf(0.0f).hashCode()==0 && Float.valueOf(-0.0f).hashCode()==-2147483648
                  && !Float.valueOf(0.0f).equals(Float.valueOf(-0.0f)) && Float.valueOf(0.0f/0.0f).equals(Float.valueOf(0.0f/0.0f))
                  && Double.valueOf(1.5d).doubleValue()==1.5d && Double.valueOf(1.5d)!=Double.valueOf(1.5d)
                  && !Double.valueOf(0.0d).equals(Double.valueOf(-0.0d)) && Double.valueOf(0.0d/0.0d).equals(Double.valueOf(0.0d/0.0d))
                  && Integer.valueOf(7).equals(Integer.valueOf(7)) && !Integer.valueOf(7).equals(Long.valueOf(7L));}
            }
            """);
        assertEquals(
                "true",
                BytecodeFixtures.oracle(
                        directory, classes, "Fixture f=new Fixture();f.actor();System.out.print(f.correct);"));
        var d = BytecodeLimits.defaults();
        var limits = new BytecodeLimits(
                4096,
                d.actorAllocations(),
                d.actorHeapCells(),
                d.maxCallDepth(),
                d.maxArrayLength(),
                d.maxStringLength(),
                d.setupInstructions(),
                d.setupAllocations(),
                d.setupHeapCells(),
                d.checkInstructions());
        var result =
                InterleaveRunner.builder().build().runBytecode(BytecodeProgramLoader.load(classes, "Fixture", limits));
        assertFalse(result.hasViolation());
        assertFalse(result.hasIncomplete());
        assertEquals(
                "1",
                result.completedTraces()
                        .getFirst()
                        .bytecodeEvidence()
                        .snapshots()
                        .getLast()
                        .fields()
                        .get("setup:0.Fixture.correct:Z")
                        .raw());
    }

    /** Unsupported descriptors/bootstraps and allocating/mutating observer calls stay rejected.
     * @param directory workspace @throws Exception for fixture failures */
    @Test
    void intrinsicDescriptorsAndObserversStayClosed(@TempDir Path directory) throws Exception {
        var operations = java.util.List.of(
                "Math.sin(1.0);",
                "String.valueOf(new Object());",
                "new StringBuilder().append(new Object());",
                "new Integer(1);",
                "\"a\".intern();",
                "Object x=(Runnable)()->{};");
        for (int n = 0; n < operations.size(); n++) {
            var classes = BytecodeFixtures.compile(
                    directory.resolve("unsupported" + n),
                    26,
                    "@Model public class Fixture {public Fixture(){}@Actor(id=0)public void actor(){"
                            + operations.get(n) + "}}");
            assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(classes, "Fixture"));
        }
        for (String check : java.util.List.of(
                "return String.valueOf(1).length()==1;",
                "return \"a\".concat(\"b\").length()==2;",
                "return Integer.valueOf(1000).intValue()==1000;",
                "String a=\"x\";return (a+1).length()==2;")) {
            var classes = BytecodeFixtures.compile(
                    directory.resolve("check" + check.hashCode()),
                    26,
                    "@Model public class Fixture {public Fixture(){}@Actor(id=0)public void actor(){}@Check public boolean check(){"
                            + check + "}}");
            assertEquals(
                    "PURITY",
                    assertThrows(BytecodeLoadException.class, () -> BytecodeProgramLoader.load(classes, "Fixture"))
                            .category);
        }
    }

    /** Matching getters, null/type equality and hash descriptors are exercised for all eight families.
     * @param directory workspace
     * @throws Exception for compiler/JVM failures */
    @Test
    void allWrapperDescriptorsHaveIndependentValues(@TempDir Path directory) throws Exception {
        var cases = java.util.List.of(
                "Integer|-7|intValue|-7",
                "Boolean|true|booleanValue|1231",
                "Byte|(byte)-7|byteValue|-7",
                "Short|(short)-7|shortValue|-7",
                "Long|4294967296L|longValue|1",
                "Character|'x'|charValue|120",
                "Float|1.5f|floatValue|1069547520",
                "Double|1.5d|doubleValue|1073217536");
        for (String sample : cases) {
            var c = sample.split("\\|");
            String wrapper = c[0], value = c[1], getter = c[2], hash = c[3];
            var work = directory.resolve(wrapper);
            var classes = BytecodeFixtures.compile(
                    work,
                    26,
                    "@Model public class Fixture {public boolean correct;public Fixture(){}@Actor(id=0)public void actor(){"
                            + wrapper + " a=" + wrapper + ".valueOf(" + value + "),b=" + wrapper + ".valueOf(" + value
                            + ");correct=a." + getter + "()==" + value
                            + " && a.equals(b) && !a.equals(null) && !a.equals(\"x\") && a.hashCode()==" + hash
                            + ";}}");
            assertEquals(
                    "true",
                    BytecodeFixtures.oracle(
                            work, classes, "Fixture f=new Fixture();f.actor();System.out.print(f.correct);"));
            var program = BytecodeProgramLoader.load(classes, "Fixture");
            assertEquals(
                    new BytecodeState.Int(1),
                    BytecodeFixtures.run(program, program.initialState(), 0).fixtureField("correct"));
        }
    }

    /** Clone retains every array kind and shallow nested aliases while allocating a distinct outer.
     * @param directory workspace
     * @throws Exception for compiler/JVM failures */
    @Test
    void everyArrayCloneKindMatchesJvm(@TempDir Path directory) throws Exception {
        for (String kind : java.util.List.of(
                "boolean", "byte", "char", "short", "int", "long", "float", "double", "Object", "int[]")) {
            var work = directory.resolve(kind.replace("[]", "Array"));
            String type = kind + "[]", newType = kind.equals("int[]") ? "new int[1][]" : "new " + kind + "[1]";
            String value = kind.equals("boolean")
                    ? "true"
                    : kind.equals("Object") ? "new Object()" : kind.equals("int[]") ? "new int[1]" : "7";
            var classes = BytecodeFixtures.compile(
                    work,
                    26,
                    "@Model public class Fixture {public boolean correct;public Fixture(){}@Actor(id=0)public void actor(){"
                            + type + " a=" + newType + ";a[0]=" + value + ";" + type
                            + " b=a.clone();correct=a!=b && a.length==b.length && a[0]==b[0];}}");
            assertEquals(
                    "true",
                    BytecodeFixtures.oracle(
                            work, classes, "Fixture f=new Fixture();f.actor();System.out.print(f.correct);"));
            var program = BytecodeProgramLoader.load(classes, "Fixture");
            assertEquals(
                    new BytecodeState.Int(1),
                    BytecodeFixtures.run(program, program.initialState(), 0).fixtureField("correct"));
        }
    }
}
