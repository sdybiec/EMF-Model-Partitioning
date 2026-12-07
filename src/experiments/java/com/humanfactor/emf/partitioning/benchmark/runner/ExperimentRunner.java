// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.runner;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Random;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.humanfactor.emf.partitioning.benchmark.WorkloadAccess;

/**
 * The experiment runner (workstream 2 of docs/research/experiment-plan.md): runs every configuration
 * of the selected scenario benchmarks in forked JVMs and writes one run directory:
 *
 * <ul>
 *   <li>{@code measurements.csv}: one row per measured iteration and metric, never edited by hand;</li>
 *   <li>{@code summary.csv}: per configuration and metric, count, median, quartiles, extremes and a
 *       95% bootstrap confidence interval for the median;</li>
 *   <li>{@code failures.csv}: forks that failed or timed out (header only when none did);</li>
 *   <li>{@code environment.json}: the machine, JVM, software, commit and seeds the run measured;</li>
 *   <li>{@code sha256.csv}: a checksum of each of the above.</li>
 * </ul>
 *
 * <p>Each configuration is first prepared (model built and written) in a fork of its own; then each
 * measurement fork copies the prepared model and measures it. Measurement forks run in a shuffled
 * order, from a recorded seed, so drift during a run falls on every configuration alike.
 *
 * <p>Usage and the meaning of every column: docs/research/README.md.
 */
public final class ExperimentRunner {

    static final String USAGE = """
            usage: ExperimentRunner --profile smoke|pilot|full [options]
              --experiment NAME   run only this experiment or microbenchmark (repeatable; default: all)
              --forks N           forks per configuration, for every configuration (default: the
                                  configuration's own count where it sets one, else smoke 1, pilot 30,
                                  full 5)
              --warmup N          unrecorded iterations per fork (default: the experiment's)
              --iterations N      recorded iterations per fork (default: the experiment's)
              --seed N            run seed: fork order, bootstrap and the scenarios' model data (default 1)
              --implementation dynamic|generated
                                  model objects for the scenarios (default dynamic); repeatable: both run
                                  side by side, paired, in one run; microbenchmarks always use dynamic
                                  objects
              --jvm-arg ARG       a JVM flag of the equal-heap series (every mode); repeatable; replaces
                                  the profile's
              --large-jvm-arg ARG a JVM flag of the large-heap series (the monolith's, and every prepare
                                  fork); repeatable; replaces the profile's
              --timeout SECONDS   wall-clock limit per fork
              --out DIR           where the run directory is created (default: the profile's)
              --work DIR          scratch space for prepared models (default: target/experiments/work)
              --allow-dirty       run the full profile from a dirty working tree (the run is marked -dirty)
              --keep-work         keep the scratch directory and fork logs
              --mode NAME         run only this mode's configurations: monolith, tessera or hand-split
                                  (repeatable; default: all)
              --bookkeeping map|emf
                                  run each Tessera scenario cell under this bookkeeping (repeatable; default
                                  map); emf cells carry the variant emf_bookkeeping (ADR 0015)
              --sidecars properties|xmi
                                  run each Tessera scenario cell with its sidecars in this format (repeatable;
                                  default properties); xmi cells carry the variant xmi_sidecars, after any
                                  bookkeeping's, joined by + (ADR 0017)
              --parallel N        run up to N forks at once (default 1); only for experiments that time
                                  nothing: equivalence and exhaustive
              --min-heap          search each configuration's minimum heap instead of measuring it: the
                                  smallest -Xmx at which its workload completes with GC time at most 25% of
                                  its wall time, by bisection, 3 forks a probe (--forks changes it); writes
                                  min-heap.csv, and min_heap rows to measurements.csv
              --min-heap-floor MB, --min-heap-ceiling MB
                                  the search's range (default 32 and 16384)
              --only FIELD=V[,V]  run only the configurations whose FIELD is one of the values, or with
                                  FIELD<=N or FIELD>=N a number in that range (repeatable; all must hold).
                                  FIELD is a configuration's field: size, hub, w, change, budget,
                                  access, locality, mode, heap, access_mode, implementation, ...
            """;

    static final List<String> FAILURE_HEADER = List.of("experiment", "mode", "model_size_objects", "granularity",
            "eviction_budget", "fork", "phase", "exit_code", "message", "hub_policy", "objects_per_partition",
            "implementation", "eviction_budget_unit", "working_set", "change_kind", "access_distribution",
            "locality", "heap_series", "xmx_mb", "error_class", "session_history", "application_held",
            "variant", "access_mode", "changes", "session");

    /** The scenario parameter carrying the run seed, from which scenarios generate their models. */
    public static final String DATA_SEED_PARAM = "data_seed";

    /** Environment variables that would add JVM flags behind the runner's back; removed for forks. */
    static final List<String> JVM_OPTION_VARIABLES = List.of("JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS");

    /** Flags that would make {@code System.gc()} a no-op or concurrent, breaking the memory method. */
    static final List<String> FORBIDDEN_FLAGS = List.of("-XX:+DisableExplicitGC", "-XX:+ExplicitGCInvokesConcurrent");

    private static final Pattern GC_FLAG = Pattern.compile("-XX:\\+Use(\\w+)GC");

    private ExperimentRunner() {
    }

