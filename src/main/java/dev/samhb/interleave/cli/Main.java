/** CLI entry point for the interleave model checker. Parses command-line arguments and runs benchmarks against the concurrency bug corpus. */
package dev.samhb.interleave.cli;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.samhb.interleave.bugs.BenchmarkProgram;
import dev.samhb.interleave.bugs.BugCorpus;
import dev.samhb.interleave.cb.ContextBoundedExplorer;
import dev.samhb.interleave.corpus.CorpusEntry;
import dev.samhb.interleave.corpus.CorpusGenerator;
import dev.samhb.interleave.corpus.GeneratorConfig;
import dev.samhb.interleave.corpus.TemplateRegistry;
import dev.samhb.interleave.format.ProgramLoader;
import dev.samhb.interleave.format.SourceProgramLoader;
import dev.samhb.interleave.format.registry.RegistryException;
import dev.samhb.interleave.minimize.CutoffSimplifier;
import dev.samhb.interleave.report.BenchmarkHarness;
import dev.samhb.interleave.report.BenchmarkResult;
import dev.samhb.interleave.report.ReportWriter;
import dev.samhb.interleave.report.StoreType;
import dev.samhb.interleave.search.Trace;
import dev.samhb.interleave.search.TraceReplayer;
import java.io.PrintStream;
import java.nio.file.Paths;
import java.util.*;

/**
 * CLI entry point for the interleave model checker.
 * Parses command-line arguments and runs benchmarks against the concurrency bug corpus.
 */
public final class Main {
    /** Creates main with its default configuration. */
    public Main() {}

    /** Loader. */
    private static final ProgramLoader LOADER = new ProgramLoader();
    /** Context bounded. */
    private static final String CONTEXT_BOUNDED = "CONTEXT_BOUNDED";
    /** Exact. */
    private static final String EXACT = "EXACT";

    /** Parses the bounded BYTECODE profile before any artifact loading or search.
     * @param args complete arguments; owned exact/bitstate DFS/CBS/DPOR and JSON output are admitted
     * @param out report and usage destination
     * @param err controlled-error destination
     * @return zero on success, one for invalid input
     */
    private static int handleBytecode(String[] args, PrintStream out, PrintStream err) {
        try {
            var values = new HashMap<String, String>();
            boolean json = false, iterative = false;
            for (int i = 0; i < args.length; i++) {
                String flag = args[i];
                if (flag.equals("--iterative-deepening")) {
                    if (iterative) throw new IllegalArgumentException("Duplicate --iterative-deepening");
                    iterative = true;
                    continue;
                }
                if (flag.equals("--json")) {
                    if (json) throw new IllegalArgumentException("Duplicate --json");
                    json = true;
                    continue;
                }
                if (!Set.of(
                                "--bytecode",
                                "--class-path",
                                "--strategy",
                                "--store",
                                "--max-preemptions",
                                "--bitstate-size",
                                "--bitstate-k")
                        .contains(flag)) throw new IllegalArgumentException("Unsupported BYTECODE option: " + flag);
                if (values.containsKey(flag)) throw new IllegalArgumentException("Duplicate " + flag);
                if (i + 1 >= args.length || args[i + 1].startsWith("--"))
                    throw new IllegalArgumentException("Missing value for " + flag);
                values.put(flag, args[++i]);
            }
            if (!values.containsKey("--bytecode") || !values.containsKey("--class-path"))
                throw new IllegalArgumentException(
                        "BYTECODE requires --bytecode <binary-name> and --class-path <directory>");
            String strategy = values.getOrDefault("--strategy", "DFS").toUpperCase(java.util.Locale.ROOT);
            String store = values.getOrDefault("--store", "exact").toUpperCase(java.util.Locale.ROOT);
            if (!Set.of("DFS", "DPOR", "STATIC_POR", "CONTEXT_BOUNDED").contains(strategy)
                    || !Set.of("EXACT", "BITSTATE").contains(store))
                throw new IllegalArgumentException(
                        "BYTECODE supports DFS, DPOR, STATIC_POR or CONTEXT_BOUNDED with exact|bitstate storage");
            int bits = 1_000_003, hashes = 4;
            try {
                if (values.containsKey("--bitstate-size")) bits = Integer.parseInt(values.get("--bitstate-size"));
                if (values.containsKey("--bitstate-k")) hashes = Integer.parseInt(values.get("--bitstate-k"));
                if (bits <= 0 || hashes <= 0) throw new NumberFormatException();
            } catch (NumberFormatException invalid) {
                throw new IllegalArgumentException("Positive --bitstate-size and --bitstate-k required");
            }
            if (store.equals("EXACT") && (values.containsKey("--bitstate-size") || values.containsKey("--bitstate-k")))
                throw new IllegalArgumentException("Bitstate options require --store bitstate");
            int bound = ContextBoundedExplorer.DEFAULT_MAX_PREEMPTIONS;
            if (values.containsKey("--max-preemptions")) {
                try {
                    bound = Integer.parseInt(values.get("--max-preemptions"));
                } catch (NumberFormatException invalid) {
                    throw new IllegalArgumentException("--max-preemptions requires a non-negative integer");
                }
                if (bound < 0) throw new IllegalArgumentException("--max-preemptions requires a non-negative integer");
            }
            if (!strategy.equals("CONTEXT_BOUNDED") && (iterative || values.containsKey("--max-preemptions")))
                throw new IllegalArgumentException("CBS options require --strategy CONTEXT_BOUNDED");
            var program = dev.samhb.interleave.format.BytecodeProgramLoader.load(
                    Paths.get(values.get("--class-path")), values.get("--bytecode"));
            var rows = new BenchmarkHarness(
                            bits, hashes, Set.of(StoreType.valueOf(store)), Set.of(strategy), bound, iterative)
                    .runBytecode(program);
            var writer = new ReportWriter(rows, List.of());
            out.println(json ? writer.writeJson() : writer.writeMarkdown());
            return 0;
        } catch (IllegalArgumentException failure) {
            err.println("Error: BYTECODE: " + failure.getMessage());
            return 1;
        }
    }

