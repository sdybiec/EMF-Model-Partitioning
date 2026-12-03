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
 * <p><b>Cells.</b> Hub policy × budget (B = 4 and 64) × storage (local files and the object store), with plain
 * access; and the same again under EMF Transaction when {@code -Pemf-transaction} puts its strategy on the class
 * path. The model is the tiny one, {@value #OBJECTS} objects, generated from the run's seed. Storage and access
 * strategy are a row's {@code variant}, as {@code s3/plain}.
 *
 * <p><b>Depth.</b> The full profile runs every sequence of up to {@value #FULL_DEPTH} operations, and fails every
 * write of each; the smoke profile, of 1. {@value #DEPTH_ENV} and {@value #FAULT_DEPTH_ENV} set others: a
 * step more multiplies the run by the operations a step offers, about 22, so depth 4 wants hours a cell and a
 * {@code --timeout} to match.
 *
 * <p><b>Totals</b>, as measurement rows: {@code sequences} (run without a fault), {@code fault_runs} (replayed
 * with a failed write), {@code alphabet} (the operations offered at the first step), {@code divergences}, the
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
    static final int MAX_DIVERGENCES = 10;
    static final String DEPTH = "depth";
    static final String FAULT_DEPTH = "fault_depth";
    static final String STORAGE = "storage";
    static final String ACCESS = "access";

    /** The longest sequence, overriding the profile's. */
    public static final String DEPTH_ENV = "EXHAUSTIVE_DEPTH";
    /** The longest sequence whose every write is failed in turn, overriding the profile's (the depth). */
    public static final String FAULT_DEPTH_ENV = "EXHAUSTIVE_FAULT_DEPTH";

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public List<Configuration> configurations(Profile profile) {
        if (profile == Profile.PILOT) {
            return List.of(); // no variance to estimate
        }
        int depth = EquivalenceScenario.positive(DEPTH_ENV, profile == Profile.FULL ? FULL_DEPTH : 1);
        int faultDepth = Math.min(depth, EquivalenceScenario.positive(FAULT_DEPTH_ENV, depth));
        List<Configuration> configs = new ArrayList<>();
        for (EquivalenceRun.Access access : EquivalenceRun.Access.values()) {
            if (!access.available()) {
                continue; // EMF Transaction, without -Pemf-transaction
            }
            for (EquivalenceRun.Storage storage : EquivalenceRun.Storage.values()) {
                for (HubPolicy hub : List.of(HubPolicy.ROOT, HubPolicy.SHARDED)) {
                    for (int budget : List.of(4, 64)) {
                        EquivalenceRun.Cell cell = new EquivalenceRun.Cell(0, OBJECTS, hub, budget);
                        Configuration config = new Configuration(NAME, Configuration.TESSERA, OBJECTS, "branch",
                                budget, Configuration.PARTITIONS, hub.name().toLowerCase(Locale.ROOT),
                                cell.model().objectsPerBranch(), Configuration.DYNAMIC, null, null, 0, 1,
                                Map.of(DEPTH, Integer.toString(depth), FAULT_DEPTH, Integer.toString(faultDepth),
                                        STORAGE, storage.name(), ACCESS, access.name(),
                                        // The result files have no column for either: the rows' variant names both.
                                        Configuration.VARIANT_PARAM, variant(storage, access)));
                        // One fork a cell: the sequences are the same in every fork.
                        configs.add(profile == Profile.FULL ? config.withParam(ExperimentRunner.FORKS_PARAM, "1") : config);
                    }
                }
            }
        }
        return configs;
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
                config.intParam(FAULT_DEPTH), directory.resolve("work"), MAX_DIVERGENCES);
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

    /** A cell's storage and access strategy as the {@code variant} column carries them: {@code s3/plain}. */
    static String variant(EquivalenceRun.Storage storage, EquivalenceRun.Access access) {
        return (storage + "/" + access).toLowerCase(Locale.ROOT);
    }

    /** The cell a configuration names: its model from the run's seed, which the runner adds (1 without it). */
    static EquivalenceRun.Cell cell(Configuration config) {
        String seed = config.params().get(ExperimentRunner.DATA_SEED_PARAM);
        return new EquivalenceRun.Cell(seed == null ? 1 : Long.parseLong(seed), config.modelSizeObjects(),
                HubPolicy.valueOf(config.hubPolicy().toUpperCase(Locale.ROOT)), config.evictionBudget(),
                EquivalenceRun.Storage.valueOf(config.param(STORAGE)), EquivalenceRun.Access.valueOf(config.param(ACCESS)),
                EquivalenceRun.Eviction.DEFAULT);
    }
}
