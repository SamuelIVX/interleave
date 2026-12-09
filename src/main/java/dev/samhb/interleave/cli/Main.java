/** CLI entry point for the interleave model checker. Parses command-line arguments and runs benchmarks against the concurrency bug corpus. */
package dev.samhb.interleave.cli;

import dev.samhb.interleave.bugs.BenchmarkProgram;
import dev.samhb.interleave.bugs.BugCorpus;
import dev.samhb.interleave.corpus.CorpusEntry;
import dev.samhb.interleave.corpus.CorpusGenerator;
import dev.samhb.interleave.corpus.GeneratorConfig;
import dev.samhb.interleave.corpus.TemplateRegistry;
import dev.samhb.interleave.cb.ContextBoundedExplorer;
import dev.samhb.interleave.format.ProgramLoader;
import dev.samhb.interleave.format.SourceProgramLoader;
import dev.samhb.interleave.format.registry.RegistryException;
import dev.samhb.interleave.report.BenchmarkHarness;
import dev.samhb.interleave.report.BenchmarkResult;
import dev.samhb.interleave.report.ReportWriter;
import dev.samhb.interleave.report.StoreType;
import dev.samhb.interleave.minimize.CutoffSimplifier;
import dev.samhb.interleave.search.TraceReplayer;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.samhb.interleave.search.Trace;
import com.google.gson.GsonBuilder;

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
     * @param args complete arguments; owned exact/bitstate DFS/CBS/DPOR and JSON output are admitted */
    private static void handleBytecode(String[] args) {
        try {
            var values = new HashMap<String,String>(); boolean json = false,iterative = false;
            for (int i = 0; i < args.length; i++) {
                String flag = args[i];
                if(flag.equals("--iterative-deepening")) {if(iterative)throw new IllegalArgumentException("Duplicate --iterative-deepening");iterative=true;continue;}
                if (flag.equals("--json")) {
                    if (json) throw new IllegalArgumentException("Duplicate --json");
                    json = true; continue;
                }
                if (!Set.of("--bytecode", "--class-path", "--strategy", "--store", "--max-preemptions", "--bitstate-size", "--bitstate-k").contains(flag))
                    throw new IllegalArgumentException("Unsupported BYTECODE option: " + flag);
                if (values.containsKey(flag)) throw new IllegalArgumentException("Duplicate " + flag);
                if (i + 1 >= args.length || args[i + 1].startsWith("--")) throw new IllegalArgumentException("Missing value for " + flag);
                values.put(flag, args[++i]);
            }
            if (!values.containsKey("--bytecode") || !values.containsKey("--class-path"))
                throw new IllegalArgumentException("BYTECODE requires --bytecode <binary-name> and --class-path <directory>");
            String strategy=values.getOrDefault("--strategy","DFS").toUpperCase(java.util.Locale.ROOT);
            String store=values.getOrDefault("--store","exact").toUpperCase(java.util.Locale.ROOT);
            if(!Set.of("DFS","DPOR","CONTEXT_BOUNDED").contains(strategy) || !Set.of("EXACT","BITSTATE").contains(store))
                throw new IllegalArgumentException("BYTECODE supports DFS, DPOR or CONTEXT_BOUNDED with exact|bitstate storage");
            int bits=1_000_003,hashes=4;
            try {
                if(values.containsKey("--bitstate-size"))bits=Integer.parseInt(values.get("--bitstate-size"));
                if(values.containsKey("--bitstate-k"))hashes=Integer.parseInt(values.get("--bitstate-k"));
                if(bits<=0 || hashes<=0)throw new NumberFormatException();
            }catch(NumberFormatException invalid){throw new IllegalArgumentException("Positive --bitstate-size and --bitstate-k required");}
            if(store.equals("EXACT") && (values.containsKey("--bitstate-size") || values.containsKey("--bitstate-k")))
                throw new IllegalArgumentException("Bitstate options require --store bitstate");
            int bound=ContextBoundedExplorer.DEFAULT_MAX_PREEMPTIONS;
            if(values.containsKey("--max-preemptions")) {
                try {bound=Integer.parseInt(values.get("--max-preemptions"));}
                catch(NumberFormatException invalid){throw new IllegalArgumentException("--max-preemptions requires a non-negative integer");}
                if(bound<0)throw new IllegalArgumentException("--max-preemptions requires a non-negative integer");
            }
            if(!strategy.equals("CONTEXT_BOUNDED") && (iterative || values.containsKey("--max-preemptions")))
                throw new IllegalArgumentException("CBS options require --strategy CONTEXT_BOUNDED");
            var program = dev.samhb.interleave.format.BytecodeProgramLoader.load(Paths.get(values.get("--class-path")), values.get("--bytecode"));
            var rows = new BenchmarkHarness(bits,hashes,Set.of(StoreType.valueOf(store)),Set.of(strategy),bound,iterative).runBytecode(program);
            var writer = new ReportWriter(rows, List.of());
            System.out.println(json ? writer.writeJson() : writer.writeMarkdown());
        } catch (IllegalArgumentException failure) {
            System.err.println("Error: BYTECODE: " + failure.getMessage());
            System.exit(1);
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
     * <p>Extracted as a predicate so the policy is directly testable. {@code main} calls
     * {@code System.exit}, so a guard written inline there would be covered only by manual runs.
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
        if (args.length == 0) {
            printUsage();
            System.exit(1);
        }
        if ("generate".equals(args[0])) {
            handleGenerate(Arrays.copyOfRange(args, 1, args.length));
            return;
        }

        if (Arrays.asList(args).contains("--bytecode") || Arrays.asList(args).contains("--class-path")) {
            handleBytecode(args);
            return;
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
                        System.err.println("Error: --shortest-cutoff may be supplied only once");
                        System.exit(1);
                    }
                    if (i + 1 >= args.length) {
                        System.err.println("Error: --shortest-cutoff requires a non-negative integer candidate limit");
                        System.exit(1);
                    }
                    try {
                        shortestCutoffCandidates = Integer.parseInt(args[i + 1]);
                        if (shortestCutoffCandidates < 0) throw new NumberFormatException();
                    } catch (NumberFormatException e) {
                        System.err.println("Error: --shortest-cutoff must be a non-negative integer candidate limit");
                        System.exit(1);
                    }
                    i += 2;
                }
                case "--all" -> {
                    all = true;
                    i++;
                }
                case "--store" -> {
                    if (i + 1 >= args.length) {
                        System.err.println("Error: --store requires a value (exact|bitstate)");
                        System.exit(1);
                    }
                    storeFilter = args[i + 1].toUpperCase(Locale.ROOT);
                    if (!"EXACT".equals(storeFilter) && !"BITSTATE".equals(storeFilter)) {
                        System.err.println("Error: --store must be 'exact' or 'bitstate'");
                        System.exit(1);
                    }
                    i += 2;
                }
                case "--strategy" -> {
                    if (i + 1 >= args.length) {
                        System.err.println("Error: --strategy requires a value (DFS|STATIC_POR|DPOR|CONTEXT_BOUNDED)");
                        System.exit(1);
                    }
                    strategyFilter = args[i + 1].toUpperCase(Locale.ROOT);
                    if (!"DFS".equals(strategyFilter) && !"STATIC_POR".equals(strategyFilter)
                        && !"DPOR".equals(strategyFilter) && !CONTEXT_BOUNDED.equals(strategyFilter)) {
                        System.err.println("Error: --strategy must be 'DFS', 'STATIC_POR', 'DPOR', or 'CONTEXT_BOUNDED'");
                        System.exit(1);
                    }
                    i += 2;
                }
                case "--max-preemptions" -> {
                    maxPreemptionsExplicit = true;
                    if (i + 1 >= args.length) {
                        System.err.println("Error: --max-preemptions requires a non-negative integer");
                        System.exit(1);
                    }
                    try {
                        maxPreemptions = Integer.parseInt(args[i + 1]);
                        if (maxPreemptions < 0) throw new NumberFormatException();
                    } catch (NumberFormatException e) {
                        System.err.println("Error: --max-preemptions must be a non-negative integer");
                        System.exit(1);
                    }
                    i += 2;
                }
                case "--iterative-deepening" -> {
                    iterativeDeepening = true;
                    i++;
                }
                case "--bitstate-size" -> {
                    if (i + 1 >= args.length) {
                        System.err.println("Error: --bitstate-size requires a positive integer");
                        System.exit(1);
                    }
                    try {
                        bitstateSize = Integer.parseInt(args[i + 1]);
                        if (bitstateSize <= 0) throw new NumberFormatException();
                    } catch (NumberFormatException e) {
                        System.err.println("Error: --bitstate-size must be a positive integer");
                        System.exit(1);
                    }
                    i += 2;
                }
                case "--bitstate-k" -> {
                    if (i + 1 >= args.length) {
                        System.err.println("Error: --bitstate-k requires a positive integer");
                        System.exit(1);
                    }
                    try {
                        bitstateK = Integer.parseInt(args[i + 1]);
                        if (bitstateK <= 0) throw new NumberFormatException();
                    } catch (NumberFormatException e) {
                        System.err.println("Error: --bitstate-k must be a positive integer");
                        System.exit(1);
                    }
                    i += 2;
                }
                case "--file", "--source" -> {
                    if (i + 1 >= args.length) {
                        System.err.println("Error: " + args[i] + " requires a path argument");
                        System.exit(1);
                    }
                    if (program != null) {
                        System.err.println("Error: specify only one bug name, --file, or --source");
                        System.exit(1);
                    }
                    try {
                        program = args[i].equals("--source") ? new SourceProgramLoader().loadFromFile(Paths.get(args[i + 1]))
                            : LOADER.loadFromFile(Paths.get(args[i + 1]));
                    } catch (RegistryException e) {
                        System.err.println("Error loading program from file: " + e.getMessage());
                        System.exit(1);
                    }
                    i += 2;
                }
                default -> {
                    if (args[i].startsWith("-")) {
                        System.err.println("Error: unknown flag '" + args[i] + "'");
                        printUsage();
                        System.exit(1);
                    }
                    if (program != null) {
                        System.err.println("Error: specify only one bug name, --file, or --source");
                        System.exit(1);
                    }
                    program = findProgram(args[i]);
                    if (program == null) {
                        System.err.println("Unknown bug: " + args[i]);
                        System.err.println("Available bugs: " + String.join(", ", BugCorpus.all().stream().map(BenchmarkProgram::name).toList()));
                        System.exit(1);
                    }
                    i++;
                }
            }
        }

        // Validate: --all is incompatible with --file, --source, and named bug
        if (all && program != null) {
            System.err.println("Error: --all is incompatible with --file, --source, or a named bug");
            System.exit(1);
        }

        // Validate: must have exactly one of --all, --file, --source, or named bug
        if (!all && program == null) {
            System.err.println("Error: specify a bug name, --file, --source, or --all");
            printUsage();
            System.exit(1);
        }

        if (symmetryReduction && (all || program == null
                || (!EXACT.equals(storeFilter) && !"BITSTATE".equals(storeFilter))
                || (strategyFilter != null && !"CONTEXT_BOUNDED".equals(strategyFilter)
                    && (iterativeDeepening || maxPreemptionsExplicit)))) {
            System.err.println("Error: --symmetry requires eligible --source or declarative --file and an explicit --store exact|bitstate; CBS options require a CBS selection");
            System.exit(1);
        }

        if (symmetryReduction) {
            try {
                dev.samhb.interleave.format.dsl.SourceSymmetry.groups(program.program(), program.invariant().orElse(null));
            } catch (IllegalArgumentException e) {
                System.err.println("Error: --symmetry requires eligible source or certified declarative input: " + e.getMessage());
                System.exit(1);
                return;
            }
        }

        if (simplifyCutoff && shortestCutoffCandidates != null) {
            System.err.println("Error: --simplify-cutoff and --shortest-cutoff are mutually exclusive");
            System.exit(1);
        }

        String cutoffMode = shortestCutoffCandidates != null ? "--shortest-cutoff" : "--simplify-cutoff";
        if ((simplifyCutoff || shortestCutoffCandidates != null) && (all || program == null || !program.program().isSource()
                || !json || !EXACT.equals(storeFilter) || strategyFilter == null)) {
            System.err.println("Error: " + cutoffMode + " requires --source, --json, --store exact and an explicit --strategy");
            System.exit(1);
        }

        // Reject the combination that produces the most misleading possible report.
        if (isUnsoundBitstateBound(storeFilter, strategyFilter, maxPreemptions)) {
            System.err.println("Error: --max-preemptions " + maxPreemptions
                + " with bitstate hashing is unsound. Bitstate filtering can discard a real state,"
                + " so a bounded run cannot prove absence of a bug. Use --store exact"
                + " (or a bound of " + BITSTATE_SAFE_MAX_PREEMPTIONS + " or less) for a meaningful result.");
            System.exit(1);
        }

        // Run benchmarks with filters applied (skip unselected combinations)
        Set<StoreType> storeFilterSet = storeFilter != null ? Set.of(StoreType.valueOf(storeFilter)) : null;
        Set<String> strategyFilterSet = strategyFilter != null ? Set.of(strategyFilter) : null;
        BenchmarkHarness harness = new BenchmarkHarness(
            bitstateSize, bitstateK, storeFilterSet, strategyFilterSet, maxPreemptions, iterativeDeepening, symmetryReduction);

        List<BenchmarkResult> allResults;
        try {
            if (all) {
                allResults = harness.runAll();
            } else {
                allResults = harness.runProgram(program);
            }
        } catch (IllegalArgumentException e) {
            System.err.println("Error: " + e.getMessage());
            System.exit(1);
            return;
        }

        if (simplifyCutoff || shortestCutoffCandidates != null) {
            BenchmarkResult selected = allResults.getFirst();
            if (!"INCOMPLETE".equals(selected.verdict()) || selected.incompleteTraces().isEmpty()
                    || selected.incompleteTraces().getFirst().cutoff() == null) {
                System.err.println("Error: " + cutoffMode + " requires an INCOMPLETE selected run with cutoff evidence");
                System.exit(1);
            }
            if (shortestCutoffCandidates != null) {
                var payload = shortestCutoffPayload(program, selected.incompleteTraces().getFirst(), shortestCutoffCandidates);
                System.out.println(new GsonBuilder().setPrettyPrinting().create().toJson(payload));
                return;
            }
            var shorter = new CutoffSimplifier().simplify(program.program(), selected.incompleteTraces().getFirst(),
                program.invariant().orElse(null));
            System.out.println(new TraceReplayer().enrich(program.program(), shorter.toRecord()).toJson());
            return;
        }

        // Generate report using all results (preserves soundness attestation and baseline data)
        ReportWriter writer = new ReportWriter(allResults, all ? BugCorpus.all() : List.of(program));

        if (json) {
            System.out.println(writer.writeJson());
        } else {
            System.out.println(writer.writeMarkdown());
        }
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
        var search = new CutoffSimplifier().shortestSubsequence(model.program(), witness,
            model.invariant().orElse(null), candidateLimit);
        var payload = JsonParser.parseString(
            new TraceReplayer().enrich(model.program(), search.trace().toRecord()).toJson()).getAsJsonObject();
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
     */
    private static void handleGenerate(String[] args) {
        String templateId = null;
        int count = 10;
        long seed = 42L;
        int maxSteps = 5;
        int maxStates = 10_000;
        int threadCount = 2;

        for (int i = 0; i < args.length; ) {
            switch (args[i]) {
                case "--template" -> { if (i + 1 >= args.length) { System.err.println("Error: --template requires value"); System.exit(1); } templateId = args[i + 1]; i += 2; }
                case "--count" -> { if (i + 1 >= args.length) { System.err.println("Error: --count requires value"); System.exit(1); } try { count = Integer.parseInt(args[i + 1]); } catch (NumberFormatException e) { System.err.println("Error: --count requires an integer"); System.exit(1); } i += 2; }
                case "--seed" -> { if (i + 1 >= args.length) { System.err.println("Error: --seed requires value"); System.exit(1); } try { seed = Long.parseLong(args[i + 1]); } catch (NumberFormatException e) { System.err.println("Error: --seed requires an integer"); System.exit(1); } i += 2; }
                case "--max-steps" -> { if (i + 1 >= args.length) { System.err.println("Error: --max-steps requires value"); System.exit(1); } try { maxSteps = Integer.parseInt(args[i + 1]); } catch (NumberFormatException e) { System.err.println("Error: --max-steps requires an integer"); System.exit(1); } i += 2; }
                case "--max-states" -> { if (i + 1 >= args.length) { System.err.println("Error: --max-states requires value"); System.exit(1); } try { maxStates = Integer.parseInt(args[i + 1]); } catch (NumberFormatException e) { System.err.println("Error: --max-states requires an integer"); System.exit(1); } i += 2; }
                case "--threads" -> { if (i + 1 >= args.length) { System.err.println("Error: --threads requires value"); System.exit(1); } try { threadCount = Integer.parseInt(args[i + 1]); } catch (NumberFormatException e) { System.err.println("Error: --threads requires an integer"); System.exit(1); } i += 2; }
                default -> { System.err.println("Error: unknown flag '" + args[i] + "' for generate"); printGenerateUsage(); System.exit(1); }
            }
        }
        if (templateId == null) { System.err.println("Error: --template is required"); printGenerateUsage(); System.exit(1); }
        GeneratorConfig cfg;
        try {
            cfg = GeneratorConfig.builder(templateId).seed(seed).count(count).maxStepsPerThread(maxSteps).maxStates(maxStates).threadCount(threadCount).build();
        } catch (IllegalArgumentException e) {
            System.err.println("Error: " + e.getMessage());
            System.exit(1);
            return;
        }
        try {
            TemplateRegistry.get(templateId);
        } catch (IllegalArgumentException e) {
            System.err.println("Error: " + e.getMessage());
            System.exit(1);
            return;
        }
        CorpusGenerator gen = new CorpusGenerator();
        List<CorpusEntry> entries = gen.generateEntries(cfg);
        Gson gson = new GsonBuilder().setPrettyPrinting().create();
        System.out.println(gson.toJson(entries));
    }

    /** Prints supported corpus-generation options to standard output. */
    private static void printGenerateUsage() {
        System.out.println("Usage: interleave generate --template <id> [flags]");
        System.out.println("Flags:");
        System.out.println("  --template <id>           Template id (available: " + String.join(", ", TemplateRegistry.ids()) + ")");
        System.out.println("  --count N                 Number of programs (1..10000, default 10)");
        System.out.println("  --seed N                  RNG seed (default 42)");
        System.out.println("  --max-steps N             Max steps per thread (1..20, default 5)");
        System.out.println("  --max-states N            Max states before TRUNCATED (default 10000)");
        System.out.println("  --threads N               Thread count (1..4, default 2)");
    }

    /**
     * Prints usage information and available bugs to stdout.
     */
    private static void printUsage() {
        System.out.println("Usage: interleave <bug-name> [flags]");
        System.out.println("       interleave --file <path> [flags]");
        System.out.println("       interleave --source <path.ilv> [flags]");
        System.out.println("       interleave --bytecode <binary-name> --class-path <directory> [--json] [--strategy DFS|DPOR|CONTEXT_BOUNDED] [--store exact] [--max-preemptions N] [--iterative-deepening]");
        System.out.println("       BYTECODE: bounded SC objects/arrays/closed dispatch; no user handlers or host-JVM fallback");
        System.out.println("       interleave --all [flags]");
        System.out.println("       interleave generate --template <id> [flags]");
        System.out.println();
        System.out.println("Flags:");
        System.out.println("  --shortest-cutoff N       Best cutoff subsequence within N candidate checks; JSON includes proof/work metadata");
        System.out.println("  --json                    Output as JSON (default: Markdown)");
        System.out.println("  --symmetry                Checked source/declarative symmetry; requires explicit exact or bitstate store");
        System.out.println("  --simplify-cutoff         Emit one shorter INCOMPLETE source trace; requires --json --store exact --strategy");
        System.out.println("  --store exact|bitstate    Filter by store type (default: both)");
        System.out.println("  --strategy DFS|STATIC_POR|DPOR|CONTEXT_BOUNDED  Filter by strategy (default: all)");
        System.out.println("  --max-preemptions N       Preemption bound for CONTEXT_BOUNDED (default: "
            + ContextBoundedExplorer.DEFAULT_MAX_PREEMPTIONS + ")");
        System.out.println("  --iterative-deepening     Run increasing bounds, stop at first failure");
        System.out.println("  --bitstate-size N         Bitstate bit-array size (default: 1000003)");
        System.out.println("  --bitstate-k N            Bitstate hash function count (default: 4)");
        System.out.println("  --all                     Run entire corpus");
        System.out.println();
        System.out.println("Available bugs: " + String.join(", ", BugCorpus.all().stream().map(BenchmarkProgram::name).toList()));
    }
}
