/** Resource ownership, dynamic faults and identity contracts for finite library operations. */
package dev.samhb.interleave.bytecode;

import dev.samhb.interleave.InterleaveRunner;
import dev.samhb.interleave.format.BytecodeProgramLoader;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static dev.samhb.interleave.bytecode.BytecodeState.*;

class BytecodeIntrinsicBudgetTest {
    /** String results check selected length/cell limits before creating the concatenated payload.
     * @param directory workspace
     * @throws Exception for fixture failures */
    @Test void stringConcatLengthBoundaryPreservesOmittedResult(@TempDir Path directory) throws Exception {
        for(int units:new int[]{128,180}) {
            var classes=BytecodeFixtures.compile(directory.resolve("units"+units),26,
                "@Model public class Fixture {public String value;public Fixture(){}@Actor(id=0)public void actor(){value=\""+"a".repeat(units)+"\".concat(\""+"b".repeat(units)+"\");}}");
            var program=BytecodeLoader.load(classes,"Fixture",limits(4096,128,8192,8192,256));
            var state=BytecodeFixtures.run(program,program.initialState(),0);var owner=state.executions.get(0);
            if(units==128){assertEquals(Phase.TERMINATED,owner.phase);assertEquals(256,BytecodeStrings.length(state,(Ref)state.fixtureField("value")));assertEquals(258,owner.cells);}
            else {assertEquals(Phase.CUTOFF,owner.phase);assertEquals("STRING_LENGTH",owner.cutoff.reason());assertEquals(360,owner.cutoff.required());assertEquals(NULL,state.fixtureField("value"));assertEquals(0,owner.allocations);assertEquals(0,owner.nextSequence);}
        }
    }

    /** A growth cutoff retains existing units when a17-unit logical result requires34 capacity cells.
     * @param directory workspace
     * @throws Exception for fixture failures */
    @Test void builderCapacityBoundaryPreservesPriorContents(@TempDir Path directory) throws Exception {
        for(int units:new int[]{8,9}) {
            var classes=BytecodeFixtures.compile(directory.resolve("suffix"+units),26,
                "@Model public class Fixture {public int committed;public Fixture(){}@Actor(id=0)public void actor(){StringBuilder b=new StringBuilder(16);b.append(\"abcdefgh\");b.append(\""+"x".repeat(units)+"\");committed=b.length();}}");
            var program=BytecodeLoader.load(classes,"Fixture",limits(4096,128,8192,8192,24));
            var state=BytecodeFixtures.run(program,program.initialState(),0);var owner=state.executions.get(0);
            if(units==8){assertEquals(Phase.TERMINATED,owner.phase);assertEquals(new Int(16),state.fixtureField("committed"));}
            else {assertEquals(Phase.CUTOFF,owner.phase);assertEquals("STRING_LENGTH",owner.cutoff.reason());assertEquals(34,owner.cutoff.required());assertEquals("abcdefgh",BytecodeBuilders.text(state,new Ref(0,0)));assertEquals(19,owner.cells);}
        }
    }

