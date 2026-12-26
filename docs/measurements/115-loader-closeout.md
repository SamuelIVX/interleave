<!-- Final original-cohort witnesses and JDK-bound comparator reachability proof. -->
# Original loader cohort closeout

## Scope

Continue the approved loader/input work after [Spec114](../specs/archive/06-bytecode-hardening/114-admission-invariants.md).
Baseline is merged PR178, main `d279ec373a9b87d10b8ca617040f1b46601c1f30`.
Use isolated `interleave-mutation-loader-closeout` beneath `~/Developer/repos/worktrees`.
The canonical checkout remains dirty and untouched. `CONTEXT.md` retains vocabulary
ownership. Add two public-loader tests and two explicit equivalence dispositions;
change no production code, existing test, operator, harness, threshold or timeout.

## Assertion-backed contracts

`BytecodeLoaderCloseoutTest.constructorsDoNotOverrideInheritedFinalMethods` starts
with an accepted Fixture→Child→Base constructor chain. Forge Base's constructor with
FINAL and an integer return from its void body. The loader must reject the malformed
body with MALFORMED, the Base constructor identity and no invented instruction location.
Constructors do not override ancestor constructors: a final-member LINKAGE error in
Child must not preempt that verifier diagnostic. The test does not require acceptance
of invalid final constructor flags in isolation. It distinguishes `validateHierarchy`,
NonVoidMethodCallMutator indexes[225], blocks[67], which removes the special-name skip.

`aggregateReadStopsBeforeLaterIoFailures` uses actual compiler outputs, regular files,
metadata attributes and secure local directory handles. An external NIO boundary
injects IOException on reads of H7 after a specified successful byte count. All parsing,
admission, budgets and diagnostics remain real. Path/channel interface delegation uses
standard-library proxies; reflection invokes only NIO methods, never target classes.
No production state or private loader method is asserted.

Seven files are exactly1,048,576 bytes each; H6 is1,046,528 bytes. The aggregate before
H7 is8,386,560, leaving2,048 bytes beneath8,388,608. Independent external arithmetic and
actual file-size summation validate the literals. H7 at2,048 bytes is accepted even
with a fault after2,049 bytes. At2,050 bytes, the first2,049 bytes already establish
LIMIT; a later fault must not replace that diagnostic. A separate fault after2,047
bytes remains IO, preserving genuine in-budget failures. Assert categories, messages
and absent metadata-only locations through the public facade.

The read mutation changes `MAX_TOTAL_BYTES-total` to addition in the read allowance:
`read(String)ClassModel`, MathMutator indexes[113], blocks[31]. With total already near
the cap, the mutant requests more than2,049 H7 bytes and encounters the injected fault;
the original stops at the decisive extra byte. Ordinary oversized regular files alone
could not distinguish this: both paths ultimately reject with LIMIT. This witness
preserves external I/O failures as part of the supported domain instead of assuming
them away to claim equivalence.

## Descriptor getter equivalence

Two original identities remain raw NO_COVERAGE:

| Method | Operator | Indexes | Blocks | Alteration if invoked |
|---|---|---|---|---|
| `lambda$load$5(Check)String` | NonVoidMethodCallMutator | [4] | [0] | Check.method returns null before descriptor dereference |
| `lambda$load$5(Check)String` | NonVoidMethodCallMutator | [5] | [1] | Id.descriptor returns null before natural key comparison |

