<!-- Spec101 pinned external verification: finite observed compatibility, not unrestricted equivalence. -->
# Spec101 — pinned JPF compatibility and common-outcome comparison

## Result and provenance

**The finite compiler probes and common lost-update/deadlock comparison pass.** This is actual
execution evidence, not an inference from a class-file parser or the older master-branch wiki.
It satisfies this experiment's compatibility requirement; it does not establish whole-language,
Java Memory Model or complete Spec101 acceptance. Fresh integrated/mutation/consumer gates remain
owned by the [Spec101 implementation ledger](101-bytecode-bitstate.md).

The experiment pins `javapathfinder/jpf-core`'s `java-17` branch at
`6964d9b27065a778b988ebf619e8c66b9a797ec5` (2026-07-24, record-component generic signatures and
`Class.isRecord` fix). The upstream [build configuration](https://github.com/javapathfinder/jpf-core/blob/6964d9b27065a778b988ebf619e8c66b9a797ec5/build.gradle)
targets Java17 and its [CI configuration](https://github.com/javapathfinder/jpf-core/blob/6964d9b27065a778b988ebf619e8c66b9a797ec5/.github/workflows/simple_build.yml)
uses JDK17. The [pinned wrapper](https://github.com/javapathfinder/jpf-core/blob/6964d9b27065a778b988ebf619e8c66b9a797ec5/gradle/wrapper/gradle-wrapper.properties)
selects Gradle8.4. These primary sources identify the candidate setup; the executions below establish
its observed compatibility.

Local host: Darwin arm64. Interleave base: PR158 merge
`0dda70874b3654ecd3f6da4c0bd33fb1cf7599eb`; the committed harness was also run against the compiled
in-progress Spec101 candidate. The report records SHA256 for every checker class/jar actually used,
so this observation is distinct from a later final-candidate run.

| Component | Actual value |
|---|---|
| JPF host | Temurin OpenJDK17.0.21.1+2, isolated external directory |
| Fixture/compiler JVM | OpenJDK javac26.0.2.1 |
| JDK17 archive | `OpenJDK17U-jdk_aarch64_mac_hotspot_17.0.21.1_2.tar.gz` |
| Archive SHA256 | `2a88ccb044a8fb00957be93245da6357c11b55717511509d147cbcc5d93b2109` |
| Build | `JAVA_HOME=<isolated17> ./gradlew --max-workers=1 -PpitestThreads=1 --no-daemon buildJars` |
| Actual build result | Successful in12s;17 tasks executed; upstream tests were compiled where required, not run as a complete upstream suite |
| Runtime process bounds | `-Xmx512m`,30 seconds per subprocess, explicit JPF depth limit2000 |
| Search constraints | Zero for every accepted probe and both common comparisons |

The [official pinned Temurin archive](https://github.com/adoptium/temurin17-binaries/releases/download/jdk-17.0.21.1%2B2/OpenJDK17U-jdk_aarch64_mac_hotspot_17.0.21.1_2.tar.gz)
was obtained through Adoptium's asset metadata and checked against the published SHA256 before
extraction. No global JDK installation, user JPF site configuration or Interleave dependency changed.
The local JPF runtime warned about an orphan `Unsafe.getUnsafe` native peer; searches still completed
with the expected observations and zero constraints. The warning is preserved in raw logs.

## Probe before choosing the common compiler release

`ClassFile.parse` in the [pinned upstream parser](https://github.com/javapathfinder/jpf-core/blob/6964d9b27065a778b988ebf619e8c66b9a797ec5/src/main/gov/nasa/jpf/jvm/ClassFile.java)
reads major/minor numbers without a release-rejection check. Consequently parsing alone does not
prove support for either old or new compiler constructs. The experiment compiled real sources with
JDK26 `javac --release 17`, `--release 21` and `--release 26`, then executed each through pinned JPF.
Only after these probes passed was release17 selected for the common actor fixtures. Interleave's
Java17 input floor was never lowered.

| Executed construct | Release17 / major61 | Release21 / major65 | Release26 / major70 |
|---|---|---|---|
| Small arithmetic/branch main | Pass | Pass | Pass |
| String switch | Pass | Pass | Pass |
| Enum construction/ordinal | Pass | Pass | Pass |
| Primitive array clone/alias separation | Pass | Pass | Pass |
| Private nestmate call | Pass | Pass | Pass |
| Compiled assertion | Expected AssertionError | Expected AssertionError | Expected AssertionError |
| Interpreted two-resource close | Pass | Pass | Pass |
| Record construction/access through generated toString | Pass | Pass | Pass |
| Pattern switch | Not a non-preview Java17 construct | Pass | Pass |

All26 executions passed their specific probe contracts. Assertion failures are deliberate negative
controls, not normal-completion claims. The harness rejects a mixed population containing an unrelated
failure even if the expected assertion is also present. A successful major70 arithmetic probe promises
neither all Java26 features nor arbitrary bootstraps. Interleave's supported/rejected compiler matrix
is separate: unsupported enum/assertion initialization, records and pattern switches may legitimately
reject under its narrower approved profile even though these JPF probes execute.

## Same actor bytes, explicit adapter differences

The checked-in sources under [tools/jpf](../../tools/jpf) contain common annotated `Fixture` classes
and separate JPF-only `JpfMain` adapters. Both tools consume each exact same release17 `Fixture.class`;
Interleave loads it through `BytecodeProgramLoader` and interprets its setup/actors/checks. The host
JVM executes only the Interleave comparison adapter, never the interpreted fixture.

JPF's adapter creates named threads `actor0` and `actor1`, calls the corresponding fixture methods,
joins them and projects outcomes. For the lost update, it prints the final value and converts the
declared FINAL condition into a driver AssertionError with marker `lost-update`. Thus cross-tool
normalization compares the logical `Fixture.valid()Z` false check, not identical exception classes,
stack locations or raw thread identities. The interpreter's false check remains distinct from an
uncaught actor exception in its own evidence.

JPF's main joiner is excluded from the normalized deadlock relation. Its named actors are mapped
to original actor IDs0/1; an owned monitor and the other actor's blocked-on reference establish each
edge. Multiple JPF snapshots with the same cycle normalize to one relation. The parser does not infer
a deadlock merely from a summary label or fabricate monitor identities.

| Common fixture | Exact class-file SHA256 shared by both tools | Observed normalized outcomes, equal in both tools |
|---|---|---|
| Lost update | `3f78ede43de7f9ea98cb260f69a0c7f5e6becca059422d2a604898213ca6f3f7` | Final shared values `{1,2}`; normal completion at2 and false `Fixture.valid()Z` at1 |
| Two-lock deadlock | `7f90a2e795c966037a579caa2088959a59c444c3e7cf22f0be29b17d6b2015c5` | Normal completion and actor wait cycle `0→1`, `1→0` |

The initial JPF runs reported108 new states/149 backtracks for lost update and164 new states/280
backtracks for the lock fixture. Five JPF deadlock error paths had the same normalized cycle.
These are JPF-specific search statistics, not equal-state-count or performance comparisons. The
initial exact Interleave runs retained one completed and one false-check witness for lost update,
and one completed and one deadlock witness for the lock fixture, with no incomplete prefixes.

The pinned [JPF configuration](https://github.com/javapathfinder/jpf-core/blob/6964d9b27065a778b988ebf619e8c66b9a797ec5/jpf.properties)
uses its own sharedness scheduler, state serializer and garbage collection. JPF also models thread
startup/join, application initialization and selected platform/native behavior. Interleave begins
with fixed actors after interpreted setup, retains namespace/sequence identities without GC, has
per-owner fuel and omits unsupported platform behavior. Its production batching and JPF transition
grouping therefore need not produce matching traces, intermediate local snapshots or scheduling
counts. These finite fixtures allocate only their fixed setup objects, terminate within Interleave's
limits and exercise plain SC reads/writes or monitors; the comparison does not establish broader
weak-memory, allocation-bound or JDK equivalence.

## Reproducible harness and recorded evidence

[tools/jpf_probe.py](../../tools/jpf_probe.py) is a local verification harness, not production search.
It accepts explicit paths to an already built pinned JPF checkout, JDK17, JDK26 compiler/runtime,
Interleave classpath and an owned output directory. It performs no downloads, builds, installation
or global configuration changes. The bundled [manifest](../../tools/jpf/manifest.json) enforces the JPF revision and tool major versions;
its three `jdk17_*` distribution/archive fields record historical provenance of the original local
experiment and are not verified installation pins. A different supplied Java17 build is permitted
and its actual version is recorded; acceptance does not claim that it came from that archive.
the [configuration](../../tools/jpf/comparison.jpf) enables multiple-error search and an explicit
depth limit. The output includes source digests, checker class/jar digests, JPF jar digests, all probes,
common class hashes and both normalized observation dictionaries.

The harness checks the exact JPF revision and clean tracked sources, checks actual tool major
versions, and verifies the runtime's reported revision. Exit code zero alone never proves a JPF
search completed. Truncation, constraints or unexpected exceptions fail acceptance; unavailable
inputs/toolchains and process timeouts record `status: blocked`. An incompatible common release
cannot silently fall back below17. Semantic disagreement records `status: failed`. `status: accepted`
applies only to this finite experiment, not the whole selected roadmap.

After obtaining the pinned source/toolchain and building JPF with the command above, run from the
Interleave repository root, supplying actual paths:

```sh
python3 -B tools/jpf_probe.py \
  --jpf-home "$JPF_CHECKOUT" \
  --jdk-home "$JPF_JAVA_HOME" \
  --compiler-home "$JPF_COMPILER_HOME" \
  --interleave-classpath "$INTERLEAVE_COMPARISON_CP" \
  --output "$JPF_EVIDENCE_DIR"
python3 -B tools/test_jpf_probe.py
```

The classpath is the freshly built checker classes or jar plus its Gson runtime dependency; it is
not the target fixture classpath. The harness compiles the target fixtures itself and supplies those
same target bytes separately to each checker. Run one heavy local job at a time. A later final-candidate
rerun should use a new output directory so previous raw observations remain intact.

Actual local evidence is outside the repository at the sibling `interleave-101-evidence` directory:
`jpf-build.log`, `jpf-probes.json`, `jpf-comparison-*.log`, initial `interleave-comparison-*.json`, and
the committed harness's `committed-harness/comparison.json` with its individual logs. The committed
harness completed with `status: accepted`, all26 probe contracts and both expected common outcome
sets. Its class hashes match the initial experiment byte-for-byte. Five small Python tests of
normalization/provenance also pass; their synthetic text is explicitly not execution evidence.

No complete upstream JPF suite, JPF performance benchmark, exhaustive cross-tool language mapping or
weak-memory comparison was run. Reuse of these finite outcomes cannot replace Spec101's separate
zero-collision product proof, consumer checks or fresh paired mutation acceptance.

## First candidate revalidation before review follow-ups

After the final Spec101 integrated build (2,325 Java entries, no failures/errors/skips), the committed
harness was rerun with the command above into `interleave-101-evidence/final-candidate-jpf`. It emitted
`status: accepted`; all26 probes and both normalized comparisons passed. The actual checker class/jar
digests are retained in that record. Both common Fixture.class SHA256 values remain identical to the
initial experiment. This candidate record is distinct from the earlier base/in-progress runs and
does not replace fresh paired remote build/mutation acceptance.

## Post-review candidate revalidation

The reviewed harness now keeps stderr in diagnostic logs while parsing only adapter stdout as JSON.
It checks the supplied checker classpath and JPF jar hashes again before accepting evidence; inputs
must remain immutable during the experiment. An end hash check catches accidental rebuilds, not
adversarial replacement-and-restoration races. Seven Python checks cover normalization, provenance
and stream separation.

After the post-review integrated build (2,326 Java entries;63 Python checks), the harness was rerun into
`interleave-101-evidence/reviewed-candidate-jpf`. Status is accepted, all26 probes and both comparisons
pass, and checker_inputs_verified_unchanged is true. Javadoc formatting changed debug metadata in
the lost-update class; its new SHA256 is
`7c4c3a148143909865d5a0d6e7437f4ad460aedc52f7fd61b651a40239e9d69c`.
The deadlock class remains
`7f90a2e795c966037a579caa2088959a59c444c3e7cf22f0be29b17d6b2015c5`.
Within each experiment both tools load the identical common class. Earlier hashes/records above
remain historical observations, not claimed identities for the revised source. Normalized expected
outcomes remain unchanged. No complete upstream suite or performance/JMM equivalence is claimed.


## PR159 remote-review revalidation

The harness now rejects any failed required probe before entering comparisons and verifies each
Interleave lost-update trace's outcome/value association (completion at2, false check at1).
The two added synthetic regressions bring the harness unit suite to nine; full Python checks total65.
Archive distribution, URL and SHA256 fields in the manifest are historical original-experiment
provenance, not enforced installation pins. The JPF revision and actual tool major checks remain
enforced, and reports preserve the supplied tool version strings.

After the review/CI repair's integrated build (2,327 Java entries, zero failures/errors/skips), the
actual harness rerun into `interleave-101-evidence/pr159-reviewed-jpf` completed with `status: accepted`:
all26 probe rows accepted, both normalized comparisons equal, and checker_inputs_verified_unchanged
true. The supplied JDK was the same Temurin17.0.21.1+2 used previously; no claim is made that the
portable harness authenticated its installation against the archived distribution. Previous records
remain historical. Fresh complete paired remote mutation acceptance remains pending.
