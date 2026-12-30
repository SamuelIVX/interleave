// Verdict compatibility assertions for normalize(), run by the Visualizer compatibility CI job.
// Covers verdict selection for supported result shapes and fixtures, including bounded runs.
// Does not cover rendering, browser interactions, or freshly generated Java output.
//
// Run: node docs/visualizer-normalize-check.mjs
import { readFileSync } from 'node:fs';
import assert from 'node:assert/strict';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const read = (rel) => readFileSync(resolve(root, rel), 'utf8');
const src = read('docs/visualizer.js');
// Extract normalize(). A guard is required rather than a bare slice:
// indexOf returns -1 on a rename or reformat, and slice(-1, ...) would then yield garbage and
// report it as a per-case failure instead of naming the real cause.
const start = src.indexOf('function normalizeResourcePrefix(');
const normalizeStart = src.indexOf('function normalize(');
const endMarker = normalizeStart < 0 ? -1 : src.indexOf('\n}\n', normalizeStart);
if (start < 0 || normalizeStart < start || endMarker < 0) {
  console.error('Cannot locate normalize() in docs/visualizer.js — extraction aborted.');
  process.exit(2);
}
const end = endMarker + 3;
// Read the production caps instead of restating them in this harness and silently drifting.
const caps = src.match(/^const MAX_(?:SCHEDULE|THREADS) = [0-9]+;$/gm);
assert.equal(caps?.length, 2, 'Cannot locate normalizer cap declarations');
const normalize = new Function(caps.join('\n') + '\n' + src.slice(start, end) + '\nreturn normalize;')();

// Explicit symmetry identity survives both report wrappers and library results; truthy strings do not enable it.
for (const raw of [
  {benchmarks:[{strategy:'DFS',storeType:'EXACT',verdict:'PASS',symmetryReduction:true,statesExplored:5}]},
  {programKind:'SOURCE',storeType:'EXACT',symmetryReduction:true,completedTraces:[],hasViolation:false},
  {benchmarks:[{verdict:'VIOLATION',symmetryReduction:true,failingTrace:{threads:[0],outcome:'VIOLATION'}}]}
]) assert.equal(normalize(raw).meta.symmetryReduction, true);
assert.equal(normalize({benchmarks:[{verdict:'PASS',symmetryReduction:'true'}]}).meta.symmetryReduction, false);

// Certified declarative results retain precision and incomplete status without SOURCE identity.
for(const traces of [[],[{threads:[0],outcome:'COMPLETED'}]]){
  const raw={symmetryReduction:true,storeType:'EXACT',completedTraces:traces,hasViolation:false};
  assert.equal(normalize(raw).meta.verdict,'PASS');
  assert.equal(normalize({...raw,limitExceeded:true}).meta.verdict,'INCOMPLETE');
}
for(const traces of [[],[{threads:[0],outcome:'COMPLETED'}]]){
  const raw={symmetryReduction:true,storeType:'BITSTATE',completedTraces:traces,hasViolation:false};
  assert.equal(normalize(raw).meta.verdict,'APPROXIMATE_PASS');
  assert.equal(normalize({...raw,limitExceeded:true}).meta.verdict,'INCOMPLETE');
}
assert.equal(normalize({symmetryReduction:'true',storeType:'EXACT',completedTraces:[],limitExceeded:true}).meta.verdict,'LIMIT EXCEEDED');

if(process.env.DECLARATIVE_SYMMETRY_DIR){
  const directory=process.env.DECLARATIVE_SYMMETRY_DIR;
  const report=JSON.parse(read(directory+'/declarative-symmetry-exact-report.json'));
  assert.equal(report.benchmarks.length,4);
  for(const row of report.benchmarks){
    const value=normalize({...report,benchmarks:[row]});
    assert.equal(value.meta.symmetryReduction,true);assert.equal(value.meta.storeType,'EXACT');
    assert.equal(value.meta.verdict,'PASS');assert.equal(row.programKind,undefined);
  }
  for(const name of ['failure-report','failure-library','failure-cli']){
    const raw=JSON.parse(read(directory+'/declarative-symmetry-'+name+'.json'));
    const value=normalize(raw);assert.equal(value.meta.verdict,'VIOLATION');
    assert.equal(value.trace.states.at(-1).fields.x,1);
    assert(value.trace.states.every(state=>state.fields.x!==7));
  }
  for(const [name,verdict] of [['completed','PASS'],['resource-1','INCOMPLETE'],['resource-2','INCOMPLETE']]){
    const raw=JSON.parse(read(directory+'/declarative-symmetry-'+name+'.json'));
    assert.equal(raw.programKind,undefined);assert.equal(raw.resourcePrefix,undefined);
    const value=normalize(raw);assert.equal(value.meta.verdict,verdict);
    assert.equal(value.meta.symmetryReduction,true);assert.equal(value.meta.storeType,'EXACT');
  }
}

