# Tooling (`tools/`)

Developer scripts for CI-first mutation verification, JPF differential comparison, and loader benchmarking.

## Mutation Tooling

- **`mutation.py`** — Main CI-first mutation planner, runner, shard aggregator, and ratchet verifier (Spec 102).
- **`mutation_evidence.py`** — Canonical mutant-identity keying and mutation evidence JSON validation/comparison.
- **`mutation_probe.py`** — Targeted mutation probe runner used for debugging and scoped checks.
- **`mutation_summary.py`** — Formats compact mutation run summaries for logs and CI reports.
- **`mutation-inputs.init.gradle`** — Gradle init script that captures exact compilation/test inputs for mutation planning.

## JPF Comparison

- **`jpf_probe.py`** — Drives matched Java PathFinder differential runs against `interleave` bytecode fixtures.
- **`jpf/`** — JPF comparison harness (`CompareInterleave.java`, `comparison.jpf`, `manifest.json`, `comparison/`, `probes/`).

## Tests

Run the Python tooling test suites from the repo root with:

```bash
python3 -m unittest discover -s tools -p 'test_*.py'
```

Individual test files cover:
- `test_mutation.py`, `test_mutation_probe.py`, `test_mutation_summary.py`, `test_mutation_series.py`, `test_mutation_transition.py`
- `test_jpf_probe.py`
- `test_loader_measurement.py`
