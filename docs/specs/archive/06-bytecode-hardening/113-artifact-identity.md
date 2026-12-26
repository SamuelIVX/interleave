<!-- Public artifact manifest vectors, metadata closure and evidence ordering hardening. -->
# Artifact identity and metadata closure

Continue the approved loader/input work after [Spec112](112-reference-admission.md).
`CONTEXT.md` retains vocabulary ownership. Use the approved public loader, runner and
evidence boundaries; introduce no production seam, dependency or policy change.

## Contracts

- `artifactDigest()` authenticates the exact sorted admitted application manifest and
  semantic profile. Fixed Java17 class-byte vectors lock the existing framing: modified
  UTF profile string, big-endian class count, then each UTF-8 internal name and class byte
  payload with separate big-endian lengths. Include base `BYTECODE-SC-5` and additive
  atomic `BYTECODE-SC-6` vectors.
- Compute expected hashes outside the Java tests. Cross-check two independent manifest
  encodings and the resulting SHA-256 with OpenSSL. Commit fixed bytes as documented
  Base64 test data and assert literal expected digests; do not reproduce the production
  serializer or depend on current javac output in the golden assertions.
- A fresh load observes changed metadata-only bytes; a previously loaded program retains
  its frozen identity. Directory path, file creation order and unreachable files do not
  enter the admitted manifest.
- A referenced nested class requires its separate nest host and that host's metadata
  closure. Host byte changes affect identity; missing host bytes retain the metadata
  diagnostic without an invented instruction position.
- Header lengths seven, eight and nine distinguish early header rejection from truncated
  metadata preflight. Numeric-pool initializers retain the explicit unsupported-initializer
  category and real initializer location instead of a raw null dereference.
- Public check identities and first failing-check evidence use canonical names, regardless
  of declaration order, for both ALWAYS and FINAL timing groups.

Add eight tests in `BytecodeArtifactIdentityTest`, preserving existing compiled regressions.
Separate assertion-failing semantic probes from limited passing controls for written
equivalence arguments. A passing probe is never an equivalence proof.

## Acceptance and disposition

Measure fresh merged main before altering eligible compiled tests. Retain the complete
same `BytecodeLoader` + `BytecodeLoadException` population, every operator and all eligible
tests. Preserve all inherited kills and exact IDs; freeze source and compiled maps.

The [ledger](../../../measurements/113-artifact-identity.md) records results and full supported-
domain arguments for three new equivalent cases: the fixed unbuffered digest stream's flush,
and constant replacements in the homogeneous check-owner and check-descriptor comparators. Keep their raw PIT statuses
and configured operators; award neither kill credit nor exclusion. Retain the earlier
identifier-advancement proof and the [single inventory](../../../measurements/mutation-hardening-inventory.csv).
Unresolved cases stay visible. Fresh paired CI and final full-reference/shard calibration
remain separate; local scoped feedback establishes neither speedup nor package completion.