// Final approximate matrix uses actual CLI/library producers, including no-trace absence.
if(process.env.DECLARATIVE_SYMMETRY_DIR){
  const directory=process.env.DECLARATIVE_SYMMETRY_DIR;
  const report=JSON.parse(read(directory+'/declarative-symmetry-approximate-report.json'));
  assert.equal(report.benchmarks.length,4);
  for(const row of report.benchmarks){
    const value=normalize({...report,benchmarks:[row]});
    assert.equal(value.meta.verdict,'APPROXIMATE_PASS');assert.equal(value.meta.storeType,'BITSTATE');
    assert.equal(value.meta.symmetryReduction,true);assert.equal(row.programKind,undefined);
    assert(row.bitstateMetrics.bitCount>0);
  }
  for(const [name,verdict] of [['completed','APPROXIMATE_PASS'],['no-trace','APPROXIMATE_PASS'],
      ['resource-1','INCOMPLETE'],['resource-2','INCOMPLETE'],['failure-library','VIOLATION'],['failure-cli','VIOLATION']]){
    const raw=JSON.parse(read(directory+'/declarative-symmetry-approximate-'+name+'.json'));
    const value=normalize(raw);assert.equal(value.meta.verdict,verdict);assert.equal(value.meta.storeType,'BITSTATE');
    assert.equal(value.meta.symmetryReduction,true);assert.equal(raw.programKind,undefined);assert.equal(raw.resourcePrefix,undefined);
    if(verdict==='VIOLATION'){
      assert.equal(value.trace.states.at(-1).fields.x,1);assert(value.trace.states.every(state=>state.fields.x!==7));
    }
  }
}

// Fresh producer artifact verifies the combined symmetry/approximate shape used by browser CI.
if(process.env.SOURCE_APPROXIMATE_SYMMETRY_JSON){
  const normalized = normalize(JSON.parse(read(process.env.SOURCE_APPROXIMATE_SYMMETRY_JSON)));
  assert.equal(normalized.meta.symmetryReduction, true);
  assert.equal(normalized.meta.storeType, 'BITSTATE');
  assert.equal(normalized.meta.verdict, 'APPROXIMATE_PASS');
}

if(process.env.SOURCE_APPROXIMATE_CBS_DIR){
  for(const [suffix,verdict] of [['absence','APPROXIMATE_PASS'],['failure','VIOLATION'],['cutoff','INCOMPLETE'],['resource','INCOMPLETE']]){
    const normalized = normalize(JSON.parse(read(process.env.SOURCE_APPROXIMATE_CBS_DIR+'/source-approximate-cbs-'+suffix+'.json')));
    assert.equal(normalized.meta.symmetryReduction,true);
    assert.equal(normalized.meta.storeType,'BITSTATE');
    assert.equal(normalized.meta.verdict,verdict);
  }
}

if(process.env.SOURCE_APPROXIMATE_DPOR_DIR){
  const directory = process.env.SOURCE_APPROXIMATE_DPOR_DIR;
  const all = JSON.parse(read(directory+'/source-approximate-all-strategies.json'));
  assert.equal(all.benchmarks.length,4);
  for(const row of all.benchmarks){
    const normalized = normalize({...all,benchmarks:[row]});
    assert.equal(normalized.meta.symmetryReduction,true);assert.equal(normalized.meta.storeType,'BITSTATE');
    assert.equal(normalized.meta.strategy,row.strategy);assert.equal(normalized.meta.verdict,'APPROXIMATE_PASS');
  }
  for(const [suffix,verdict] of [['assertion','VIOLATION'],['runtime','VIOLATION'],['deadlock','DEADLOCK'],['cutoff','INCOMPLETE'],['resource','INCOMPLETE']]){
    const normalized = normalize(JSON.parse(read(directory+'/source-approximate-dpor-'+suffix+'.json')));
    assert.equal(normalized.meta.symmetryReduction,true);assert.equal(normalized.meta.storeType,'BITSTATE');
    assert.equal(normalized.meta.verdict,verdict);
  }
}

