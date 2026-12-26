<!-- Exact controls for the last five unresolved historical inventory entries. -->
# Validation order and benchmark store reuse

[PR #199 CI](https://github.com/SamuelIVX/interleave/actions/runs/51085181678)
validated candidate `476b117f` (merged as `9797244`). The affected aggregate
contained 9,782 killed, 129 surviving and 34 uncovered mutations.
Matching all six identity fields against the [inventory](mutation-hardening-inventory.csv)
confirmed the three `BytecodeExplorer.visit` kills at indexes 122–124.
Two of the five open entries survived.

## Why the isolated budget check disagreed with CI

[Spec 135](135-cli-runner-boundaries.md) ran the isolated check without
the PIT agent. Under instrumentation, the progress counter read
`budget.maxStates()` at method entry. With a null argument, that read
threw before either the original validation or the mutated code could run.
The agent now initializes the null case with zero allowance and leaves
validation to the explorer. The caller limit and admitted-state checks
still apply at every checkpoint.

The child regression reproduced the masking before the fix. With the
fix, both instrumented and ordinary children preserve the populated
filter on the original code and clear it when validation is removed.
Both paths throw the same exception, so the assertion checks occupancy.

## Benchmark store reuse

The public benchmark always supplies fresh stores. Exercise its private
factory boundary with two distinct bitstate stores in order A, B, A.
Approximate membership cannot prove exhaustion, so the safe Peterson
fixture reaches bound two. A correct run rejects A before its second use.
Inverting the symmetry guard allows the third search to run. This checks
the identity guard directly without relying on garbage collection or
making a claim about retained heap size.

## Exact controls

Bind PIT 1.30.0 to the validated candidate classes by owner, method,
descriptor, operator, index and block. Run the focused test in a fresh
JVM for each original and substitution under both agents. All original
controls passed. The table reports only substitutions.

| Operation | Index / block | Previous agent | Revised agent |
| --- | --- | --- | --- |
| Remove explorer null validation | 4 / 0 | Passed | Assertion failed, 16 occupied bits became 0 |
| Negate ordinary store guard | 34 / 5 | Assertion failed | Assertion failed, reuse was accepted |

Reproduce the scoped check with all eligible covering tests.

```sh
python3 -B tools/mutation.py local --classes 'dev.samhb.interleave.bytecode.BytecodeExplorer,dev.samhb.interleave.report.BenchmarkHarness'
```

The [Spec 136](../specs/archive/06-bytecode-hardening/136-validation-order.md) harness change
requires candidate-only CI validation. Local results do not establish
paired preservation, full calibration or closure of the separate CLI census.

## Scoped results

| Class | Killed | Survived | Uncovered |
| --- | ---: | ---: | ---: |
| BytecodeExplorer | 205 | 2 | 0 |
| BenchmarkHarness | 335 | 1 | 1 |

The XML confirms all five target identities as killed. The 1,259
historical rows now comprise 1,052 killed, 152 equivalent, 49 moved
and six retired. No historical row remains unresolved locally.
Moved and retired rows receive no original kill credit. The separate
CLI population in #199 had three survivors and six uncovered cases.

## CLI controls

The merged #199 tree covered 488 of 497 CLI operations with kills.
The six open operations in `run` were the property supplied to symmetry
(index 958), the argument failure message, print and return (1135, 1137,
1141), the missing-trace guard (1165) and the property supplied to
simplification (1234).

- The same symmetric source program passes on its own and fails with an
  uncertified callback. Dropping the property incorrectly accepts it.
- A benchmark argument failure must emit the original message to stderr
  and return 1. An unexpected failure propagates. A legacy incomplete row
  without a trace must produce a controlled error before trace access.
- Four writes add 1, 2, 4 and 8. Removing the first two writes leaves
  12, which enables the same cutoff as 15 but violates the invariant.
  The report must retain all four choices.

For each process adapter mutation, bind the same PIT engine to the revised
class and put the verified replacement first on a fresh child classpath.
With no arguments the original prints usage and exits 1. Removing the
runner call (6) exits 0 without usage. Inverting the status check (11)
or removing the exit call (13) prints usage and exits 0. All three break
the existing process status expectation. The ordinary PIT worker cannot
install its own replacement in those children, so these probes earn no
in-process kill credit.

### CLI verification

Run `python3 -B tools/mutation.py local --classes dev.samhb.interleave.cli.Main`.
The revised class has 500 mutations, with 497 killed, zero survivors and
only the three process operations uncovered. The population changed from
497, so the difference in totals is not a count of new detections.

| Original run index | Successor method | Index / block | Assertion |
| --- | --- | --- | --- |
| 958 | validateSymmetry | 8 / 2 | Reject custom property |
| 1135 | writeReport | 18 / 2 | Preserve diagnostic text |
| 1137 | writeReport | 20 / 3 | Write to stderr |
| 1141 | writeReport | 24 / 4 | Return status 1 |
| 1165 | writeReport | 45 / 11 | Reject missing trace without throwing |
| 1234 | writeReport | 114 / 35 | Retain choices 0, 1, 2 and 3 |

The six successors were killed in scoped PIT. In separate fresh JVMs
each exact substitution failed by assertion and every original passed.
The property removal at 114 produced choices 2 and 3 alone. These are
successor detections, without retroactive credit for the old identities.