    /**
     * The highest preemption bound that is meaningful with a Bloom-filter store.
     *
     * <p>Above this, bitstate hashing can discard a real state, so a bounded search under it
     * cannot prove the absence of a bug. The verdict would be indistinguishable from a genuine
     * one in a report, which is why {@link #isUnsoundBitstateBound} refuses the combination.
     */
    private static final int BITSTATE_SAFE_MAX_PREEMPTIONS = 2;

    /**
     * Whether the requested combination of store, strategy, and preemption bound cannot produce
     * a trustworthy verdict.
     *
     * <p>Extracted as a predicate so the policy can be checked independently of CLI parsing.
     *
     * <p>Package-private for tests; not part of the public API.
     *
     * @param storeFilter the raw {@code --store} value, or null when not supplied
     * @param strategyFilter the raw {@code --strategy} value, or null when not supplied
     * @param maxPreemptions the requested preemption bound
     * @return true if the combination should be refused
     */
    static boolean isUnsoundBitstateBound(String storeFilter, String strategyFilter, int maxPreemptions) {
        boolean bitstateSelected = !EXACT.equals(storeFilter);
        boolean cbsSelected = strategyFilter == null || CONTEXT_BOUNDED.equals(strategyFilter);
        return bitstateSelected && cbsSelected && maxPreemptions > BITSTATE_SAFE_MAX_PREEMPTIONS;
    }

    /**
     * Main entry point. Parses flags, runs benchmarks, and outputs results.
     *
     * @param args command-line arguments (bug name, flags, or --file/--source/--all)
     */
    public static void main(String[] args) {
        int status = run(args, System.out, System.err);
        if (status != 0) System.exit(status);
    }