    /** Everything a run can be told; {@code null} means "the profile's or experiment's default". */
    public record Options(Profile profile, List<String> experiments, Integer forks, Integer warmup,
                          Integer iterations, Path out, Path work, long seed, List<String> jvmArgs,
                          List<String> largeJvmArgs, Duration timeout, boolean allowDirty, boolean keepWork,
                          List<String> implementations, List<String> modes, List<String> bookkeepings, int parallel,
                          List<Filter> only, List<String> sidecars, MinHeap minHeap) {

        public Options {
            if (!Configuration.IMPLEMENTATIONS.containsAll(implementations)) {
                throw new IllegalArgumentException("--implementation must be one of "
                        + String.join(", ", Configuration.IMPLEMENTATIONS));
            }
            List<String> knownModes = List.of(Configuration.MONOLITH, Configuration.TESSERA, Configuration.HAND_SPLIT);
            if (!knownModes.containsAll(modes)) {
                throw new IllegalArgumentException("--mode must be one of " + String.join(", ", knownModes));
            }
            if (!Configuration.BOOKKEEPINGS.containsAll(bookkeepings)) {
                throw new IllegalArgumentException("--bookkeeping must be one of "
                        + String.join(", ", Configuration.BOOKKEEPINGS));
            }
            if (parallel < 1) {
                throw new IllegalArgumentException("--parallel must be at least 1");
            }
            if (!Configuration.SIDECAR_FORMATS.containsAll(sidecars)) {
                throw new IllegalArgumentException("--sidecars must be one of "
                        + String.join(", ", Configuration.SIDECAR_FORMATS));
            }
        }

        /** This run as a minimum-heap search between {@code floorMb} and {@code ceilingMb}. */
        public Options withMinHeap(long floorMb, long ceilingMb) {
            return new Options(profile, experiments, forks, warmup, iterations, out, work, seed, jvmArgs,
                    largeJvmArgs, timeout, allowDirty, keepWork, implementations, modes, bookkeepings, parallel,
                    only, sidecars, new MinHeap(floorMb, ceilingMb));
        }

        public static Options of(Profile profile) {
            return new Options(profile, List.of(), null, null, null, null, null, 1L, List.of(), List.of(), null, false,
                    false, List.of(), List.of(), List.of(), 1, List.of(), List.of(), null);
        }

        public Options withOut(Path newOut) {
            return new Options(profile, experiments, forks, warmup, iterations, newOut, work, seed, jvmArgs,
                    largeJvmArgs, timeout, allowDirty, keepWork, implementations, modes,
                    bookkeepings, parallel, only, sidecars, minHeap);
        }

        public Options withWork(Path newWork) {
            return new Options(profile, experiments, forks, warmup, iterations, out, newWork, seed, jvmArgs,
                    largeJvmArgs, timeout, allowDirty, keepWork, implementations, modes,
                    bookkeepings, parallel, only, sidecars, minHeap);
        }

        /** These flags for the equal-heap series (every mode), in place of the profile's. */
        public Options withJvmArgs(List<String> flags) {
            return new Options(profile, experiments, forks, warmup, iterations, out, work, seed, List.copyOf(flags),
                    largeJvmArgs, timeout, allowDirty, keepWork, implementations, modes,
                    bookkeepings, parallel, only, sidecars, minHeap);
        }

        /** Up to {@code lanes} forks at once. */
        public Options withParallel(int lanes) {
            return new Options(profile, experiments, forks, warmup, iterations, out, work, seed, jvmArgs,
                    largeJvmArgs, timeout, allowDirty, keepWork, implementations, modes, bookkeepings, lanes,
                    only, sidecars, minHeap);
        }

        public Options withExperiments(List<String> names) {
            return new Options(profile, List.copyOf(names), forks, warmup, iterations, out, work, seed, jvmArgs,
                    largeJvmArgs, timeout, allowDirty, keepWork, implementations, modes,
                    bookkeepings, parallel, only, sidecars, minHeap);
        }

        public static Options parse(String[] args) {
            Profile profile = null;
            List<String> experiments = new ArrayList<>();
            List<String> jvmArgs = new ArrayList<>();
            List<String> largeJvmArgs = new ArrayList<>();
            Integer forks = null;
            Integer warmup = null;
            Integer iterations = null;
            Path out = null;
            Path work = null;
            long seed = 1L;
            Duration timeout = null;
            boolean allowDirty = false;
            boolean keepWork = false;
            List<String> implementations = new ArrayList<>();
            List<Filter> only = new ArrayList<>();
            List<String> modes = new ArrayList<>();
            List<String> bookkeepings = new ArrayList<>();
            List<String> sidecars = new ArrayList<>();
            int parallel = 1;
            boolean minHeap = false;
            long minHeapFloor = MinHeapSearch.FLOOR_MB;
            long minHeapCeiling = MinHeapSearch.CEILING_MB;
            List<String> tokens = new ArrayList<>();
            for (String arg : args) {
                if (arg != null && !arg.isBlank()) {
                    tokens.add(arg.trim());
                }
            }
            for (int i = 0; i < tokens.size(); i++) {
                String token = tokens.get(i);
                switch (token) {
                    case "--profile" -> profile = Profile.parse(value(tokens, ++i, token));
                    case "--experiment" -> experiments.add(value(tokens, ++i, token));
                    case "--forks" -> forks = positive(value(tokens, ++i, token), token, 1);
                    case "--warmup" -> warmup = positive(value(tokens, ++i, token), token, 0);
                    case "--iterations" -> iterations = positive(value(tokens, ++i, token), token, 1);
                    case "--seed" -> seed = Long.parseLong(value(tokens, ++i, token));
                    case "--jvm-arg" -> jvmArgs.add(value(tokens, ++i, token));
                    case "--large-jvm-arg" -> largeJvmArgs.add(value(tokens, ++i, token));
                    case "--timeout" -> timeout = Duration.ofSeconds(positive(value(tokens, ++i, token), token, 1));
                    case "--out" -> out = Path.of(value(tokens, ++i, token));
                    case "--work" -> work = Path.of(value(tokens, ++i, token));
                    case "--allow-dirty" -> allowDirty = true;
                    case "--keep-work" -> keepWork = true;
                    case "--implementation" -> implementations.add(value(tokens, ++i, token));
                    case "--only" -> only.add(Filter.parse(value(tokens, ++i, token)));
                    case "--mode" -> modes.add(value(tokens, ++i, token));
                    case "--bookkeeping" -> bookkeepings.add(value(tokens, ++i, token));
                    case "--sidecars" -> sidecars.add(value(tokens, ++i, token));
                    case "--parallel" -> parallel = positive(value(tokens, ++i, token), token, 1);
                    case "--min-heap" -> minHeap = true;
                    case "--min-heap-floor" -> minHeapFloor = positive(value(tokens, ++i, token), token, 1);
                    case "--min-heap-ceiling" -> minHeapCeiling = positive(value(tokens, ++i, token), token, 2);
                    default -> throw new IllegalArgumentException("unknown option " + token);
                }
            }
            if (profile == null) {
                throw new IllegalArgumentException("--profile smoke|pilot|full is required");
            }
            return new Options(profile, List.copyOf(experiments), forks, warmup, iterations, out, work, seed,
                    List.copyOf(jvmArgs), List.copyOf(largeJvmArgs), timeout, allowDirty, keepWork, List.copyOf(implementations),
                    List.copyOf(modes), List.copyOf(bookkeepings), parallel, List.copyOf(only), List.copyOf(sidecars),
                    minHeap ? new MinHeap(minHeapFloor, minHeapCeiling) : null);
        }

        private static String value(List<String> tokens, int index, String option) {
            if (index >= tokens.size()) {
                throw new IllegalArgumentException(option + " needs a value");
            }
            return tokens.get(index);
        }

        private static int positive(String value, String option, int minimum) {
            int parsed = Integer.parseInt(value);
            if (parsed < minimum) {
                throw new IllegalArgumentException(option + " must be at least " + minimum);
            }
            return parsed;
        }
    }

    /**
     * A minimum-heap run ({@code --min-heap}): instead of measuring, search each configuration's minimum heap between
     * {@code floorMb} and {@code ceilingMb} ({@link MinHeapSearch}).
     */
    public record MinHeap(long floorMb, long ceilingMb) {

