<!-- External golden vectors, paired mutation census and explicit equivalent-mutant accounting. -->
# Artifact identity and metadata closure

## Scope and independent expectations

Baseline main is `af32131fb1bcb26b9d0398a04f3038c35ac95f6f` (merged PR176).
Work is isolated in `interleave-mutation-artifact-identity` beneath `~/Developer/repos/worktrees`;
the dirty canonical checkout is untouched. Eight public-boundary tests cover frozen
artifact vectors, metadata byte changes, aliases/creation order/unreachable files, separate
nest-host closure, header/preflight boundaries, numeric initializer diagnostics and public
check ordering. Existing tests remain unchanged.

The Base64 vectors are fixed `javac --release 17 -g:none` bytes, not runtime compiler outputs.
The plain source is `@Model public class Fixture { Dependency data; public Fixture() {}
@Actor(id=0) public void actor() {} } class Dependency { int number; }` with the standard
bytecode-annotation import. The atomic source replaces the field with `AtomicInteger cell`
and the actor body with `cell.get()`, retaining empty setup. Original source, exact class
hashes/lengths, both encoded manifest files and derivation data remain in sibling
`interleave-113-evidence` (`golden-source`, `atomic-source`, `golden-vectors.json`).

Two independent Python encodings (struct packing versus integer byte conversion with an
explicit fixed profile-length prefix) produce identical manifest bytes. OpenSSL independently
confirms both SHA-256 values. `derive-vectors.py` reproduces both routes and saves
`golden-derivation-check.json`. Java asserts literal hashes and contains no manifest serializer.

| Profile | Admitted class bytes | Expected SHA-256 |
|---|---|---|
| BYTECODE-SC-5 | Dependency:146 bytes, Fixture:336 bytes | `659ec84d56f7ce3cc2cdf399ca99af175ed8c1d6742be7724e1f41a951f2b8be` |
| BYTECODE-SC-6 | Fixture:454 bytes | `8a39a986972d4728c02d84998ed8e7605b665bbac55af659ca7bbf6810311181` |

Prospective sources and compiled-class overlays remain outside eligible baseline inputs.
`IdentityMutation.java`, `IdentityProbe.java` and red/green logs are regression controls,
not PIT acceptance. Passing controls for the following proofs are deliberately reported
separately from assertion-failing mutations and do not establish equivalence themselves.

## Unbuffered digest flush equivalence

Identity: `BytecodeLoader.digest()Ljava/lang/String;`, `VoidMethodCallMutator`, indexes[80],
blocks[23]. The mutation removes only `DataOutputStream.flush`; baseline status is SURVIVED.

For every input reaching `digest`, the method itself constructs the fixed chain
`DataOutputStream -> DigestOutputStream -> OutputStream.nullOutputStream()`. There is no
injected stream, buffering wrapper, close, exposure or concurrent owner. Every primitive,
UTF and byte-array write completes through that chain before returning. DigestOutputStream
updates the MessageDigest during each write. DataOutputStream has no pending output buffer.

The installed JDK26.0.2.1 source shows DataOutputStream.flush delegates to out.flush;
DigestOutputStream does not override flush; FilterOutputStream.flush delegates to its
underlying stream; the null stream inherits OutputStream's empty flush. Thus this call
does not write bytes, update hashes, allocate retained state, close resources or throw.
Removing it leaves the following digest() call and its result unchanged for every manifest.
Failures before flush are unchanged; no new failure can originate from this empty chain.
The conclusion does not depend on fixture counts, profile choice or an inferred speed effect.

`equivalence-proof.json` binds the production class SHA-256 and hashes the exact bundled
JDK source files. `jdk-flush-source-excerpts.md` records the relevant methods. Revisit the
proof if the stream chain, buffering, flush overrides or supported JDK implementation changes.

## Check owner comparator equivalence

Identity: `BytecodeLoader.lambda$load$3(Check)String`, `EmptyObjectReturnValsMutator`,
indexes[6], blocks[2]. The mutation replaces the primary owner key with the constant
empty string; baseline status is SURVIVED.

The initial scan creates every Check from a method of the single selected fixture. No
other path adds Checks; inherited annotated entries reject before sorting. For any one
loader sort, all original keys therefore equal the same internal model name. All primary
comparisons are zero, just as when every mutated key is empty. This includes distinct
entries and self-comparisons, regardless of model name or sort algorithm. Pure immutable
getters retain their evaluations; only the returned key changes. The unchanged Check
records still publish their actual owners, names and descriptors. Secondary/tertiary
comparisons and all subsequent behavior stay the same. Revisit if Checks can originate
from more than one declaring owner in a single program or the comparator changes.

