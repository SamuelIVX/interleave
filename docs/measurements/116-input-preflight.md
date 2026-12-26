<!-- Historical preflight lineage, public regression witnesses and complete loader/input accounting. -->
# Input preflight and loader/input package closure

## Scope and provenance

Baseline main is merged PR179, `fea0423` (full revision in frozen input maps).
Work is isolated in `interleave-mutation-input-preflight` under `~/Developer/repos/worktrees`;
the dirty canonical checkout is untouched. `CONTEXT.md` retains vocabulary ownership.
Production, every earlier test, mutation operators, eligible-test policy, harness,
thresholds and timeouts are unchanged.

The approved plan allocated **232 original outstanding identities** to loader/input:
209 in BytecodeLoader/BytecodeLoadException, plus23 in BytecodeInput. The first209
were fully dispositioned by [Spec115](../specs/archive/06-bytecode-hardening/115-loader-closeout.md). The earlier complete
diagnostic census at revision `7a5316bb900af804862df3d9349ba343c8e17547` owns the23
preflight anchors: eight SURVIVED and15 NO_COVERAGE. Its sibling evidence is
`interleave-101-evidence/calibration49044892743/census/outstanding-mutants.csv`.

`historical-input-cohort.json` preserves those full semantic identities, raw original
statuses, census hash and source binding. Current BytecodeInput source is byte-identical
to that historical revision; complete method/descriptor/operator/index/block identities
remain present. Extend the one inventory without rewriting any earlier 209 row or proof.
The two cases already killed by preceding tests receive no new kill credit here.

## Fresh baseline

The initial complete `BytecodeInput*` observation includes the nested RawConstants class:
**148 IDs:127 killed, seven surviving,14 uncovered**, with no timeout/error statuses.
The 23 historical anchors are all present; two are already killed and 21 remain open.
All other preflight/numeric identities remain killed.

Widen the fresh baseline before adding eligible tests, to verify first-package closure
and every previous loader kill in one population. The completed combined baseline has
**1,200 IDs:1,147 killed,35 surviving,18 uncovered**, no timeout/error statuses. Its
preflight subset exactly matches the148-ID observation; its other 1,052 identities
exactly match Spec115's candidate report. All production/test/harness maps remain
unchanged, and the new source/compiled tests are absent from the baseline.
The narrow run diagnosed scope; it is not substituted for the combined paired result.

## Distinguishing public regressions

Twelve tests in `BytecodePreflightContractTest` use the public loader facade. Every
fixture begins with a compiled, accepted model. The raw writer follows the existing
BytecodeAnnotationInputTest Class-File API custom-attribute pattern; only test-owned
headers/payloads change. The JDK standard mappers still read production inputs. No
private parser state is asserted, no parser behavior is mocked, and no target code
executes on the host.

| Contract | Distinguishing witness |
|---|---|
| Inclusive annotation depth | unrelated nested annotations at31/32 load;33 reports LIMIT with the nesting explanation |
| Attribute extent | negative and maximum signed lengths report Invalid attribute length; zero-length Deprecated/extension metadata loads |
| Attribute name boundary | name indexes0, poolCount and poolCount+1 retain Invalid attribute name rather than a generic cursor failure |
| Container consumption | empty recognized annotation/type-annotation lists followed by a byte retain Trailing annotation/code metadata |
| Element/default values | invalid tags retain Invalid annotation value tag before later JDK/context checks |
| Code placement | an empty class-level Code attribute reports Code attribute outside a method before decoding its body |
| Target information | valid superclass65535, formal parameter0 and cast-at-BCI1 contexts consume two, one and three target bytes |
| Type path | an array-field component path consumes its kind and argument byte |
| Invalid target discriminator |255 reports Invalid type-annotation target before trying later fields |
| Pool/class extents | unknown pool tags, oversized UTF payloads and appended class bytes retain their specific preflight explanation |

All preflight failures require the public category and explanatory text, with null
structured bytecode location. The default-value fixture deliberately rejects an invalid
tag; it does not require accepting invalid AnnotationDefault placement. The valid type
annotations use real emitted contexts: an independent javap inspection confirms actual
cast opcode BCI1, superclass index65535, formal parameter index0 and ARRAY path. The
Class-File writer uses real constant-pool references, not guessed compiler indexes.
Only the deliberately invalid final name index is patched, using the emitted pool count.