// Proof metadata is producer information, scoped strictly to original subsequences.
const cutoff = {reason:'LOOP_LIMIT',threadId:0,instructionIndex:0,limit:0,iterations:0};
const cutoffSearch = {domain:'ORIGINAL_SUBSEQUENCES',shortestProven:false,candidatesChecked:1,candidateLimit:4};
const partial = {threads:[0],outcome:'INCOMPLETE',cutoff,cutoffSearch};
assert.deepEqual(normalize(partial).trace.cutoffSearch, cutoffSearch);
assert.equal(normalize({...partial,cutoffSearch:{...cutoffSearch,shortestProven:true}}).trace.cutoffSearch.shortestProven, true);
for(const invalid of [null, {}, {...cutoffSearch,domain:'GLOBAL'}, {...cutoffSearch,shortestProven:'true'},
  {...cutoffSearch,candidatesChecked:-1}, {...cutoffSearch,candidatesChecked:5},
  {...cutoffSearch,candidateLimit:0.5}, {...cutoffSearch,candidateLimit:Number.MAX_SAFE_INTEGER+1}]) {
  assert.throws(()=>normalize({...partial,cutoffSearch:invalid}), /Invalid cutoff search/);
}
assert.throws(()=>normalize({...partial,outcome:'PASS'}), /Invalid cutoff search/);
assert.throws(()=>normalize({...partial,cutoff:undefined}), /Invalid cutoff search/);
assert.equal(normalize({threads:[],outcome:'INCOMPLETE',cutoff}).trace.cutoffSearch, undefined);
assert.deepEqual(normalize({benchmarks:[{verdict:'INCOMPLETE',incompleteTrace:partial}]}).trace.cutoffSearch, cutoffSearch);
assert.deepEqual(normalize({incompleteTraces:[partial]}).trace.cutoffSearch, cutoffSearch);
assert.throws(()=>normalize({benchmarks:[{verdict:'PASS',incompleteTrace:partial}]}), /Invalid cutoff search/);

let fails = 0;
const check = (name, raw, expected) => {
  let got;
  try { got = normalize(raw).meta.verdict; } catch (e) { got = 'THREW: ' + e.message; }
  const ok = got === expected;
  if (!ok) fails++;
  console.log(`${ok ? 'PASS' : 'FAIL'}  ${name}: got ${JSON.stringify(got)} want ${JSON.stringify(expected)}`);
};

