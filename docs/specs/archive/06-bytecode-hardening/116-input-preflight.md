<!-- Public preflight regressions closing the approved original loader/input allocation. -->
# Input preflight and loader/input package closure

Continue the approved hardening sequence after [Spec115](115-loader-closeout.md).
`CONTEXT.md` retains vocabulary ownership. Preserve production behavior, existing tests,
operators, all eligible covering tests, harness, thresholds and timeouts. Use the agreed
public `BytecodeProgramLoader.load` boundary and isolated Developer worktree.

## Contracts

Add twelve tests in `BytecodePreflightContractTest`, using the existing Class-File API
custom-attribute fixture pattern and real compiled class files. Assert public categories,
distinguishing explanations and absent preflight instruction locations. Include accepted
controls; never load or execute target classes on the host.

- Nested annotation values share the inclusive depth32 bound with array values. Accept
  depths31/32 and reject33 before the JDK recursively decodes the value tree.
- Attribute extents/names reject at their own boundary, including a name index exactly
  equal to the constant-pool count. Zero-length standard/extension attributes remain valid.
- Recognized containers consume their declared body; invalid ordinary/default element
  tags and Code outside a method retain their first preflight diagnostic.
- Type annotations preserve one-, two- and three-byte target information and both bytes
  of nonempty path entries. Use actual superclass, formal-parameter, cast and array-field
  contexts; independently inspect emitted target metadata and cast offsets.
- Invalid pool tags, oversized UTF extents and trailing class bytes retain bounded
  preflight diagnostics rather than escaping as null or cursor exceptions.

## Inventory and verification

Extend the [single inventory](../../../measurements/mutation-hardening-inventory.csv) with
the historical23 BytecodeInput identities from the approved-plan census revision
`7a5316bb900af804862df3d9349ba343c8e17547`. Validate unchanged source/full identities.
Preserve all209 existing rows, original anchors and proof owners. Distinguish the two
preflight cases already killed before this bundle from actual new kills.

Measure fresh merged main before adding eligible test inputs. First inspect the complete
preflight/numeric population; then verify the entire loader/input population together:
`BytecodeInput*`, `BytecodeLoader`, `BytecodeLoadException`. Repeat that same complete
population after integration, preserving every identity and inherited kill. Freeze source
and compiled maps, demonstrate exact pinned-PIT assertion failures, run full build/tests,
strict Javadoc and applicable independent/CodeRabbit review.

The [ledger](../../../measurements/116-input-preflight.md) owns measured results and provenance.
Only validated dispositions can close the original232-case first hardening package.
The other eight packages, separate CLI follow-up and full-reference/four-shard calibration
remain outside this PR. The150-minute goal and180-minute cap remain unchanged; claim no
runtime improvement from these test changes.