## Check descriptor comparator equivalence

Identity: `BytecodeLoader.lambda$load$5(Check)String`, `EmptyObjectReturnValsMutator`,
indexes[6], blocks[2]. The mutation replaces the tertiary comparator key with the constant
empty string; baseline status is NO_COVERAGE.

Every Check reaching the sort was created from a fixture method after `entry(method,"()Z")`
validated its descriptor. Invalid shapes and duplicate declarations reject before sorting.
The method/descriptor components are nonnull, immutable values. No caller can inject a
different Check through the public loader. All original tertiary keys therefore equal
`()Z`, so every tertiary comparison is zero. All mutated keys equal the empty string, so
every mutated tertiary comparison is also zero. Owner/name comparisons are unchanged.

This covers comparisons of distinct entries, equal names and self-comparisons; it makes
no assumption about sorting algorithm reachability. Getter evaluation is pure and valid;
the mutation changes only the returned key. It changes neither the Check records nor
their published descriptors, identity, order, first failure or diagnostics. Earlier
rejections are unaffected. Revisit if admitted check descriptors or the comparator change.

## Verification and inventory

Fresh baseline completed with the same 1,052 identities as the PR176/Spec112 candidate:
993 killed, 55 surviving and four uncovered, zero timeout/error statuses. Complete baseline
production/test/harness maps match that preceding candidate. The new test source was absent
from the baseline; eligible compiled inputs remained unchanged throughout.

Twelve verified compiled semantic mutations fail assertions. Correct-loader controls
pass all eight methods. Three passing mutation controls remain limited corroboration,
not the basis for the full-domain proofs above. Integrated `build javadoc` passed:
2,425 JUnit tests with zero failures/errors/skips, all 104 Python checks and strict Javadoc.
An earlier build ran before test integration; its baseline-only `setup-only-check.log`
provides no candidate validation. The integrated result above uses `integrated-check.log`.
Production, harness and every inherited test class match baseline; only the new
`BytecodeArtifactIdentityTest.class` is added. Final source and all complete compiled maps
still match frozen `candidate-inputs.json`.

The candidate retains the same **1,052 IDs: 1,003 killed, 45 surviving and
4 uncovered**, with zero timeout/error statuses. All 993 baseline kills remain killed.
It adds 10 kills (10 formerly surviving and 0 formerly uncovered). There are
0 other observed status changes; no identity moved or disappeared.

The original 209-row inventory now has **160 killed, four proven equivalent and
45 unresolved**: 10 new kills beyond the preceding 150, plus the three proofs above.
The earlier identifier survivor remains SURVIVED. The digest-flush and owner-key proofs
retain SURVIVED observations; the descriptor-key proof retains NO_COVERAGE. No equivalent
receives kill credit, an exclusion or a fabricated coverage status. These counts describe
the original two-class cohort, not the full project or all nine main-plan packages.

Evidence in sibling `interleave-113-evidence` includes both complete XML reports, frozen
input maps, `identity-status-changes.json`, `inventory-comparison.json`,
`input-and-report-comparison.json`, `equivalence-proof.json`, golden derivation data and
probe logs. Baseline and candidate PIT builds finished in 9m 57s and 8m 27s;
these local elapsed times are not a controlled speed comparison. CodeRabbit 0.9.9 completed
its four-file review with zero findings on the single retry; the earlier recoverable
WebSocket failure remains in `coderabbit-review-attempt1.ndjson`. An independent reader
challenged all three proofs, reconstructed both golden vectors, and checked both XML
reports, all inventory rows, current compiled maps, the source hash and JUnit totals
without finding a remaining inconsistency.

The three arguments above are separate dispositions, not kills. The earlier identifier proof
remains owned by [ledger107](107-input-admission.md#identifier-advancement-equivalence) and
its unchanged 107/108 artifacts. All operators, eligible tests, floors, harness and timeouts
are retained. Raw SURVIVED/NO_COVERAGE observations stay visible, even for proven equivalents.
Browser checks are inapplicable to this test-only scope. Fresh paired CI and final full-
reference/shard calibration remain outstanding; the 150-minute goal and 180-minute cap
are unchanged. Local elapsed time establishes no speedup or package completion.
