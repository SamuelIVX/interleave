<!-- Test-only early exact-membership assertions; no production or PIT policy change. -->
# Exact deduplication assertion prerequisite

## Failed calibration and selected correction

[Run 46478776294](https://github.com/SamuelIVX/interleave/actions/runs/46478776294), pinned to
main c59bf2b61df9fd10c19910b62785506d1f9d084b, failed baseline full affected PIT with one TIMED_OUT:
BytecodeExplorer.lambda$visit$0, descriptor ([B[B)Z, BooleanFalseReturnValsMutator, index6/block1.
The predicate returns false instead of recognizing equal canonical payloads. Baseline completed
below the unchanged three-hour job cap but its record correctly remained incomplete/exit1. Its
5,933 KILLED / 781 SURVIVED / 603 NO_COVERAGE / one TIMED_OUT are diagnostic counts, not acceptance.
The missing validated-artifact error was downstream of this failure.

The candidate reference and both four-shard unions matched all 7,318 identities/statuses, but that
does not waive the failed baseline. Sharded adoption remains blocked. The implementation for CI
collection/adoption is kept separately in interleave-ci-shard-adoption; this small prerequisite
starts from verified main in interleave-dedup-regression so a later calibration can include the
corrected tests on both sides. No calibration rerun or adoption is performed here.

The baseline's first selected covering test was exactDfsFindsBothIncrementOutcomes, which searched
with a 100,000-state allowance before checking outcomes. The corrected test adds an independently
bounded 140-state completion/membership check before that unchanged integration run. A minimal
return-only convergence fixture separately requires exact completion in 16 states. The existing
100,000-state traversal and every original outcome/witness assertion remain intact. Production
limits, actor fuel, checker implementation, PIT-only agent, operators, eligible test filter and
per-test/job timeout settings are unchanged.

## Independent finite-state arguments

For empty actors, each has running, returning, termination-pending and terminated phases. No actor
changes shared data; each phase fixes its frame/fuel representation. Their Cartesian product has
16 states and 24 enabled directed edges. The test asserts those literals and one completed witness.

For the two x++ actors, each has nine opcode/event advances. A separate Python model tracks actor
positions, shared x and each actor's temporary read/add value. Breadth-first enumeration yields
140 unique states and 246 edges. Full schedule-prefix enumeration without deduplication independently
visits 184,755 prefixes and again identifies 140 unique states; its 48,620 complete schedules agree
with choose(18,9). These inputs/counts are independent of Interleave's encoder/search. The existing
exactStateBudgetAllowsRemainingDuplicateEdges contract separately corroborates the fixture's
140-state/246-edge result. No production formula computes the expected test values.

A false membership predicate expands duplicate interleavings beyond either exact finite budget.
The added assertions therefore fail on incomplete traversal before a large integration search can
consume the allowance. Passing assertions still require exhaustive exploration; this does not
truncate the original integration test, freeze actors, alter model resource bounds or treat timeout
as a kill. It targets the observed failure path and adds a small direct deduplication test; it does
not promise every future mutation/test order is immune to host scheduling or resource variation.

## Evidence and gates

Raw evidence is in sibling interleave-ci-shard-evidence. Original focused contract tests passed
before editing (dedup-original-focused.log). An external owned-checker probe replaces only the
private equality predicate with constant false, preserving its method name/descriptor/flags. Its
old-test run fails after the large traversal; the probe rejects this late/generic failure because
it requires the new early assertion message (dedup-early-assert-red.log).

After correction, both the 140-state lost-update and 16-state return tests produce the expected
assertion in cold child JVMs with the existing agent (dedup-early-assert-probe-green.log and
dedup-early-assert-returns-green.log). The forced-false body is semantically equivalent to the
reported mutation for these byte-array inputs; it does not reproduce PIT's exact instruction
sequence. The initial probe classpath accidentally selected a sources JAR and failed class loading;
that invalid setup attempt is retained as dedup-setup-classpath-error.log and earns no evidence.

Independent counts are archived in dedup-independent-enumeration.json. Focused concurrency/search
contracts pass (dedup-focused-final.log). The actual PIT FALSE_RETURNS diagnostic completes in
1m 10s with exactly one selected mutation,
the reported lambda identity. It is KILLED by exactDfsDeduplicatesConvergingReturns with
numberOfTestsRun=1 and no non-assertion statuses (dedup-false-returns-mutations.xml,
dedup-false-returns-pit.log, dedup-pit-summary.json). This directly checks PIT's real mutation rather
than relying only on the forced-predicate probe.

The final integrated build and strict Javadoc pass in 1m 9s: 2,201 Java tests, zero failures/errors/
skips, and 46 Python tooling tests. All 320 compiled production classes match the original local
baseline byte-for-byte; the library JAR contains no test/harness classes (dedup-integrated.log and
dedup-integrated-summary.json). Fresh-reader testing and ordinary review found no remaining issue.
Actual CodeRabbit CLI review completed on all three changed files with zero findings
(dedup-coderabbit.ndjson). The diagnostic retains the broad
eligible test filter, uses one minion and unchanged timeouts; its temporary external script narrows
only the selected mutator family and target class. It is not default/affected acceptance or a full
mutation score. Source mutation configuration is unchanged.

This prerequisite needs its own fresh CI acceptance. After merge, rerun complete calibration with
the corrected tests on both sides and retain the failed run above. Do not selectively rerun until
favorable, combine older test-input reports, enable sharding early or infer #152 acceptance.
