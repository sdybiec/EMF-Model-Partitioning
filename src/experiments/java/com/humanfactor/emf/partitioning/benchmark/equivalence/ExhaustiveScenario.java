// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.benchmark.runner.ExperimentRunner;
import com.humanfactor.emf.partitioning.benchmark.runner.Profile;
import com.humanfactor.emf.partitioning.benchmark.runner.Recorder;
import com.humanfactor.emf.partitioning.benchmark.runner.Scenario;

/**
 * The exhaustive short sequences ({@link ExhaustiveSequences}) as an experiment of the runner
 * ({@code --experiment exhaustive}), so that a long run's totals are recorded with the run: every sequence of up
 * to a depth, every failure point and every crash point between operations, a fork a cell.
 *
 * <p><b>Cells.</b> Hub policy × budget (B = 4 and 64) × storage (local files and the object store) × bookkeeping
 * (the maps and ADR 0015's EMF model), with plain access; and the same again under EMF Transaction when
 * {@code -Pemf-transaction} puts its strategy on the class path. The model is the tiny one, {@value #OBJECTS}
 * objects, generated from the run's seed. Storage, access strategy and bookkeeping are a row's {@code variant},
 * as {@code s3/plain} under the maps and {@code s3/plain/emf} under the EMF model. {@value #BOOKKEEPING_ENV}
 * ({@code map}, {@code emf} or both, separated by commas) runs fewer bookkeepings, and {@value #BUDGETS_ENV}
 * ({@code 4}, {@code 64} or both) fewer budgets. {@value #SIDECARS_ENV} ({@code properties}, {@code xmi},
 * {@code binary}, separated by commas) runs the cells in more sidecar formats than {@code .properties} alone (ADR
 * 0017, step 2); another format adds {@code /xmi} or {@code /binary} to the variant.
 *
 * <p><b>Depth.</b> The full profile runs every sequence of up to {@value #FULL_DEPTH} operations, fails every
 * write of each, and every read of each sequence of up to {@value #FULL_READ_FAULT_DEPTH}; the smoke profile, of
 * 1. {@value #DEPTH_ENV}, {@value #FAULT_DEPTH_ENV} and {@value #READ_FAULT_DEPTH_ENV} set others (0 fails no
 * read): a step more multiplies the run by the operations a step offers, about 25, so depth 4 wants hours a cell
 * and a {@code --timeout} to match.
 *
 * <p><b>Totals</b>, as measurement rows: {@code sequences} (run without a fault), {@code fault_runs} (replayed
 * with a failed write or read), {@code alphabet} (the operations offered at the first step), {@code divergences}, the
 * harness's own totals ({@link EquivalenceRun.Totals}, over both kinds of run) and {@code wall_time}. A divergence
 * is a finding, not a failed fork: its sequence is printed and written as a regression case to
 * {@value EquivalenceScenario#FAILURES_ENV} (default {@code target/equivalence-failures}), up to
 * {@value #MAX_DIVERGENCES} a cell. <b>The run passes when {@code divergences} is 0 in every cell.</b>
 */
public final class ExhaustiveScenario implements Scenario {

    static final String NAME = "exhaustive";
    /** The tiny model: 5 branches of 9 objects, the 20 shared writers and the root. */
    static final long OBJECTS = 66;
    static final int FULL_DEPTH = 3;
    static final int FULL_READ_FAULT_DEPTH = 2;
    static final int MAX_DIVERGENCES = 10;
    static final String DEPTH = "depth";
    static final String FAULT_DEPTH = "fault_depth";
    static final String READ_FAULT_DEPTH = "read_fault_depth";
    static final String BOOKKEEPING = "bookkeeping";
    static final String SIDECARS = "sidecars";
    static final String STORAGE = "storage";
    static final String ACCESS = "access";

    /** The longest sequence, overriding the profile's. */
    public static final String DEPTH_ENV = "EXHAUSTIVE_DEPTH";
    /** The longest sequence whose every write is failed in turn, overriding the profile's (the depth). */
    public static final String FAULT_DEPTH_ENV = "EXHAUSTIVE_FAULT_DEPTH";
    /**
     * The longest sequence whose every read is failed in turn, overriding the profile's ({@value #FULL_READ_FAULT_DEPTH}
     * in the full profile, never more than the depth); 0 fails no read.
     */
    public static final String READ_FAULT_DEPTH_ENV = "EXHAUSTIVE_READ_FAULT_DEPTH";
    /** The bookkeepings to run, {@code map} and {@code emf} separated by commas; both by default. */
    public static final String BOOKKEEPING_ENV = "EXHAUSTIVE_BOOKKEEPING";
    /**
     * The sidecar formats to run, {@code properties}, {@code xmi} and {@code binary} separated by commas;
     * {@code properties} alone by default, so that a run costs what it did before ADR 0017's step 2.
     */
    public static final String SIDECARS_ENV = "EXHAUSTIVE_SIDECARS";
    /** The budgets to run, {@code 4} and {@code 64} separated by commas; both by default. */
    public static final String BUDGETS_ENV = "EXHAUSTIVE_BUDGETS";