    /**
     * Executes one CLI invocation without exiting or closing the supplied streams.
     * Each invocation owns its parsed options; unexpected failures propagate to the caller.
     * @param args command-line arguments
     * @param out report and usage destination
     * @param err controlled-error destination
     * @return zero on success, one for a controlled command-line failure
     */
    static int run(String[] args, PrintStream out, PrintStream err) {
        if (args.length == 0) {
            printUsage(out);
            return 1;
        }
        if ("generate".equals(args[0])) {
            return handleGenerate(Arrays.copyOfRange(args, 1, args.length), out, err);
        }

        if (Arrays.asList(args).contains("--bytecode") || Arrays.asList(args).contains("--class-path")) {
            return handleBytecode(args, out, err);
        }

        // Parse flags
        boolean json = false;
        boolean all = false;
        boolean simplifyCutoff = false;
        Integer shortestCutoffCandidates = null;
        boolean symmetryReduction = false;
        String storeFilter = null;
        String strategyFilter = null;
        int bitstateSize = 1_000_003;
        int bitstateK = 4;
        int maxPreemptions = ContextBoundedExplorer.DEFAULT_MAX_PREEMPTIONS;
        boolean maxPreemptionsExplicit = false;
        boolean iterativeDeepening = false;
        BenchmarkProgram program = null;

        int i = 0;
        while (i < args.length) {
            switch (args[i]) {
                case "--json" -> {
                    json = true;
                    i++;
                }
                case "--symmetry" -> {
                    symmetryReduction = true;
                    i++;
                }
                case "--simplify-cutoff" -> {
                    simplifyCutoff = true;
                    i++;
                }
                case "--shortest-cutoff" -> {
                    if (shortestCutoffCandidates != null) {
                        err.println("Error: --shortest-cutoff may be supplied only once");
                        return 1;
                    }
                    if (i + 1 >= args.length) {
                        err.println("Error: --shortest-cutoff requires a non-negative integer candidate limit");
                        return 1;
                    }
                    try {
                        shortestCutoffCandidates = Integer.parseInt(args[i + 1]);
                        if (shortestCutoffCandidates < 0) throw new NumberFormatException();
                    } catch (NumberFormatException e) {
                        err.println("Error: --shortest-cutoff must be a non-negative integer candidate limit");
                        return 1;
                    }
                    i += 2;
                }
                case "--all" -> {
                    all = true;
                    i++;
                }
                case "--store" -> {
                    if (i + 1 >= args.length) {
                        err.println("Error: --store requires a value (exact|bitstate)");
                        return 1;
                    }
                    storeFilter = args[i + 1].toUpperCase(Locale.ROOT);
                    if (!"EXACT".equals(storeFilter) && !"BITSTATE".equals(storeFilter)) {
                        err.println("Error: --store must be 'exact' or 'bitstate'");
                        return 1;
                    }
                    i += 2;
                }
                case "--strategy" -> {
                    if (i + 1 >= args.length) {
                        err.println("Error: --strategy requires a value (DFS|STATIC_POR|DPOR|CONTEXT_BOUNDED)");
                        return 1;
                    }
                    strategyFilter = args[i + 1].toUpperCase(Locale.ROOT);
                    if (!"DFS".equals(strategyFilter)
                            && !"STATIC_POR".equals(strategyFilter)
                            && !"DPOR".equals(strategyFilter)
                            && !CONTEXT_BOUNDED.equals(strategyFilter)) {
                        err.println("Error: --strategy must be 'DFS', 'STATIC_POR', 'DPOR', or 'CONTEXT_BOUNDED'");
                        return 1;
                    }
                    i += 2;
                }
                case "--max-preemptions" -> {
                    maxPreemptionsExplicit = true;
                    if (i + 1 >= args.length) {
                        err.println("Error: --max-preemptions requires a non-negative integer");
                        return 1;
                    }
                    try {
                        maxPreemptions = Integer.parseInt(args[i + 1]);
                        if (maxPreemptions < 0) throw new NumberFormatException();
                    } catch (NumberFormatException e) {
                        err.println("Error: --max-preemptions must be a non-negative integer");
                        return 1;
                    }
                    i += 2;
                }
                case "--iterative-deepening" -> {
                    iterativeDeepening = true;
                    i++;
                }
                case "--bitstate-size" -> {
                    if (i + 1 >= args.length) {
                        err.println("Error: --bitstate-size requires a positive integer");
                        return 1;
                    }
                    try {
                        bitstateSize = Integer.parseInt(args[i + 1]);
                        if (bitstateSize <= 0) throw new NumberFormatException();
                    } catch (NumberFormatException e) {
                        err.println("Error: --bitstate-size must be a positive integer");
                        return 1;
                    }
                    i += 2;
                }
                case "--bitstate-k" -> {
                    if (i + 1 >= args.length) {
                        err.println("Error: --bitstate-k requires a positive integer");
                        return 1;
                    }
                    try {
                        bitstateK = Integer.parseInt(args[i + 1]);
                        if (bitstateK <= 0) throw new NumberFormatException();
                    } catch (NumberFormatException e) {
                        err.println("Error: --bitstate-k must be a positive integer");
                        return 1;
                    }
                    i += 2;
                }
                case "--file", "--source" -> {
                    if (i + 1 >= args.length) {
                        err.println("Error: " + args[i] + " requires a path argument");
                        return 1;
                    }
                    if (program != null) {
                        err.println("Error: specify only one bug name, --file, or --source");
                        return 1;
                    }
                    try {
                        program = args[i].equals("--source")
                                ? new SourceProgramLoader().loadFromFile(Paths.get(args[i + 1]))
                                : LOADER.loadFromFile(Paths.get(args[i + 1]));
                    } catch (RegistryException e) {
                        err.println("Error loading program from file: " + e.getMessage());
                        return 1;
                    }
                    i += 2;
                }
                default -> {
                    if (args[i].startsWith("-")) {
                        err.println("Error: unknown flag '" + args[i] + "'");
                        printUsage(out);
                        return 1;
                    }
                    if (program != null) {
                        err.println("Error: specify only one bug name, --file, or --source");
                        return 1;
                    }
                    program = findProgram(args[i]);
                    if (program == null) {
                        err.println("Unknown bug: " + args[i]);
                        err.println("Available bugs: "
                                + String.join(
                                        ", ",
                                        BugCorpus.all().stream()
                                                .map(BenchmarkProgram::name)
                                                .toList()));
                        return 1;
                    }
                    i++;
                }
            }
        }

        // Validate: --all is incompatible with --file, --source, and named bug
        if (all && program != null) {
            err.println("Error: --all is incompatible with --file, --source, or a named bug");
            return 1;
        }

        // Validate: must have exactly one of --all, --file, --source, or named bug
        if (!all && program == null) {
            err.println("Error: specify a bug name, --file, --source, or --all");
            printUsage(out);
            return 1;
        }

        if (symmetryReduction
                && (all
                        || program == null
                        || (!EXACT.equals(storeFilter) && !"BITSTATE".equals(storeFilter))
                        || (strategyFilter != null
                                && !"CONTEXT_BOUNDED".equals(strategyFilter)
                                && (iterativeDeepening || maxPreemptionsExplicit)))) {
            err.println(
                    "Error: --symmetry requires eligible --source or declarative --file and an explicit --store exact|bitstate; CBS options require a CBS selection");
            return 1;
        }

        if (symmetryReduction) {
            try {
                validateSymmetry(program);
            } catch (IllegalArgumentException e) {
                err.println(
                        "Error: --symmetry requires eligible source or certified declarative input: " + e.getMessage());
                return 1;
            }
        }

        if (simplifyCutoff && shortestCutoffCandidates != null) {
            err.println("Error: --simplify-cutoff and --shortest-cutoff are mutually exclusive");
            return 1;
        }

        String cutoffMode =
                shortestCutoffCandidates != null ? "--shortest-cutoff" : simplifyCutoff ? "--simplify-cutoff" : null;
        if (cutoffMode != null
                && (all
                        || program == null
                        || !program.program().isSource()
                        || !json
                        || !EXACT.equals(storeFilter)
                        || strategyFilter == null)) {
            err.println(
                    "Error: " + cutoffMode + " requires --source, --json, --store exact and an explicit --strategy");
            return 1;
        }

        // Reject the combination that produces the most misleading possible report.
        if (isUnsoundBitstateBound(storeFilter, strategyFilter, maxPreemptions)) {
            err.println("Error: --max-preemptions " + maxPreemptions
                    + " with bitstate hashing is unsound. Bitstate filtering can discard a real state,"
                    + " so a bounded run cannot prove absence of a bug. Use --store exact"
                    + " (or a bound of " + BITSTATE_SAFE_MAX_PREEMPTIONS + " or less) for a meaningful result.");
            return 1;
        }

        // Run benchmarks with filters applied (skip unselected combinations)
        Set<StoreType> storeFilterSet = storeFilter != null ? Set.of(StoreType.valueOf(storeFilter)) : null;
        Set<String> strategyFilterSet = strategyFilter != null ? Set.of(strategyFilter) : null;
        BenchmarkHarness harness = new BenchmarkHarness(
                bitstateSize,
                bitstateK,
                storeFilterSet,
                strategyFilterSet,
                maxPreemptions,
                iterativeDeepening,
                symmetryReduction);

        BenchmarkProgram selectedProgram = program;
        return writeReport(
                all ? harness::runAll : () -> harness.runProgram(selectedProgram),
                program,
                json,
                cutoffMode,
                shortestCutoffCandidates,
                out,
                err);
    }

