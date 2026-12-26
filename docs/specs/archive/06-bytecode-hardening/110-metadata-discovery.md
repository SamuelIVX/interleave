<!-- Focused closed-metadata discovery and reachable-body admission hardening in the approved loader/input package. -->
# Metadata discovery and admission diagnostics

Continue the approved loader/input package after [Spec 109](109-field-declarations.md).
`CONTEXT.md` retains domain ownership. Test existing behavior through
`BytecodeProgramLoader.load`, preserving supported inputs and mutation policy.

## Contract

- Reference-array components require application metadata even when a field remains
  null and no component method executes. Cover one and multiple dimensions; primitive
  and trusted Object arrays remain admissible.
- Constructor lookup uses the complete method descriptor. An int-argument constructor
  cannot satisfy the no-argument requirement. Missing-method `LINKAGE` diagnostics retain
  fixture, constructor name and `()V`, with no invented instruction location.
- Typed catch metadata must extend Throwable. A forged String catch type is `MALFORMED`
  with the explicit catch-type explanation before execution or fallback verification.
- Synchronized checks are `PURITY` failures at the actual check `()Z` entry location.
- A reachable ordinary actor without Code is `UNSUPPORTED` with the reachable-method
  diagnostic, rather than an unhandled Optional failure.
- A malformed constant-pool class reference becomes a `MALFORMED` load diagnostic,
  retaining the parser's expected-ClassEntry explanation and a null application location.

Add five metadata tests and one parser-diagnostic test in the existing admission suite.
Use compiler/Class-File API metadata and reuse its existing byte-header fixture helper.
Add no production seam, dependency, harness change or test/operator selection policy.

## Evidence and acceptance

Measure fresh merged main before altering eligible compiled test inputs. Distinguish
actual compiled semantic mutations, then verify correct-loader controls and the complete
same scoped population. Preserve exact identities and inherited kills. Update the
[single inventory](../../../measurements/mutation-hardening-inventory.csv) while retaining
the prior equivalent survivor without exclusion or kill credit.

The [ledger](../../../measurements/110-metadata-discovery.md) owns actual results. Keep
unresolved cases visible. Fresh paired CI and full-reference runtime/calibration remain
separate obligations; this slice does not establish a speedup or complete the package.
