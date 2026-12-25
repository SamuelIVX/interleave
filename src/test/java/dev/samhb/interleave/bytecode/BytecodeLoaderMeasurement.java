/** Opt-in complete-load timing over immutable, precompiled inputs; never a JUnit/PIT workload. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.classfile.*;
import java.lang.management.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Separates fixture compilation, complete loading, diagnostic profiling and observable validation. */
final class BytecodeLoaderMeasurement {
    /** No instances. */
    private BytecodeLoaderMeasurement() {}

    /** A fixed family and its independently specified admission/setup contract.
     * @param name family
     * @param body compiled source
     * @param outcome accepted setup value, or rejection category */
    private record Fixture(String name, String body, String outcome) {}

    /** Fixed corpus, including discovery, dispatch, cleanup, ownership and rejected inputs.
     * @return source manifest in deterministic order */
    private static List<Fixture> fixtures() {
        String prefix = "@Model public class Fixture {public int value;public Fixture(){}";
        var repeated = new StringBuilder(prefix + "@Actor(id=0)public void actor(){");
        for (int n = 0; n < 40; n++) repeated.append("value=helper(value);");
        repeated.append("}int helper(int x){return x+1;}}");
        return List.of(
                new Fixture("arithmetic", prefix + "@Actor(id=0)public void actor(){value++;}}", "0"),
                new Fixture("references", repeated.toString(), "0"),
                new Fixture("dispatch", """
                interface Face {default int get(){return 7;}}
                class Base {protected int number=3;protected int read(){return number;}}
                class Child extends Base implements Face {int total(){return read()+get();}}
                @Model public class Fixture {public int value;Child child=new Child();public Fixture(){value=child.total();}
                @Actor(id=0)public void actor(){value=child.total();}}
                """, "10"),
                new Fixture(
                        "monitors",
                        prefix
                                + "@Actor(id=0)public void actor(){synchronized(this){try{value=12/value;}catch(ArithmeticException e){value=5;}}}}",
                        "0"),
                new Fixture(
                        "builders",
                        "@Model public class Fixture {public int value;String text;public Fixture(){text=new StringBuilder().append(7).append(8).toString();value=text.length();}@Actor(id=0)public void actor(){value++;}}",
                        "2"),
                new Fixture(
                        "clone-alias",
                        prefix
                                + "int[] data=new int[]{1,2};Object alias=data;Object published;@Actor(id=0)public void actor(){int[] copy=data.clone();published=copy;value=copy[0];}}",
                        "0"),
                new Fixture(
                        "large-setup",
                        "@Model public class Fixture {public int value;public Fixture(){for(int i=0;i<200;i++)value+=i;}@Actor(id=0)public void actor(){value++;}}",
                        "19900"),
                new Fixture(
                        "unsupported", prefix + "@Actor(id=0)public void actor(){System.nanoTime();}}", "UNSUPPORTED"),
                new Fixture(
                        "inaccessible",
                        "class Helper {static int helper(){return 1;}}" + prefix
                                + "@Actor(id=0)public void actor(){value=Helper.helper();}}",
                        "LINKAGE"),
                new Fixture("malformed", prefix + "@Actor(id=0)public void actor(){}}", "MALFORMED"));
    }

