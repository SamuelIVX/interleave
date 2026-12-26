<!-- First-load witnesses, operational lineage and the full hierarchy package comparison. -->
# Platform metadata bootstrap evidence

[Spec 119](../specs/archive/06-bytecode-hardening/119-platform-bootstrap.md) starts from merged PR #182,
`95ff4f9c9c87bb4d96717ebe76968a92537981dd`. The
[previous experiment](118-resolution.md) found 21 failures on a fresh load that
disappeared after a correct load. Four other mutations lacked distinguishing
assertions for duplicate reads, missing resources, I/O failure and the first return.

## Loader behavior

Production still enters through BytecodePlatform.metadata(). BytecodeHierarchy,
BytecodeLoader and the Throwable ancestry walk use one shared reader. That reader
always obtains resources from Object's module. Only its private volatile field can
publish its completed map. Independent readers cannot inject metadata into the
production closure. The same queue, deduplication, try-with-resources, parser,
exception translation and final Map.copyOf remain in the load operation.

All work before publication uses caller-local state. Competing cold callers can
still do duplicate work, each publishing only a complete snapshot. An exception
before publication leaves that caller's traversal unpublished. A concurrent caller
may still finish successfully. The contract promises reuse after publication,
without requiring that racing first loads return the same object.

## Tests and controls

- **First load.** Read the real module. Require Object and StringBuilder, check
  every key against its declared name and verify closure over every superclass
  and interface. Clearing the result must fail.
- **Repeated reads.** Record opens while reading real resources. Reject a repeated
  path, including shared ancestors, then load again and compare complete results
  without any further reads.
- **Failure and retry.** The second request either returns no stream or throws
  IOException. Check the METADATA family, reason and actual failed name. Retry on
  the same reader and require that type and Object. The test does not depend on
  which class is requested second.

Using JDK 26, eight readers started together in each of two separate JVMs with
the original and candidate production classes respectively. All returned complete
42-type snapshots. The trusted-image comparison matched all 42 resource hashes,
type flags, construction and wrapper classifications and final method lists from
Spec 114. The earlier checks of 1,080 trusted method roles, six inheritable final
Object methods and the receiver set also passed. These checks supplement the
publication argument and do not measure throughput.

## Operation mapping

Keep original class, method, descriptor, mutator, ordered indexes and blocks in
the [inventory](mutation-hardening-inventory.csv). Its current status refers to
the mapped operation. For each of the 25 open rows, the next action names the new method, descriptor, index
and block. All successors retain the original owner and mutator. For the return
operators, the method name in PIT's generated description changes with the move.

| Original in BytecodePlatform | Successor | Operation |
| --- | --- | --- |
| metadata 7, 9 | load 8, 10 | Guard and cached return. Index 9 was already killed. |
| metadata 27, 28, 32, 38, 39 | load 28, 29, 33, 39, 40 | Queue and visited checks |
| metadata 45, 48 | lambda$new$0 4, 6 | Get Object's module and open its resource |
| metadata 53, 58 | load 54, 59 | Missing stream and diagnostic |
| metadata 63, 65, 66, 72 | load 64, 66, 67, 73 | Parser, bytes, parse and insert |
| metadata 77, 80, 84, 87 | load 78, 81, 85, 88 | Superclass and interface traversal |
| lambda$metadata$0 and lambda$metadata$1, each 5, 6 | lambda$load$0 and lambda$load$1, each 5, 6 | Resolve and enqueue ancestor names |
| metadata 128, 138, 143 | load 129, 139, 145 | I/O diagnostic, immutable copy and first return |

The two methods of resource access still run on a first load through the default
constructor. The new call to Resources.open is separate from the preserved module
operation. The abstract Resources interface has no executable method body. New
mutations in the delegate or resource adapter receive no historical kill credit.

## Exact mutation probes

The three controls pass. Generate one PIT 1.30.0 mutation at a time from candidate
class files, check its ordered coordinates and verify its bytecode with the JDK.
Each of the 28 entries in `probes.json` fails a test assertion. They include the
25 previously open operations, the already killed cached return at load 10 and
two new mutations at load 49 and lambda$new$0 7. Separately, `delegates.json`
records two new mutations in the static metadata() delegate. Both fail the
existing public array-resolution control, which passes without mutation.
The generated classes used for the probes match the Gradle-compiled inputs.

## Complete package comparison

Both runs cover BytecodeHierarchy, BytecodePlatform, BytecodeMethod* and
BytecodeProgram$FieldId in dev.samhb.interleave.bytecode. No test eligibility,
operator, harness, timeout, threshold or concurrency policy changed.

| Local scope | Identities | Killed | Survived | Uncovered |
| --- | ---: | ---: | ---: | ---: |
| Baseline | 561 | 519 | 38 | 4 |
| Candidate | 565 | 548 | 15 | 2 |

All 535 operations outside the original 26 bootstrap operations retained their
identities, descriptions and statuses. For the six other methods in the changed
class, disassembly matched after normalizing constant pool references and spacing.
All 26 mapped operations and all four new ones were killed. That preserves all
519 inherited kills through the mapping. Of the 29 additional kills, **25 close
historical cases** (23 surviving, two uncovered) and four belong to new operations.
No timeout, error, missing identity or moved method earns kill credit.

BytecodePlatform now has 101 kills out of 101 mutations. The second group's 107
original cases have **90 killed, 17 equivalent, zero unresolved**. The 17 raw
nonkills retain the earlier proofs. Across the first two groups the 339 rows
now contain 290 kills and 49 equivalents. All 314 previously resolved rows
remain unchanged. Seven groups, CLI follow-up and remote calibration remain.
This local comparison does not establish a full-reference speedup.

Sibling `interleave-119-evidence` holds both XML reports, frozen input maps,
`lineage.json`, the exact probes and logs, disassemblies and trusted-image checks.
Only BytecodePlatform changed among existing production classes. The resource
interface and one test class are new. All inherited tests and harness bytes match.
