---
name: Bug or Soundness Challenge
about: Report a bug, crash, or concurrency soundness counterexample
title: ""
labels: bug
---

## Summary

What went wrong? If this is a **soundness challenge** (missed violation/deadlock, DPOR/symmetry mismatch, or replay failure), state the expected vs observed normalized outcome.

## Environment

- Commit / version:
- JDK version:
- OS:

## Minimal Reproducer

Paste the `.ilv`, JSON, or Java bytecode fixture and the exact command used:

```bash
./gradlew run --args="..."
```

## Expected vs Actual Output

- **Expected:**
- **Actual:**