    /** Pure preflight of null receivers must defer modeled faults to selected guarded execution.
     * @param directory workspace
     * @throws Exception for fixture failures */
    @Test void nullLibraryReceiversReachInterpretedHandlers(@TempDir Path directory) throws Exception {
        var classes=BytecodeFixtures.compile(directory,26,"""
            @Model public class Fixture {public int caught;public Fixture(){}
              @Actor(id=0)public void actor(){String s=null;StringBuilder b=null;Integer i=null;Object o=null;
                try{s.length();}catch(NullPointerException e){caught++;}
                try{b.length();}catch(NullPointerException e){caught++;}
                try{i.intValue();}catch(NullPointerException e){caught++;}
                try{o.equals(o);}catch(NullPointerException e){caught++;}}
              @Check public boolean check(){return caught==4;}}
            """);
        var result=InterleaveRunner.builder().build().runBytecode(BytecodeProgramLoader.load(classes,"Fixture"));
        assertFalse(result.hasViolation());assertFalse(result.hasIncomplete());assertEquals("4",result.completedTraces().getFirst().bytecodeEvidence().snapshots().getLast().fields().get("setup:0.Fixture.caught:I").raw());
    }
    /** Cache payloads cost setup cells and preserve actor allocation sequences.
     * Literal515 is fixture header+field+monitor3 plus256 cache objects of2 cells.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test void cacheCellsAndAllocatorBudgetsAreSeparate(@TempDir Path directory) throws Exception {
        var classes=BytecodeFixtures.compile(directory,26,"@Model public class Fixture {Object value;public Fixture(){}@Actor(id=0)public void actor(){value=Integer.valueOf(127);}}");
        var program=BytecodeLoader.load(classes,"Fixture",limits(256,1,8192,8192,256));
        assertEquals(515,program.initialState().executions.get(SETUP).cells);
        var completed=BytecodeFixtures.run(program,program.initialState(),0);
        assertEquals(0,completed.executions.get(0).allocations);assertEquals(0,completed.executions.get(0).nextSequence);
        assertEquals(new Ref(8,8589934847L),completed.fixtureField("value"));
        assertEquals("LIMIT",assertThrows(BytecodeLoadException.class,()->BytecodeLoader.load(classes,"Fixture",limits(256,1,8192,514,256))).category);
        var uncached=BytecodeFixtures.compile(directory.resolve("uncached"),26,"@Model public class Fixture {Object first,second;public Fixture(){}@Actor(id=0)public void actor(){first=Integer.valueOf(128);second=Integer.valueOf(129);}}");
        var limited=BytecodeLoader.load(uncached,"Fixture",limits(256,1,8192,8192,256));
        var stopped=BytecodeFixtures.run(limited,limited.initialState(),0);var owner=stopped.executions.get(0);
        assertEquals(Phase.CUTOFF,owner.phase);assertEquals("ALLOCATIONS",owner.cutoff.reason());assertEquals(0,owner.cutoff.budgetOwner());
        assertEquals(1,owner.allocations);assertEquals(1,owner.nextSequence);assertEquals(new Ref(0,0),stopped.fixtureField("first"));assertEquals(NULL,stopped.fixtureField("second"));
    }

    /** Empty builder results use the setup literal even with the actor allocation budget exhausted.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test void emptyBuilderResultDoesNotAllocate(@TempDir Path directory) throws Exception {
        var noLiteral=BytecodeFixtures.compile(directory.resolve("no-literal"),26,
            "@Model public class Fixture {public String value;public Fixture(){}@Actor(id=0)public void actor(){value=new StringBuilder(0).toString();}@Check public boolean check(){return value!=null&&value.isEmpty();}}");
        var seeded=BytecodeLoader.load(noLiteral,"Fixture",limits(256,1,8192,8192,256));
        var seededState=BytecodeFixtures.run(seeded,seeded.initialState(),0);
        assertEquals(seeded.strings.get(""),seededState.fixtureField("value"));assertEquals(1,seededState.executions.get(0).allocations);
        for(boolean nonempty:List.of(false,true)) {
            var classes=BytecodeFixtures.compile(directory.resolve(Boolean.toString(nonempty)),26,
                "@Model public class Fixture {public boolean empty;public Fixture(){}@Actor(id=0)public void actor(){StringBuilder b=new StringBuilder(1);"+
                (nonempty ? "b.append('x');" : "")+"empty=b.toString()==\"\";}}");
            var program=BytecodeLoader.load(classes,"Fixture",limits(256,1,8192,8192,256));
            var state=BytecodeFixtures.run(program,program.initialState(),0);var owner=state.executions.get(0);
            assertEquals(1,owner.allocations);assertEquals(4,owner.cells); // header+length+capacity+one capacity unit
            if(nonempty){assertEquals(Phase.CUTOFF,owner.phase);assertEquals("ALLOCATIONS",owner.cutoff.reason());}
            else {assertEquals(Phase.TERMINATED,owner.phase);assertEquals(new Int(1),state.fixtureField("empty"));}
        }
    }

    /** Growth checks all new capacity cells before changing the prior payload or identity sequence.
     * @param directory workspace
     * @throws Exception for fixture failures */
    @Test void builderGrowthAndStringLengthCutoffsAreAtomic(@TempDir Path directory) throws Exception {
        var classes=BytecodeFixtures.compile(directory,26,"@Model public class Fixture {public int committed;public Fixture(){}@Actor(id=0)public void actor(){StringBuilder b=new StringBuilder(1);b.append('a');committed=1;b.append('b');committed=2;}}");
        for(boolean length:List.of(false,true)) {
            var program=BytecodeLoader.load(classes,"Fixture",limits(256,128,length ? 8192 : 6,8192,length ? 3 : 256));
            var state=BytecodeFixtures.run(program,program.initialState(),0);var owner=state.executions.get(0);
            assertEquals(Phase.CUTOFF,owner.phase);assertEquals(length ? "STRING_LENGTH" : "HEAP_CELLS",owner.cutoff.reason());
            assertEquals(new Int(1),state.fixtureField("committed"));assertEquals(4,owner.cells);assertEquals(1,owner.nextSequence);
            assertEquals("a",BytecodeBuilders.text(state,new Ref(0,0)));
        }
    }