    /** Checks symmetry against the property that will actually run.
     * @param program selected benchmark
     * @throws IllegalArgumentException for unsupported models or properties */
    static void validateSymmetry(BenchmarkProgram program) {
        dev.samhb.interleave.format.dsl.SourceSymmetry.groups(
                program.program(), program.invariant().orElse(null));
    }

    /** Executes the selected benchmarks and writes a report or an authenticated cutoff.
     * Only argument failures during benchmark execution become CLI diagnostics.
     * @param execution configured benchmark invocation
     * @param program selected benchmark, or null for the full corpus
     * @param json whether to emit JSON
     * @param cutoffMode requested cutoff flag, or null for a benchmark report
     * @param shortestCutoffCandidates candidate budget for shortest search, otherwise null
     * @param out report destination
     * @param err diagnostic destination
     * @return zero on success or one for a controlled failure */
    static int writeReport(
            java.util.function.Supplier<List<BenchmarkResult>> execution,
            BenchmarkProgram program,
            boolean json,
            String cutoffMode,
            Integer shortestCutoffCandidates,
            PrintStream out,
            PrintStream err) {
        List<BenchmarkResult> allResults;
        try {
            allResults = execution.get();
        } catch (IllegalArgumentException e) {
            err.println("Error: " + e.getMessage());
            return 1;
        }

        if (cutoffMode != null) {
            BenchmarkResult selected = allResults.getFirst();
            if (!"INCOMPLETE".equals(selected.verdict())
                    || selected.incompleteTraces().isEmpty()
                    || selected.incompleteTraces().getFirst().cutoff() == null) {
                err.println("Error: " + cutoffMode + " requires an INCOMPLETE selected run with cutoff evidence");
                return 1;
            }
            if (shortestCutoffCandidates != null) {
                var payload = shortestCutoffPayload(
                        program, selected.incompleteTraces().getFirst(), shortestCutoffCandidates);
                out.println(new GsonBuilder().setPrettyPrinting().create().toJson(payload));
                return 0;
            }
            var shorter = new CutoffSimplifier()
                    .simplify(
                            program.program(),
                            selected.incompleteTraces().getFirst(),
                            program.invariant().orElse(null));
            out.println(new TraceReplayer()
                    .enrich(program.program(), shorter.toRecord())
                    .toJson());
            return 0;
        }

        // Generate report using all results (preserves soundness attestation and baseline data)
        ReportWriter writer = new ReportWriter(allResults, program == null ? BugCorpus.all() : List.of(program));

        if (json) {
            out.println(writer.writeJson());
        } else {
            out.println(writer.writeMarkdown());
        }
        return 0;
    }

