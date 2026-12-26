<!-- Search admission, reduction and evidence checks for Group 7. -->
# Bytecode search boundaries

Follow [Spec 126](126-modeled-libraries.md) with the 138 bytecode
identities in Group 7. The 34 remaining InterleaveRunner identities
cover source and declarative integration and have separate fixtures.

## Required behavior

- Count instructions before scanning the call graph. Count successors,
  virtual alternatives and copied stack slots against their respective
  budgets. Preserve the exact fallback reason and method. Admit valid
  forward joins and distinguish virtual recursion from direct calls.
- Preserve the actor's operands in a frozen action. Independent writes
  linked by a third actor must retain all final values while the sleep
  set avoids duplicate schedules. Charge its mask even at the root.
- Preserve stopped prefixes on cancellation and certificate failure.
  Reserve filter and scratch bytes together. Report sharing work on
  array publication and identify fuel exhaustion before the next opcode.
- Keep DFS and context-bounded replay identities, selected actors, line
  mappings and observer failures faithful to the actual run. A reported
  duration must fit inside the caller's measured interval.

## Verification

Compare scoped PIT on merged main and on the candidate, matching full
identities and retaining every baseline kill. Pair each claimed new
detection with an unchanged control and a failing assertion on the
individual mutation. Preserve raw PIT outcomes for equivalences and
explicit follow-up for unresolved cases in the [inventory](../../../measurements/mutation-hardening-inventory.csv).
See the [measurements](../../../measurements/127-bytecode-search.md) for
independent counts, scope and limitations. Keep production code, mutation
operators, test selection rules and resource policy unchanged.
