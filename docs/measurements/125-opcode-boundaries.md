<!-- Group 5 paired evidence for opcode execution and observer work. -->
# Opcode boundaries and observer work

[Spec 125](../specs/archive/06-bytecode-hardening/125-opcode-boundaries.md) follows merged PR #188
at `4058ee37cff0d1ed90d160fd1b40c9a7b328933a`. The four target sources
are unchanged since the original `7a5316b` census. The baseline had exactly
the remaining 50 Group 5 identities, with no inherited detections among them.

## Paired scoped verification

```sh
python3 -B tools/mutation.py local --classes 'dev.samhb.interleave.bytecode.OpcodeExecutor*,dev.samhb.interleave.bytecode.BytecodeChecks*,dev.samhb.interleave.bytecode.BytecodeObservations*,dev.samhb.interleave.bytecode.BytecodePrimitives*'
```

| Report | Killed | Survived | Uncovered | Total |
| --- | ---: | ---: | ---: | ---: |
| Merged main | 713 | 45 | 5 | 763 |
| Thirteen added tests | 757 | 3 | 3 | 763 |

The pair matched on class, method, descriptor, mutator, ordered indexes
and blocks. All 713 previous kills held. The tests caught 42 survivors
and two uncovered mutants. The six equivalents retain their raw PIT
statuses. Together with [Spec 124](124-state-sharing.md), Group 5 accounts
for 94 kills and nine equivalents across 103 historical mutants. The
[inventory](mutation-hardening-inventory.csv) now records 615 kills and
82 equivalents across the first five groups. CI owns full affected
verification. These scoped results do not establish calibration time.

Local evidence in `interleave-125-evidence` includes base.xml,
candidate.xml, input hashes, preflight.log, repeat.log and handler.log.
Production and harness class hashes match. Only BytecodeEventTest,
BytecodeOpcodeBoundaryTest and its anonymous worker changed among
compiled tests. Before installation each test passed on unchanged
code. The isolated probes used the existing mutation agent and the
exact PIT classes saved in `interleave-124-evidence`. Each claimed kill
failed by assertion in a fresh JVM. The inventory identifies the
detecting test for each row.

## What distinguishes each case

| Contract | Isolated assertion failures |
| --- | ---: |
| Wide stores and discarded operands | 19 |
| Array boundaries, object construction and concatenation probes | 7 |
| Sibling probes and allocation cutoffs | 2 |
| Default fields and constructor delegation | 6 |
| Handler stack replacement and first-throw identity | 2 |
| Throwable and atomic reference changes | 5 |
| Interrupted and completed checks | 3 |
| Total | 44 |

The scheduling tests compare ordered opcode sequences. A long or double
store starting in slot one overwrites slot two. POP2 consumes either one
wide operand or two narrow ones. Only the consumed references matter.
A repeated atomic store of the same identity leaves the edge unchanged.
The constructor test observes the same receiver before and after the
outer return. The handler starts with a nonempty residual stack and
must replace it with a single throwable.

Each constant boolean check pushes a constant and returns, so two checks
cost four instructions. A dedicated worker reports interruption at its
second poll, after one push. The accounting mutation reports minus one
instead of one. Five additional fresh JVM pairs reproduced the control
and assertion failure. The wait limit guards the worker only. Elapsed
time never counts as a detection.

## Equivalence on supported inputs

- BytecodePrimitives.constant index 5. The only production call in
  BytecodeMethod requires a Number and only takes the immediate constant
  path for non-pool instructions. Their constant value is immutable and
  non-null. Removing the generated switch null check does not change
  numeric dispatch or cause an observable side effect. Revisit for nullable
  callers. The existing primitive type and rejection tests pass either way.
- OpcodeExecutor.acquire indexes 6 and 9 and step indexes 376 and 422.
  Index 6 removes the busy check and 9 changes its false return to true.
  Index 376 substitutes null for the blocked result on synchronized
  method entry and 422 does so for a monitored throwable call.
  Probe checks implicit, intrinsic and explicit monitor contention before
  any acquisition. A blocked choice returns immediately, including for a
  competing owner. An exhausted choice takes the cutoff path. On an enabled
  step the owned copy preserves owner and depth. Work and call planning
  do not change them, and another actor cannot run inside the step. Thus
  acquire never sees a busy non-null monitor. For a null explicit operand
  the object lookup traps in busy or, if omitted, immediately in acquire
  before any write. Neither path can return false. Disassembly confirms
  both mutated null returns replace only the unreachable blocked fallbacks
  after implicit and intrinsic acquisition. Existing tests checked explicit
  contention and null, synchronized entry and a locked Throwable body.
  Revisit if selection and acquisition can interleave, a caller bypasses
  the probe or the null trap changes.
- OpcodeExecutor.unwind index 34. Only handler offset zero distinguishes
  the two comparisons. The loader verifies every class before execution.
  Method entry has an empty operand stack. A reachable handler requires
  one exception object at its target, so it cannot share entry's stack
  height. ZeroHandler.java exercises both explicit stack map alternatives
  at offset zero with the ClassFile verifier. Both are rejected. The
  positive handler test distinguishes removal of stack clearing. Revisit
  if verification is bypassed or stack entry rules change.
