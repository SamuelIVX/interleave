# Bytecode Diagnostics Reference

Stable codes and actionable remedies for `UNSUPPORTED` and `LIMIT` diagnostics thrown by `BytecodeLoadException` (cataloged in `BytecodeDiagnostics.java`).

> For the broader supported Java profile, see [guides/bytecode-authoring.md](guides/bytecode-authoring.md).

## `UNSUPPORTED` Diagnostics

| Code | Trigger | Remedy |
|---|---|---|
| `BC-UNSUPPORTED-INVOKEDYNAMIC` | `invokedynamic` bootstrap other than concat, `typeSwitch`, or `LambdaMetafactory.metafactory` | Replace custom bootstraps with named methods or classes. |
| `BC-UNSUPPORTED-LAMBDA` | Unsupported `LambdaMetafactory` recipe | Use standard non-adapted `LambdaMetafactory.metafactory` lambdas or method references (no `altMetafactory`, constructor refs, or boxing adaptation). |
| `BC-UNSUPPORTED-TYPE-SWITCH-LABEL` | Unsupported `SwitchBootstraps.typeSwitch` case label | Use `Class`, `String`, or `Integer` case labels in pattern switches; enum or custom dynamic constant labels are rejected. |
| `BC-UNSUPPORTED-CONCAT-OPERAND` | Non-primitive/non-String operand in concat recipe | Convert operands to `String` or primitive values before concatenation. |
| `BC-UNSUPPORTED-CONCAT-SLOTS` | Concat recipe exceeds 200 JVM parameter slots | Split the concatenation into smaller expressions or actor-local `StringBuilder` appends. |
| `BC-UNSUPPORTED-CONCAT-CONST` | Unsupported constant in concat recipe | Use only `String` or primitive constants in concatenation recipes. |
| `BC-UNSUPPORTED-RECORD` | Java `record` metadata attribute | Use a plain `final` class with explicit fields instead of a record. |
| `BC-UNSUPPORTED-METHOD-MODIFIER` | Reachable `native`, `abstract`, or `bridge` method | Replace with a concrete Java method body; native methods are not interpreted. |
| `BC-UNSUPPORTED-PLATFORM-ALLOC` | Platform allocation outside supported constructors | Allocate application classes, supported exception/atomic types, `String`, or actor-local `StringBuilder`. |
| `BC-UNSUPPORTED-ARRAY-OP` | Unsupported array operation | Use primitive/reference load/store/length and proven-local `clone()` only. |
| `BC-UNSUPPORTED-INIT-CAUSE` | Call to `Throwable.initCause` | Pass the cause to a supported exception constructor instead. |
| `BC-UNSUPPORTED-PLATFORM-OP` | Platform method outside Spec 97/100 allowlist | Replace with an application helper or a supported descriptor; no host fallback is allowed. |
| `BC-UNSUPPORTED-FILL-STACK-TRACE` | Application override of `Throwable.fillInStackTrace` | Remove the override; stack-trace APIs are not modeled. |
| `BC-UNSUPPORTED-PLATFORM-META` | Unknown JDK platform class metadata | Remove references to unsupported JDK classes; only the closed `java.base` subset is loaded. |
| `BC-UNSUPPORTED-SECURE-DIR` | Filesystem provider lacks `SecureDirectoryStream` | Use a local filesystem directory implementing `SecureDirectoryStream`. |
| `BC-UNSUPPORTED-CLASS-VERSION` | Preview or non-Java-17–26 class file | Recompile without `--enable-preview` using `javac --release 17` through `26`. |
| `BC-UNSUPPORTED-CLASS-KIND` | Unsupported class kind (enum, record, module) | Use ordinary classes or interfaces. |
| `BC-UNSUPPORTED-CONSTANT-VALUE` | Unsupported executable `ConstantValue` type | Use primitive/`String` constants or initialize inside the fixture constructor. |
| `BC-UNSUPPORTED-CLINIT` | Executable application `<clinit>` | Only straight-line constants, plain `new Object()`, 1D primitive arrays, own-class `PUTSTATIC` (Spec 137), and `javac`'s synthetic `$assertionsDisabled` prefix (Spec 139, `-ea`) are admitted. Move other static init into the fixture constructor. |
| `BC-UNSUPPORTED-COMP-TYPE` | Invalid computation type | No workaround in the current SC profile; ensure bytecode was emitted by `javac` 17–26. |
| `BC-UNSUPPORTED-IMPLICIT-MESSAGE` | Possible `getMessage()` call on an implicit VM fault | Catch a statically typed application exception or avoid calling `getMessage()` on implicit VM faults. |
| `BC-UNSUPPORTED-BUILDER-ESCAPE` | `StringBuilder` cannot be proven actor/setup-local | Keep `StringBuilder` instances actor-local and publish only the immutable `String` result. |
| `BC-UNSUPPORTED-CLONE-SHARED` | Array `clone()` source may be concurrently mutated | Clone only actor-exclusive or read-only-after-setup arrays, or copy elements explicitly. |
| `BC-UNSUPPORTED-OPCODE` | Unsupported reachable JVM opcode | Rewrite using supported Java 17–26 constructs (avoid custom `invokedynamic` outside concat, `SwitchBootstraps.typeSwitch`, and `LambdaMetafactory.metafactory`). |
| `BC-UNSUPPORTED-CLEANUP-ENTRY` | Normal control-flow entry into cleanup handler | Compile standard `try`/`finally` or `synchronized` blocks with `javac`. |
| `BC-UNSUPPORTED-MONITOR-SLOT` | Monitor entry lacks compiler lock-slot wiring | Use `synchronized` blocks or methods emitted by `javac`. |
| `BC-UNSUPPORTED-MONITOR-BRANCH` | Branch bypasses compiler monitor wiring | Use structured `synchronized` blocks emitted by `javac` without jumping across lock boundaries. |
| `BC-UNSUPPORTED-THREAD-SUBCLASS` | `Thread` subclass overrides `start()` or `join()` | Pass a `Runnable` or lambda to `new Thread(Runnable)` instead of overriding `start()` or `join()` (Spec 142). |

## `LIMIT` Diagnostics

| Code | Trigger | Remedy |
|---|---|---|
| `BC-LIMIT-ANNOTATION-DEPTH` | Annotation nesting depth exceeds 32 | Flatten nested annotations to depth 32 or less. |
| `BC-LIMIT-CLASSES` | More than 64 reachable application classes | Reduce the fixture's reachable class graph to 64 classes or fewer. |
| `BC-LIMIT-INPUT-BYTES` | Class > 1 MiB or aggregate > 8 MiB | Reduce class size; `BytecodeLimits` does not raise loader input ceilings. |
| `BC-LIMIT-SETUP-DEFAULT-CELLS` | Setup default cells exceed allowance | Increase `BytecodeLimits.setupHeapCells` or shrink fixture setup state. |
| `BC-LIMIT-SUPPRESSION-CELLS` | Empty suppression constant exceeds setup cells | Increase `BytecodeLimits.setupHeapCells`. |
| `BC-LIMIT-STRING-CONSTANTS` | String constants exceed String/setup allowance | Increase `BytecodeLimits.maxStringLength` or `setupHeapCells`, or shorten literals. |
| `BC-LIMIT-WRAPPER-CACHE` | Wrapper cache exceeds setup cell allowance | Increase `BytecodeLimits.setupHeapCells`. |
| `BC-LIMIT-LIBRARY-ANALYSIS` | Library allocation-flow analysis budget exceeded | Simplify deep local/stack origin propagation or split large helper methods (Spec 138). |
