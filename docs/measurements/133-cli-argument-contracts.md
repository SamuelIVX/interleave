<!-- CLI census from the validated aggregate on the Group 9 merge tree. -->
# CLI coverage before argument hardening

[Spec 133](../specs/archive/06-bytecode-hardening/133-cli-argument-contracts.md) starts from
[run 50940181774](https://github.com/SamuelIVX/interleave/actions/runs/50940181774).
The validated candidate at `2b46c7b` and merged `10d774f` have the same Git
tree. In the mutation-validated artifact, filter the rows of each aggregate
by the exact class `dev.samhb.interleave.cli.Main`. Baseline and candidate
agree on all 497 identities and statuses.

| Method | Survived | Uncovered |
| --- | ---: | ---: |
| run | 16 | 42 |
| handleGenerate | 9 | 47 |
| printUsage | 22 | 0 |
| printGenerateUsage | 8 | 0 |
| handleBytecode | 11 | 1 |
| findProgram | 1 | 0 |
| main | 0 | 3 |
| Total | 67 | 93 |

The other 337 were killed. This census includes the new operations and
moved calls described in [the original CLI comparison](104-cli-mutation-visibility.md).
Adding the 160 remaining cases to the original 459 would count work twice.

Three uncovered operations belong to the process adapter. Child JVM tests
check exit codes but cannot see mutations installed in the parent JVM.
Keep those cases visible. For the remaining 157, compare the fresh paired
CI reports by method, descriptor, operator, indexes and blocks before
crediting any new detection. No production classes or PIT settings change.