check('incomplete-only', JSON.parse(read('examples/traces/incomplete-only.json')), 'INCOMPLETE');
check('limit-exceeded (not merged)', {failingTraces:[],deadlockedTraces:[],completedTraces:[],incompleteTraces:[],limitExceeded:true,hasViolation:false}, 'LIMIT EXCEEDED');
check('violation still wins over incomplete', {failingTraces:[{threads:[0],outcomes:['ADVANCED'],outcome:'VIOLATION'}],incompleteTraces:[{threads:[1],outcomes:['ADVANCED'],outcome:'INCOMPLETE'}],hasViolation:true,limitExceeded:false}, 'VIOLATION');
check('incomplete wins over completed (bounded run must not read as exhaustive)', {failingTraces:[],deadlockedTraces:[],completedTraces:[{threads:[0,0],outcomes:['ADVANCED','ADVANCED'],outcome:'COMPLETED'}],incompleteTraces:[{threads:[1],outcomes:['ADVANCED'],outcome:'INCOMPLETE'}],hasViolation:false,limitExceeded:false}, 'INCOMPLETE');
check('genuine pass unchanged', {failingTraces:[],deadlockedTraces:[],completedTraces:[],incompleteTraces:[],limitExceeded:false,hasViolation:false}, 'PASS');
check('reportwriter benchmarks INCOMPLETE', {benchmarks:[{bug:'peterson',strategy:'CONTEXT_BOUNDED',verdict:'INCOMPLETE'}]}, 'INCOMPLETE');
check('existing peterson fixture', JSON.parse(read('examples/traces/peterson.json','utf8')), 'PASS');
check('existing lost-update fixture', JSON.parse(read('examples/traces/lost-update.json','utf8')), 'VIOLATION');
check('existing bounded-buffer fixture', JSON.parse(read('examples/traces/bounded-buffer-declarative.json','utf8')), 'PASS');
check('legacy shape (no incompleteTraces) still recognized', {failingTraces:[{threadIds:[0],outcome:'VIOLATION'}],hasViolation:true,limitExceeded:false}, 'VIOLATION');
check('source loop report', {benchmarks:[{bug:'bounded',verdict:'INCOMPLETE',incompleteTrace:{threads:[],outcome:'INCOMPLETE',cutoff:{reason:'LOOP_LIMIT',threadId:0,instructionIndex:0,limit:0,iterations:0}}}]}, 'INCOMPLETE');
check('source resource limit', {programKind:'SOURCE',completedTraces:[],incompleteTraces:[],limitExceeded:true,hasViolation:false}, 'INCOMPLETE');
check('approximate source absence with no trace', {programKind:'SOURCE',storeType:'BITSTATE',completedTraces:[],hasViolation:false}, 'APPROXIMATE_PASS');
check('source with unknown store has no absence claim', {programKind:'SOURCE',completedTraces:[],hasViolation:false}, 'UNKNOWN');
check('unknown source store cannot imply exact pass', {programKind:'SOURCE',storeType:'UNRECOGNIZED',completedTraces:[{threads:[],outcome:'COMPLETED'}],hasViolation:false}, 'COMPLETED');
check('approximate source completion', {programKind:'SOURCE',storeType:'BITSTATE',completedTraces:[{threads:[],outcome:'COMPLETED'}],hasViolation:false}, 'APPROXIMATE_PASS');
for(const [name, trace, expected] of [
  ['incomplete trace outcome', {outcome:'INCOMPLETE'}, 'INCOMPLETE'],
  ['incomplete trace default', {}, 'INCOMPLETE'],
  ['selected trace outcome', {outcome:'DEADLOCK'}, 'DEADLOCK']
]){
  const normalized = normalize({benchmarks:[{incompleteTrace:{threads:[],...trace}}]});
  if(normalized.trace.outcome !== expected || normalized.meta.verdict !== expected){
    fails++; console.log(`FAIL ${name}: trace and meta must both report ${expected}`);
  }
}
check('explicit benchmark verdict wins', {benchmarks:[{verdict:'VIOLATION',incompleteTrace:{threads:[],outcome:'INCOMPLETE'}}]}, 'VIOLATION');
check('legacy failing trace default', {benchmarks:[{failingTrace:{threads:[]}}]}, 'VIOLATION');
const sourceStep = {instructionIndex:2,source:{file:'sample.ilv',line:3,column:1,endLine:3,endColumn:9},label:'atomic {}',expansionPath:[]};
const sourceTrace = {threads:[0],outcomes:['ADVANCED'],outcome:'COMPLETED',sourceDigest:'a'.repeat(64),executedSteps:[sourceStep]};
if(normalize(sourceTrace).trace.executedSteps?.[0]?.instructionIndex !== 2){ fails++; console.log('FAIL source instruction identity'); }
try { normalize({...sourceTrace,executedSteps:[]}); fails++; console.log('FAIL misaligned source metadata accepted'); } catch { /* Expected boundary rejection. */ }
for(const malformed of [{failure:{kind:'INVARIANT',phase:'STEP'}}, {failure:{kind:'RUNTIME_ERROR',phase:'STEP'}},
  {failure:{kind:'ASSERTION',phase:'PROPERTY'}}, {failure:{kind:'ASSERTION',phase:'STEP',category:'ARRAY_BOUNDS'}},
  {cutoff:{reason:'LOOP_LIMIT',threadId:0,instructionIndex:0,limit:0,iterations:0,expansionPath:[{sourceOffset:-1,iteration:0}]}}]){
  try { normalize({...sourceTrace,...malformed}); fails++; console.log('FAIL malformed terminal evidence accepted'); } catch { /* Expected boundary rejection. */ }
}
const assertionFailure = {kind:'ASSERTION',phase:'STEP',source:sourceStep.source};
const assertionTrace = {...sourceTrace,outcomes:['ASSERTION_FAILED'],outcome:'VIOLATION',failure:assertionFailure};
for(const [name, raw] of [
  ['direct assertion trace', assertionTrace],
  ['assertion trace record aliases', {...assertionTrace,threadIds:[0]}],
  ['assertion result wrapper', {failingTraces:[assertionTrace],hasViolation:true}],
  ['assertion report wrapper', {benchmarks:[{verdict:'VIOLATION',failingTrace:assertionTrace}]}]
]){
  check(name, raw, 'VIOLATION');
  assert.deepEqual(normalize(raw).trace.failure, assertionFailure);
}
// Resource provenance never acts as a replayed cutoff or an exhaustive verdict.
const terminalState = {fields:{x:1},locals:{'0':{own:[3,4]}}};
const resource = {...sourceTrace,outcome:'INCOMPLETE',resourceLimitReason:'MAX_STATES',programCounters:[1],terminalState};
const replay = {kind:'PREFIX',propertyChecked:false,states:[{fields:{x:0},locals:{'0':{own:[3,4]}}},terminalState]};
assert.equal(normalize(resource).meta.verdict, 'INCOMPLETE');
assert.deepEqual(normalize(resource).trace.states, [null, terminalState]);
assert.equal(normalize(resource).meta.resourcePrefix, true);
assert.deepEqual(normalize({...resource,replay}).trace.states, replay.states);
for(const kind of ['PREFIX','COMPLETED','DEADLOCK','INCOMPLETE','VIOLATION']) {
  const observed = {...replay,kind,propertyChecked:true,...(kind==='VIOLATION' ? {failure:{kind:'INVARIANT',phase:'PROPERTY'}} : {})};
  const normalized = normalize({...resource,replay:observed});
  assert.equal(normalized.meta.verdict, 'INCOMPLETE');
  assert.equal(normalized.meta.replayKind, kind);
  assert.equal(normalized.trace.failure, undefined);
}
const resourceRun = {programKind:'SOURCE',resourceLimitReason:'MAX_STATES',limitExceeded:true,
  failingTraces:[],deadlockedTraces:[],incompleteTraces:[],completedTraces:[],resourcePrefix:resource};