    @Override
    public String name() {
        return NAME;
    }

    /**
     * It checks behaviour and counts what it ran: its wall time is a note for planning runs, not a result, so its
     * forks can run at once ({@code --parallel}).
     */
    @Override
    public boolean timed() {
        return false;
    }

    @Override
    public List<Configuration> configurations(Profile profile) {
        if (profile == Profile.PILOT) {
            return List.of(); // no variance to estimate
        }
        int depth = EquivalenceScenario.positive(DEPTH_ENV, profile == Profile.FULL ? FULL_DEPTH : 1);
        int faultDepth = Math.min(depth, EquivalenceScenario.positive(FAULT_DEPTH_ENV, depth));
        int readFaultDepth = Math.min(depth, notNegative(READ_FAULT_DEPTH_ENV,
                profile == Profile.FULL ? FULL_READ_FAULT_DEPTH : 1));
        List<Configuration> configs = new ArrayList<>();
        for (EquivalenceRun.Access access : EquivalenceScenario.accesses(profile)) {
            for (EquivalenceRun.Bookkeeping bookkeeping : bookkeepings()) {
              for (EquivalenceRun.Sidecars sidecars : sidecars()) {
                for (EquivalenceRun.Storage storage : EquivalenceRun.Storage.values()) {
                    for (HubPolicy hub : List.of(HubPolicy.ROOT, HubPolicy.SHARDED)) {
                        for (int budget : budgets()) {
                            EquivalenceRun.Cell cell = new EquivalenceRun.Cell(0, OBJECTS, hub, budget);
                            Configuration config = new Configuration(NAME, Configuration.TESSERA, OBJECTS, "branch",
                                    budget, Configuration.PARTITIONS, hub.name().toLowerCase(Locale.ROOT),
                                    cell.model().objectsPerBranch(), Configuration.DYNAMIC, null, null, 0, 1,
                                    Map.of(DEPTH, Integer.toString(depth), FAULT_DEPTH, Integer.toString(faultDepth),
                                            READ_FAULT_DEPTH, Integer.toString(readFaultDepth),
                                            STORAGE, storage.name(), ACCESS, access.name(),
                                            BOOKKEEPING, bookkeeping.name(), SIDECARS, sidecars.name(),
                                            // The result files have no column for these: the rows' variant names them.
                                            Configuration.VARIANT_PARAM, variant(storage, access, bookkeeping, sidecars)));
                            // One fork a cell: the sequences are the same in every fork.
                            configs.add(profile == Profile.FULL
                                    ? config.withParam(ExperimentRunner.FORKS_PARAM, "1") : config);
                        }
                    }
                }
              }
            }
        }
        return configs;
    }

    /** The bookkeepings a run covers: both, unless {@link #BOOKKEEPING_ENV} names fewer. */
    static List<EquivalenceRun.Bookkeeping> bookkeepings() {
        String named = System.getenv(BOOKKEEPING_ENV);
        if (named == null || named.isBlank()) {
            return List.of(EquivalenceRun.Bookkeeping.values());
        }
        List<EquivalenceRun.Bookkeeping> wanted = new ArrayList<>();
        for (String each : named.split(",")) {
            String value = each.strip().toLowerCase(Locale.ROOT);
            wanted.add(java.util.Arrays.stream(EquivalenceRun.Bookkeeping.values())
                    .filter(b -> b.value().equals(value))
                    .findFirst().orElseThrow(() -> new IllegalArgumentException(
                            BOOKKEEPING_ENV + " names map or emf, not " + each.strip())));
        }
        return wanted.stream().distinct().toList();
    }

