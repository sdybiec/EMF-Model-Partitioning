// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;

/**
 * The equivalence suite (docs/research/experiment-plan.md, workstream 5): many seeded sequences of
 * operations on a monolith and on Tessera (and, for the operations it supports, the hand-split), each
 * compared on canonical dumps, every sequence run in two separate JVMs that must agree (determinism).
 *
 * <pre>
 *   EquivalenceSuite --tier smoke|quick|deep [--sequences N] [--ops N] [--seed N] [--forks N] [--out DIR]
 *                    [--resume RUN-DIR]
 * </pre>
 *
 * It writes {@code <out>/<tier>-<UTC time>/}: {@code equivalence.csv} (one row per sequence and fork),
 * {@code summary.txt}, and for every divergence {@code divergences/seq-<n>.txt} with the seed, the cell,
 * the first difference and, for fresh-lookup divergences, the sequence shrunk to a minimal one. Exit
 * status 1 if any fresh-lookup sequence diverged or two forks disagreed; stale-handle divergences are
 * reported, not failed (the plan scopes H4 by them).
 *
 * <p>A fork appends each sequence's row to its {@code fork-<k>.csv} as soon as the sequence finishes, so
 * a run cut short (a deep-tier run takes hours) keeps what it did: {@code --resume RUN-DIR}, with the
 * same tier, sequences, operations and seed, runs only the sequences each fork has no row for, then
 * merges as usual.
 */
public final class EquivalenceSuite {

    /**
     * A tier of the plan: how many sequences, how long, on what size of model, under which budgets.
     * Budgets count resident partitions with the root counting 1: B = 4 is the smallest that holds every
     * partition one operation needs at once (the root, a book's branch, its old author's partition and
     * its new author's), so partitions unload and reload constantly.
     */
    record Tier(String name, int sequences, int ops, long objects, List<Integer> budgets) {
    }

    static final Map<String, Tier> TIERS = Map.of(
            "smoke", new Tier("smoke", 16, 60, 500, List.of(4, 64)),
            "quick", new Tier("quick", 1_000, 100, 2_000, List.of(4, 64)),
            "deep", new Tier("deep", 200, 1_000, 100_000, List.of(4)));

    static final List<String> HEADER = List.of("tier", "sequence", "seed", "fork", "model_size_objects", "hub_policy",
            "budget", "handle_condition", "arms", "ops", "applied", "skipped", "checkpoints", "diverged",
            "first_divergence_op", "first_divergence_arm", "loads", "unloads", "cross_partition_moves",
            "cross_partition_author_changes", "coverage", "digest");

    private EquivalenceSuite() {
    }

    /** The cell sequence {@code index} of a tier runs: hub policy, budget and condition cycle across sequences. */
    static Sequence.Cell cell(Tier tier, long runSeed, int index, int ops) {
        HubPolicy hub = index % 2 == 0 ? HubPolicy.ROOT : HubPolicy.SHARDED;
        int budget = tier.budgets().get((index / 2) % tier.budgets().size());
        int condition = (index / (2 * tier.budgets().size())) % 4; // 0, 1: two arms; 2: three arms; 3: stale handles
        return new Sequence.Cell(runSeed * 1_000_003L + index, tier.objects(), hub, budget, condition == 3,
                condition == 2, ops);
    }

