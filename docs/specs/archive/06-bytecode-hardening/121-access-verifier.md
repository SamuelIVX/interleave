<!-- Public access-verifier contracts for mutation-hardening group three. -->
# Protected receivers and exception messages

Continue [Spec 120](120-verifier.md) with the 61 open BytecodeAccessVerifier
cases in the [inventory](../../../measurements/mutation-hardening-inventory.csv).
Keep the earlier dispositions and all original mutation identities intact.

## Contracts

- At a protected member reference outside the declaring package, accept a
  current-class or subclass receiver and the verifier null type. Reject a
  base-class receiver even if the caller itself is a subclass.
- Preserve the receiver under expression evaluation. Exercise field writes,
  calls, concatenation, array access, conversions, comparisons and branches.
  Reconstruct pending allocations and uninitialized this across stack maps.
- When a handler can expose implicit VM exceptions, reject a message read
  whose receiver could carry an unknown payload. Admit explicit allocations
  and null references. The latter may still fault during execution.

## Verification

Use BytecodeProgramLoader.load on compiled models and targeted class-file
transforms. Verify the offending method, offset, diagnostic family and reason
for each rejection. Inspect the generated instructions independently.

Compare the same two verifier classes on merged main and with the tests added.
Require exact ordered mutation identities, unchanged production and inherited
test inputs, all previous kills and a failed isolated assertion for each gain.
Keep raw PIT statuses for equivalent cases and explain the supported domain,
side effects and preconditions behind each argument. Preserve test eligibility,
operators, concurrency and thresholds. Run the integrated build and strict
Javadoc. Record [paired evidence](../../../measurements/121-access-verifier.md).
