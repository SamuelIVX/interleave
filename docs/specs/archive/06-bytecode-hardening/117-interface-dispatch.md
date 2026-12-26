<!-- Public resolution contracts for the hierarchy hardening package. -->
# Interface defaults and special calls

[Spec 116](116-input-preflight.md) closed loader and input coverage. Start the second
package with the 37 original cases in `BytecodeHierarchy.interfaceMethod`, `special`
and their lambdas. Keep the complete 107-case package in the paired census.

## Public behavior

Exercise `BytecodeProgramLoader.load` on real compiled classes. Use constructor checks
to make a wrong return value fail interpreted setup. For stale binaries, remove a
concrete override or change a symbolic call with the Class-File API. Keep production,
the existing tests and the supported input profile unchanged.

- Virtual calls and class super calls must find the most specific inherited default.
- Two unrelated defaults must produce a LINKAGE conflict naming both owners, in
  either order. A more specific abstract redeclaration hides an older default.
  A single concrete default wins alongside an unrelated abstract declaration.
- An explicit direct superinterface call bypasses the caller override. An indirect
  superinterface is illegal. A private helper in the calling interface remains local.
- A class can call its own declaration with invokespecial. An unrelated class owner
  must fail with the corresponding LINKAGE diagnostic.

## Evidence

Compare identical scoped PIT selectors before and after adding the tests. Preserve
every operator, eligible covering test, inherited kill, threshold and timeout. Bind
regressions by class, method, descriptor, mutator, ordered indexes and blocks.
Verify exact mutant failures against passing controls. Keep raw observations visible
in the [inventory](../../../measurements/mutation-hardening-inventory.csv), with separate
proofs or explicit follow-up for survivors. Run the integrated build, strict Javadoc
and independent and CodeRabbit reviews before publication.

See the [measurement record](../../../measurements/117-interface-dispatch.md).