        public MinHeap {
            if (floorMb < 1 || ceilingMb <= floorMb) {
                throw new IllegalArgumentException("--min-heap-floor must be at least 1 and below --min-heap-ceiling: "
                        + floorMb + ", " + ceilingMb);
            }
        }
    }

    /**
     * {@code designed} as the run asks for it: only the modes {@code --mode} names, and each Tessera scenario cell
     * under each bookkeeping {@code --bookkeeping} names and with its sidecars in each format {@code --sidecars}
     * names, side by side. A cell with a variant of its own (the equivalence runs, which have their own bookkeeping
     * and sidecar dimensions) and a microbenchmark run once, as designed.
     */
    public static List<Configuration> inBookkeepings(List<Configuration> designed, boolean scenario, Options options) {
        List<String> bookkeepings = options.bookkeepings().isEmpty() ? List.of("map") : options.bookkeepings();
        List<Configuration> all = new ArrayList<>();
        for (Configuration config : designed) {
            if (!options.modes().isEmpty() && !options.modes().contains(config.mode())) {
                continue;
            }
            if (!scenario || !config.mode().equals(Configuration.TESSERA) || config.variant() != null) {
                all.add(config);
                continue;
            }
            List<String> formats = options.sidecars().isEmpty() ? List.of("properties") : options.sidecars();
            for (String bookkeeping : bookkeepings) {
                Configuration kept = bookkeeping.equals("emf")
                        ? config.withVariantToken(Configuration.EMF_BOOKKEEPING) : config;
                for (String format : formats) {
                    all.add(format.equals("properties")
                            ? kept : kept.withVariantToken(format + Configuration.SIDECARS_SUFFIX));
                }
            }
        }
        return all;
    }

    /**
     * The configurations a run measures of an experiment's {@code designed} ones: in the modes and bookkeepings it
     * asks for ({@link #inBookkeepings}), with its warmup and iterations; a scenario's with the run seed and under
     * each implementation it asks for, side by side; the monolith's also at the large heap; and of those, only the
     * ones every {@code --only} filter admits.
     */
    public static List<Configuration> planned(List<Configuration> designed, boolean scenario, Options options,
                                              long runSeed) {
        List<Configuration> planned = new ArrayList<>();
        for (Configuration config : inBookkeepings(designed, scenario, options)) {
            Configuration base = config.withIterations(options.warmup(), options.iterations());
            List<Configuration> implemented = new ArrayList<>();
            if (!scenario) {
                implemented.add(base);
            } else {
                // Scenarios generate their models from the run seed, so --seed also varies the data.
                base = base.withParam(DATA_SEED_PARAM, Long.toString(runSeed));
                if (options.implementations().isEmpty()) {
                    implemented.add(base);
                }
                for (String implementation : options.implementations()) {
                    implemented.add(base.withImplementation(implementation));
                }
            }
            for (Configuration each : implemented) {
                List<Configuration> series = new ArrayList<>(List.of(each));
                if (each.mode().equals(Configuration.MONOLITH) && each.heapSeries().equals(Configuration.HEAP_EQUAL)) {
                    // The monolith also runs at a heap large enough to complete, labelled as such, so a run
                    // reports both what it does at the equal heap (perhaps an OutOfMemoryError) and what it
                    // costs when it fits.
                    series.add(each.withHeapSeries(Configuration.HEAP_LARGE));
                }
                for (Configuration one : series) {
                    if (options.only().stream().allMatch(filter -> filter.admits(one))) {
                        planned.add(one);
                    }
                }
            }
        }
        return planned;
    }

    /**
     * One {@code --only} filter: a configuration field ({@link Configuration#fields}, as {@code size}, {@code hub},
     * {@code w}) and the values it admits, or with {@code <=} or {@code >=} the numbers.
     */
    public record Filter(String field, String operator, List<String> values) {

        private static final Pattern FORM = Pattern.compile("([A-Za-z_.]+)\\s*(<=|>=|=)\\s*(.+)");

        public static Filter parse(String text) {
            Matcher matcher = FORM.matcher(text.strip());
            if (!matcher.matches()) {
                throw new IllegalArgumentException("--only wants FIELD=V[,V], FIELD<=N or FIELD>=N, not " + text);
            }
            List<String> values = java.util.Arrays.stream(matcher.group(3).split(",")).map(String::strip).toList();
            if (!matcher.group(2).equals("=")) {
                if (values.size() != 1) {
                    throw new IllegalArgumentException("--only " + text + ": " + matcher.group(2) + " takes one number");
                }
                Double.parseDouble(values.get(0)); // a number, or fail now rather than per configuration
            }
            return new Filter(matcher.group(1), matcher.group(2), values);
        }

        /** Whether {@code config} passes this filter; a field it does not have is refused by name. */
        public boolean admits(Configuration config) {
            Map<String, String> fields = config.fields();
            if (!fields.containsKey(field)) {
                throw new IllegalArgumentException("--only: no configuration field " + field + "; the fields are "
                        + String.join(", ", fields.keySet()));
            }
            String value = fields.get(field);
            return switch (operator) {
                case "=" -> values.contains(value);
                default -> {
                    if (value == null || value.isEmpty()) {
                        yield false;
                    }
                    double number = Double.parseDouble(value);
                    double bound = Double.parseDouble(values.get(0));
                    yield operator.equals("<=") ? number <= bound : number >= bound;
                }
            };
        }
    }

    /** What a run produced. */
    public record Result(Path runDirectory, int measurementRows, int failures) {
    }

    /** The run would break a rule (a dirty tree for the full profile) and was not started. */
    public static final class RefusedException extends RuntimeException {
        RefusedException(String message) {
            super(message);
        }
    }

    public static void main(String[] args) {
        Options options;
        try {
            if (List.of(args).contains("--help")) {
                System.out.print(USAGE);
                return;
            }
            options = Options.parse(args);
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            System.err.print(USAGE);
            System.exit(2);
            return;
        }
        try {
            Result result = run(options);
            System.out.printf("%d measurement rows, %d failed forks: %s%n", result.measurementRows(),
                    result.failures(), result.runDirectory());
            System.exit(result.failures() == 0 ? 0 : 1);
        } catch (RefusedException e) {
            System.err.println(e.getMessage());
            System.exit(2);
        } catch (Exception e) {
            e.printStackTrace();
            System.exit(1);
        }
    }

    /**
     * Refuse {@code configs} if any measures EMF Transaction and it is not on the class path. A full run measures
     * both access modes (spec §12.4) unless {@code EXPERIMENT_ACCESS=PLAIN} leaves EMF Transaction out.
     */
    static void requireAccessModes(List<Configuration> configs) {
        if (configs.stream().anyMatch(Configuration::transactional) && !WorkloadAccess.transactionAvailable()) {
            throw new IllegalStateException("this run measures EMF Transaction (spec §12.4), which is not on the class"
                    + " path: run with -Pexperiments,emf-transaction, or set " + WorkloadAccess.ACCESS_ENV
                    + "=PLAIN to leave it out on purpose");
        }
    }

