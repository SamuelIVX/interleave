<!-- Reproduction of the loader detection lost during CLI hardening. -->
# Preserving a loader detection across identical class files

[PR 197's paired run](https://github.com/SamuelIVX/interleave/actions/runs/50957288813)
compared baseline `10d774f` with candidate `4ee45c2`, whose tree matches merged
`4fe35bb`. All 9,950 affected identities matched. The CLI gained 146 detections
(61 survivors and 85 uncovered cases). One loader detection was lost, so the
net gain was 145. The candidate had 9,761 kills, 153 survivors and 36 uncovered.

## Why the loader case varied

In shard 2, removing `String.startsWith` from `BytecodeLoader.validateCall`
at index 345, block 107 disabled rejection of unsupported platform methods
before virtual dispatch. The [original test](../specs/archive/06-bytecode-hardening/114-admission-invariants.md)
caught it on the baseline. It survived all 81 covering tests on the candidate.
The compiled loader bytes were identical. Both test lists included
`unsupportedPlatformCallsNeedNoConcreteAlternative`.

JDK 26 emits `java/lang/Object.toString` at bytecode offset 4 in the original
fixture. With the guard removed, dispatch can visit many concrete types.
The first unsupported target may still be Object, giving the expected error,
or an override with a different owner. The order of the frozen map is unspecified.

The new fixture calls `Base.getLocalizedMessage` at offset 4. The method
resolves to Throwable, but Base is abstract with no concrete subtype.
Dispatch cannot recreate the error. The public loader must reject the resolved
operation with category UNSUPPORTED and the actor's call location.

## Verification

Using the candidate classes from the validated artifact, bind the exact
non-void-call removal above with PIT 1.30.0 and invoke each fixture in a
fresh JVM per trial. Both unmodified controls passed. Across 12 trials per
fixture the original test caught the mutant nine times. The new test caught
it all 12 times because the mutated loader accepted the model. These are
isolated probes, separate from fresh paired CI.

The [comparison rule](../specs/archive/06-bytecode-hardening/102-ci-first-mutation-verification.md)
keeps unresolved bootstrap data visible for review. Replaying the archived
aggregates and classes with `tools/mutation.py compare` gave these results.

| Paired evidence | Previous comparison | Updated comparison |
| --- | --- | --- |
| [PR 196](https://github.com/SamuelIVX/interleave/actions/runs/50940181774) | Passed | Passed |
| [PR 197](https://github.com/SamuelIVX/interleave/actions/runs/50957288813) | Passed | Failed on the single loader loss |

Changed class bytes and unverified protocols still require independent review.
