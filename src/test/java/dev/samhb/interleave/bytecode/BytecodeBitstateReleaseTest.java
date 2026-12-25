/** Public approximate bytecode selection preserves precision and concrete replayable witnesses. */
package dev.samhb.interleave.bytecode;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import dev.samhb.interleave.*;
import dev.samhb.interleave.format.BytecodeProgramLoader;
import dev.samhb.interleave.report.*;
import dev.samhb.interleave.search.TraceReplayer;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeBitstateReleaseTest {
    /** Explicit bitstate selection cannot become an exact absence claim, even with no witnesses.
     * @param directory compiled fixture workspace
     * @throws Exception for fixture/process failures */
    @Test
    void allSupportedBytecodeConsumersKeepPrecision(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 17, """
            @Model public class Fixture {public Fixture(){}@Actor(id=0)public void actor(){}}
            """);
        var cli = BytecodeReleaseTest.cli(
                directory,
                "--bytecode",
                "Fixture",
                "--class-path",
                classes.toString(),
                "--store",
                "bitstate",
                "--bitstate-size",
                "1",
                "--bitstate-k",
                "1",
                "--json");
        assertEquals(0, cli.getKey(), cli.getValue());
        var row = JsonParser.parseString(cli.getValue())
                .getAsJsonObject()
                .getAsJsonArray("benchmarks")
                .get(0)
                .getAsJsonObject();
        assertEquals("BITSTATE", row.get("storeType").getAsString());
        assertEquals("APPROXIMATE_PASS", row.get("verdict").getAsString());
        assertEquals(
                "Fixture",
                row.getAsJsonObject("bytecodeIdentity").get("modelClass").getAsString());
        Files.createDirectories(Path.of("build"));
        Files.writeString(
                dev.samhb.interleave.TestArtifacts.path("build/bytecode-bitstate-empty.json"), cli.getValue());
    }

    /** Every strategy/store row preserves precision, outcomes and replay across all consumers.
     * These are concrete positive-witness checks, not claims of approximate/exact outcome equality.
     * @param directory compiler/process workspace
     * @throws Exception for fixture or serialization failures */
    @Test
    void strategyStorageAndProfileConsumersStayHonest(@TempDir Path directory) throws Exception {
        var cases = new LinkedHashMap<String, String>();
        cases.put(
                "admitted",
                "public int x,y;@Actor(id=0)public void first(){x=1;}@Actor(id=1)public void second(){y=2;}");
        cases.put(
                "fallback",
                "java.util.concurrent.atomic.AtomicInteger a=new java.util.concurrent.atomic.AtomicInteger();@Actor(id=0)public void actor(){a.set(1);}@Check public boolean check(){return a.get()==1;}");
        cases.put(
                "wide",
                "public long wide;public float zero;public double infinity;@Actor(id=0)public void actor(){wide=Long.MIN_VALUE;zero=-0.0f;double divisor=0.0;infinity=1.0/divisor;}");
        cases.put(
                "lost-update",
                "public int x;@Actor(id=0)public void first(){x++;}@Actor(id=1)public void second(){x++;}@Check public boolean check(){return x==2;}");
        cases.put(
                "deadlock",
                "Object a=new Object(),b=new Object();@Actor(id=0)public void first(){synchronized(a){synchronized(b){}}}@Actor(id=1)public void second(){synchronized(b){synchronized(a){}}}");
        cases.put("cutoff", "@Actor(id=0)public void actor(){while(true){}}");
        for (var entry : cases.entrySet()) {
            var work = directory.resolve(entry.getKey());
            var classes = BytecodeFixtures.compile(
                    work, 26, "@Model public class Fixture {public Fixture(){}" + entry.getValue() + "}");
            var limits = entry.getKey().equals("cutoff")
                    ? new BytecodeLimits(16, 128, 8192, 32, 64, 256, 4096, 128, 8192, 1024)
                    : BytecodeLimits.defaults();
            var program = BytecodeProgramLoader.load(classes, "Fixture", limits);
            for (var strategy : List.of("DFS", "CONTEXT_BOUNDED", "DPOR")) {
                var rows = new BenchmarkHarness(
                                1_000_003,
                                4,
                                Set.of(StoreType.EXACT, StoreType.BITSTATE),
                                Set.of(strategy),
                                strategy.equals("CONTEXT_BOUNDED") ? 1 : 2,
                                false)
                        .runBytecode(program);
                assertEquals(2, rows.size());
                var report = new ReportWriter(rows);
                assertTrue(JsonParser.parseString(report.writeJson())
                        .getAsJsonObject()
                        .get("soundness")
                        .getAsBoolean());
                for (var row : rows) {
                    String expected = switch (entry.getKey()) {
                        case "lost-update", "deadlock" -> "VIOLATION";
                        case "cutoff" -> "INCOMPLETE";
                        default -> row.storeType() == StoreType.BITSTATE ? "APPROXIMATE_PASS" : "PASS";
                    };
                    // CBS can also retain real omitted-choice prefixes alongside completed paths.
                    if (strategy.equals("CONTEXT_BOUNDED") && entry.getKey().equals("admitted"))
                        expected = "INCOMPLETE";
                    assertEquals(expected, row.verdict(), entry.getKey() + strategy + row.storeType());
                    var json = new ReportWriter(List.of(row)).writeJson();
                    Files.writeString(
                            dev.samhb.interleave.TestArtifacts.path("build/bytecode-bitstate-" + entry.getKey() + "-"
                                    + strategy + "-" + row.storeType() + ".json"),
                            json);
                }
                var builder = InterleaveRunner.builder()
                        .strategy(Strategy.valueOf(strategy))
                        .bytecodeBitstate(1_000_003, 4);
                if (strategy.equals("CONTEXT_BOUNDED")) builder.maxPreemptions(1);
                var run = builder.build().runBytecode(program);
                var traces = new ArrayList<TraceRecord>();
                traces.addAll(run.failingTraces());
                traces.addAll(run.deadlockedTraces());
                traces.addAll(run.incompleteTraces());
                traces.addAll(run.completedTraces());
                assertFalse(traces.isEmpty());
                for (var trace : traces)
                    assertEquals(
                            trace.states(),
                            new TraceReplayer()
                                    .replayBytecode(program, TraceRecord.fromJson(trace.toJson()))
                                    .states());
                if (entry.getKey().equals("wide")) {
                    String json = run.toJson();
                    assertTrue(json.contains("-9223372036854775808"));
                    assertTrue(json.contains("80000000"));
                    assertTrue(json.contains("7ff0000000000000"));
                }
                var bytes = new ByteArrayOutputStream();
                try (var out = new ObjectOutputStream(bytes)) {
                    out.writeObject(run);
                }
                try (var in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                    var restored = (TestResult) in.readObject();
                    assertEquals(run.bytecodeStorage(), restored.bytecodeStorage());
                    assertEquals(run.toJson(), restored.toJson());
                }
                if (entry.getKey().equals("fallback") && strategy.equals("DPOR")) {
                    assertEquals("DFS", run.bytecodeIdentity().effectiveStrategy());
                    assertEquals(
                            "UNSUMMARIZED_ATOMIC_EFFECTS",
                            run.bytecodeIdentity().fallbackReason());
                }
            }
            var cli = BytecodeReleaseTest.cli(
                    work,
                    "--bytecode",
                    "Fixture",
                    "--class-path",
                    classes.toString(),
                    "--store",
                    "bitstate",
                    "--strategy",
                    "DPOR",
                    "--json");
            assertEquals(0, cli.getKey(), cli.getValue());
            Files.writeString(
                    dev.samhb.interleave.TestArtifacts.path("build/bytecode-bitstate-cli-" + entry.getKey() + ".json"),
                    cli.getValue());
        }
    }

    /** Selection validation rejects incompatible callbacks and generic models before execution.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void ownedSelectionRejectsIncompatibleRoutes(@TempDir Path directory) throws Exception {
        assertThrows(
                IllegalArgumentException.class, () -> InterleaveRunner.builder().bytecodeBitstate(0, 1));
        assertThrows(
                IllegalArgumentException.class, () -> InterleaveRunner.builder().bytecodeBitstate(1, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> InterleaveRunner.builder().bytecodeBitstate(1, 1).build().run(null));
        var program = BytecodeProgramLoader.load(
                BytecodeFixtures.compile(
                        directory,
                        17,
                        "@Model public class Fixture {public Fixture(){}@Actor(id=0)public void actor(){}}"),
                "Fixture");
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var runner = InterleaveRunner.builder()
                .bytecodeBitstate(1009, 2)
                .stateStoreFactory(() -> {
                    calls.incrementAndGet();
                    return new dev.samhb.interleave.state.HashingStateStore();
                })
                .build();
        assertThrows(IllegalArgumentException.class, () -> runner.runBytecode(program));
        assertEquals(0, calls.get());
        var concurrent = InterleaveRunner.builder().bytecodeBitstate(1, 1).build();
        var first = java.util.concurrent.CompletableFuture.supplyAsync(() -> concurrent.runBytecode(program));
        var second = java.util.concurrent.CompletableFuture.supplyAsync(() -> concurrent.runBytecode(program));
        assertEquals(1, first.join().statesExplored());
        assertEquals(1, second.join().statesExplored());
    }

    /** Run strategy follows the request, while valid DPOR fallback may execute DFS.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void bytecodeMetadataRequiresRequestedStrategy(@TempDir Path directory) throws Exception {
        var program = BytecodeProgramLoader.load(
                BytecodeFixtures.compile(
                        directory,
                        17,
                        "@Model public class Fixture {int x;public Fixture(){}@Actor(id=0)public void actor(){for(int i=0;i<2;i++)x++;}}"),
                "Fixture");
        var valid = InterleaveRunner.builder()
                .strategy(Strategy.DPOR)
                .bytecodeBitstate(1009, 2)
                .build()
                .runBytecode(program);
        assertEquals(Strategy.DPOR, valid.strategy());
        assertEquals("DPOR", valid.bytecodeIdentity().requestedStrategy());
        assertEquals("DFS", valid.bytecodeIdentity().effectiveStrategy());
        assertNotNull(valid.toJson());
        var wrong = new TestResult(Strategy.DFS, 0, 0, 0, List.of(), List.of(), List.of(), List.of(), false);
        assertThrows(IllegalArgumentException.class, () -> wrong.withBytecodeStorage(valid.bytecodeStorage()));
    }
}
