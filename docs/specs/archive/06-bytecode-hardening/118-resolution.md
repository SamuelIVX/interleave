<!-- Behavior and verification for the remaining hierarchy, platform and method cohort. -->
# Resolution, platform policy and exception handlers

Continue [Spec 117](117-interface-dispatch.md) with all 70 open cases from the
second hardening package. Keep one [inventory](../../../measurements/mutation-hardening-inventory.csv)
and preserve the previous 269 dispositions and all historical coordinates.

## Contracts

Test through BytecodeProgramLoader.load with compiled fixtures and targeted Class-File
API transforms. Check both the accepted result of interpreted setup and the diagnostic
for a rejected input. Cover the following related responsibilities.

- Preserve primitive and reference array relationships, interface field precedence
  and separate field identities for distinct JVM descriptors.
- Resolve constructors, protected members, package-private overrides, Object methods
  and conflicting defaults using the correct declaring class and access rules.
- Require trusted allocation and Throwable policy checks, closed verification
  metadata and nonempty method bodies.
- Preserve end-exclusive handler regions, Throwable precedence and the distinction
  between compiler monitor cleanup and general exception handlers.

## Verification

Compare the same full local package before and after the changes using BytecodeHierarchy,
BytecodePlatform, BytecodeMethod* and BytecodeProgram$FieldId. Use the exact mutation
identity including ordered indexes and blocks. Verify every inherited kill, production
and harness class, and earlier test class. Require a passing control and a failing
assertion against the exact mutant for new kill credit.

Keep fresh-JVM results separate when an already initialized platform cache can hide
a fault. Preserve raw statuses and require an argument covering side effects and
the admitted and rejected input domain for equivalence. Retain explicit follow-up
for everything else. Change no production semantics, test eligibility, operator,
threshold, timeout or concurrency policy. Check the integrated build and strict
Javadoc and review both the fixtures and [measurements](../../../measurements/118-resolution.md).
