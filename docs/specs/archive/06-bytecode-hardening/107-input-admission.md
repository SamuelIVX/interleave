<!-- Focused loader input admission hardening and an identifier-boundary equivalence proof. -->
# Loader input admission

Continue the approved loader/input package after [Spec 106](106-loader-declarations.md).
`CONTEXT.md` retains domain ownership. Preserve the public loader, supported profile,
input diagnostics and all mutation operators/tests.

## Contract

Test through `BytecodeProgramLoader.load`:

- Binary names at 4,096 UTF-16 units or 256 components pass lexical validation.
  An empty classpath then reports missing `METADATA`; names exceeding either bound
  report `INPUT`. Missing first package components avoid filesystem path-length limits.
- A regular file cannot be a classpath root (`INPUT`). A directory provider without
  secure directory handles is `UNSUPPORTED`, with a useful capability diagnostic.
  Use standard ZIP filesystem metadata, without adding JAR discovery or support.
- Unknown `java`, `jdk` and `sun` platform names report `UNSUPPORTED` before any
  application-file lookup, retaining the requested internal name.
- Referenced application class names follow the identifier policy too; forged
  signature metadata with an invalid identifier reports `INPUT` before file lookup.
- Both major-version bytes participate in rejecting unsupported class files.
  High-byte corruption must remain `UNSUPPORTED`, rather than leaking a parser failure
  or reaching interpreted setup. A valid Java17 fixture remains admissible.

Reuse compiler/Class-File API fixtures. Add no production seam, fixture abstraction,
dependency, policy change, exclusion or broader bytecode feature.

## Evidence and dispositions

Measure fresh merged main before changing its eligible compiled test population.
Demonstrate meaningful assertions against compiled semantic mutations, then confirm
correct-loader controls and exact unchanged scoped identities with all inherited kills.
Record results in the [ledger](../../../measurements/107-input-admission.md) and the
[single inventory](../../../measurements/mutation-hardening-inventory.csv).

The identifier-advancement boundary at U+FFFF may receive an equivalence disposition
only with a complete control-flow argument and current JDK predicate checks. Keep its
PIT status `SURVIVED`, retain it in the population and do not count it as a kill.
Unresolved cases remain visible. Fresh paired CI and full-reference calibration are
separate obligations; this slice does not establish a runtime improvement.
