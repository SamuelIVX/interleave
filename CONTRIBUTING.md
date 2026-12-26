# Contributing

Thank you for your interest in contributing to interleave. This is a personal learning project focused on explicit-state model checking and partial-order reduction in Java. All contributions — bug reports, documentation improvements, test additions, and algorithm refinements — are welcome.

## Getting started

### Prerequisites

- JDK 26 (required to build and run the checker; CI uses Temurin 26 — compiled bytecode inputs support Java 17–26 class files)
- Git
- Gradle 9.7.1 (wrapper included)

### Clone and build

```bash
git clone https://github.com/SamuelIVX/interleave.git
cd interleave
./gradlew build
```

### Run tests

```bash
./gradlew test
```

### Check visualizer compatibility

With Node.js 24 installed, run:

```bash
node docs/visualizer-normalize-check.mjs
```

The **Visualizer compatibility** CI job runs these 10 checks on pull requests targeting `main`
and pushes to `main`. They check normalized verdicts for supported result shapes and fixtures,
including incomplete exploration and resource limits. They do not test browser rendering or
freshly generated Java output. A failed assertion or source-extraction error fails the CI job.
The check uses Node.js built-ins and requires no package installation.

### Run the CLI

```bash
./gradlew run
```

## How to contribute

### Reporting issues

Before opening a new issue, please search existing issues to avoid duplicates. When opening an issue, include:

- A clear description of the problem or suggestion
- Steps to reproduce, if applicable
- Expected vs actual behavior
- Relevant spec number, if applicable (`docs/specs/archive/01-core-engine/01-peterson.md`)

### Proposing changes

1. **Open an issue first** — describe the change you want to make and why. This keeps work aligned with the current spec boundary and avoids wasted effort on out-of-scope features.
2. **Fork and branch** — create a feature branch from `main` with a descriptive name:
   ```bash
   git checkout -b feat/your-change-name
   ```
   Accepted prefixes: `feat/`, `fix/`, `docs/`, `refactor/`, `test/`, `chore/`.

### Pull request process

1. Ensure all tests pass locally:
   ```bash
   ./gradlew test
   ```
2. Follow the PR template when creating a pull request. The template will prompt for:
   - **Summary** of what changed and why
   - **Spec alignment** — which spec or requirement this addresses
   - **Test plan** — how the change was verified
3. Keep PRs small and focused. One logical change per PR.
4. If a PR introduces new public APIs or changes existing ones, update the corresponding spec document.

## Code style

- **Language:** Java 26 (bytecode inputs: Java 17–26)
- **Build:** Gradle with Kotlin DSL
- **Testing:** JUnit 5
- **Commits:** use [Conventional Commits](https://www.conventionalcommits.org/) (`feat:`, `fix:`, `docs:`, `test:`, `refactor:`, `chore:`)
- **Documentation:** public classes and methods require JavaDoc; non-obvious implementation details require inline comments

## Code review

- All PRs require at least one review before merging.
- Address review comments by pushing new commits to the same branch — do not force-push or rewrite history after review begins.
- Once approved and all checks pass, the PR will be squash-merged.

## Scope boundaries

This project is spec-driven and maintained by a single developer, with ongoing work toward an eventual real-Java concurrency checker. Contributions that align with an active spec in `docs/specs/active/` or the roadmap in `docs/plans/` are preferred. Out-of-scope ideas may be proposed via an issue before writing code.

## Maintenance & AI-assisted contributions

- **Solo maintainer:** expect best-effort review turnaround; small, focused PRs with clear verification get reviewed fastest.
- **Agent-assisted code:** AI-assisted contributions are welcome when the author understands the change, keeps the diff minimal and spec-aligned, and includes reproducible verification (tests, strict Javadoc, and mutation checks where applicable).
- **No host-JVM target execution:** never bypass the interpreter by executing target bytecode directly on the host JVM.

## Need help?

If you have questions about the codebase, algorithms, or contribution process, open an issue and tag it as a question.