    public static Result run(Options options) throws IOException, InterruptedException {
        Instant start = Instant.now();
        Profile profile = options.profile();
        Path cwd = Path.of("").toAbsolutePath();
        Path repository = Git.topLevel(cwd).orElse(cwd);
        Git git = Git.describe(repository);
        boolean dirty = !Boolean.FALSE.equals(git.dirty()); // unknown counts as dirty
        if (profile.requiresCleanTree() && dirty && !options.allowDirty()) {
            throw new RefusedException(refusal(git));
        }

        Map<String, List<String>> seriesFlags = Map.of(
                Configuration.HEAP_EQUAL, options.jvmArgs().isEmpty() ? profile.defaultJvmArgs() : options.jvmArgs(),
                Configuration.HEAP_LARGE, options.largeJvmArgs().isEmpty()
                        ? profile.defaultLargeJvmArgs() : options.largeJvmArgs());
        for (List<String> flags : seriesFlags.values()) {
            for (String arg : flags) {
                if (FORBIDDEN_FLAGS.contains(arg)) {
                    throw new IllegalArgumentException(arg + " would break the memory method (System.gc() must run a full GC)");
                }
            }
        }
        List<String> requested = options.experiments().isEmpty() ? allExperimentNames() : options.experiments();
        for (String name : requested) { // before anything is written: every EMF Transaction fork would fail
            Optional<Scenario> scenario = Scenarios.all().stream().filter(s -> s.name().equals(name)).findFirst();
            if (scenario.isPresent()) {
                requireAccessModes(scenario.get().configurations(profile));
            }
            if (options.parallel() > 1 && (scenario.isEmpty() || scenario.get().timed())) {
                // Forks at once share the machine, and one's time would be another's load.
                throw new IllegalArgumentException("--parallel runs only experiments that time nothing (equivalence"
                        + " and exhaustive): " + name + " is timed");
            }
            if (options.minHeap() != null && (scenario.isEmpty() || !scenario.get().minHeap())) {
                throw new IllegalArgumentException("--min-heap searches the minimum heap of a scenario's workload, and "
                        + name + " has none to search: run it without --min-heap");
            }
            if (scenario.isPresent() && !options.only().isEmpty()) {
                List<Configuration> designed = scenario.get().configurations(profile);
                if (!designed.isEmpty() && planned(designed, true, options, options.seed()).isEmpty()) {
                    throw new IllegalArgumentException("--only admits none of " + name + "'s " + designed.size()
                            + " configurations in the " + profile.label() + " profile");
                }
            }
        }
        Path outBase = (options.out() != null ? options.out() : repository.resolve(profile.defaultOutput()))
                .toAbsolutePath();
        Path workBase = (options.work() != null ? options.work() : repository.resolve("target/experiments/work"))
                .toAbsolutePath();
        Files.createDirectories(outBase);
        String runId = uniqueRunId(outBase, start, git, dirty);
        Path runDir = Files.createDirectories(outBase.resolve(runId));
        Path workDir = Files.createDirectories(workBase.resolve(runId));

        long runSeed = options.seed();
        long orderSeed = runSeed * 0x9E3779B97F4A7C15L + 1;
        long bootstrapSeed = runSeed * 31 + 7;

        // Scenarios and microbenchmarks share one name space; microbenchmarks exist only with -Pjmh.
        List<String> experimentNames = new ArrayList<>();
        List<Planned> plan = new ArrayList<>();
        for (String name : requested) {
            Optional<Scenario> scenario = Scenarios.all().stream().filter(s -> s.name().equals(name)).findFirst();
            Microbenchmark micro = scenario.isPresent() ? null : Microbenchmarks.byName(name);
            experimentNames.add(name);
            List<Configuration> designed = scenario.isPresent()
                    ? scenario.get().configurations(profile) : micro.configurations(profile);
            for (Configuration config : planned(designed, micro == null, options, runSeed)) {
                if (options.minHeap() != null) {
                    if (config.heapSeries().equals(Configuration.HEAP_LARGE)) {
                        continue; // the heap is what the search varies, so the monolith's two series are one
                    }
                    // A probe runs the workload once, cold, unless the run asks for more.
                    config = config.withIterations(options.warmup() == null ? 0 : options.warmup(),
                            options.iterations() == null ? 1 : options.iterations());
                }
                plan.add(new Planned(config, micro != null));
            }
        }
        List<Configuration> configs = plan.stream().map(Planned::config).toList();
        int[] forksOf = new int[configs.size()];
        for (int i = 0; i < configs.size(); i++) {
            forksOf[i] = forks(options, profile, configs.get(i));
        }
        Duration timeout = options.timeout() != null ? options.timeout() : profile.defaultTimeout();
        Path logs = Files.createDirectories(workDir.resolve("logs"));
        ForkLauncher launcher = new ForkLauncher(logs);

        // Prepare each distinct model once, at the large heap: building a model is not measured, and the
        // largest monolith must be generated in memory to be written.
        List<List<String>> failures = new ArrayList<>();
        Map<Integer, Path> prepared = new HashMap<>();
        Map<String, ForkLauncher.Outcome> preparedByKey = new HashMap<>();
        List<String> prepareFlags = seriesFlags.get(Configuration.HEAP_LARGE);
        for (int i = 0; i < configs.size(); i++) {
            if (plan.get(i).micro()) {
                continue; // a microbenchmark builds its model inside each of its own forks
            }
            Configuration config = configs.get(i);
            Path cache = workDir.resolve("cache").resolve(config.cacheKey());
            ForkLauncher.Outcome outcome = preparedByKey.get(config.cacheKey());
            if (outcome == null) {
                System.out.printf("prepare %s%n", config.label());
                outcome = launcher.run("prepare-" + i, prepareFlags,
                        List.of("prepare", config.encode(), cache.toString()), timeout);
                preparedByKey.put(config.cacheKey(), outcome);
            }
            if (outcome.succeeded()) {
                prepared.put(i, cache);
            } else {
                failures.add(failureRow(config, 0, "prepare", outcome, prepareFlags));
            }
        }

        List<MeasurementRow> measurements = new ArrayList<>();
        Map<String, List<Properties>> metas = new HashMap<>();
        AtomicInteger forksSucceeded = new AtomicInteger();
        List<List<String>> probeRows = new ArrayList<>();
        Path rowsDir = Files.createDirectories(workDir.resolve("rows"));
        if (options.minHeap() != null) {
            int forksPerProbe = options.forks() != null ? options.forks()
                    : profile == Profile.SMOKE ? 1 : MIN_HEAP_FORKS;
            List<String> probeBase = withoutHeapSize(seriesFlags.get(Configuration.HEAP_EQUAL));
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < configs.size(); i++) {
                if (prepared.containsKey(i)) {
                    order.add(i);
                }
            }
            Collections.shuffle(order, new Random(orderSeed));
            int searched = 0;
            for (int i : order) {
                Configuration config = configs.get(i);
                System.out.printf("[%d/%d] minimum heap of %s%n", ++searched, order.size(), config.label());
                int index = i;
                MinHeapSearch.Result found = MinHeapSearch.search(options.minHeap().floorMb(),
                        options.minHeap().ceilingMb(), forksPerProbe, (xmxMb, fork) -> {
                            String name = "c" + index + "-" + xmxMb + "m-f" + fork;
                            Path resultFile = rowsDir.resolve(name + ".probe.properties");
                            Path metaFile = rowsDir.resolve(name + ".properties");
                            Path scratch = Files.createDirectories(workDir.resolve("scratch").resolve(name));
                            List<String> flags = new ArrayList<>(List.of("-Xms" + xmxMb + "m", "-Xmx" + xmxMb + "m"));
                            flags.addAll(probeBase);
                            ForkLauncher.Outcome outcome = launcher.run("probe-" + name, flags, List.of("probe",
                                    config.encode(), prepared.get(index).toString(), scratch.toString(),
                                    Integer.toString(fork), resultFile.toString(), metaFile.toString()), timeout);
                            FileTrees.delete(scratch);
                            MinHeapSearch.ProbeFork probe;
                            if (outcome.succeeded()) {
                                Properties result = loadProperties(resultFile);
                                double wallMillis = Long.parseLong(result.getProperty("wall_nanos")) / 1e6;
                                double pauseMillis = Long.parseLong(result.getProperty("gc_pause_millis"));
                                probe = new MinHeapSearch.ProbeFork(xmxMb, fork, true,
                                        wallMillis > 0 ? pauseMillis / wallMillis : 0, wallMillis / 1000, 0, "");
                                metas.computeIfAbsent(Configuration.HEAP_EQUAL, k -> new ArrayList<>())
                                        .add(withoutHeapSize(loadProperties(metaFile)));
                                forksSucceeded.incrementAndGet();
                            } else {
                                probe = new MinHeapSearch.ProbeFork(xmxMb, fork, false, Double.NaN, Double.NaN,
                                        outcome.exitCode(), outcome.errorClass());
                            }
                            System.out.printf("  %d MiB fork %d: %s%n", xmxMb, fork, probe.completed() ? "completed"
                                    : probe.exited() ? String.format(Locale.ROOT, "GC %.0f%% of its time",
                                    100 * probe.gcTimeFraction()) : probe.errorClass());
                            return probe;
                        });
                for (MinHeapSearch.ProbeFork probe : found.forks()) {
                    probeRows.add(probeRow(config, probe));
                }
                if (found.minHeapMb() == null) {
                    MinHeapSearch.ProbeFork last = found.forks().get(found.forks().size() - 1);
                    failures.add(failureRow(config, last.fork(), "min-heap", new ForkLauncher.Outcome(last.exitCode(),
                            "no probe up to " + options.minHeap().ceilingMb() + " MiB completed",
                            last.exited() ? "gc_time" : last.errorClass()), probeBase));
                } else {
                    measurements.add(MeasurementRow.of(config, 0, 1, "min_heap",
                            found.minHeapMb() * 1024d * 1024d, "bytes"));
                    measurements.add(MeasurementRow.of(config, 0, 1, "min_heap_at_floor", found.atFloor() ? 1 : 0,
                            "flag"));
                }
            }
        } else {
            // One task per scenario fork, and one per microbenchmark configuration (its harness runs all of
            // that configuration's forks); shuffled together.
            List<Task> tasks = new ArrayList<>();
            for (int i = 0; i < configs.size(); i++) {
                if (plan.get(i).micro()) {
                    tasks.add(new Task(i, 0));
                } else if (prepared.containsKey(i)) {
                    for (int fork = 1; fork <= forksOf[i]; fork++) {
                        tasks.add(new Task(i, fork));
                    }
                }
            }
            Collections.shuffle(tasks, new Random(orderSeed));

            Map<Task, List<MeasurementRow>> collected = new HashMap<>();
            AtomicInteger done = new AtomicInteger();
            Object results = new Object(); // guards collected, metas and failures while forks run at once
            ExecutorService lanes = Executors.newFixedThreadPool(options.parallel());
            List<Future<?>> running = new ArrayList<>();
            for (Task task : tasks) {
                running.add(lanes.submit(() -> {
                    Configuration config = configs.get(task.config());
                    boolean micro = plan.get(task.config()).micro();
                    int forks = forksOf[task.config()];
                    String name = "c" + task.config() + (micro ? "-jmh" : "-f" + task.fork());
                    Path rowsFile = rowsDir.resolve(name + ".csv");
                    Path metaFile = rowsDir.resolve(name + ".properties");
                    ForkLauncher.Outcome outcome;
                    List<String> flags = seriesFlags.get(config.heapSeries());
                    if (micro) {
                        System.out.printf("[%d/%d] measure %s (%d forks)%n", done.incrementAndGet(), tasks.size(), config.label(), forks);
                        outcome = launcher.run("measure-" + name, flags, List.of("jmh", config.encode(), Integer.toString(forks),
                                rowsFile.toString(), metaFile.toString(), logs.resolve(name + ".harness.log").toString()),
                                timeout.multipliedBy(forks));
                    } else {
                        System.out.printf("[%d/%d] measure %s fork %d%n", done.incrementAndGet(), tasks.size(), config.label(), task.fork());
                        Path scratch = Files.createDirectories(workDir.resolve("scratch").resolve(name));
                        outcome = launcher.run("measure-" + name, flags, List.of("measure", config.encode(),
                                prepared.get(task.config()).toString(), scratch.toString(), Integer.toString(task.fork()),
                                rowsFile.toString(), metaFile.toString()), timeout);
                        FileTrees.delete(scratch);
                    }
                    if (outcome.succeeded()) {
                        List<MeasurementRow> rows = new ArrayList<>();
                        for (List<String> cells : Csv.read(rowsFile)) {
                            rows.add(MeasurementRow.parse(cells));
                        }
                        Properties meta = loadProperties(metaFile);
                        synchronized (results) {
                            collected.put(task, rows);
                            metas.computeIfAbsent(config.heapSeries(), k -> new ArrayList<>()).add(meta);
                        }
                        forksSucceeded.addAndGet(micro ? forks : 1);
                    } else {
                        List<String> failure = failureRow(config, task.fork(), micro ? "jmh" : "measure", outcome, flags);
                        synchronized (results) {
                            failures.add(failure);
                        }
                    }
                    return null;
                }));
            }
            lanes.shutdown();
            try {
                for (Future<?> fork : running) {
                    fork.get();
                }
            } catch (ExecutionException e) {
                lanes.shutdownNow();
                if (e.getCause() instanceof IOException io) {
                    throw io;
                }
                if (e.getCause() instanceof InterruptedException interrupted) {
                    throw interrupted;
                }
                if (e.getCause() instanceof RuntimeException runtime) {
                    throw runtime;
                }
                throw new IllegalStateException(e.getCause());
            }

            for (int i = 0; i < configs.size(); i++) {
                if (plan.get(i).micro()) {
                    measurements.addAll(collected.getOrDefault(new Task(i, 0), List.of()));
                } else {
                    for (int fork = 1; fork <= forksOf[i]; fork++) {
                        measurements.addAll(collected.getOrDefault(new Task(i, fork), List.of()));
                    }
                }
            }
        }
        Path measurementsFile = runDir.resolve("measurements.csv");
        Csv.write(measurementsFile, MeasurementRow.HEADER, measurements.stream().map(MeasurementRow::cells).toList());
        Path summaryFile = runDir.resolve("summary.csv");
        Csv.write(summaryFile, Summary.HEADER, Summary.rows(measurements, bootstrapSeed));
        Path failuresFile = runDir.resolve("failures.csv");
        Csv.write(failuresFile, FAILURE_HEADER, failures);
        Path minHeapFile = null;
        if (options.minHeap() != null) {
            minHeapFile = runDir.resolve("min-heap.csv");
            Csv.write(minHeapFile, MIN_HEAP_HEADER, probeRows);
        }