    /**
     * Searches an authenticated source cutoff and builds its direct CLI trace with proof/work metadata.
     * Enrichment regenerates snapshots from the returned choices; the metadata describes producer
     * search results and is not an independently replay-verified proof certificate.
     * @param model source program and its actual invariant
     * @param witness original reproducible loop/preemption cutoff
     * @param candidateLimit non-negative maximum candidate evaluations, excluding authentication
     * @return fresh direct INCOMPLETE trace payload, scoped to original witness subsequences
     * @throws IllegalArgumentException if the witness, source or budget is unsupported or invalid
     */
    static JsonObject shortestCutoffPayload(BenchmarkProgram model, Trace witness, int candidateLimit) {
        var search = new CutoffSimplifier()
                .shortestSubsequence(model.program(), witness, model.invariant().orElse(null), candidateLimit);
        var payload = JsonParser.parseString(new TraceReplayer()
                        .enrich(model.program(), search.trace().toRecord())
                        .toJson())
                .getAsJsonObject();
        var metadata = new JsonObject();
        metadata.addProperty("domain", "ORIGINAL_SUBSEQUENCES");
        metadata.addProperty("shortestProven", search.shortestProven());
        metadata.addProperty("candidatesChecked", search.candidatesChecked());
        metadata.addProperty("candidateLimit", search.candidateLimit());
        payload.add("cutoffSearch", metadata);
        return payload;
    }

