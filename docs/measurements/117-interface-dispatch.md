<!-- Package two, first group of public resolution regressions. -->
# Interface defaults and special calls

[Spec 117](../specs/archive/06-bytecode-hardening/117-interface-dispatch.md) follows merged PR #180 at
`c14b5141940d4402a4a43a23b483f6839df2321c`. The 107 historical cases come from
`calibration49044892743/census/outstanding-mutants.csv` at
`7a5316bb900af804862df3d9349ba343c8e17547`. The four source files match that revision.

| Original owner | Survived | Uncovered |
| --- | ---: | ---: |
| BytecodeHierarchy | 36 | 32 |
| BytecodePlatform | 27 | 2 |
| BytecodeMethod | 8 | 1 |
| BytecodeProgram.FieldId | 1 | 0 |

FieldId owns declaration ordering by descriptor. The selectors are BytecodeHierarchy,
BytecodePlatform, `BytecodeMethod*` and `BytecodeProgram$FieldId` in
`dev.samhb.interleave.bytecode`. The wildcard includes the nested method records.
The shared [inventory](mutation-hardening-inventory.csv) retains all 232 earlier rows.

## Public witnesses

Seven tests exercise the public loader. The setup fixtures throw if the selected
method returns the wrong value. The rejection fixtures check the linkage family and
specific diagnostic so an unrelated rejection cannot satisfy them.

| Case | Distinguishing observation |
| --- | --- |
| Root and Child both define read | Both virtual and class super calls return 2 from Child |
| Left and Right both define read | Conflict identifies both owners without assuming iteration order |
| Child redeclares read abstract | Root's default cannot satisfy the concrete receiver |
| Unrelated abstract and concrete peers | The only default returns 2 without a conflict |
| Child inherits Root's default | Child.super returns 1 despite an override returning 2. Naming Root directly fails |
| Current or unrelated class | Current-class special call returns 2. Naming Other fails |
| Private interface helper | Its own interface can call it directly and obtain 4 |

For the three stale implementations, remove the same explicit override from the
compiled receiver. For special calls, preserve the descriptor and stack effect.
Separate prospective controls ran outside Gradle test discovery. PIT 1.30.0 generated
and the JDK verified each exact mutation before running an isolated test against it.
All seven controls passed. The probes produced assertion failures for 33 identities.

## Four surviving operations

The indexes below identify operations within the named method. The inventory retains
full descriptors, operators and ordered blocks. Both proofs apply to one mutation at
a time, including rejection paths.

- **interfaceMethod 27, equivalent.** Removing the Object name comparison forces the
  ordinary interface flag check for Object. Every constructed hierarchy already has
  trusted java/lang/Object from BytecodePlatform. The loader reserves java/ names,
  so even malformed applications cannot replace it. If bootstrap metadata is
  unavailable, construction already fails before selection. The trusted Object
  declaration has no ACC_INTERFACE flag. Reading its flags from the frozen model
  performs no application loading, candidate insertion or other observable change.
  All other names follow the same path.
- **special 57, equivalent.** The first caller equality test becomes false. Distinct
  names still take the same assignability test. For equal non-null internal names,
  assignable immediately returns true on equality, before metadata or cache access.
  The second equality test is intact and returns the same resolved declaration.
  Constructors, private methods and interface owners return or fail earlier.
- **interfaceMethod 35, unresolved.** Replacing AND with OR admits non-interface
  declarations into the candidate scan. Audit class-chain precedence across method,
  dispatch and special, including malformed hierarchies, before claiming equivalence.
- **interfaceMethod 56, unresolved.** Changing flags >= 0 to flags > 0 drops exactly
  zero flags. Check forged interface declarations through admission and verification.
  Java source restrictions alone cannot settle this case.

## Paired results

| Scoped PIT | Identities | Killed | Survived | Uncovered |
| --- | ---: | ---: | ---: | ---: |
| Merged baseline | 561 | 456 | 70 | 35 |
| With seven tests | 561 | 489 | 60 | 12 |

All 456 inherited kills held. Ten survivors and 23 uncovered mutations became kills,
exactly matching the isolated assertion failures. No other status changed and no
timeout or error occurred. All 345 production, 25 harness and 386 inherited test
class files matched byte for byte. Only BytecodeInterfaceDispatchTest was added.

Of the 107 original package cases, BytecodePlatform.constructible indexes 17 and 26
were already killed on main. Including those two gives **35 killed, 2 equivalent and
70 unresolved**. The two equivalents remain visible as survivors. The 70 include
the two open interface cases above and 68 outside this group. Across both packages
the inventory now has 339 rows covering 235 kills, 34 equivalents and 70 open cases.

The sibling directory `interleave-117-evidence` retains `historical.json`, the
baseline and candidate hierarchy XML reports, compiled input maps, `probes.json`,
per-mutant logs, bytecode inspections and `input-and-report-comparison.json`.
The independent reader checked all seven witnesses and both proof arguments.
Local PIT took 6m 4s and 5m 41s. These timings do not establish a speedup. Production,
operators, covering-test policy, harness, thresholds and timeouts are unchanged.
Browser checks do not apply to this Java test and documentation change. Full remote
acceptance and the 150-minute reference goal remain unverified.
