<!-- Public access-verifier regressions and single-mutation arguments for group three. -->
# Access verification evidence

[Spec 121](../specs/archive/06-bytecode-hardening/121-access-verifier.md) continues the
[monitor comparison](120-verifier.md) from merged PR #184 at
`c70dadef79c8ca8694247d916dcfdf24a99a2d3a`. The open set consisted of 60
survivors and one uncovered mutation in BytecodeAccessVerifier.

## What the tests distinguish

BytecodeAccessVerificationTest compiles a model and its superclass in different
packages. A protected field access reveals which receiver the loader retained
under an expression. Tests check admission without executing the actor, so a
null receiver can pass verification even when execution would fault.

| Contract | Witness |
| --- | --- |
| Protected calls | Narrow a public method after compilation. A branch reaches an invocation on a base instance. Require LINKAGE at offset 14 with the protected-receiver reason. |
| Constructors and frames | Use a new subclass, a jump between allocation and initialization, and a conditional superclass argument while this is still uninitialized. |
| Stack effects | Preserve a receiver below a field increment, concatenation, instance and void calls, arrays, casts, comparisons and numeric conversions. Check the widths of wide values. |
| Reference types | Follow nested array components, null array loads, a direct null reference and a downcast from the base class. |
| Exception messages | Accept explicit and null exception receivers. Require UNSUPPORTED at offset 9 when an arithmetic fault's message could expose an implicit VM payload. |

The isolated controls passed for all 22 methods. Regenerating the fixtures
and inspecting javap output confirmed the two invocation offsets, the narrowed
method flags and selected branch and conversion opcodes. The pinned PIT engine
bound all 61 original operations by class, method, descriptor, operator, ordered
indexes and ordered blocks. Each probe put one verified replacement first on
a fresh JVM's classpath. Twenty methods produced distinguishing assertion
failures. The other two exercise Object calls and explicit or null messages.

## Paired run

```sh
python3 -B tools/mutation.py local --classes 'dev.samhb.interleave.bytecode.BytecodeVerifier,dev.samhb.interleave.bytecode.BytecodeAccessVerifier'
```

The clean baseline matches all 630 identities and statuses in the preceding
candidate. Both runs used the same scope, operators and covering-test policy.
Compiled production, mutation harness and inherited test class hashes match.
The only additional compiled class is BytecodeAccessVerificationTest.

| Class | Baseline killed / survived / uncovered | Candidate killed / survived / uncovered |
| --- | ---: | ---: |
| BytecodeVerifier | 320 / 12 / 2 | 320 / 12 / 2 |
| BytecodeAccessVerifier | 235 / 60 / 1 | 288 / 8 / 0 |
| Combined | 555 / 72 / 3 | 608 / 20 / 2 |

All 555 earlier kills held. The new class killed 52 survivors and one
previously uncovered case. Those 53 identities exactly match the isolated
assertion failures. The eight other access mutations remain raw survivors.

The [inventory](mutation-hardening-inventory.csv) updates only the 61 open
rows. Group three's original 170 now comprise 22 earlier kills, 73 gains
from Spec 120, 53 here and 22 equivalent cases (14 in Spec 120 and eight
below). Across the first three groups the 509 rows total 438 kills and
71 equivalents. There are no unresolved rows in these groups. This comparison
does not measure full-scope acceptance or CI timing.

Local artifacts in `interleave-121-evidence` include base.xml, candidate.xml,
both compiled input manifests, results.json, controls.log and the two
special-call probe logs.

## Eight single-mutation arguments

Each index refers to BytecodeAccessVerifier in the inventory. These arguments
depend on BytecodeLoader validating references and the JDK verifying all
application classes before this pass. Malformed inputs rejected earlier do
not reach the changed operation.

### Package and message checks

**packageName 9.** Changing the last-slash comparison from less than zero to
less than or equal to zero affects only zero. At zero, substring(0,0) and
the empty literal have identical contents. The caller compares by value.

**knownMessage 5 and 9.** Each removal of a String predicate sends one more
kind of receiver through the fault loop. The null marker is `<null>`. A fresh
allocation carries a leading `!`. Neither marker is a modeled fault or a
supertype of one. The direction matters here. BytecodeHierarchy.assignable
walks the trusted fault's ancestors and checks membership of the marker.
It never resolves the marker as a class. The immutable platform closure
contains the required declarations. Computing ancestors can populate only
the private cache of the hierarchy passed to this validation. Both paths
return true. Ordinary unmarked types still take the original loop.

### Replacing a stack-map frame

**validate 124.** Without clearing locals, the expanded frame still writes
every usable local at its starting slot, advancing two slots for long and
double. A stale value can remain in a second slot or outside the new locals.
JVM verification forbids loading a second slot, TOP or an absent local before
a defining store. A store replaces the stale mapping. IINC requires an already
initialized int. No decision depends on the map's size or iteration order.
The map is local to one method and keys are bounded by local slot indexes.

**validate 126.** Without the stack clear, the complete new frame is appended
above the old list. Verified operations read relative to the top, including
receiver lookup below the parameters. Every legal pop, swap or duplication
takes its full width from the current frame. By induction the active suffix
matches the original stack until another frame replaces it. No check tests
the absolute depth or observes the unreachable prefix.

This change can retain more temporary references. Every explicit frame
operand needs at least one encoded byte. Compact frames add at most one
operand each, also encoded. Their total is bounded by the 1,048,576-byte
class limit. Instructions are visited once in bytecode order and can grow
the logical stack by at most two entries each, with fewer than 65,536 code
bytes per method. The list cannot overflow an int and is discarded after
the method. No retained entry is published or charged to modeled state.
The claim concerns admission and diagnostics, not identical host memory use.

### Calls and constants

**validate 388.** Removing the Object name equality check also runs receiver
analysis for nonstatic calls owned by java/lang/Object. The loader's special
constructor case names the public no-argument Object constructor, present
in the trusted metadata. Other symbolic references already passed resolution
and target admission. The supported Object methods equals and hashCode are
public. The loader rejects a target that would execute an unsupported
platform operation. An invokespecial with a protected Object symbol can
instead select a superclass override in application code. For such a
non-constructor call the JDK verifier already requires a receiver assignable
to the current class or null. The added protected check therefore passes.
The lookup sees the same frozen declarations, no Object method is getMessage
and neither dispatch nor the argument or result stack changes.

An isolated control called Object.clone with invokespecial from Fixture
extending Parent, where Parent overrides clone. Both the unchanged verifier
and the exact index 388 replacement admitted this and null receivers. Both
rejected a new Parent receiver during operand verification at offset 7
with MALFORMED. The probe is separate from the eligible regression suite.

**validate 569 and 585.** Removing the String or Float constant test gives
the affected literal the default int token. All three tokens have width one.
The access pass distinguishes numerical values only by width. A verified
float cannot serve as a reference. A String literal cannot be an array or
Throwable, and final java/lang/String cannot be a subtype of an application
caller. No admitted cross-package protected receiver can rely on that literal
being a String. Ordinary public calls do not test the receiver type here.
A cast, declared result, field read or new frame supplies its own type.
Loads, stores and stack copies preserve width. The tokens never replace
runtime values or affect the interpreter.