    /**
     * Finds a benchmark program by name in the corpus.
     *
     * @param name the program name to find
     * @return the program, or null if not found
     */
    private static BenchmarkProgram findProgram(String name) {
        for (BenchmarkProgram program : BugCorpus.all()) {
            if (program.name().equals(name)) {
                return program;
            }
        }
        return null;
    }

    /**
     * Parses generation options and writes the requested corpus files.
     * @param args command-line arguments
     * @param out report and usage destination
     * @param err controlled-error destination
     * @return zero on success, one for invalid input
     */
    private static int handleGenerate(String[] args, PrintStream out, PrintStream err) {
        String templateId = null;
        int count = 10;
        long seed = 42L;
        int maxSteps = 5;
        int maxStates = 10_000;
        int threadCount = 2;

        for (int i = 0; i < args.length; ) {
            switch (args[i]) {
                case "--template" -> {
                    if (i + 1 >= args.length) {
                        err.println("Error: --template requires value");
                        return 1;
                    }
                    templateId = args[i + 1];
                    i += 2;
                }
                case "--count" -> {
                    if (i + 1 >= args.length) {
                        err.println("Error: --count requires value");
                        return 1;
                    }
                    try {
                        count = Integer.parseInt(args[i + 1]);
                    } catch (NumberFormatException e) {
                        err.println("Error: --count requires an integer");
                        return 1;
                    }
                    i += 2;
                }
                case "--seed" -> {
                    if (i + 1 >= args.length) {
                        err.println("Error: --seed requires value");
                        return 1;
                    }
                    try {
                        seed = Long.parseLong(args[i + 1]);
                    } catch (NumberFormatException e) {
                        err.println("Error: --seed requires an integer");
                        return 1;
                    }
                    i += 2;
                }
                case "--max-steps" -> {
                    if (i + 1 >= args.length) {
                        err.println("Error: --max-steps requires value");
                        return 1;
                    }
                    try {
                        maxSteps = Integer.parseInt(args[i + 1]);
                    } catch (NumberFormatException e) {
                        err.println("Error: --max-steps requires an integer");
                        return 1;
                    }
                    i += 2;
                }
                case "--max-states" -> {
                    if (i + 1 >= args.length) {
                        err.println("Error: --max-states requires value");
                        return 1;
                    }
                    try {
                        maxStates = Integer.parseInt(args[i + 1]);
                    } catch (NumberFormatException e) {
                        err.println("Error: --max-states requires an integer");
                        return 1;
                    }
                    i += 2;
                }
                case "--threads" -> {
                    if (i + 1 >= args.length) {
                        err.println("Error: --threads requires value");
                        return 1;
                    }
                    try {
                        threadCount = Integer.parseInt(args[i + 1]);
                    } catch (NumberFormatException e) {
                        err.println("Error: --threads requires an integer");
                        return 1;
                    }
                    i += 2;
                }
                default -> {
                    err.println("Error: unknown flag '" + args[i] + "' for generate");
                    printGenerateUsage(out);
                    return 1;
                }
            }
        }
        if (templateId == null) {
            err.println("Error: --template is required");
            printGenerateUsage(out);
            return 1;
        }
        GeneratorConfig cfg;
        try {
            cfg = GeneratorConfig.builder(templateId)
                    .seed(seed)
                    .count(count)
                    .maxStepsPerThread(maxSteps)
                    .maxStates(maxStates)
                    .threadCount(threadCount)
                    .build();
        } catch (IllegalArgumentException e) {
            err.println("Error: " + e.getMessage());
            return 1;
        }
        try {
            TemplateRegistry.get(templateId);
        } catch (IllegalArgumentException e) {
            err.println("Error: " + e.getMessage());
            return 1;
        }
        CorpusGenerator gen = new CorpusGenerator();
        List<CorpusEntry> entries = gen.generateEntries(cfg);
        Gson gson = new GsonBuilder().setPrettyPrinting().create();
        out.println(gson.toJson(entries));
        return 0;
    }