    /** The sidecar formats a run covers: {@code .properties}, unless {@link #SIDECARS_ENV} names others. */
    static List<EquivalenceRun.Sidecars> sidecars() {
        String named = System.getenv(SIDECARS_ENV);
        if (named == null || named.isBlank()) {
            return List.of(EquivalenceRun.Sidecars.PROPERTIES_SIDECARS);
        }
        List<EquivalenceRun.Sidecars> wanted = new ArrayList<>();
        for (String each : named.split(",")) {
            try {
                wanted.add(EquivalenceRun.Sidecars.of(each.strip().toLowerCase(Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(SIDECARS_ENV + " names properties, xmi or binary, not "
                        + each.strip(), e);
            }
        }
        return wanted.stream().distinct().toList();
    }

    /** The budgets a run covers: 4 and 64, unless {@link #BUDGETS_ENV} names fewer. */
    static List<Integer> budgets() {
        String named = System.getenv(BUDGETS_ENV);
        if (named == null || named.isBlank()) {
            return List.of(4, 64);
        }
        List<Integer> wanted = new ArrayList<>();
        for (String each : named.split(",")) {
            int budget = Integer.parseInt(each.strip());
            if (budget != 4 && budget != 64) {
                throw new IllegalArgumentException(BUDGETS_ENV + " names 4 or 64, not " + each.strip());
            }
            wanted.add(budget);
        }
        return wanted.stream().distinct().toList();
    }

    /** {@code variable} as a number of at least 0, or {@code fallback} if it is not set. */
    static int notNegative(String variable, int fallback) {
        String value = System.getenv(variable);
        if (value == null || value.isBlank()) {
            return fallback;
        }
        int parsed = Integer.parseInt(value.strip());
        if (parsed < 0) {
            throw new IllegalArgumentException(variable + " must be at least 0: " + value);
        }
        return parsed;
    }

    /** Nothing to prepare: each sequence generates its own model from the cell's seed. */
    @Override
    public void prepare(Configuration config, Path directory) {
    }

    @Override
    public void measure(Configuration config, Path directory, Recorder recorder) throws Exception {
        measure(config, directory, recorder, EquivalenceScenario.failuresDirectory());
    }

    /** As {@link #measure(Configuration, Path, Recorder)}, writing the diverging sequences to {@code failures}. */
    void measure(Configuration config, Path directory, Recorder recorder, Path failures) throws IOException {
        EquivalenceRun.Cell cell = cell(config);
        Files.createDirectories(directory);
        Files.createDirectories(failures);

        EquivalenceRun.Totals.reset();
        long started = System.nanoTime();
        ExhaustiveSequences.Result result = ExhaustiveSequences.explore(cell, config.intParam(DEPTH),
                config.intParam(FAULT_DEPTH), config.intParam(READ_FAULT_DEPTH), directory.resolve("work"),
                MAX_DIVERGENCES, 0, 1);
        long wallMillis = (System.nanoTime() - started) / 1_000_000;

        int divergence = 0;
        for (ExhaustiveSequences.Failure failure : result.failures()) {
            divergence++;
            Files.writeString(failures.resolve("exhaustive-" + System.nanoTime() + ".seq"), failure.regressionCase());
            System.out.println("DIVERGENCE " + divergence + " (its sequence also in " + failures + "):\n"
                    + failure.regressionCase() + failure.message());
        }
        recorder.record("sequences", result.sequences(), "count");
        recorder.record("fault_runs", result.faultRuns(), "count");
        recorder.record("alphabet", result.alphabet(), "count");
        recorder.record("divergences", result.failures().size(), "count");
        EquivalenceRun.Totals.snapshot().forEach((metric, value) -> {
            if (!metric.equals("sequences")) { // the harness's count is of both kinds of run
                recorder.record(metric, value, "count");
            }
        });
        recorder.record("wall_time", wallMillis, "ms");
    }

    /**
     * A cell's storage, access strategy, bookkeeping and sidecar format as the {@code variant} column carries them:
     * {@code s3/plain} under the maps, {@code s3/plain/emf} under the EMF model, and {@code /xmi} or {@code /binary}
     * after either for sidecars in another format than {@code .properties}.
     */
    static String variant(EquivalenceRun.Storage storage, EquivalenceRun.Access access,
                          EquivalenceRun.Bookkeeping bookkeeping, EquivalenceRun.Sidecars sidecars) {
        return (storage + "/" + access
                + (bookkeeping == EquivalenceRun.Bookkeeping.EMF_BOOKKEEPING ? "/emf" : "")
                + (sidecars == EquivalenceRun.Sidecars.PROPERTIES_SIDECARS ? "" : "/" + sidecars.value()))
                .toLowerCase(Locale.ROOT);
    }

    /** The cell a configuration names: its model from the run's seed, which the runner adds (1 without it). */
    static EquivalenceRun.Cell cell(Configuration config) {
        String seed = config.params().get(ExperimentRunner.DATA_SEED_PARAM);
        return new EquivalenceRun.Cell(seed == null ? 1 : Long.parseLong(seed), config.modelSizeObjects(),
                HubPolicy.valueOf(config.hubPolicy().toUpperCase(Locale.ROOT)), config.evictionBudget(),
                EquivalenceRun.Storage.valueOf(config.param(STORAGE)), EquivalenceRun.Access.valueOf(config.param(ACCESS)),
                EquivalenceRun.Eviction.DEFAULT, bookkeeping(config), sidecars(config));
    }

    /** The configuration's sidecar format: {@code .properties} if it names none, as one from before it could. */
    static EquivalenceRun.Sidecars sidecars(Configuration config) {
        String named = config.params().get(SIDECARS);
        return named == null ? EquivalenceRun.Sidecars.PROPERTIES_SIDECARS : EquivalenceRun.Sidecars.valueOf(named);
    }

    /** The configuration's bookkeeping: the maps if it names none, as a configuration from before it could. */
    static EquivalenceRun.Bookkeeping bookkeeping(Configuration config) {
        String named = config.params().get(BOOKKEEPING);
        return named == null ? EquivalenceRun.Bookkeeping.MAP_BOOKKEEPING : EquivalenceRun.Bookkeeping.valueOf(named);
    }
}
