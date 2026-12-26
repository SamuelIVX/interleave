# F05 — Library Allocation-Flow Analysis Growth Measurement

Measured on `main` at `53a62fe` with JDK `26.0.2.1`, `-Xmx128m`, `javac --release 17 -g`, against `build/install/interleave/lib/*` via a standalone probe (`F05Probe`).

| Fixture | Shape | Elapsed | Heap Delta | Outcome |
|---|---|---:|---:|---|
| `ordinary-builder` | 1 `StringBuilder` chain | 37 ms | +6,144 KB | OK |
| `deep-stack-24` | 24 distinct `int[]` origins merged once | 17 ms | +5,108 KB | OK |
| `many-locals-64` | 64 locals propagating origins across 2-iteration loop | **6,941 ms** | **+30,913 KB** | OK |
| `cyclic-origins-8` | 8 mutually recursive helpers passing/allocating `int[]` | 8 ms | +4,096 KB | OK |
| `cyclic-origins-16` | 16 mutually recursive helpers passing/allocating `int[]` | 13 ms | +12,288 KB | OK |

## Conclusion

**Hardening warranted (Spec 138).** A single valid 64-local method with a 2-iteration loop consumed `6.94 s` and `+30.9 MB` heap delta during `BytecodeLibraryAnalysis.validate()` without any internal work or origin-count ceiling. Adding conservative fail-closed budgets (`MAX_WORKLIST_STEPS = 200_000`, `MAX_JOIN_ORIGINS = 2_000_000`) bounds adversarial inputs with `LIMIT` (`BC-LIMIT-LIBRARY-ANALYSIS`) while leaving ordinary fixtures and `LibraryWorkBudget` structural pins intact.