        Instant end = Instant.now();
        Map<String, Object> environment = Json.object();
        environment.put("schema_version", 1);
        environment.put("run_id", runId);
        environment.put("profile", profile.label());
        environment.put("start_time", start.toString());
        environment.put("end_time", end.toString());
        environment.put("git", gitSection(git, dirty, options.allowDirty()));
        Map<String, Object> seeds = Json.object();
        seeds.put("run", runSeed);
        seeds.put("order", orderSeed);
        seeds.put("bootstrap", bootstrapSeed);
        seeds.put("data", runSeed);
        environment.put("seeds", seeds);
        environment.put("jdk", EnvironmentInfo.jdk());
        environment.put("jvm", jvmSection(options.minHeap() == null ? seriesFlags : Map.of(Configuration.HEAP_EQUAL,
                withoutHeapSize(seriesFlags.get(Configuration.HEAP_EQUAL)), Configuration.HEAP_LARGE,
                seriesFlags.get(Configuration.HEAP_LARGE)), metas));
        environment.put("host", EnvironmentInfo.host());
        Map<String, Object> storage = Json.object();
        storage.put("work_directory_filesystem", EnvironmentInfo.filesystemType(workDir));
        storage.put("results_directory_filesystem", EnvironmentInfo.filesystemType(runDir));
        environment.put("storage", storage);
        Map<String, Object> software = Json.object();
        software.put("emf", EnvironmentInfo.emfVersions());
        software.put("tessera_version", EnvironmentInfo.tesseraVersion());
        environment.put("software", software);
        environment.put("memory_method", memoryMethod(metas.values().stream().flatMap(List::stream).toList()));
        Map<String, Object> runner = Json.object();
        runner.put("experiments", experimentNames);
        runner.put("configurations", configs.size());
        runner.put("forks_per_configuration", options.forks() != null ? options.forks()
                : java.util.Arrays.stream(forksOf).boxed().distinct().sorted().toList());
        runner.put("fork_timeout_seconds", timeout.toSeconds());
        runner.put("measurement_forks_succeeded", forksSucceeded.get());
        runner.put("parallel_forks", options.parallel());
        runner.put("implementations", options.implementations().isEmpty()
                ? List.of(Configuration.DYNAMIC) : options.implementations());
        runner.put("bookkeepings", options.bookkeepings().isEmpty() ? List.of("map") : options.bookkeepings());
        runner.put("sidecars", options.sidecars().isEmpty() ? List.of("properties") : options.sidecars());
        runner.put("only", options.only().stream().map(f -> f.field() + f.operator() + String.join(",", f.values()))
                .toList());
        if (options.minHeap() != null) {
            Map<String, Object> minHeap = Json.object();
            minHeap.put("floor_mb", options.minHeap().floorMb());
            minHeap.put("ceiling_mb", options.minHeap().ceilingMb());
            minHeap.put("resolution", "the larger of " + MinHeapSearch.RESOLUTION_MB + " MiB and "
                    + Math.round(MinHeapSearch.RESOLUTION_FRACTION * 100) + "% of the heap");
            minHeap.put("forks_per_probe", options.forks() != null ? options.forks()
                    : profile == Profile.SMOKE ? 1 : MIN_HEAP_FORKS);
            minHeap.put("completed", "the fork exits normally and its pause collectors' time is at most "
                    + Math.round(MinHeapSearch.GC_TIME_LIMIT * 100) + "% of its workload's wall time; a probe succeeds"
                    + " if every fork completes, and stops at the first that does not");
            minHeap.put("probe_flags", "-Xms = -Xmx = the probe's heap, then the equal series' other flags");
            runner.put("min_heap", minHeap);
        }
        runner.put("failures", failures.size());
        runner.put("measurement_rows", measurements.size());
        environment.put("runner", runner);
        Path environmentFile = runDir.resolve("environment.json");
        Files.writeString(environmentFile, Json.write(environment), StandardCharsets.UTF_8);

