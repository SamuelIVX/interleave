<!-- Bundled field, allocation, type-reference and call admission regressions through the public loader. -->
# Reference and call admission

Continue the approved loader/input package after [Spec111](111-hierarchy-access.md).
`CONTEXT.md` retains domain ownership. Extend the existing linkage suite and its fixture
helpers through `BytecodeProgramLoader.load`; add no production seam or dependency.

## Contracts

- Missing fields retain their names and reference location. Field reads/writes require
  matching staticness. Final writes are allowed only in the owning instance constructor;
  actor, inherited-constructor and static writes reject with the intended diagnostic.
- Allocation requires concrete, accessible classes and the supported platform exception
  profile. Symbolic field/allocation/call references each retain their own access location.
- Array creation, multidimensional creation, casts and clone owners check their leaf
  class's accessibility. Array calls accept only the exact virtual, non-interface clone
  shape, preserving the complete unsupported-operation identity on rejection.
- Throwable `initCause` callbacks remain unsupported, while an ordinary application
  namesake remains admissible. Unsupported direct/virtual platform operations retain
  resolved targets. `AutoCloseable.close` admits a closed application implementation.
- Class/interface invocation owner kinds, missing methods, staticness and explicit
  initializer names retain distinct linkage diagnostics. Direct abstract declarations
  and abstract special selections reject at the real invocation position.
- Interface call descriptors require parameter metadata even without a concrete dispatch
  target. Discovery failures retain their metadata category and do not fabricate a BCI.

Add sixteen methods covering forty metadata/reference variants, including accepted
controls. Forge metadata only after compiling legal source. Preserve existing regressions.
Use the existing Class-File API/compiler helpers; keep production and harness unchanged.

## Evidence and acceptance

Measure fresh merged main before changing eligible compiled test inputs. Demonstrate
assertion failures against verified compiled semantic mutations and passing correct-loader
controls. Compare the complete same `BytecodeLoader` + `BytecodeLoadException` population,
retaining all configured operators and eligible tests. Added tests change inputs, while
selection policy is unchanged. Preserve exact identities and all inherited kills.

Refresh the [single inventory](../../../measurements/mutation-hardening-inventory.csv), retaining
the existing equivalent survivor and proof without exclusions or kill credit. The
[ledger](../../../measurements/112-reference-admission.md) owns actual measurements. Keep
unresolved cases visible. Fresh paired CI and final runtime/calibration remain separate;
this bundle does not complete the loader/input package or establish a speedup.
