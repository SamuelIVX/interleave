<!-- Bundled superclass/interface validation, final-method inheritance, nests and member visibility hardening. -->
# Hierarchy and access admission

Continue the approved loader/input work after [Spec 110](110-metadata-discovery.md).
`CONTEXT.md` retains domain ownership. Bundle related hierarchy and access contracts in
the existing `BytecodeLinkageSelectionTest`, reusing its named-source compiler helper.
Exercise the agreed public `BytecodeProgramLoader.load` boundary.

## Contract

- A superclass edge must not introduce a cycle or name a final class or interface.
  Implements edges must name interfaces. Reject at the intended hierarchy check,
  with `LINKAGE`, its distinguishing explanation and no fabricated instruction location.
- Direct superclass/interface types must be accessible across packages. Preserve the
  symbolic-class access diagnostic instead of relying on later verifier rejection.
- Public, protected and same-package instance methods cannot override inherited final
  instance methods. Private declarations, static names and package-private final methods
  across package boundaries do not create that override relationship.
- A sealed interface must permit its direct implementer, even without a reachable
  interface invocation. Retain the listed-implementer control.
- Nest membership requires a reciprocal host list, the same package and a host that
  does not itself have a host. Retain the valid nested-class controls and distinguish
  absent host lists from lists containing only another member.
- Package and protected fields/methods are accessible to unrelated callers in the
  same named package. Across packages, unrelated callers cannot use private, protected
  or package members. Retain public controls and the real actor reference identity.

Add twelve behavior tests with a matrix of visibility and metadata variants. Compile
legal source before altering metadata where Java syntax cannot express the case.
Preserve all existing regressions; add no production seam, dependency or harness change.

## Evidence and acceptance

Measure fresh merged main before altering eligible compiled tests. Demonstrate assertion
failures against actual compiled semantic mutations and passing correct-loader controls.
Then compare the complete same `BytecodeLoader` + `BytecodeLoadException` PIT population.
Retain every configured operator and all eligible tests, including the twelve additions;
the selection policy is unchanged, while test inputs change. Preserve exact mutant
identities, all inherited kills and the existing
equivalence proof without exclusions or kill credit.

The [ledger](../../../measurements/111-hierarchy-access.md) records actual results and the
[single inventory](../../../measurements/mutation-hardening-inventory.csv) retains unresolved
work. This bundle does not complete the loader/input package or establish a speedup.
Fresh paired CI and final full-reference runtime/calibration remain separate obligations.
