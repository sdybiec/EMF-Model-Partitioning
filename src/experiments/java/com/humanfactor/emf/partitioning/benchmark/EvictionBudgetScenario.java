// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.ecore.EObject;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator;
import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.benchmark.runner.Profile;
import com.humanfactor.emf.partitioning.benchmark.runner.Recorder;
import com.humanfactor.emf.partitioning.benchmark.runner.Scenario;

/**
 * Eviction budget against I/O, ported from {@link EvictionBudgetHarness}: one fixed model read randomly
 * under a range of resident-partition budgets, from one partition to all of them. A small budget keeps
 * memory low but forces reloads; a large one loads each partition once. The knee is where more budget
 * stops buying speed.
 *
 * <p>The model is opened cold, untimed; then the timed part is the reads alone, as in the harness: the
 * reads of {@link ScenarioSupport#hotReads}, over every branch (W = all), uniformly or by a Zipf
 * distribution, each following its cross-references one hop. Differences from the harness, deliberate
 * (docs/research/experiment-plan.md): eviction is installed with {@code installEviction} and runs on
 * every load, as in an application, instead of the harness calling {@code touch} and
 * {@code onMemoryPressure} after each read; reads touch a book or loan and its references, where the
 * harness only touched the branch; the model is the {@link ExtendedLibraryGenerator}'s, under both hub
 * policies, instead of {@link BenchmarkModel}. The hand-split runs every budget beside Tessera, and the
 * monolith, which has no budget, runs once per hub policy and distribution as the reference.
 */
public final class EvictionBudgetScenario implements Scenario {

    static final String NAME = "eviction-budget";
    static final long READ_SEED = 11;

    /** "All partitions": the budget equal to the model's partition count. */
    static final int ALL = -1;

    /**
     * Per profile: the model size, random reads, the budgets swept ({@link #ALL} for all partitions) and
     * the access distributions.
     */
    private record Design(long size, int reads, List<Integer> budgets, List<String> distributions) {
    }

    private static final Map<Profile, Design> DESIGN = Map.of(
            Profile.SMOKE, new Design(750L, 40, List.of(1, ALL), List.of(Configuration.UNIFORM)),
            Profile.FULL, new Design(100_000L, 2_000, List.of(1, 4, 16, 64, 256, 1024, ALL), Configuration.DISTRIBUTIONS));

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public List<Configuration> configurations(Profile profile) {
        Design design = DESIGN.get(profile);
        if (design == null) {
            return List.of(); // no cells in this profile (the pilot)
        }
        Map<String, String> params = Map.of("reads", Integer.toString(design.reads()),
                "read_seed", Long.toString(READ_SEED));
        List<Configuration> configs = new ArrayList<>();
        for (HubPolicy hub : ScenarioSupport.HUB_POLICIES) {
            ExtendedLibraryGenerator.Config model = ScenarioSupport.model(hub, design.size());
            int partitions = partitions(model);
            for (String distribution : design.distributions()) {
                configs.add(cell(ScenarioSupport.configuration(NAME, Configuration.MONOLITH, ScenarioSupport.NONE,
                        model, null, null, params), profile, model, distribution));
                for (int budget : design.budgets()) {
                    for (String mode : ScenarioSupport.SPLIT_MODES) {
                        configs.add(cell(ScenarioSupport.configuration(NAME, mode, ScenarioSupport.BRANCH, model,
                                budget == ALL ? partitions : budget, Configuration.PARTITIONS, params),
                                profile, model, distribution));
                    }
                }
            }
        }
        return ScenarioSupport.inAccessModes(configs, profile);
    }

    private static Configuration cell(Configuration config, Profile profile, ExtendedLibraryGenerator.Config model,
                                      String distribution) {
        return ScenarioSupport.forks(config.withWorkingSet(model.branches()).withAccessDistribution(distribution),
                profile, ScenarioSupport.WARM_FORKS);
    }

    /** The model's partitions at branch granularity: the root, every branch, and the writer regions. */
    static int partitions(ExtendedLibraryGenerator.Config model) {
        int regions = model.hubPolicy() == HubPolicy.SHARDED
                ? (model.branches() + model.regionSize() - 1) / model.regionSize() : 0;
        return 1 + model.branches() + regions;
    }

    @Override
    public void prepare(Configuration config, Path directory) throws IOException {
        ScenarioSupport.persist(config, directory);
    }

    @Override
    public void measure(Configuration config, Path directory, Recorder recorder) throws IOException {
        ScenarioSupport.ColdModel cold = ScenarioSupport.coldModel(config, directory);
        EObject library = cold.open(); // the root partition, untimed
        int reads = config.intParam("reads");
        long seed = Long.parseLong(config.param("read_seed"));
        long[] latencies = new long[reads];
        LoadCounter loads = LoadCounter.attach(cold.resourceSet());

        ScenarioSupport.MemoryWindow window = ScenarioSupport.MemoryWindow.open();
        long start = System.nanoTime();
        long sink = ScenarioSupport.hotReads(cold, library, reads, config.workingSet(), config.accessDistribution(),
                seed, latencies);
        long elapsed = System.nanoTime() - start;
        window.operationDone();

        recorder.record("read_time", elapsed, "ns");
        ScenarioSupport.recordReadLatencies(recorder, latencies);
        ColdRandomReadScenario.recordLoads(recorder, loads);
        window.close(recorder, cold.resourceSet());
        cold.recordResidency(recorder);
        cold.recordModel(recorder);
        if (sink == Long.MIN_VALUE) {
            throw new IllegalStateException("unreachable");
        }
    }
}