Prospective source/classes remain outside eligible baseline inputs. All twelve original-
loader controls pass. The pinned PIT1.30.0 engine reproduces every one of the21 open
identities by complete coordinates; each new regression causes AssertionFailedError
against its assigned mutation. In particular, nested annotation depth exercises the
annotation guard itself, and valid nonempty type paths distinguish removed cursor work
without relying solely on malformed payloads. These probes are regression controls,
not an acceptance aggregate or permission to count process errors as kills.

## Verification and inventory

Integrated `build javadoc` passed: **2,448 JUnit tests**, zero failures/errors/skips,
all **104 Python checks** and strict Javadoc. Production (345 classes), harness (25)
and all 383 inherited test classes remain byte-identical. Only the outer preflight test,
RawAttribute and its mapper class are added. Current source and complete compiled maps
still match `candidate-all-inputs.json` after the complete candidate run.

The candidate retains the same **1,200 identities: 1,168 killed, 28 surviving and
four uncovered**, with no timeout/error statuses. All 1,147 inherited kills remain
killed. Exactly **21 new kills** occur: seven SURVIVED→KILLED and 14 NO_COVERAGE→KILLED,
all in preflight. There are no other status changes, disappearing IDs or production
changes. All 148 preflight/numeric mutants are now killed. The other 1,052 loader/diagnostic
identities have exactly the same statuses as baseline; all 32 proven raw nonkills remain.

The single inventory now has **232 original package rows: 200 killed, 32 proven
equivalent and zero unresolved**. All 209 earlier rows are unchanged, including every
original revision, status, regression/proof owner and evidence. The 23 imported
preflight anchors retain their historical original statuses and revision. Two already
killed preflight cases are explicitly inherited, not new kills: the zero-length
attribute boundary and truncated-metadata diagnostic factory. Their baseline killing
tests remain the owning regression references. Only the other 21 receive new kill credit.

`historical-package-cohort.json` proves exact full-key correspondence between the
approved original 232-case allocation and the earlier 209 plus the historical 23.
The original loader/input hardening package is therefore fully dispositioned under
the existing proof conditions. This closes **one of the nine hardening packages**,
not the broader approved plan. Raw equivalents stay SURVIVED/NO_COVERAGE, retain all
operators and receive neither kill credit nor exclusions. No new equivalence is assumed.

`proof-dependency-revalidation.json` confirms the preceding production/test/harness
inputs, the full232-key lineage and unchanged hashes for all 42 trusted platform types
and seven sort implementation classes supporting earlier proofs. The unchanged source
and reports keep all 32 earlier proof owners intact.

Sibling `interleave-116-evidence` retains both combined XML reports, the initial148-ID
diagnostic report, all frozen maps, historical cohorts and source binding,
`identity-status-changes.json`, `inventory-comparison.json`,
`input-and-report-comparison.json`, exact PIT binding/probe logs and independent type-
target inspection. Combined baseline and candidate PIT builds completed in 8m 38s
and 7m 43s; these local elapsed times are not a controlled speed comparison.

An independent fresh reader checked every payload layout, legitimate annotation
target/path context, public diagnostic assertion,21 exact assertion failures and
historical scope, finding no blocking issue. A second independent reader verified both
complete reports, the narrow subset, all232 inventory identities, unchanged209 earlier
rows, historical CSV/source binding, current frozen inputs, prior proof dependencies
and2448JUnit/104Python totals. It found no discrepancy and confirmed that the two
inherited preflight kills receive no new credit.

CodeRabbit0.9.9 completed the four-file uncommitted review with zero findings.
`coderabbit-review.ndjson` records `review_completed` and the exact reviewed paths.

Preserve all 32 earlier equivalent dispositions and their proof owners. Their raw statuses
remain visible; they receive no exclusions or kill credit. No new equivalence is assumed.
First-package closure means the original 232 loader/input cases only; the
other eight hardening packages and separate CLI follow-up remain. Fresh paired CI and
final full-reference/four-shard calibration are separate acceptance obligations. The
150-minute goal, 180-minute cap and routine concurrency policy remain unchanged. Local
PIT elapsed time does not establish a speedup. Browser checks are inapplicable to this
test/documentation-only scope.