assert.equal(normalize(resourceRun).meta.resourcePrefix, true);
assert.equal(normalize({...resourceRun,completedTraces:[sourceTrace]}).meta.resourcePrefix, true);
assert.equal(normalize({...resourceRun,incompleteTraces:[partial]}).meta.resourcePrefix, true);
assert.equal(normalize({...resourceRun,failingTraces:[assertionTrace],hasViolation:true}).meta.verdict, 'VIOLATION');
assert.equal(normalize({...resourceRun,deadlockedTraces:[{threads:[],outcome:'DEADLOCK'}]}).meta.verdict, 'DEADLOCK');
for(const invalid of [
  {...resource,outcome:'PASS'}, {...resource,resourceLimitReason:'UNKNOWN'}, {...resource,cutoff},
  {...resource,failure:{kind:'INVARIANT',phase:'PROPERTY'}}, {...resource,cutoffSearch},
  {...resource,sourceDigest:null}, {...resource,executedSteps:null}, {...resource,outcomes:[]},
  {...resource,threads:Array(5001).fill(0)},
  {...resource,outcomes:['ASSERTION_FAILED']}, {...resource,threads:[-1]}, {...resource,threads:[0.5]},
  {...resource,programCounters:[]}, {...resource,programCounters:[-1]}, {...resource,programCounters:Array(65).fill(1)},
  {...resource,terminalState:null}, {...resource,terminalState:{fields:[],locals:{}}},
  {...resource,terminalState:{fields:{},locals:{'0':null}}},
  {...resource,terminalState:{fields:{},locals:{bad:{}}}},
  {...resource,terminalState:{fields:{x:1},locals:{'1':{}}}},
  {...resource,replay:null}, {...resource,replay:{...replay,kind:'PASS'}},
  {...resource,replay:{...replay,propertyChecked:'true'}}, {...resource,replay:{...replay,states:[terminalState]}},
  {...resource,replay:{...replay,states:[terminalState,{fields:{x:2},locals:{}}]}},
  {...resource,replay:{...replay,states:[{fields:{x:0},locals:{'1':{}}},terminalState]}},
  {...resource,replay:{...replay,kind:'VIOLATION'}},
  {...resource,replay:{...replay,failure:{kind:'INVARIANT',phase:'PROPERTY'}}},
  {...resource,replay:{...replay,kind:'VIOLATION',propertyChecked:false,failure:{kind:'INVARIANT',phase:'PROPERTY'}}},
  {...resource,replay:{...replay,cutoff}},
  {...resource,replay:{...replay,kind:'VIOLATION',propertyChecked:true,failure:{kind:'RUNTIME_ERROR',phase:'PROPERTY',category:'BAD'}}},
  {...resourceRun,limitExceeded:false}, {...resourceRun,hasViolation:true}, {...resourceRun,programKind:'LEGACY'},
  {...resourceRun,resourceLimitReason:'MAX_TIME'}, {...resourceRun,resourcePrefix:null}
]) assert.throws(()=>normalize(invalid), /resource|Resource|source|Misaligned|failure/);
assert.equal(normalize({...resource,replay:{...replay,states:[replay.states[0],{locals:terminalState.locals,fields:terminalState.fields}]}}).meta.verdict, 'INCOMPLETE');
// Fresh BYTECODE producers preserve run precision and distinct instruction locations.
if(process.env.BYTECODE_DIR){
  assert.equal(read(resolve(root,process.env.BYTECODE_DIR,'bytecode-lost-update.json')),read(process.env.BYTECODE_DIR+'/bytecode-lost-update.json'),'Configured relative and absolute BYTECODE directories identify the same artifact');
  const expected={'lost-update':'VIOLATION',deadlock:'VIOLATION',fault:'VIOLATION',root:'VIOLATION',cutoff:'INCOMPLETE',observer:'INCOMPLETE','no-line':'PASS','long-label':'PASS',heap:'PASS','array-fault':'VIOLATION',interrupted:'INCOMPLETE',report:'VIOLATION',cli:'VIOLATION',exception:'VIOLATION','exception-report':'VIOLATION','exception-cli':'VIOLATION','exception-owner':'INCOMPLETE','exception-completed':'PASS','exception-actor-owner':'INCOMPLETE',primitives:'PASS','primitive-nan':'PASS','cbs-zero':'INCOMPLETE','cbs-report':'INCOMPLETE','cbs-cli':'INCOMPLETE','cbs-iterative':'VIOLATION','dpor-admitted':'PASS','dpor-cycle':'PASS','dpor-cost':'PASS','dpor-limit':'INCOMPLETE'};
  for(const [name,verdict] of Object.entries(expected)){
    const raw=JSON.parse(read(process.env.BYTECODE_DIR+'/bytecode-'+name+'.json'));
    const value=normalize(raw);assert.equal(value.meta.verdict,verdict,name);
    assert.equal(value.meta.programKind,'BYTECODE');assert(value.trace.bytecodeEvidence);
    assert.equal(value.trace.executedSteps,undefined);assert.equal(value.trace.sourceDigest,undefined);
    if(name==='no-line')assert(value.trace.bytecodeEvidence.transitions.every(t=>t.operations.every(op=>op.line==null)));
    if(name==='primitives'){
      const fields=value.trace.bytecodeEvidence.snapshots.at(-1).fields;
      assert.equal(fields['setup:0.Fixture.value:J'].raw,'-9223372036854775808');
      assert.equal(fields['setup:0.Fixture.zero:F'].raw,'80000000');
      assert.equal(fields['setup:0.Fixture.infinity:D'].raw,'7ff0000000000000');
    }
    if(name==='primitive-nan'){
      const fields=value.trace.bytecodeEvidence.snapshots.at(-1).fields;
      assert.equal(fields['setup:0.Fixture.single:F'].raw,'7fc12345');
      assert.equal(fields['setup:0.Fixture.dual:D'].raw,'7ff823456789abcd');
    }
    if(name==='heap')assert(value.trace.bytecodeEvidence.snapshots.at(-1).fields['actor:0:0[0]'].raw==='actor:0:0');
    if(name==='array-fault')assert.equal(value.trace.bytecodeEvidence.terminal.fault.type,'java/lang/ArrayStoreException');
    if(name==='exception-completed'){assert.equal(value.trace.bytecodeEvidence.terminal.kind,'COMPLETED');assert(value.trace.bytecodeEvidence.transitions.some(t=>t.operations.some(op=>op.event==='EXCEPTION')));}
    if(name==='deadlock')assert.equal(value.trace.bytecodeEvidence.terminal.waits.length,2);
  }
  const report=JSON.parse(read(process.env.BYTECODE_DIR+'/bytecode-report.json'));
  const bytecodeRow=report.benchmarks[0];
  assert.equal(normalize({benchmarks:[{bug:'legacy',verdict:'PASS'},bytecodeRow]}).meta.programKind,'BYTECODE');
  assert.equal(normalize({benchmarks:[{bug:'legacy',verdict:'VIOLATION',failingTrace:{threads:[0],outcomes:['ADVANCED']}},bytecodeRow]}).meta.bug,'legacy');
  const raw=JSON.parse(read(process.env.BYTECODE_DIR+'/bytecode-lost-update.json'));
  // Two int[9][4096] actor allocations cost 36,883 cells each; both fit 40,000.
  // 73,728 element entries already exceed the former per-map cap of65,536.
  const large=structuredClone(raw.failingTraces[0]);const largeTrace=large;
  largeTrace.bytecodeEvidence.identity.limits.actorHeapCells=40000;
  largeTrace.bytecodeEvidence.identity.limits.maxArrayLength=4096;
  const fields=Object.fromEntries(Array.from({length:73728},(_,i)=>[`cell${i}`,{type:'INT',raw:'0'}]));
  const display=Object.fromEntries(Object.keys(fields).map(k=>[k,'int:0']));
  largeTrace.bytecodeEvidence.snapshots.forEach((snapshot,i)=>{snapshot.fields=fields;largeTrace.states[i].fields=display;});
  assert.doesNotThrow(()=>normalize(large),'In-budget aggregate heap above65536 fields');
  // Selected setup8192 + two actors40000 + nine setup diagnostics =88,201.
  const excessive=structuredClone(large);
  const over=Object.fromEntries(Array.from({length:88202},(_,i)=>[`cell${i}`,{type:'INT',raw:'0'}]));
  excessive.bytecodeEvidence.snapshots[0].fields=over;
  excessive.states[0].fields=Object.fromEntries(Object.keys(over).map(k=>[k,'int:0']));
  assert.throws(()=>normalize(excessive),'Reject snapshot above aggregate bound');

  // Display-only legacy shape compatibility; this synthetic projection is not a replay oracle.
  for(const profile of ['BYTECODE-SC-1','BYTECODE-SC-2','BYTECODE-SC-3','BYTECODE-SC-4']){
    const legacy=structuredClone(raw.failingTraces[0]);legacy.bytecodeEvidence.version=['BYTECODE-SC-3','BYTECODE-SC-4'].includes(profile) ? 2 : 1;legacy.bytecodeEvidence.identity.profileVersion=profile;
    assert.doesNotThrow(()=>normalize(legacy));
  }
  for(const endpoint of ['terminal','replayObservation']){
    const legacy=structuredClone(JSON.parse(read(process.env.BYTECODE_DIR+'/bytecode-cutoff.json')).incompleteTraces[0]);
    legacy.bytecodeEvidence.version=1;legacy.bytecodeEvidence.identity.profileVersion='BYTECODE-SC-1';
    assert.doesNotThrow(()=>normalize(legacy));
    const end=structuredClone(legacy.bytecodeEvidence.terminal);
    end.cutoff.reason='PREEMPTION_BOUND';end.cutoff.limit=0;
    legacy.bytecodeEvidence[endpoint]=end;
    assert.throws(()=>normalize(legacy),/BYTECODE/);
  }
  const atomic=JSON.parse(read(process.env.BYTECODE_DIR+'/bytecode-atomic-dpor.json'));
  assert.equal(normalize(atomic).trace.bytecodeEvidence.identity.profileVersion,'BYTECODE-SC-6');
  assert.equal(normalize(atomic).trace.bytecodeEvidence.identity.fallbackReason,'UNSUMMARIZED_ATOMIC_EFFECTS');
  const clinit=structuredClone(atomic);clinit.bytecodeIdentity.profileVersion='BYTECODE-SC-7';
  if(clinit.bytecodeStorage)clinit.bytecodeStorage.identity.profileVersion='BYTECODE-SC-7';
  for(const key of ['completedTraces','failingTraces','incompleteTraces'])
    for(const trace of clinit[key] || [])trace.bytecodeEvidence.identity.profileVersion='BYTECODE-SC-7';
  assert.equal(normalize(clinit).trace.bytecodeEvidence.identity.profileVersion,'BYTECODE-SC-7');
  const unknownAtomic=structuredClone(atomic);unknownAtomic.bytecodeIdentity.profileVersion='BYTECODE-SC-8';
  if(unknownAtomic.bytecodeStorage)unknownAtomic.bytecodeStorage.identity.profileVersion='BYTECODE-SC-8';
  for(const key of ['completedTraces','failingTraces','incompleteTraces'])
    for(const trace of unknownAtomic[key] || [])trace.bytecodeEvidence.identity.profileVersion='BYTECODE-SC-8';
  assert.throws(()=>normalize(unknownAtomic),/BYTECODE/);
  const dpor=JSON.parse(read(process.env.BYTECODE_DIR+'/bytecode-dpor-admitted.json'));
  assert.equal(normalize(dpor).trace.bytecodeEvidence.version,5);
  for(const mutate of [x=>x.benchmarks[0].effectiveStrategy='DFS',x=>x.benchmarks[0].fallbackReason='fake',x=>x.benchmarks[0].completedTraces[0].bytecodeEvidence.version=3]){
    const invalid=structuredClone(dpor);mutate(invalid);assert.throws(()=>normalize(invalid),/BYTECODE/);
  }
  const blank=structuredClone(dpor.benchmarks[0].completedTraces[0]);
  blank.bytecodeEvidence.identity.effectiveStrategy='DFS';blank.bytecodeEvidence.identity.fallbackReason=' ';
  assert.throws(()=>normalize(blank),/BYTECODE/);
  const cbs=JSON.parse(read(process.env.BYTECODE_DIR+'/bytecode-cbs-zero.json'));
  assert.equal(normalize(cbs).meta.strategy,'CONTEXT_BOUNDED');assert.equal(normalize(cbs).meta.preemptionsUsed,0);
  for(const mutate of [x=>x.preemptionsUsed=2,x=>x.bytecodeIdentity.maxPreemptions=-1,x=>x.bytecodeIdentity.maxPreemptions=0.5,
      x=>x.incompleteTraces[0].bytecodeEvidence.version=3,x=>x.bytecodeIdentity.effectiveStrategy='DFS']){
    const invalid=structuredClone(cbs);mutate(invalid);assert.throws(()=>normalize(invalid),/BYTECODE/);
  }
  const owner=JSON.parse(read(process.env.BYTECODE_DIR+'/bytecode-exception-owner.json'));
  assert.equal(owner.incompleteTraces[0].bytecodeEvidence.terminal.cutoff.budgetOwner,-1);
  const missingOwner=structuredClone(owner);delete missingOwner.incompleteTraces[0].bytecodeEvidence.terminal.cutoff.budgetOwner;
  assert.throws(()=>normalize(missingOwner));
  const badOwner=structuredClone(owner);badOwner.incompleteTraces[0].bytecodeEvidence.terminal.cutoff.budgetOwner=7;
  assert.throws(()=>normalize(badOwner));
  const approximate=JSON.parse(read(process.env.BYTECODE_DIR+'/bytecode-bitstate-empty.json'));
  const empty=normalize(approximate);assert.equal(empty.meta.verdict,'APPROXIMATE_PASS');assert.equal(empty.trace.threads.length,0);
  for(const mutate of [x=>{x.benchmarks[0].storeType='EXACT';x.benchmarks[0].verdict='PASS';},
      x=>x.benchmarks[0].verdict='PASS',x=>x.benchmarks[0].bytecodeStorage.occupiedBits=2,
      x=>delete x.benchmarks[0].bytecodeStorage]){
    const invalid=structuredClone(approximate);mutate(invalid);assert.throws(()=>normalize(invalid),/BYTECODE/);
  }
  for(const change of [x=>x.storeType='BITSTATE',x=>x.verdict='PASS',x=>x.failingTraces[0].sourceDigest='0'.repeat(64),
    x=>x.failingTraces[0].bytecodeEvidence.version=4,x=>x.failingTraces[0].bytecodeEvidence.identity.mode='REFERENCE',
    x=>x.failingTraces[0].bytecodeEvidence.snapshots[0].fields['bad']={type:'LONG',raw:9007199254740992}]){
    const altered=structuredClone(raw);change(altered);assert.throws(()=>normalize(altered));
  }
}

