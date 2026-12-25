# Security Policy

## Reporting a Vulnerability or Soundness Defect

Please report security issues (especially class-file loader crashes, resource-limit bypasses, or unexpected host execution) privately via [GitHub Security Advisories](https://github.com/SamuelIVX/interleave/security/advisories/new) instead of opening a public issue.

For **concurrency soundness counterexamples** (e.g., a missed race/deadlock, invalid DPOR/symmetry reduction, or replay mismatch) that do not expose a security vulnerability, open a public issue using the **Bug or Soundness Challenge** template.

## Supported Versions

Interleave is pre-`1.0` and maintained on a best-effort basis by a single developer. Fixes land on `main`.

## Security Boundaries

- Target bytecode is **strictly interpreted** using owned state and metadata-only class parsing; host-JVM execution of target code is never allowed.
- Class-file input ceilings are enforced by `BytecodeLoader.MAX_CLASS_BYTES` (1 MiB), `MAX_TOTAL_BYTES` (8 MiB), and `MAX_CLASSES` (64).
- Execution allowances (instruction fuel, allocations, heap cells, call depth, array/string length) are bounded separately by `BytecodeLimits`. Changing `BytecodeLimits` does not change the loader's class-file input ceilings.
- Class-directory entries are assumed immutable while loading; do not treat the loader as hardened against concurrent filesystem mutation.
- Native Java object serialization (`Serializable`) is build-specific and **not** safe for untrusted deserialization; use JSON for portable artifacts.