The full descriptor is `(Ldev/samhb/interleave/bytecode/BytecodeProgram$Check;)Ljava/lang/String;`
in `BytecodeLoader`. Both would be distinguishable if their lambda ran. The existing
[constant descriptor-return proof](113-artifact-identity.md#check-descriptor-comparator-equivalence)
does not prove that removing either getter is safe. The following stronger reachability
argument is required. It is bound to the unchanged loader and the intact installed
OpenJDK26.0.2.1 sort/comparator implementation, covering both ordinary and legacy sort
settings. Revisit on runtime, sort, check-admission, identity or comparator changes.
This is semantic equivalence within the immutable-input supported profile, not a
claim about elapsed time, external resource exhaustion or arbitrary JVM implementations.

### Distinct input identities and names

Only the fixture scan adds Checks, constructing a fresh immutable Check for each
annotated declared method. No external caller receives or mutates this local ArrayList
before sorting, and no other path appends to it. Every check passes `entry(method,"()Z")`.
`read.declarations.putIfAbsent` rejects duplicate full method identities before the scan.
Since all check owners and descriptors equal the model and`()Z`, different Checks have
different names. Every input object reference is unique. For distinct admitted names,
String's natural comparison is nonzero; equality of distinct constant-pool entries
cannot bypass the declaration map, which uses the decoded name values themselves.
Malformed declarations/roles/descriptors reject before sorting and remain unchanged.

### Exhaustive sort dispatch

The actual collection is a new ArrayList, with a nonnull Comparator chain. The pinned
ArrayList.sort delegates through sortRange to the range overload of Arrays.sort. That
range is exactly the occupied prefix; unused backing-array capacity is not compared. The
overload selects either TimSort.sort or the retained legacyMergeSort according to
`java.util.Arrays.useLegacyMergeSort`; this property is not assumed false. It does not
call parallelSort, a custom collection implementation or a comparator-validation helper.
Creating the Comparator chain checks nonnull function/comparator objects but does not
evaluate their key extractors. Both implementation branches compare distinct input
origins, as follows.

### TimSort distinct-origin invariant

Before/after each completed sort phase, the live range is a permutation of its unique
input references. During a merge, distinguish live unconsumed origins from stale
copies left in buffers. Only the live ranges below participate in comparison.

| Function | Every comparator call uses | Why the origins differ |
|---|---|---|
| `sort` | none directly | size0/1 returns; other calls are enumerated below |
| `countRunAndMakeAscending` | adjacent distinct positions | the untouched input tail has unique origins; reversal is a permutation |
| `binarySort` | pivot at start versus index strictly below start | pivot is outside the sorted prefix; comparisons finish before shifting and reinserting it |
| `mergeAt` | first right origin versus left run; last left origin versus right run | adjacent pending runs have disjoint origins; gallop trimming retains subsets |
| `mergeLo` | unconsumed right array versus unconsumed left temporary buffer | copied left and live right are disjoint; emitted origins leave their source ranges |
| `mergeHi` | unconsumed right temporary buffer versus unconsumed left array | symmetric disjoint source ranges, consumed from their ends |
| `gallopLeft` / `gallopRight` | supplied key versus a position inside the supplied range | all six call sites are in mergeAt/mergeLo/mergeHi and supply a key from the opposite live run |

In binarySort, every midpoint is below right<=start, and temporary duplicates made
while shifting are never compared: the pivot is reinserted before the next iteration.
In mergeLo, `cursor2-dest==len1`, so the destination stays behind the unconsumed right
input while left origins remain. In mergeHi, `dest-cursor1==len2`, so it stays beyond
the unconsumed left input while right origins remain.
Copies overlapping dead slots do not reintroduce consumed origins into comparator
inputs. Degenerate tails finish by copying, without comparisons. Gallop searches
stay inside their supplied live ranges. This enumerates every c.compare expression
in the pinned TimSort, including galloping and the small-array insertion path.

### Legacy merge-sort distinct-origin invariant

legacyMergeSort copies the input range, then alternates source/destination roles while
recursively sorting disjoint halves. Each completed half remains a permutation of
its own unique origins. Its comparator calls are exhausted by three forms:

- Small insertion sorts compare adjacent positions and immediately swap them; those
  positions contain different origins before every comparison.
- The ordered-halves shortcut compares the left half's last origin with the right
  half's first origin, which belong to disjoint halves.
- The merge compares advancing cursors from the two disjoint source halves. It writes
  to the destination array, not those source ranges, and consumes each origin once.

No comparator call uses the same input origin, even though both arrays contain copies
of the references. Empty/singleton ranges have no comparison. Array copies, swaps,
recursion and offset translation preserve the regional origin partition.

### Coupling and the unreachable lambda

Induct on comparator calls. Before a first hypothetical difference, original and mutant
have identical arrays, live origins and control state. The selected sort branch always
supplies different Checks by the invariants above. Owner comparison returns zero, but
the secondary name comparison returns nonzero. Comparator.thenComparing returns that
result immediately and never invokes the tertiary descriptor extractor. Thus there
can be no first difference. This coupling avoids assuming the mutated comparator is
already total in order to prove it total on the reached calls.

Consequently neither mutated lambda body executes for any list size/order admitted by
the loader, with either sort setting. No removed getter's null value, dereference,
side effect or diagnostic can occur. Every actual comparison, final Check record,
ordering, published identity, first failing-check evidence, digest and setup behavior
remains unchanged. Earlier failures are unchanged. Raw NO_COVERAGE is retained; these
two identities earn no kill credit or exclusion. Passing controls are corroboration,
not the basis of this full-domain argument. `equivalence-proof.json` binds full IDs,
production/source maps and exact JDK source/class hashes, including the legacy selector.

## Verification and inventory

Fresh merged-main baseline completed with the same **1,052 identities** as the Spec114
candidate: **1,018 killed, 30 surviving and four uncovered**, no timeout/error statuses.
All complete production/test/harness maps exactly match that preceding candidate.
The new test source and its compiled classes were absent from the baseline.

Both correct-loader controls pass. The exact pinned-PIT constructor-skip and read-budget
mutations each cause an AssertionFailedError, with the expected diagnostic differences
LINKAGE instead of MALFORMED and IO instead of LIMIT. The earlier source-launch reference-
discovery error remains separate and receives no kill credit. Both descriptor-getter
proof identities were independently reproduced and verified against exact PIT coordinates.

Limited sort controls passed 654 distinct-origin lists per setting: 2,222,368 TimSort and
3,399,318 legacy comparisons, with no self comparison or tertiary extractor invocation.
These counts are corroboration, not exhaustive empirical proof. The written origin
invariants above cover all admitted list sizes/orders and every comparator call site.
`budget-derivation.json` independently cross-checks arithmetic and actual nine-file sizes.

Integrated `build javadoc` passed: **2,436 JUnit tests**, zero failures/errors/skips,
all **104 Python checks** and strict Javadoc. Production (345 classes), harness (25 classes)
and all 379 inherited test classes remain byte-identical. Only the new outer test class,
ReadDirectory, ReadFaultFileSystem and its provider class are added. Current source and
all complete compiled maps still match frozen `candidate-inputs.json` after PIT.
Loader SHA-256 remains
`26dd00fc48aa06241539f8308a3050c1844893c10a28dfb0076cad965c7328d4`.

The completed candidate retains the same **1,052 IDs: 1,020 killed, 28 surviving and
four uncovered**, with no timeout/error statuses. All 1,018 inherited kills remain
killed. Exactly two SURVIVED→KILLED transitions occur; no other status changes or
identity drift occur. All 30 earlier proof dispositions retain their raw observations.

The original **209-row** inventory is now **177 killed, 32 proven equivalent and
zero unresolved**. All 175 earlier kill rows and all 30 earlier proof owners/evidence
remain unchanged. The two new getter proofs retain NO_COVERAGE and receive neither
kill credit nor an exclusion. All 32 raw nonkills in this scoped population have
explicit proofs; this does not assert zero raw PIT survivors.

Sibling `interleave-115-evidence` retains both complete reports, frozen maps,
`input-and-report-comparison.json`, `inventory-comparison.json`,
`identity-status-changes.json`, `equivalence-proof.json`, exact mutant binding/probe
logs, budget derivation, trusted JDK source/class hashes and both sort-control logs.
Baseline and candidate PIT builds completed in 7m 46s and 6m 46s; these local
elapsed times are not controlled speed evidence.

An independent fresh reader challenged the entire both-sort-path reachability proof
against loader and JDK source, including all six gallop sites and partial buffer copies,
and found no substantive gap. A separate reader verified the public contracts, real
secure I/O ownership, exception propagation and independent budget literals, finding
no concrete defect. A third independent reader checked both complete reports, all209
inventory anchors/statuses, unchanged175 earlier kill rows and30 earlier proof rows,
current frozen inputs,2436JUnit/104Python totals, all six JDK source hashes and seven
class hashes, and the exact argument hash. The hash selector now explicitly excludes
both section headings; the argument and stored digest were already identical.

CodeRabbit0.9.9 completed the four-file uncommitted review with zero findings.
`coderabbit-review.ndjson` retains `review_completed` and the exact reviewed paths.

Preserve all 30 earlier equivalent dispositions and their owners, and every inherited
kill. The original 209-row two-class cohort is distinct from the plan's historical
232-case loader/input allocation and from all nine hardening groups. Closing this
cohort alone does not establish completion of the broader package, CLI follow-up
census or runtime calibration. All operators and eligible covering tests remain.
Fresh paired CI and final full-reference/four-shard trials remain separate; the
150-minute goal and 180-minute cap are unchanged. No local speedup claim is made.