// Signal-wait deadlock evidence (owner=-2, depth=0) must be accepted alongside ordinary monitor waits,
// while mixed invalid pairs are rejected.
{
  const digest='a'.repeat(64);
  const method={owner:'Fixture',name:'waiter',descriptor:'()V'};
  const loc={method,bci:10,line:12};
  const makeDeadlock=(wait)=>({
    programKind:'BYTECODE',
    programHash:digest,
    threads:[],
    outcomes:[],
    outcome:'DEADLOCK',
    states:[{fields:{},locals:{}}],
    bytecodeEvidence:{
      version:3,
      identity:{
        artifactDigest:digest,
        profileVersion:'BYTECODE-SC-7',
        modelClass:'Fixture',
        mode:'BATCHED',
        requestedStrategy:'DFS',
        effectiveStrategy:'DFS',
        fallbackReason:null,
        maxPreemptions:null,
        limits:{
          actorInstructions:100,
          actorAllocations:100,
          actorHeapCells:100,
          maxCallDepth:16,
          maxArrayLength:16,
          maxStringLength:16,
          setupInstructions:100,
          setupAllocations:100,
          setupHeapCells:100,
          checkInstructions:100
        },
        actors:[{id:0,method}],
        checks:[]
      },
      transitions:[],
      snapshots:[{stateDigest:digest,fields:{},locals:{},heap:[]}],
      terminal:{kind:'DEADLOCK',actor:-1,waits:[wait]},
      replayObservation:null
    }
  });
  assert.doesNotThrow(()=>normalize(makeDeadlock({actor:0,owner:1,monitor:'obj#1',depth:1})));
  assert.doesNotThrow(()=>normalize(makeDeadlock({actor:0,owner:-2,monitor:'obj#1',depth:0})));
  for(const bad of [
    {actor:0,owner:-2,monitor:'obj#1',depth:1},
    {actor:0,owner:0,monitor:'obj#1',depth:0},
    {actor:0,owner:-1,monitor:'obj#1',depth:0},
    {actor:0,owner:-3,monitor:'obj#1',depth:0}
  ]) assert.throws(()=>normalize(makeDeadlock(bad)));

  // Schema version 6 STATIC_POR traces are accepted when admitted or fallen back cleanly to DFS.
  const staticPor=makeDeadlock({actor:0,owner:-2,monitor:'obj#1',depth:0});
  staticPor.bytecodeEvidence.version=6;
  staticPor.bytecodeEvidence.identity.requestedStrategy='STATIC_POR';
  staticPor.bytecodeEvidence.identity.effectiveStrategy='STATIC_POR';
  assert.doesNotThrow(()=>normalize(staticPor));
  const staticPorFallback=structuredClone(staticPor);
  staticPorFallback.bytecodeEvidence.identity.effectiveStrategy='DFS';
  staticPorFallback.bytecodeEvidence.identity.fallbackReason='DYNAMIC_THREADS';
  assert.doesNotThrow(()=>normalize(staticPorFallback));
  const staticPorBadVersion=structuredClone(staticPor);
  staticPorBadVersion.bytecodeEvidence.version=5;
  assert.throws(()=>normalize(staticPorBadVersion),/BYTECODE/);
}

console.log(fails === 0 ? '\nall checks passed' : `\n${fails} FAILED`);
process.exit(fails === 0 ? 0 : 1);
