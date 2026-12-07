/** Trusted host-checker shape fixtures for the PIT agent; these are not interpreted target models. */
package dev.samhb.interleave.bytecode;

import java.util.*;

/** Child process checks normal results or the exact injected logical assertion. */
public class LibraryCheckers {
    public static void main(String[] args) {
        boolean bound=args[0].endsWith("-bound");
        try {
            if(args[0].startsWith("outer")) {
                BytecodeLibraryAnalysis.profile=args[0].startsWith("outer-facts-") ? args[0].substring(12) : "fields";
                if(args[0].equals("outer-stable-bound"))BytecodeLibraryAnalysis.profile="stable";
                BytecodeLibraryAnalysis.validate(null);
            }
            else if(args[0].startsWith("merge"))BytecodeLibraryAnalysis.mergeProbe();
            else BytecodeBuilders.execute(new BytecodeProgram(),null,null,args[0].contains("zero") ? 0 : 16,null);
            if(bound)throw new IllegalStateException("Expected logical library assertion");
            System.out.println("NORMAL");
        } catch(AssertionError failure) {
            String expected=args[0].startsWith("builder") ? "Builder payload work bound exceeded" : "Library analysis made no monotone progress";
            if(!bound || !expected.equals(failure.getMessage()))throw failure;
            System.out.println("LOGICAL_ASSERTION");
        }
    }
}

/** Minimal bounded setup data needed by builder instrumentation. */
class BytecodeProgram {final BytecodeLimits limits=BytecodeLimits.defaults();}
/** Erased runtime signature placeholders, never production replacements outside this child fixture. */
class BytecodeState {static class Execution {} interface Value {}}
/** Erased call-plan signature placeholder. */
class BytecodeIntrinsics {record Call() {}}

/** Synthetic monotone analysis with the real field and checkpoint signatures. */
class BytecodeLibraryAnalysis {
    static String profile="fields";
    private record Value(Set<Integer> origins,int width) {}
    private final Map<Integer,List<Value>> inputs=new HashMap<>();
    private final Map<Integer,Value> returns=new HashMap<>(),fields=new HashMap<>(),elements=new HashMap<>();
    private final Set<Integer> escaped=new HashSet<>();
    private final Map<Integer,Set<Integer>> writers=new HashMap<>(),clones=new HashMap<>();
    private boolean changed;
    static void validate(BytecodeProgram program) {
        var analysis=new BytecodeLibraryAnalysis();analysis.inputs.put(0,List.of(new Value(Set.of(),1)));
        do {
            analysis.changed=false;
            if(analysis.grow())analysis.changed=true;
        } while(analysis.changed);
        if(profile.equals("stable"))return;
        Set<Integer> actual=switch(profile) {
            case "inputs"->analysis.inputs.get(0).getFirst().origins();
            case "returns"->analysis.returns.get(0).origins();
            case "elements"->analysis.elements.get(0).origins();
            case "escaped"->analysis.escaped;
            case "writers"->analysis.writers.get(0);
            case "clones"->analysis.clones.get(0);
            default->analysis.fields.get(0).origins();
        };
        if(!actual.equals(Set.of(0,1,2)))throw new IllegalStateException("Incorrect completed summary");
    }
    private boolean grow() {
        if(profile.equals("stable"))return false;
        Set<Integer> old=switch(profile) {
            case "inputs"->inputs.get(0).getFirst().origins();
            case "returns"->returns.getOrDefault(0,new Value(Set.of(),1)).origins();
            case "elements"->elements.getOrDefault(0,new Value(Set.of(),1)).origins();
            case "escaped"->escaped;
            case "writers"->writers.getOrDefault(0,Set.of());
            case "clones"->clones.getOrDefault(0,Set.of());
            default->fields.getOrDefault(0,new Value(Set.of(),1)).origins();
        };
        int n=old.size();if(n>=3)return false;var next=new HashSet<Integer>(old);next.add(n);var value=new Value(next,1);
        switch(profile) {
            case "inputs"->inputs.put(0,List.of(value));case "returns"->returns.put(0,value);
            case "elements"->elements.put(0,value);case "escaped"->escaped.add(n);
            case "writers"->writers.computeIfAbsent(0,k->new HashSet<>()).add(n);
            case "clones"->clones.computeIfAbsent(0,k->new HashSet<>()).add(n);
            default->fields.put(0,value);
        }
        return true;
    }
    private static class Frame {
        final Map<Integer,Value> locals=new HashMap<>();final ArrayList<Value> stack=new ArrayList<>();
        Frame copy(){var result=new Frame();result.locals.putAll(locals);result.stack.addAll(stack);return result;}
    }
    private static void merge(Map<Integer,Frame> states,ArrayDeque<Integer> queue,int bci,Frame incoming) {
        var prior=states.get(bci);
        if(prior==null){states.put(bci,incoming.copy());queue.add(bci);return;}
        boolean grew=!prior.locals.equals(incoming.locals);
        if(grew)prior.locals.putAll(incoming.locals);
        if(grew)queue.add(bci);
    }
    static void mergeProbe() {
        var states=new HashMap<Integer,Frame>();var queue=new ArrayDeque<Integer>();var incoming=new Frame();
        incoming.locals.put(0,new Value(Set.of(1),1));merge(states,queue,0,incoming);
        var grown=new Frame();grown.locals.put(0,new Value(Set.of(1,2),1));merge(states,queue,0,grown);
        while(!queue.isEmpty()){int bci=queue.removeFirst();merge(states,queue,bci,grown);}
    }
}

/** Four payload-write sites model the actual constructor/growth/copy checkpoint contract. */
class BytecodeBuilders {
    static BytecodeState.Value execute(BytecodeProgram program,BytecodeState state,BytecodeState.Execution execution,int capacity,BytecodeIntrinsics.Call call) {
        NavigableMap<String,Integer> fields=new TreeMap<>();
        fields.put("length",capacity);fields.put("capacity",capacity);
        for(int i=0;i<capacity;i++)fields.put("unit"+i,0);
        for(int i=0;i<capacity;i++)fields.put("unit"+i,1);
        if(fields.size()!=capacity+2 || fields.get("length")!=capacity || fields.get("capacity")!=capacity)
            throw new IllegalStateException("Incorrect builder scalar payload");
        for(int i=0;i<capacity;i++)if(fields.get("unit"+i)!=1)
            throw new IllegalStateException("Incorrect builder unit payload");
        return null;
    }
}
