# Bytecode Loader Threat Model

Scope: Interleave's `BytecodeProgramLoader` / `BytecodeLoader` when consuming untrusted compiled `.class` files.

## What Interleave Guarantees

- **No host-JVM target execution:** target bytecode is parsed via the metadata-only JDK 26 Class-File API and strictly interpreted over owned state (`BytecodeState`, `OpcodeExecutor`). Target classes are never loaded into a JVM `ClassLoader` or executed natively.
- **No network, process, or reflection APIs in `src/main`:** the production runtime has a single dependency (`gson:2.11.0`) and performs no socket, subprocess, or reflective target invocation.
- **Hard input ceilings (`BytecodeLoader`):** `MAX_CLASS_BYTES = 1 MiB`, `MAX_TOTAL_BYTES = 8 MiB`, `MAX_CLASSES = 64`. These are independent of execution limits.
- **Bounded interpretation (`BytecodeLimits`):** instruction fuel, allocations, heap cells, call depth, array length, string length, setup fuel, and observer fuel are all capped before execution.

## Documented Preconditions & Residual Risks

1. **Immutable class directory during loading:** `BytecodeLoader` assumes class-directory entries remain immutable regular files between path validation and open (see the `shortcut:` comment in `BytecodeLoader.java`). Once loaded, the frozen `BytecodeProgram` is unaffected by later directory edits.
2. **Check-then-open window:** a concurrent local attacker who can swap files or symlinks inside the class directory during loading is **out of scope** for the current local-CLI threat model.
3. **Static analysis growth (`F05`):** library-analysis and verification memory/time bounds under adversarial crafted class files remain tracked under `F05` in [bytecode-follow-ups.md](../plans/bytecode-follow-ups.md).
4. **Native Java serialization (`Serializable`):** build-specific and **not safe for untrusted deserialization**. Use JSON for portable artifacts; `TraceRecord.fromJson()` enforces strict schema, 16 Mi code-unit size, 64-level nesting, and 1M-node limits for bytecode records.

## Reporting

Report security issues privately via [GitHub Security Advisories](https://github.com/SamuelIVX/interleave/security/advisories/new) (see [SECURITY.md](../../SECURITY.md)).
