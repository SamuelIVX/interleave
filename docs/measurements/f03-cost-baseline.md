<!-- F03 fresh cost baseline and F04 copy-once verification at v0.2.0 (0682c8f). -->
# F03/F04 — Bytecode cost baseline and copy-once scratch verification

## Environment and baseline

- **Source baseline:** `0682c8f` (`v0.2.0` tag)
- **JDK:** OpenJDK `26.0.2.1+1-7` (`Mac OS X/aarch64`)
- **Heap:** `-Xms512m -Xmx512m`
- **`profileBytecode` / `profileBytecodeHeap` GC:** `-XX:+UseSerialGC -XX:MarkSweepDeadRatio=0` (2 warmups, 3 alternating-order repetitions per fixture/mode; correctness-gated against `BytecodeInstructionOracle`)
- **Allocation/JFR probe:** `ThreadMXBean.getCurrentThreadAllocatedBytes()` (3 warmups, 5 repetitions, median reported) + JDK Flight Recorder `profile` configuration (`80`–`120` iterations per fixture in `BATCHED` mode)

Note on `F02`: full-reference mutation calibration remains **Pending**. Run `45942608351` (PR #145)
passed at 7,094 affected mutants *before* bytecode milestones 94A–101; subsequent post-101
full-reference runs `47980590442` and `48483560372` both timed out at the 180-minute cap.

## Saved `profileBytecode` / `profileBytecodeHeap` baseline (`0682c8f`)

| Fixture | Mode | States | Transitions | Opcodes | Encoding (ms, med) | Elapsed (ms, med) | Heap delta (B, med) | Sharing trav. |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| `lost-update` | REFERENCE | 140 | 246 | 178 | 1.91 | 6.48 | 97,456 | 1 |
| `lost-update` | BATCHED | 60 | 98 | 102 | 0.36 | 1.78 | 44,408 | 1 |
| `two-lock` | REFERENCE | 475 | 866 | 762 | 2.09 | 4.72 | 479,040 | 1 |
| `two-lock` | BATCHED | 116 | 196 | 374 | 0.55 | 1.72 | 124,280 | 1 |
| `cyclic-publication` | REFERENCE | 147 | 266 | 203 | 0.65 | 2.22 | 143,520 | 22 |
| `cyclic-publication` | BATCHED | 55 | 94 | 129 | 0.31 | 1.53 | 56,632 | 16 |
| `aliased-array` | REFERENCE | 98 | 175 | 133 | 0.35 | 1.01 | 86,880 | 22 |
| `aliased-array` | BATCHED | 35 | 58 | 83 | 0.23 | 0.93 | 33,368 | 16 |

Encoding accounted for only ~15–33% of elapsed search time across `BATCHED` fixtures, motivating
direct allocation/CPU profiling before any optimization.

## Ranked cost findings (`0682c8f` before `F04`)

In addition to the four checked-in fixtures above, two targeted workloads were profiled:
- `arith-batch`: two actors executing 6-iteration local arithmetic loops before updating `x`.
- `check-heavy`: two actors mutating a 16-element `int[]` with an `@Check(when=Check.When.ALWAYS)` observer scanning the array.

### Reproduction procedure and targeted fixture sources

1. Baseline `profileBytecode` / `profileBytecodeHeap` (JDK 26):
   ```sh
   ./gradlew --max-workers=1 -PpitestThreads=1 profileBytecode profileBytecodeHeap -PprofileFork=f03-baseline
   ```
2. Allocation & JFR probe: run an external package-private harness on `build/classes/java/main:build/classes/java/test:build/resources/test` plus `junit-jupiter-api` / `opentest4j` (for `BytecodeFixtures`) with `-Xmx512m -Xms512m`, measuring `com.sun.management.ThreadMXBean.getCurrentThreadAllocatedBytes()` (3 warmups, 5 repetitions, median reported) and recording `jdk.jfr.Configuration.getConfiguration("profile")` over `120` iterations of the four checked-in fixtures and `80` iterations of the two targeted workloads in `BATCHED` mode. Classify `jdk.ObjectAllocationSample` (weighted by `weight`) and `jdk.ExecutionSample` by first matching stack frame (`BytecodeState.copy`/`ObjectValue.copy`/`Execution.copy`/`Frame.copy` → `STATE_COPY`, `canonical` → `CANONICAL_ENCODE`, `OpcodeExecutor.probe` → `OPCODE_PROBE`, `OpcodeExecutor.step`/`stepOwned` → `OPCODE_STEP_OTHER`, etc.).

Targeted `arith-batch` fixture source:
```java
@Model public class Fixture {
    public int x;
    public Fixture() {}
    @Actor(id=0) public void actor0() {
        int a = 1;
        for (int i = 0; i < 6; i++) {
            a = a * 3 + i;
            a = a ^ (i + 5);
            a = a + (i * 2);
        }
        x = x + a;
    }
    @Actor(id=1) public void actor1() {
        int b = 2;
        for (int i = 0; i < 6; i++) {
            b = b * 5 + i;
            b = b ^ (i + 7);
            b = b + (i * 3);
        }
        x = x + b;
    }
}
```

Targeted `check-heavy` fixture source:
```java
@Model public class Fixture {
    public int[] data = new int[16];
    public int sum;
    public Fixture() {}
    @Actor(id=0) public void actor0() {
        data[0] = 1;
        data[1] = 2;
        sum = data[0] + data[1];
    }
    @Actor(id=1) public void actor1() {
        data[2] = 3;
        data[3] = 4;
        sum = sum + data[2];
    }
    @Check(when=Check.When.ALWAYS)
    public boolean checkAll() {
        int total = 0;
        for (int i = 0; i < data.length; i++) {
            total += data[i];
        }
        return total >= 0;
    }
}
```

JFR allocation buckets (`BATCHED`, total sampled: `7,736,839,880 B`, `107` CPU samples):

| Bucket | Allocation (B) | Share | CPU samples | Share |
|---|---:|---:|---:|---:|
| `STATE_COPY` | 5,635,321,120 | **72.8%** | 43 | **40.2%** |
| `OPCODE_STEP_OTHER` | 1,463,510,856 | **18.9%** | 25 | **23.4%** |
| `OBSERVATIONS_EVALUATE` | 524,214,496 | 6.8% | 1 | 0.9% |
| `OPCODE_PROBE` | 71,420,208 | 0.9% | 14 | 13.1% |
| `CANONICAL_ENCODE` | 32,954,800 | 0.4% | 17 | 15.9% |
| `OTHER` / `CHECKS` / `SHARING` | 9,418,400 | 0.1% | 7 | 6.5% |

**Verdict for `F04`:** justified. `OpcodeExecutor.step` called `parent.copy()` on every single
opcode even inside `BytecodeScheduler.advance` batches and `BytecodeChecks.evaluate` private
observer scratch.

## `F04` change and verification

1. Retained `OpcodeExecutor.step(program, parent, owner)` as the copy-isolating reference seam.
2. Extracted `OpcodeExecutor.stepOwned(program, state, owner[, choice])` operating directly on
   exclusively owned scratch state.
3. Updated `BytecodeScheduler.advance` to copy `parent` once per batch (capturing pre-operation
   `phase` and `instructions` before mutation and passing the already-computed `probe`), and
   `BytecodeChecks.evaluate` to step directly on its private per-check `scratch`.
4. Replaced `state.executions.values().stream().anyMatch(...)` in the extracted
   `requirePrefixActive` helper with a plain loop (JFR revealed that stream alone allocated
   `763,922,048 B`, 35.2% of post-copy allocations).

### Before vs after (`ThreadMXBean` medians, exact same states/transitions/opcodes)

| Fixture | Mode | Baseline alloc (B) | After F04 (B) | Alloc delta | Baseline (ms) | After F04 (ms) | Time delta |
|---|---|---:|---:|---:|---:|---:|---:|
| `lost-update` | BATCHED | 888,536 | 736,096 | **-17.2%** | 1.09 | 1.24 | noise |
| `two-lock` | BATCHED | 2,480,064 | 1,846,144 | **-25.6%** | 1.28 | 1.24 | -3.6% |
| `cyclic-publication` | BATCHED | 1,265,264 | 1,003,688 | **-20.7%** | 0.94 | 0.79 | **-15.2%** |
| `aliased-array` | BATCHED | 679,232 | 544,464 | **-19.8%** | 0.40 | 0.37 | -7.5% |
| `arith-batch` | BATCHED | 5,152,576 | 1,271,504 | **-75.3%** | 0.94 | 0.51 | **-45.4%** |
| `check-heavy` | REFERENCE | 305,956,112 | 44,901,232 | **-85.3%** | 39.38 | 15.60 | **-60.4%** |
| `check-heavy` | BATCHED | 92,254,400 | 13,335,728 | **-85.5%** | 11.53 | 4.38 | **-62.0%** |

JFR summary after `F04` (`BATCHED`, total sampled: `1,621,760,416 B`, `51` CPU samples):
- Total sampled allocations: `7.74 GB` → `1.62 GB` (**-79.0%**)
- `STATE_COPY`: `5.63 GB (72.8%)` → `16.22 MB (1.0%)`
- `OPCODE_STEP_OTHER`: `1.46 GB (18.9%)` → `22.50 MB (1.4%)`
- Remaining top allocators: `CANONICAL_ENCODE` (61.3%) and `OPCODE_PROBE` (35.1%).
- CPU samples: `107` → `51` (**-52.3%**).

### Post-PR #232 follow-up (`a1fd130`)

Removing the `Stream` and `Set.of("start", "join")` allocations in `OpcodeExecutor.probe` and
pre-sizing `ByteArrayOutputStream(512)` in `BytecodeState.canonicalBytes` reduced total JFR sampled
allocations further from `1.62 GB` to **`0.835 GB`** (**-48.5%** on top of `F04` / **-89.2%**
cumulative vs. `0682c8f`): `OPCODE_PROBE` fell `569.3 MB → 15.7 MB` (**-97.2%**),
`CANONICAL_ENCODE` fell `993.5 MB → 436.3 MB` (**-56.1%**), `check-heavy` (`BATCHED`) fell
`13.34 MB → 7.74 MB`, `arith-batch` (`BATCHED`) fell `1.27 MB → 0.92 MB`, and CPU samples fell
`51 → 45` (**-57.9%** cumulative).

## Contract and responsibility audit

Inventory scope: `98` Java files in `src/test/java/dev/samhb/interleave/bytecode/` (`90` `*Test.java`
suites plus `8` shared fixtures/oracles/measurement runners).

| Responsibility group | Representative suites | Contract protected | Consolidation verdict |
|---|---|---|---|
| Admission, verification & diagnostics | `BytecodeAdmission*`, `BytecodeInput*`, `BytecodeDeclarationTest`, `BytecodeEntryDeclarationTest`, `BytecodeFieldDeclarationTest`, `BytecodeAccessVerificationTest`, `BytecodeMonitorVerificationTest`, `BytecodeDiagnosticsTest`, `BytecodeMetadataDiscoveryTest`, `BytecodeLimitsTest` | Distinct malformed/boundary rejections, exact diagnostic identities, and per-component resource ceilings | **Retain all** (negative boundaries and diagnostic contracts differ per phase; known minor overlap in `BytecodeLimitsTest` already noted in `bytecode-follow-ups.md` does not warrant deletion) |
| Loader, hierarchy & library analysis | `BytecodeLoader*`, `BytecodeLibrary*`, `BytecodeResolutionTest`, `BytecodeLinkageSelectionTest`, `BytecodeArtifactIdentityTest`, `BytecodePreflightContractTest`, `BytecodeClinitTest` | Allocation-flow/budget proofs (`F05`), `<clinit>` allowlist (`E1`), linkage selection, and artifact identity | **Retain all** (distinct soundness proofs and budget exhaustion gates) |
| Compiler constructs & language subset | `BytecodeCompilerMatrixTest`, `BytecodeEnumTest`, `BytecodeRecordTest`, `BytecodeTypeSwitchTest`, `BytecodeLambdaTest`, `BytecodeConcatTest`, `BytecodeDispatchTest`, `BytecodeInterfaceDispatchTest`, `BytecodeCollectionsTest`, `BytecodePlatformTest`, `BytecodeIntrinsic*` | Target-release class-file emission (17/21/26), `F06` constructs, `F07` collections, and intrinsic contracts | **Retain all** (each targets distinct emitted bytecode or descriptor contracts) |
| Execution, memory, concurrency & oracles | `BytecodeOpcode*`, `BytecodePrimitive*`, `BytecodeExecutionTest`, `BytecodeEventTest`, `BytecodeConcurrencyTest`, `BytecodeException*`, `BytecodeThrowableBoundaryTest`, `BytecodeResourceTest`, `BytecodeHeap*`, `BytecodePublicationTest`, `BytecodeSharingTest`, `BytecodeWaitNotifyTest`, `BytecodeDynamicThreadsTest`, `BytecodeAtomic*`, `BytecodeCasLoopTest`, `BytecodeWiderAtomicsTest`, `BytecodeBatchingOracleTest`, `BytecodeDifferentialFuzzTest`, `BytecodeGeneratedTest`, `BytecodeInstructionOracle` | Single-opcode vs. batched equivalence, root-loss/sharing history, `F08` wait/notify, `F09` dynamic threads, `F11` SC atomics, independent instruction enumeration, and differential fuzzing | **Retain all** (independent oracles must not merge into production helpers; generated/fuzz cases protect different invariants) |
| Reduction & approximate search | `BytecodeDpor*`, `BytecodeCbs*`, `BytecodeBitstate*`, `BytecodeStaticPorTest`, `BytecodeSearchContractTest`, `BytecodeEncodingTest` | `F10` atomic DPOR summaries & fallback, CBS preemption bounds, bitstate precision caveats, and `F12` static POR / symmetry eligibility | **Retain all** (distinct strategy-product and reduction-preservation proofs) |
| Consumers, replay & evidence transport | `BytecodeReleaseTest`, `BytecodeAtomicReleaseTest`, `BytecodeBitstateReleaseTest`, `BytecodeCbsReleaseTest`, `BytecodeDporReleaseTest`, `BytecodeHeapReleaseTest`, `BytecodeLibraryReleaseTest`, `BytecodeReplay*`, `BytecodeEvidenceBoundaryTest`, `BytecodeResultTransportTest`, `BytecodeRuntimeBoundaryTest`, `BytecodeSnapshotProjectionTest`, `BytecodeTextBoundaryTest`, `BytecodeValueBoundaryTest` | Packaged CLI/JAR compatibility, strict replay, JSON schema/evidence ownership, and visualizer-facing contracts | **Retain all** (external consumer boundaries; distinct from unit/oracle suites) |
| Fixtures, caching & measurement runners | `BytecodeFixtures`, `BytecodeFixtureCompiler`, `BytecodeFixtureCacheTest`, `BytecodeOracleCompiler`, `BytecodeOracleCacheTest`, `BytecodeMeasurementTest`, `BytecodeHeapMeasurementTest`, `BytecodeLoaderMeasurement`, `BytecodeOracleMeasurement`, `BytecodeInputProbe`, `BytecodeWorkProbe` | Independent oracle compilation/reuse (`F01`), correctness-gated SerialGC measurement harnesses (`94B`/`95`/`F03`), and mutation-harness probes | **Retain all** (opt-in `main` runners stay out of ordinary test execution) |

**Audit outcome:** No whole bytecode test suite is proven redundant. Considered and rejected: merging
independent oracles (`BytecodeInstructionOracle`, `BytecodeBatchingOracleTest`, `BytecodeDporOracleTest`,
`BytecodeCbsOracleTest`), dropping compiler targets from `BytecodeCompilerMatrixTest`, and pruning
negative admission boundary tests.

## Caveats

- All timings above are single-machine macOS/aarch64 micro-measurements (`~0.4–40 ms` per run);
  small-fixture millisecond deltas include JVM scheduling noise.
- No production semantics, canonical state bytes, fuel accounting, sharing history, or test
  coverage changed.