    public static void main(String[] args) throws Exception {
        Map<String, String> options = parse(args);
        Tier tier = TIERS.get(options.getOrDefault("tier", "smoke"));
        if (tier == null) {
            System.err.println("--tier must be one of " + TIERS.keySet());
            System.exit(2);
        }
        int sequences = Integer.parseInt(options.getOrDefault("sequences", Integer.toString(tier.sequences())));
        int ops = Integer.parseInt(options.getOrDefault("ops", Integer.toString(tier.ops())));
        long seed = Long.parseLong(options.getOrDefault("seed", "1"));
        if (options.containsKey("child")) {
            runFork(tier, sequences, ops, seed, Integer.parseInt(options.get("fork")), Path.of(options.get("run")));
            return;
        }
        int forks = Integer.parseInt(options.getOrDefault("forks", "2"));
        String stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HHmmss'Z'", Locale.ROOT).withZone(ZoneOffset.UTC)
                .format(Instant.now());
        Path run = options.containsKey("resume") ? Path.of(options.get("resume"))
                : Path.of(options.getOrDefault("out", "target/equivalence")).resolve(tier.name() + "-" + stamp);
        Files.createDirectories(run.resolve("divergences"));
        System.out.printf("equivalence %s: %d sequences x %d ops, N = %d, %d forks -> %s%n", tier.name(), sequences, ops,
                tier.objects(), forks, run);

        List<Process> processes = new ArrayList<>();
        for (int fork = 1; fork <= forks; fork++) {
            List<String> command = new ArrayList<>(List.of(javaExecutable(), "-Xmx3g", "-cp",
                    System.getProperty("java.class.path"), EquivalenceSuite.class.getName(), "--child", "--fork",
                    Integer.toString(fork), "--run", run.toString(), "--tier", tier.name(), "--sequences",
                    Integer.toString(sequences), "--ops", Integer.toString(ops), "--seed", Long.toString(seed)));
            ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.appendTo(run.resolve("fork-" + fork + ".log").toFile()));
            builder.environment().remove("JAVA_TOOL_OPTIONS");
            builder.environment().remove("_JAVA_OPTIONS");
            builder.environment().remove("JDK_JAVA_OPTIONS");
            processes.add(builder.start());
        }
        boolean forksOk = true;
        for (Process process : processes) {
            process.waitFor(24, TimeUnit.HOURS);
            forksOk &= process.exitValue() == 0;
        }
        int status = merge(tier, run, forks);
        if (!forksOk) {
            System.out.println("a fork failed: see " + run.resolve("fork-*.log"));
            status = 1;
        }
        System.exit(status);
    }

    // --- one fork -------------------------------------------------------------------------------------

    private static void runFork(Tier tier, int sequences, int ops, long runSeed, int fork, Path run) throws IOException {
        Path work = Files.createTempDirectory("equivalence-" + fork + "-");
        Path rowsFile = run.resolve("fork-" + fork + ".csv");
        java.util.Set<Integer> done = new java.util.HashSet<>();
        if (Files.exists(rowsFile)) { // resuming: keep the rows already written
            List<String> lines = Files.readAllLines(rowsFile, StandardCharsets.UTF_8);
            for (String line : lines.subList(1, lines.size())) {
                done.add(Integer.parseInt(line.split(",", -1)[1]));
            }
            if (!done.isEmpty()) {
                System.out.printf("fork %d: resuming, %d sequences already done%n", fork, done.size());
            }
        } else {
            Files.write(rowsFile, List.of(String.join(",", HEADER)), StandardCharsets.UTF_8);
        }
        for (int i = 0; i < sequences; i++) {
            if (done.contains(i)) {
                continue;
            }
            Sequence.Cell cell = cell(tier, runSeed, i, ops);
            Sequence.Result result;
            try {
                result = Sequence.run(cell, work.resolve("seq"));
            } catch (RuntimeException harnessError) { // a fork must outlive any one sequence
                System.out.println("sequence " + i + ": " + Sequence.describe(harnessError));
                result = new Sequence.Result(cell, 0, List.of(), 0, 0, 0,
                        new Sequence.Divergence(0, "harness", Sequence.describe(harnessError)), 0, 0, 0, 0,
                        new java.util.EnumMap<>(Op.Type.class), "harness-error");
            }
            Files.write(rowsFile, List.of(row(tier, i, fork, result)), StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.APPEND);
            if (result.divergence() != null && fork == 1) {
                writeDivergence(run, i, result, work);
            }
            if ((i + 1) % 50 == 0 || i + 1 == sequences) {
                System.out.printf("fork %d: %d/%d sequences%n", fork, i + 1, sequences);
            }
        }
        Sequence.delete(work);
    }

    private static String row(Tier tier, int index, int fork, Sequence.Result r) {
        Sequence.Cell c = r.cell();
        StringBuilder coverage = new StringBuilder();
        r.coverage().forEach((type, count) -> coverage.append(coverage.length() == 0 ? "" : ";").append(type).append(':').append(count));
        return String.join(",", tier.name(), Integer.toString(index), Long.toString(c.seed()), Integer.toString(fork),
                Long.toString(r.modelObjects()), c.hub().name().toLowerCase(Locale.ROOT), Integer.toString(c.budget()),
                c.condition(), c.arms(), Integer.toString(r.ops().size()), Integer.toString(r.applied()),
                Integer.toString(r.skipped()), Integer.toString(r.checkpoints()),
                Boolean.toString(r.divergence() != null), r.divergence() == null ? "" : Integer.toString(r.divergence().op()),
                r.divergence() == null ? "" : r.divergence().arm(), Long.toString(r.loads()), Long.toString(r.unloads()),
                Integer.toString(r.crossPartitionMoves()), Integer.toString(r.crossPartitionAuthorChanges()),
                coverage.toString(), r.digest());
    }

    /** The divergence, its cell and seed, and (fresh lookup only) the sequence shrunk to a minimal one. */
    private static void writeDivergence(Path run, int index, Sequence.Result result, Path work) throws IOException {
        Sequence.Cell cell = result.cell();
        List<String> out = new ArrayList<>();
        out.add("sequence " + index + ", seed " + cell.seed() + ": " + cell);
        out.add("diverged at op " + result.divergence().op() + " in " + result.divergence().arm() + ":");
        out.add(result.divergence().detail());
        if (!cell.staleHandles()) {
            List<Op> minimal = Sequence.shrink(cell, work.resolve("shrink"), result.ops());
            Sequence.Result again = Sequence.replay(cell, work.resolve("again"), minimal);
            out.add("");
            out.add("minimal sequence (" + minimal.size() + " of " + result.ops().size() + " ops), replay with Sequence.replay:");
            minimal.forEach(op -> out.add("  " + op));
            if (again.divergence() != null) {
                out.add("which diverges at op " + again.divergence().op() + " in " + again.divergence().arm() + ":");
                out.add(again.divergence().detail());
            }
        }
        out.add("");
        out.add("full sequence:");
        result.ops().forEach(op -> out.add("  " + op));
        Files.write(run.resolve("divergences").resolve("seq-" + index + ".txt"), out, StandardCharsets.UTF_8);
    }

    // --- merging the forks -----------------------------------------------------------------------------

    private static int merge(Tier tier, Path run, int forks) throws IOException {
        Map<String, Map<Integer, Map<String, String>>> bySequence = new TreeMap<>();
        for (int fork = 1; fork <= forks; fork++) {
            Path file = run.resolve("fork-" + fork + ".csv");
            if (!Files.exists(file)) {
                continue;
            }
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            for (String line : lines.subList(1, lines.size())) {
                String[] cells = line.split(",", -1);
                Map<String, String> row = new LinkedHashMap<>();
                for (int c = 0; c < HEADER.size(); c++) {
                    row.put(HEADER.get(c), cells[c]);
                }
                bySequence.computeIfAbsent(String.format("%08d", Integer.parseInt(row.get("sequence"))), k -> new TreeMap<>())
                        .put(fork, row);
            }
        }
        List<String> out = new ArrayList<>();
        out.add(String.join(",", HEADER) + ",deterministic");
        Map<String, int[]> totals = new TreeMap<>(); // condition -> sequences, diverged, nondeterministic, no-unload
        long ops = 0;
        long checkpoints = 0;
        for (Map<Integer, Map<String, String>> forksOfSequence : bySequence.values()) {
            String digest = forksOfSequence.values().iterator().next().get("digest");
            boolean deterministic = forksOfSequence.size() == forks
                    && forksOfSequence.values().stream().allMatch(r -> r.get("digest").equals(digest));
            for (Map<String, String> row : forksOfSequence.values()) {
                out.add(String.join(",", row.values()) + "," + deterministic);
            }
            Map<String, String> first = forksOfSequence.values().iterator().next();
            String key = first.get("handle_condition") + " " + first.get("arms") + " B=" + first.get("budget");
            int[] t = totals.computeIfAbsent(key, k -> new int[4]);
            t[0]++;
            t[1] += Boolean.parseBoolean(first.get("diverged")) ? 1 : 0;
            t[2] += deterministic ? 0 : 1;
            t[3] += "0".equals(first.get("unloads")) && !"64".equals(first.get("budget")) ? 1 : 0;
            ops += Long.parseLong(first.get("applied"));
            checkpoints += Long.parseLong(first.get("checkpoints"));
        }
        Files.write(run.resolve("equivalence.csv"), out, StandardCharsets.UTF_8);

        List<String> summary = new ArrayList<>();
        summary.add("tier " + tier.name() + ": " + bySequence.size() + " sequences, " + ops + " operations applied, "
                + checkpoints + " checkpoints compared, per fork");
        summary.add(String.format("%-52s %9s %9s %16s %12s", "condition", "sequences", "diverged", "nondeterministic",
                "no unloads"));
        int status = 0;
        for (Map.Entry<String, int[]> entry : totals.entrySet()) {
            int[] t = entry.getValue();
            summary.add(String.format("%-52s %9d %9d %16d %12d", entry.getKey(), t[0], t[1], t[2], t[3]));
            if (t[2] > 0 || (t[1] > 0 && entry.getKey().startsWith("fresh-lookup"))) {
                status = 1;
            }
        }
        summary.add(status == 0 ? "PASS: no fresh-lookup divergence, every sequence deterministic"
                : "FAIL: fresh-lookup divergences or nondeterminism; see divergences/");
        Files.write(run.resolve("summary.txt"), summary, StandardCharsets.UTF_8);
        summary.forEach(System.out::println);
        return status;
    }

    private static Map<String, String> parse(String[] args) {
        Map<String, String> options = new LinkedHashMap<>();
        for (int i = 0; i < args.length; i++) {
            if (!args[i].startsWith("--")) {
                continue;
            }
            String key = args[i].substring(2);
            if (key.equals("child")) {
                options.put(key, "true");
            } else if (i + 1 < args.length) {
                options.put(key, args[++i]);
            }
        }
        return options;
    }

    private static String javaExecutable() {
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        return Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java").toString();
    }
}
