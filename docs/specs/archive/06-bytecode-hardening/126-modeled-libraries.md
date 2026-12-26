<!-- Group 6 coverage for modeled libraries and a fault-location follow-up. -->
# Modeled library boundaries

Follow [Spec 125](125-opcode-boundaries.md) with all 170 historical Group 6
mutations across arrays, builders, intrinsics, strings, throwables and
wrappers. Keep production behavior, supported inputs, resource limits,
test eligibility, operators and the mutation harness unchanged.

## Contracts

- Preserve constant identities, UTF-16 content, builder capacity and
  per-call instruction charges. Account separately for setup and actor
  storage. A rejected operation must preserve the committed prefix and
  identify the exhausted resource and omitted instruction.
- Distinguish cache hits from fresh wrappers. Preserve primitive widths,
  canonical NaN equality, signed zero, hash collisions and the identity
  namespaces used by the model. Array clones have independent storage
  and must reserve the entire copy before allocating.
- Keep private calls bound to their declaring class, including when two
  inherited interface defaults would conflict during virtual lookup.
  Check this case against an independent JVM.
- Preserve throwable constructor flags, suppression order and snapshot
  ownership. Check pending monitor release, validation messages, original
  throw sites and resource failures while materializing a caught fault.
- Close the PR #189 review gap by checking the original throw offset and
  caller offset on rethrow. Derive both from the compiled fixture.

## Verification

Pair scoped PIT reports on merged main and the candidate. Require identical
mutation identities, no lost inherited kills and isolated assertion evidence
for each claimed detection. Separate inherited kills from new ones.
Keep equivalent cases visible under their raw PIT outcomes. Record the
[measurements](../../../measurements/126-modeled-libraries.md) and append
original identities to the [inventory](../../../measurements/mutation-hardening-inventory.csv).
