<!-- Admission regressions for the third mutation-hardening group. -->
# Monitor and control-flow verification

Start group three after [platform bootstrap](119-platform-bootstrap.md). Reconcile
all 170 historical verifier identities in the [inventory](../../../measurements/mutation-hardening-inventory.csv).
Exercise BytecodeVerifier through BytecodeProgramLoader.load. Keep the protected
receiver and reference-tracking work in BytecodeAccessVerifier separate.

## Contracts

- Accept balanced monitor operations. Reject bypassed lock saves and reloads,
  overlapping writes, inconsistent lock histories and exits without ownership.
- Follow all normal successors, including both switch arms. Reject fallthrough
  past the code array and report the offending instruction for unsupported
  constants and writes in a check.
- Validate exception ranges and distinguish normal entry into cleanup from an
  exceptional edge. Seed handlers at protected entry, propagate later throwing
  states and require cleanup for faults under a lock.

## Verification

Compile annotated fixtures and replace only the actor body when Java source
cannot express the required control flow. Inspect emitted offsets independently.
Assert public acceptance or the diagnostic family and location, including the
reason when the same position could fail several rules.

Run the same two-class scope on merged main and the candidate. Compare every
ordered mutation identity and preserve all inherited kills. Attribute gains
only where the original control passed and the exact mutant failed an assertion.
Explain unchanged behavior across admitted and rejected inputs or retain an
explicit follow-up. Keep production, test selection and PIT policy unchanged.
Run the integrated build and strict Javadoc. Record [measurements](../../../measurements/120-verifier.md).