        List<List<String>> checksums = new ArrayList<>();
        List<Path> written = new ArrayList<>(List.of(measurementsFile, summaryFile, failuresFile, environmentFile));
        if (minHeapFile != null) {
            written.add(minHeapFile);
        }
        for (Path file : written) {
            checksums.add(List.of(file.getFileName().toString(), sha256(file)));
        }
        Csv.write(runDir.resolve("sha256.csv"), List.of("file", "sha256"), checksums);

        if (!options.keepWork()) {
            FileTrees.delete(workDir);
        }
        return new Result(runDir, measurements.size(), failures.size());
    }

    /** Forks a minimum-heap probe runs in the pilot and full profiles, unless {@code --forks} says otherwise. */
    static final int MIN_HEAP_FORKS = 3;

    /** The columns of {@code min-heap.csv}: the configuration's, then one probe fork's. */
    static final List<String> MIN_HEAP_HEADER = List.of("experiment", "mode", "model_size_objects", "granularity",
            "eviction_budget", "hub_policy", "objects_per_partition", "implementation", "eviction_budget_unit",
            "working_set", "change_kind", "access_distribution", "locality", "session_history", "application_held",
            "variant", "access_mode", "changes", "session", "probe_xmx_mb", "fork", "completed", "gc_time_fraction",
            "wall_seconds", "exit_code", "error_class");

    private static List<String> probeRow(Configuration config, MinHeapSearch.ProbeFork probe) {
        return List.of(config.experiment(), config.mode(), Long.toString(config.modelSizeObjects()),
                config.granularity(), Configuration.cell(config.evictionBudget()), config.hubPolicy(),
                Configuration.cell(config.objectsPerPartition()), config.implementation(),
                Configuration.cell(config.evictionBudgetUnit()), Configuration.cell(config.workingSet()),
                Configuration.cell(config.changeKind()), Configuration.cell(config.accessDistribution()),
                Configuration.cell(config.locality()), Configuration.cell(config.sessionHistory()),
                Configuration.cell(config.applicationHeld()), Configuration.cell(config.variant()),
                config.accessMode(), Configuration.cell(config.changes()), Configuration.cell(config.session()),
                Long.toString(probe.xmxMb()), Integer.toString(probe.fork()),
                Boolean.toString(probe.completed()), probe.exited() ? Csv.number(probe.gcTimeFraction()) : "",
                probe.exited() ? Csv.number(probe.wallSeconds()) : "", Integer.toString(probe.exitCode()),
                probe.errorClass());
    }

    /** {@code flags} without their heap sizes, {@code -Xms} and {@code -Xmx}, which a probe sets itself. */
    static List<String> withoutHeapSize(List<String> flags) {
        return flags.stream().filter(flag -> !flag.startsWith("-Xms") && !flag.startsWith("-Xmx")).toList();
    }

    /** A fork's meta file without its heap sizes, so probes at different heaps compare as the same flags. */
    private static Properties withoutHeapSize(Properties meta) {
        List<String> arguments = withoutHeapSize(listProperty(meta, "argument", "arguments"));
        Properties stripped = new Properties();
        stripped.putAll(meta);
        for (int i = 0; i < Integer.parseInt(meta.getProperty("arguments", "0")); i++) {
            stripped.remove("argument." + i);
        }
        stripped.remove("heap.init"); // the probe's, which differs from probe to probe
        stripped.remove("heap.max");
        stripped.setProperty("arguments", Integer.toString(arguments.size()));
        for (int i = 0; i < arguments.size(); i++) {
            stripped.setProperty("argument." + i, arguments.get(i));
        }
        return stripped;
    }

    /** The scenario parameter by which a configuration sets its own fork count. */
    public static final String FORKS_PARAM = "forks";

    /** {@code --forks} if given, else the configuration's {@value #FORKS_PARAM} parameter, else the profile's. */
    static int forks(Options options, Profile profile, Configuration config) {
        if (options.forks() != null) {
            return options.forks();
        }
        String own = config.params().get(FORKS_PARAM);
        return own != null ? Integer.parseInt(own) : profile.defaultForks();
    }

    /** One configuration to run, and whether a microbenchmark harness runs it. */
    private record Planned(Configuration config, boolean micro) {
    }

    /** One launch: a scenario fork, or (fork 0) a microbenchmark configuration with all its forks. */
    private record Task(int config, int fork) {
    }

    /** Every scenario, then every microbenchmark on the class path. */
    static List<String> allExperimentNames() {
        List<String> names = new ArrayList<>();
        Scenarios.all().forEach(s -> names.add(s.name()));
        Microbenchmarks.all().forEach(m -> names.add(m.name()));
        return names;
    }

    private static String refusal(Git git) {
        if (git.dirty() == null) {
            return "Refusing the full profile: cannot tell whether the working tree is clean (no git?). "
                    + "Pass --allow-dirty to run anyway; the run is marked -dirty.";
        }
        List<String> shown = git.dirtyPaths().subList(0, Math.min(10, git.dirtyPaths().size()));
        return "Refusing the full profile: the working tree is dirty (" + git.dirtyPaths().size() + " paths, e.g. "
                + shown + "). Commit or stash, or pass --allow-dirty; the run is then marked -dirty.";
    }

    private static String uniqueRunId(Path outBase, Instant start, Git git, boolean dirty) {
        String date = DateTimeFormatter.ISO_LOCAL_DATE.withZone(ZoneOffset.UTC).format(start);
        String base = date + "-" + (git.shortCommit() == null ? "nogit" : git.shortCommit()) + (dirty ? "-dirty" : "");
        String candidate = base;
        for (int n = 2; Files.exists(outBase.resolve(candidate)); n++) {
            candidate = base + "-" + n;
        }
        return candidate;
    }

    private static List<String> failureRow(Configuration config, int fork, String phase, ForkLauncher.Outcome outcome,
                                           List<String> flags) {
        String xmx = lastFlag(flags, "-Xmx");
        return List.of(config.experiment(), config.mode(), Long.toString(config.modelSizeObjects()),
                config.granularity(), Configuration.cell(config.evictionBudget()), Integer.toString(fork), phase,
                Integer.toString(outcome.exitCode()), outcome.message(), config.hubPolicy(),
                Configuration.cell(config.objectsPerPartition()), config.implementation(),
                Configuration.cell(config.evictionBudgetUnit()), Configuration.cell(config.workingSet()),
                Configuration.cell(config.changeKind()), Configuration.cell(config.accessDistribution()),
                Configuration.cell(config.locality()), config.heapSeries(),
                xmx == null ? "" : Long.toString(megabytes(xmx)), outcome.errorClass(),
                Configuration.cell(config.sessionHistory()), Configuration.cell(config.applicationHeld()),
                Configuration.cell(config.variant()), config.accessMode(), Configuration.cell(config.changes()),
                Configuration.cell(config.session()));
    }

    /** A JVM size such as {@code 1g}, {@code 512m} or {@code 1048576k}, in MiB. */
    static long megabytes(String size) {
        String value = size.toLowerCase(Locale.ROOT);
        char unit = value.charAt(value.length() - 1);
        long number = Character.isDigit(unit) ? Long.parseLong(value) : Long.parseLong(value.substring(0, value.length() - 1));
        return switch (unit) {
            case 't' -> number * 1024 * 1024;
            case 'g' -> number * 1024;
            case 'm' -> number;
            case 'k' -> number / 1024;
            default -> number / (1024 * 1024);
        };
    }

    private static Map<String, Object> gitSection(Git git, boolean dirty, boolean allowDirty) {
        Map<String, Object> section = Json.object();
        section.put("commit", git.commit());
        section.put("short_commit", git.shortCommit());
        section.put("dirty", git.dirty());
        section.put("dirty_override", dirty && allowDirty);
        section.put("dirty_paths", git.dirtyPaths());
        return section;
    }

    /**
     * The JVM flags per heap series: the equal heap every mode runs at, and the large heap of the
     * monolith's second series and of every prepare fork. Within a series, every measurement fork's
     * actual flags must be the same.
     */
    private static Map<String, Object> jvmSection(Map<String, List<String>> seriesFlags,
                                                  Map<String, List<Properties>> metas) {
        Map<String, Object> section = Json.object();
        for (String series : Configuration.HEAP_SERIES) {
            section.put(series, seriesSection(seriesFlags.get(series), metas.getOrDefault(series, List.of())));
        }
        section.put("prepare_series", Configuration.HEAP_LARGE);
        List<String> removed = JVM_OPTION_VARIABLES.stream().filter(v -> System.getenv(v) != null).toList();
        section.put("removed_environment_variables", removed);
        return section;
    }

    private static Map<String, Object> seriesSection(List<String> requested, List<Properties> metas) {
        Map<String, Object> section = Json.object();
        section.put("requested_flags", requested);
        List<String> forkFlags = metas.isEmpty() ? List.of() : listProperty(metas.get(0), "argument", "arguments");
        boolean consistent = metas.stream().allMatch(m -> listProperty(m, "argument", "arguments").equals(forkFlags));
        section.put("forks", metas.size());
        section.put("fork_flags", forkFlags);
        section.put("fork_flags_consistent", consistent);
        section.put("xms", lastFlag(forkFlags.isEmpty() ? requested : forkFlags, "-Xms"));
        section.put("xmx", lastFlag(forkFlags.isEmpty() ? requested : forkFlags, "-Xmx"));
        String gc = null;
        for (String flag : forkFlags.isEmpty() ? requested : forkFlags) {
            Matcher matcher = GC_FLAG.matcher(flag);
            if (matcher.matches()) {
                gc = matcher.group(1);
            }
        }
        section.put("gc", gc == null ? "JVM default" : gc);
        section.put("collectors", metas.isEmpty() ? List.of() : listProperty(metas.get(0), "collector", "collectors"));
        String heapMax = metas.isEmpty() ? null : metas.get(0).getProperty("heap.max");
        section.put("heap_max_bytes", heapMax == null ? null : Long.valueOf(heapMax)); // none in a min-heap run
        return section;
    }

    private static Map<String, Object> memoryMethod(List<Properties> metas) {
        Map<String, Object> method = Json.object();
        method.put("heap", "System.gc() + 50 ms pause, repeated until two consecutive MemoryMXBean heap-used "
                + "readings each change by <= max(1%, 256 KiB), at most " + MemoryProbe.MAX_ROUNDS + " rounds");
        method.put("gc", "GarbageCollectorMXBean count and time deltas over the measured window; collectors "
                + "named *Concurrent*/*Cycles* reported as concurrent, the rest as pause");
        boolean rss = !metas.isEmpty() && Boolean.parseBoolean(metas.get(0).getProperty("process_memory_available"));
        method.put("process_memory", rss ? "/proc/self/status VmRSS and VmHWM" : "unavailable on this OS");
        return method;
    }

    private static List<String> listProperty(Properties properties, String prefix, String countKey) {
        int count = Integer.parseInt(properties.getProperty(countKey, "0"));
        List<String> values = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            values.add(properties.getProperty(prefix + "." + i));
        }
        return values;
    }

    private static String lastFlag(List<String> flags, String prefix) {
        String value = null;
        for (String flag : flags) {
            if (flag.startsWith(prefix)) {
                value = flag.substring(prefix.length());
            }
        }
        return value;
    }

    private static Properties loadProperties(Path file) throws IOException {
        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(file)) {
            properties.load(in);
        }
        return properties;
    }

    private static String sha256(Path file) throws IOException {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every JDK", e);
        }
    }

    /** Starts {@link ForkMain} in a fresh JVM with exactly the flags given. */
    static final class ForkLauncher {

        /**
         * How a fork ended: its exit code (-1 if it timed out), the last meaningful line of its log, and a
         * classification of the failure: {@code OutOfMemoryError}, {@code timeout}, the simple name of the
         * first exception or error the log names, or {@code exit} if it names none. Empty on success.
         */
        record Outcome(int exitCode, String message, String errorClass) {
            boolean succeeded() {
                return exitCode == 0;
            }
        }

        private static final Pattern THROWABLE = Pattern.compile("((?:[a-zA-Z_$][\\w$]*\\.)+)([A-Z][\\w$]*(?:Error|Exception))");

        private final String java;
        private final String classpath;
        private final Path logs;

        ForkLauncher(Path logs) {
            boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
            this.java = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java").toString();
            // Under Surefire the JVM's own class path is a manifest-only booter jar; the real test class
            // path is published in this property.
            this.classpath = Optional.ofNullable(System.getProperty("surefire.test.class.path"))
                    .filter(s -> !s.isBlank()).orElse(System.getProperty("java.class.path"));
            this.logs = logs;
        }

        Outcome run(String name, List<String> jvmArgs, List<String> args, Duration limit)
                throws IOException, InterruptedException {
            List<String> command = new ArrayList<>();
            command.add(java);
            command.addAll(jvmArgs);
            command.add("-cp");
            command.add(classpath);
            command.add(ForkMain.class.getName());
            command.addAll(args);
            Path log = logs.resolve(name + ".log");
            ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile());
            JVM_OPTION_VARIABLES.forEach(builder.environment()::remove);
            Process process = builder.start();
            process.getOutputStream().close();
            if (!process.waitFor(limit.toMillis(), TimeUnit.MILLISECONDS)) {
                process.destroyForcibly().waitFor(30, TimeUnit.SECONDS);
                return new Outcome(-1, "timed out after " + limit.toSeconds() + " s", "timeout");
            }
            int exit = process.exitValue();
            if (exit == 0) {
                return new Outcome(0, "", "");
            }
            List<String> lines = readLines(log);
            return new Outcome(exit, lastLine(lines), errorClass(lines));
        }

        /** {@code OutOfMemoryError} if the log names one anywhere; else the first throwable it names. */
        static String errorClass(List<String> lines) {
            String first = null;
            for (String line : lines) {
                if (line.contains("java.lang.OutOfMemoryError")) {
                    return "OutOfMemoryError";
                }
                Matcher matcher = THROWABLE.matcher(line);
                if (first == null && matcher.find()) {
                    first = matcher.group(2);
                }
            }
            return first == null ? "exit" : first;
        }

        private static List<String> readLines(Path log) {
            try {
                return Files.readAllLines(log, StandardCharsets.UTF_8);
            } catch (IOException e) {
                return List.of();
            }
        }

        private static String lastLine(List<String> lines) {
            for (int i = lines.size() - 1; i >= 0; i--) {
                String line = lines.get(i).trim();
                if (!line.isEmpty() && !line.startsWith("at ") && !line.startsWith("...")) {
                    return line.length() > 300 ? line.substring(0, 300) : line;
                }
            }
            return "no output";
        }
    }
}
