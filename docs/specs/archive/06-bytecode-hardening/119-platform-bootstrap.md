<!-- Trusted class resource loading and independent first-load verification. -->
# Platform metadata bootstrap

[Spec 118](118-resolution.md) found 25 open mutations in platform startup. A JVM
with a populated cache masked 21 failures that appeared in isolation. Exercise the
real loader on a fresh cache without invalidating another caller's metadata.

## Ownership and behavior

Keep BytecodePlatform.metadata() as the only production entry to the trusted
closure. All production callers share one reader bound to Object's java.base
module. An independent package-private reader owns its own volatile snapshot and
resource opener. Tests can supply missing or unreadable resources to an isolated
instance. No caller can replace the production reader through this interface.

- Read the same admitted roots and follow superclass and interface edges. Resolve
  each unique class resource once per traversal. Close every opened stream.
- Publish only the complete immutable result. Reuse it on subsequent sequential
  calls. As before, concurrent first callers may independently construct complete
  snapshots. No lock or exactly-once guarantee is added.
- Preserve METADATA diagnostics including the failing internal name. A failed
  first attempt must allow a fresh attempt. Do not cache partial results.
- Keep admission, construction and intrinsic policy separate from metadata
  availability. Never consult the target classpath for trusted resources.

## Evidence

Use the same selectors, operators, eligible tests and limits as Spec 118.
Demonstrate assertion failures for exact successor mutations, preserve the original
[identities](../../../measurements/mutation-hardening-inventory.csv) and account for
all changed operations including the cached return. Verify production metadata
against the earlier trusted-image facts and check simultaneous first reads.
Run the integrated build, strict Javadoc, browser compatibility and independent
and CodeRabbit reviews. See the [measurement record](../../../measurements/119-platform-bootstrap.md).
