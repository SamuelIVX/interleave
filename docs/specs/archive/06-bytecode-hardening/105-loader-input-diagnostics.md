<!-- First focused loader/input mutation-hardening slice from the approved implementation plan. -->
# Loader input diagnostics

This begins the loader/input work package in the approved mutation-hardening sequence,
after [Spec 104](104-cli-mutation-visibility.md). `CONTEXT.md` retains domain ownership.
The original package count is planning evidence; this slice refreshes only its selected
classes and leaves other behaviors visibly unresolved.

## Contract

Through the existing public `BytecodeProgramLoader.load` seam:

- A missing classpath reports category `IO`, retains the complete requested path in its message,
  and has no invented application bytecode location.
- An application field-linkage failure exposes category `LINKAGE` and its real class,
  method descriptor and bytecode index through `BytecodeLoadException`'s public accessors.
  Its message retains the application method context.
- A class-level JDK verifier failure exposes category `MALFORMED` and preserves the useful
  verifier explanation. It must not invent an application location or an `at null` suffix.

Reuse the existing malformed field/stack fixtures, retaining their original rejection
and missing-superclass cases. Add a missing-path case rather than inspecting private
loader state or constructing diagnostic objects directly.

## Mutation evidence

Start from merged main and retain all configured operators and eligible covering tests.
Before changing assertions, collect a fresh `BytecodeLoader`/`BytecodeLoadException`
census. Demonstrate the distinguishing assertions against actual compiled mutations,
then verify correct behavior and repeat the same complete scoped population.

The [single hardening inventory](../../../measurements/mutation-hardening-inventory.csv)
records original identities, current status, owning behavior, evidence and next action
for the measured outstanding population. Its current scope is explicit, not a claim
that every package in the original plan has been measured or completed.

Require exact unchanged identities and retained inherited kills. A local mutation
probe is regression evidence, not CI acceptance. Production classes and the PIT harness
remain unchanged in this slice; ordinary paired CI still requires matching protocols.
No operator, test eligibility, timeout, exclusion or threshold policy changes belong here.

The [measurement ledger](../../../measurements/105-loader-input-diagnostics.md) owns actual
results and unresolved cases. Full-reference runtime and final calibration remain separate
obligations under [Spec 102](102-ci-first-mutation-verification.md).