    /** Compiles once, or times a single family in a fresh JVM. Profiling uses its own invocation.
     * Example: {@code ./gradlew --max-workers=1 -PpitestThreads=1 -I docs/measurements/103-loader-measurement.gradle loaderMeasure '-PloaderArgs=prepare|/tmp/loader-corpus'}.
     * @param args prepare/root or measure/root/family/output/[recorded repetitions]
     * @throws Exception for invalid fixtures, unavailable counters or evidence I/O */
    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[1]);
        if (args[0].equals("prepare")) {
            prepare(root);
            return;
        }
        assertEquals("measure", args[0]);
        var fixture = fixtures().stream()
                .filter(f -> f.name.equals(args[2]))
                .findFirst()
                .orElseThrow();
        Path output = Path.of(args[3]);
        assertFalse(Files.exists(output));
        Files.createDirectories(output);
        var bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        assertTrue(bean.isThreadAllocatedMemorySupported());
        bean.setThreadAllocatedMemoryEnabled(true);
        Files.writeString(
                output.resolve("conditions.txt"),
                "java=" + System.getProperty("java.runtime.version") + "\nvm=" + System.getProperty("java.vm.name")
                        + "\nos="
                        + System.getProperty("os.name") + "/" + System.getProperty("os.arch") + "\nargs="
                        + ManagementFactory.getRuntimeMXBean().getInputArguments() + "\nlimits="
                        + BytecodeLimits.defaults() + "\nprocessors="
                        + Runtime.getRuntime().availableProcessors() + "\n");
        int count = args.length == 5 ? Integer.parseInt(args[4]) : 30;
        assertTrue(count > 0);
        try (var rows = Files.newBufferedWriter(output.resolve("samples.csv"))) {
            rows.write("phase,index,nanos,allocatedBytes,gcCount,gcMillis,outcome");
            rows.newLine();
            rows.flush();
            sample(root, fixture, "first", 0, bean, rows);
            for (int n = 0; n < 10; n++) sample(root, fixture, "warmup", n, bean, rows);
            for (int n = 0; n < count; n++) sample(root, fixture, "recorded", n, bean, rows);
        }
    }

    /** Materializes the identical artifacts used by every arm; all compilation precedes timing.
     * @param root exclusively owned corpus directory
     * @throws Exception for compilation or manifest failures */
    private static void prepare(Path root) throws Exception {
        assertFalse(Files.exists(root));
        Files.createDirectories(root);
        var rows = new ArrayList<String>();
        rows.add("family,path,sha256,bytes,methods,opcodes,outcome");
        for (var fixture : fixtures()) {
            Path classes = BytecodeFixtures.compile(root.resolve(fixture.name), 26, fixture.body);
            if (fixture.name.equals("malformed")) Files.write(classes.resolve("Fixture.class"), new byte[] {0});
            if (fixture.name.equals("inaccessible")) {
                Path file = classes.resolve("Helper.class");
                var cf = ClassFile.of();
                Files.write(file, cf.transformClass(cf.parse(Files.readAllBytes(file)), (builder, element) -> {
                    if (element instanceof java.lang.classfile.MethodModel method
                            && method.methodName().equalsString("helper"))
                        builder.transformMethod(method, (mb, me) -> {
                            if (me instanceof java.lang.classfile.AccessFlags)
                                mb.withFlags(ClassFile.ACC_PRIVATE | ClassFile.ACC_STATIC);
                            else mb.with(me);
                        });
                    else builder.with(element);
                }));
            }
            try (var files = Files.walk(classes)) {
                for (Path file : files.filter(p -> p.toString().endsWith(".class"))
                        .sorted()
                        .toList()) {
                    byte[] bytes = Files.readAllBytes(file);
                    int methods = 0, ops = 0;
                    if (!fixture.name.equals("malformed")) {
                        var model = ClassFile.of().parse(bytes);
                        methods = model.methods().size();
                        for (var method : model.methods())
                            if (method.code().isPresent())
                                for (var element : method.code().orElseThrow())
                                    if (element instanceof Instruction) ops++;
                    }
                    rows.add(fixture.name + "," + root.relativize(file) + ","
                            + HexFormat.of()
                                    .formatHex(
                                            MessageDigest.getInstance("SHA-256").digest(bytes)) + "," + bytes.length
                            + "," + methods + "," + ops + "," + fixture.outcome);
                }
            }
        }
        Files.write(root.resolve("manifest.csv"), rows);
    }

    /** Times the complete production call, with validation and CSV formatting outside the interval.
     * @param root immutable corpus
     * @param fixture family
     * @param phase first, warmup or recorded
     * @param index phase ordinal
     * @param bean allocation counter
     * @param rows append-only sample writer, flushed outside timing after every complete row
     * @throws java.io.IOException for evidence output failure */
    private static void sample(
            Path root,
            Fixture fixture,
            String phase,
            int index,
            com.sun.management.ThreadMXBean bean,
            java.io.BufferedWriter rows)
            throws java.io.IOException {
        Path classes = root.resolve(fixture.name).resolve("classes");
        long id = Thread.currentThread().threadId(), gc = gc(false), gcMillis = gc(true);
        BytecodeProgram program = null;
        BytecodeLoadException rejection = null;
        long allocated = bean.getThreadAllocatedBytes(id);
        long start = System.nanoTime();
        try {
            program = BytecodeLoader.load(classes, "Fixture", BytecodeLimits.defaults());
        } catch (BytecodeLoadException failure) {
            rejection = failure;
        }
        long elapsed = System.nanoTime() - start, allocation = bean.getThreadAllocatedBytes(id) - allocated;
        long collections = gc(false) - gc, collectionMillis = gc(true) - gcMillis;
        String outcome;
        if (rejection != null) {
            assertEquals(fixture.outcome, rejection.category);
            outcome = rejection.category + ":" + rejection.location;
        } else {
            assertNotNull(program);
            assertEquals(
                    new BytecodeState.Int(Integer.parseInt(fixture.outcome)),
                    program.initialState().fixtureField("value"));
            outcome = program.artifactDigest() + "|"
                    + program.methods.keySet().stream()
                            .map(Object::toString)
                            .sorted()
                            .toList() + "|"
                    + program.fields.keySet().stream()
                            .map(Object::toString)
                            .sorted()
                            .toList() + "|"
                    + HexFormat.of().formatHex(program.initialState().canonicalBytes());
            if (phase.equals("first")) {
                int expected = switch (fixture.name) {
                    case "arithmetic" -> 1;
                    case "references" -> 25;
                    case "dispatch" -> 10;
                    case "monitors" -> 5;
                    case "builders" -> 3;
                    case "clone-alias" -> 1;
                    case "large-setup" -> 19901;
                    default -> throw new AssertionError(fixture.name);
                };
                var result = BytecodeFixtures.run(program, program.initialState(), 0);
                assertEquals(new BytecodeState.Int(expected), result.fixtureField("value"));
                assertEquals(
                        fixture.name.equals("references") ? BytecodeState.Phase.CUTOFF : BytecodeState.Phase.TERMINATED,
                        result.executions.get(0).phase);
                assertArrayEquals(
                        result.canonicalBytes(),
                        BytecodeFixtures.run(program, program.initialState(), 0).canonicalBytes());
                assertEquals(
                        new BytecodeState.Int(Integer.parseInt(fixture.outcome)),
                        program.initialState().fixtureField("value"));
                outcome += "|actor=" + HexFormat.of().formatHex(result.canonicalBytes());
            }
        }
        rows.write(phase + "," + index + "," + elapsed + "," + allocation + "," + collections + "," + collectionMillis
                + ",\"" + outcome.replace("\"", "\"\"") + "\"");
        rows.newLine();
        rows.flush();
    }

    /** Sums cumulative collector counters; samples retain differences without forcing collection.
     * @param time collect milliseconds instead of collection counts
     * @return cumulative nonnegative value */
    private static long gc(boolean time) {
        return ManagementFactory.getGarbageCollectorMXBeans().stream()
                .mapToLong(b -> Math.max(0, time ? b.getCollectionTime() : b.getCollectionCount()))
                .sum();
    }
}
