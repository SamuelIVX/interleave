# Template Bytecode Model Project

A minimal standalone starter showing how to compile a Java 17 model against Interleave and check it with `--bytecode`.

## Usage

From the repository root:

```bash
# 1. Build the Interleave JAR (requires JDK 26)
./gradlew --max-workers=1 -PpitestThreads=1 jar

# 2. Compile the template model (Java 17 bytecode floor)
mkdir -p build/template-model
javac --release 17 -g -cp build/libs/interleave-0.1.0.jar \
  -d build/template-model \
  examples/template-project/MyCounterModel.java

# 3. Check all interleavings
./gradlew --max-workers=1 -PpitestThreads=1 run \
  --args='--bytecode template.MyCounterModel --class-path build/template-model --strategy DFS --store exact --json'
```

Expected result: `verdict: "VIOLATION"` (lost update where `counter == 1`) with `soundness: true`.

See [docs/guides/bytecode-authoring.md](../../docs/guides/bytecode-authoring.md) for accepted vs rejected Java idioms.