    /** Intrinsic validation failures are modeled actor faults with ordinary interpreted cleanup.
     * @param directory workspace
     * @throws Exception for fixture failures */
    @Test void libraryFaultsUnwindMonitorsAndRetainPriorEffects(@TempDir Path directory) throws Exception {
        var classes=BytecodeFixtures.compile(directory,21,"""
            @Model public class Fixture {Object lock;public Throwable failure;public int caught;public Fixture(){lock=new Object();}
              @Actor(id=0)public void actor(){synchronized(lock){
                try{"a".charAt(1);}catch(StringIndexOutOfBoundsException e){caught++;}
                try{new StringBuilder(-1);}catch(NegativeArraySizeException e){caught++;}
                try{java.util.Objects.requireNonNull(null,"message");}catch(NullPointerException e){failure=e;caught++;}
                int[] a=null;try{a.clone();}catch(NullPointerException e){caught++;}
              }}
              @Check public boolean check(){return caught==4;}}
            """);
        var result=InterleaveRunner.builder().build().runBytecode(BytecodeProgramLoader.load(classes,"Fixture"));
        assertFalse(result.hasViolation());assertFalse(result.hasIncomplete());
        var finalState=result.completedTraces().getFirst().bytecodeEvidence().snapshots().getLast();
        assertEquals("4",finalState.fields().get("setup:0.Fixture.caught:I").raw());
        assertTrue(finalState.heap().stream().allMatch(object->object.depth()==0));
        var program=BytecodeProgramLoader.load(classes,"Fixture");var state=BytecodeFixtures.run(program,program.initialState(),0);
        assertEquals(program.strings.get("message"),state.heap.get((Ref)state.fixtureField("failure")).fields.get(new BytecodeProgram.FieldId("@Throwable","message","internal")));
    }

    /** Object identity hashing uses profile literals; virtual user overrides remain interpreted.
     * Literal hashes were independently derived with bytewise FNV-1a over13 bytes.
     * @param directory workspace
     * @throws Exception for fixture failures */
    @Test void objectIdentityAndInterpretedOverrides(@TempDir Path directory) throws Exception {
        var classes=BytecodeFixtures.compile(directory,26,"""
            @Model public class Fixture {public int setupHash,firstHash,secondHash,callback,effects;public boolean distinct;public Fixture(){}
              static class Box {public int hashCode(){return 42;}public boolean equals(Object other){return true;}}
              @Actor(id=0)public void actor(){Object first=new Object(),second=new Object();
                setupHash=hashCode();firstHash=first.hashCode();secondHash=second.hashCode();distinct=!first.equals(second)&&first.equals(first);
                Object box=new Box();callback=box.hashCode();if(box.equals(first))effects=1;}
              @Check public boolean check(){return setupHash==-636525841 && firstHash==-1560623668 && secondHash==-1543846049 && distinct && callback==42 && effects==1;}}
            """);
        var result=InterleaveRunner.builder().build().runBytecode(BytecodeProgramLoader.load(classes,"Fixture"));
        assertFalse(result.hasViolation());assertFalse(result.hasIncomplete());assertEquals(1,result.completedTraces().size());
    }

    /** Java compiler string switches and concat remain accepted across the supported release samples.
     * @param directory workspace
     * @throws Exception for fixture failures */
    @Test void compilerStringSwitchAndConcatAcrossReleases(@TempDir Path directory) throws Exception {
        for(int release:List.of(17,21,26)) {
            var classes=BytecodeFixtures.compile(directory.resolve("release"+release),release,"""
                @Model public class Fixture {public boolean correct;public Fixture(){}
                  static int choose(String text){return switch(text){case "alpha"->1;case "beta"->2;default->0;};}
                  static String render(int value,float single,double dual){return "v="+value+":"+single+":"+dual;}
                  @Actor(id=0)public void actor(){String text=render(choose("beta"),1.5f,-0.0d);correct=text.equals("v=2:1.5:-0.0");}
                  @Check public boolean check(){return correct;}}
                """);
            var result=InterleaveRunner.builder().build().runBytecode(BytecodeProgramLoader.load(classes,"Fixture"));
            assertFalse(result.hasViolation());assertFalse(result.hasIncomplete());
        }
    }

    /** Builds explicit limits without weakening any global hard ceiling.
     * @param instructions actor fuel
     * @param allocations actor allocations
     * @param cells actor cells
     * @param setupCells setup cells
     * @param stringLength UTF-16/capacity bound
     * @return immutable selected test profile */
    private static BytecodeLimits limits(int instructions,int allocations,int cells,int setupCells,int stringLength) {
        return new BytecodeLimits(instructions,allocations,cells,32,64,stringLength,4096,128,setupCells,1024);
    }
}