    /** Prints supported corpus-generation options.
     * @param out usage destination */
    private static void printGenerateUsage(PrintStream out) {
        out.println("Usage: interleave generate --template <id> [flags]");
        out.println("Flags:");
        out.println("  --template <id>           Template id (available: " + String.join(", ", TemplateRegistry.ids())
                + ")");
        out.println("  --count N                 Number of programs (1..10000, default 10)");
        out.println("  --seed N                  RNG seed (default 42)");
        out.println("  --max-steps N             Max steps per thread (1..20, default 5)");
        out.println("  --max-states N            Max states before TRUNCATED (default 10000)");
        out.println("  --threads N               Thread count (1..4, default 2)");
    }

    /**
     * Prints usage information and available bugs.
     * @param out usage destination
     */
    private static void printUsage(PrintStream out) {
        out.println("Usage: interleave <bug-name> [flags]");
        out.println("       interleave --file <path> [flags]");
        out.println("       interleave --source <path.ilv> [flags]");
        out.println(
                "       interleave --bytecode <binary-name> --class-path <directory> [--json] [--strategy DFS|DPOR|STATIC_POR|CONTEXT_BOUNDED] [--store exact] [--max-preemptions N] [--iterative-deepening]");
        out.println(
                "       BYTECODE: bounded SC objects/arrays/closed dispatch; no user handlers or host-JVM fallback");
        out.println("       interleave --all [flags]");
        out.println("       interleave generate --template <id> [flags]");
        out.println();
        out.println("Flags:");
        out.println(
                "  --shortest-cutoff N       Best cutoff subsequence within N candidate checks; JSON includes proof/work metadata");
        out.println("  --json                    Output as JSON (default: Markdown)");
        out.println(
                "  --symmetry                Checked source/declarative symmetry; requires explicit exact or bitstate store");
        out.println(
                "  --simplify-cutoff         Emit one shorter INCOMPLETE source trace; requires --json --store exact --strategy");
        out.println("  --store exact|bitstate    Filter by store type (default: both)");
        out.println("  --strategy DFS|STATIC_POR|DPOR|CONTEXT_BOUNDED  Filter by strategy (default: all)");
        out.println("  --max-preemptions N       Preemption bound for CONTEXT_BOUNDED (default: "
                + ContextBoundedExplorer.DEFAULT_MAX_PREEMPTIONS + ")");
        out.println("  --iterative-deepening     Run increasing bounds, stop at first failure");
        out.println("  --bitstate-size N         Bitstate bit-array size (default: 1000003)");
        out.println("  --bitstate-k N            Bitstate hash function count (default: 4)");
        out.println("  --all                     Run entire corpus");
        out.println();
        out.println("Available bugs: "
                + String.join(
                        ", ",
                        BugCorpus.all().stream().map(BenchmarkProgram::name).toList()));
    }
}
