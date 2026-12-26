<!-- Scoped mutation evidence and equivalence arguments for BytecodeVerifier. -->
# Monitor and control-flow evidence

[Spec 120](../specs/archive/06-bytecode-hardening/120-verifier.md) starts from PR #183 at
`383de29ddc169b05e37d370f193def058791988b`. Both verifier sources match the
historical census at `7a5316bb900af804862df3d9349ba343c8e17547`. Its 170 open
cases comprise 82 survivors and 25 uncovered in BytecodeVerifier, plus 62
survivors and one uncovered in BytecodeAccessVerifier.

## Public witnesses

BytecodeMonitorVerificationTest loads compiled annotated models. Nineteen
tests replace the actor's Code attribute while preserving the method and
annotations. A Java check writes a static field in the twentieth. Rejections
pin the family, method descriptor and bytecode offset. Actor cases also
check the reason to distinguish different rules at the same instruction.

| Contract | Distinguishing inputs |
| --- | --- |
| Lock lifetime | Balanced nonthrowing body, unmatched exit, return while locked, missing saved reference and division without cleanup |
| Local slots | Reference replacement, overlapping long and double writes, independent integer increment with a lock saved at zero |
| Control flow | Unequal lock histories at a join, jumps past duplication or reload, invalid exit on either switch arm and fallthrough past the code array |
| Exception table | Empty interval, exclusive end at code length, wide jump past cleanup and ordinary branch into cleanup |
| Handler state | Nonthrowing protected entry, later throw with a different lock history and typed Throwable cleanup |
| Diagnostics | Unsupported class literal and impure check |

The 20 unchanged controls passed outside test discovery. Inspection with javap
covered 23 transformed or compiled fixtures, including both switch layouts
(exit at 22), the empty interval [1, 1), the wide jump and the static write at
1. Fresh JVM probes bound all 107 verifier identities using the pinned PIT
engine and placed one verified mutated class first on the classpath. The
draft triggered assertion failures for 70 historical survivors and 23
uncovered cases. A probe alone earns no new kill credit.

## Paired run

```sh
python3 -B tools/mutation.py local --classes 'dev.samhb.interleave.bytecode.BytecodeVerifier,dev.samhb.interleave.bytecode.BytecodeAccessVerifier'
```

The baseline covers 630 mutations. Of the 170 historical cases, 20 verifier
survivors already failed BytecodeResolutionTest and two access-verifier
survivors already failed BytecodeLinkageSelectionTest. All 460 other identities
were killed. This leaves 87 verifier and 61 access-verifier cases open before
this change. The 20 earlier verifier kills overlap the 93 isolated detections.

| Class | Baseline killed / survived / uncovered | Candidate killed / survived / uncovered |
| --- | ---: | ---: |
| BytecodeVerifier | 247 / 62 / 25 | 320 / 12 / 2 |
| BytecodeAccessVerifier | 235 / 60 / 1 | 235 / 60 / 1 |
| Combined | 482 / 122 / 26 | 555 / 72 / 3 |

All 630 identities matched by class, method, descriptor, operator, ordered
indexes and ordered blocks. All 482 inherited kills held. The 73 changes were
50 survivors and 23 uncovered mutations killed by the new test class. Each
also failed an isolated assertion. The access verifier had no status changes.

The [inventory](mutation-hardening-inventory.csv) preserves the preceding 339
rows and adds 95 kills including the 22 earlier ones, 14 equivalents and 61
open access cases. Equivalence leaves the raw 12 survivors and two uncovered
verifier cases in PIT. Revisit the arguments if the instruction profile,
verification order or control-flow rules change.

Local artifacts under `interleave-120-evidence` include base.xml, candidate.xml,
verifier.json, controls.log and both compiled input manifests. SHA-256 comparison
preserved 346 production, 25 harness and 389 inherited test class files. Only
the test class and its compiler-generated switch helper were added. These are
scoped results. Full-reference timing and remote acceptance remain separate.

## Why the remaining verifier mutations have the same behavior

Indexes below identify operations within each method. The inventory distinguishes
operators and records ordered blocks. These arguments apply to one mutation at
a time under the current loader and class-file profile.

**Instruction kinds (2).** BytecodeMethod records only non-null Instruction
instances. The compiler's switch null check in validate 34 returns the same
object and its result is discarded. Removing it cannot suppress an actual null
failure. The only callers of category 27 are local loads, stores and non-void
returns. The parsed opcodes carry INT (including narrow integer transport),
LONG, FLOAT, DOUBLE or REFERENCE. RETURN handles VOID separately. A malformed
encoding cannot supply another kind to these callers.

**Fast path (5).** In monitors 6 and 13, replacing isEmpty or noneMatch with
false can only force the full walk. In lambda$monitors$0, 22 always matches.
The inverted comparisons at 7 and 12 match everything except entry or everything
except exit, respectively. A body consisting solely of either operation cannot
reach this point. Its final instruction would fall off the code array, which
validate rejects even in dead code. With handlers the predicate is bypassed.

The extra walk therefore runs only on handler-free, monitor-free code. Every
state has an empty lock list. There are no protected starts, cleanup targets,
overwrites of saved locks or mismatched joins. A missing handler is allowed
with no locks. Every successor already passed validate. Each position is queued
at most once. The earlier hierarchy validation has resolved the superclass and
interface closure, so Throwable checks only read declarations or populate the
cache private to this monitor walk. Temporary collections and cache hits do not
change admission, diagnostics or modeled execution.

**Continuation and wiring (3).** BytecodeMethod rejects empty code and starts
decoding at zero. validate checks every normal successor and handlerRanges
checks every handler target against that same immutable instruction map.
These and zero are the only inputs to merge. Its missing-position diagnostic
at 13 and 14 is unreachable. For sequentialEntry 6 the default empty set is
never read. Each checked pair is adjacent DUP/store, store/entry or load/exit.
The producer falls through, so the predecessor map already contains the key,
even with additional incoming branches. Omitting the unused empty set has no
observable effect.

**Handler boundaries (2).** In monitors 347 and 636 changing a nonnegative
test to strictly positive affects only handler position zero. The no-handler
sentinel is -1. The loader verifies operand stacks before monitor analysis.
The initial frame at zero requires an empty stack while a handler needs one
exception reference. They cannot share a verified entry. Invalid targets and
frame mismatches fail before either comparison.

**Increment (2).** In monitors 407 and 408, replacing boxed slot creation with
null or membership with false cannot hide an active-slot increment. A saved
slot holds a reference after the required reference store.
sequentialEntry rules out other normal predecessors. Neither the store nor
the entry can be a handler target because each has a normal predecessor,
which monitors rejects for handlers. A direct write or
an overlapping wide write fails before analysis continues. At a join, JVM
verification can lose the usable reference type but cannot turn it into an int
without a write. This applies to protected locals on handler entry too. IINC
requires an int. The lock list is an ArrayList of non-null boxed slot numbers.
Its null lookup returns false and has no side effects. Incrementing a different
slot remains legal.
