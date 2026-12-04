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
 * Cold random-access read, ported from {@link BenchmarkHarness} (its monolith and coarse rows): open a
 * persisted model in a fresh JVM, then make {@code K} reads ({@link ScenarioSupport#hotReads}): each picks
 * a book or loan in one of a fixed hot set of W branches, uniformly or by a Zipf distribution, reads it
 * and follows its cross-references one hop. The monolith must load the whole model to read any of it;
 * Tessera and the hand-split load the partitions the reads touch, and with W above the budget B they
 * evict and reload.
 *
 * <p>Differences from the harness, deliberate (docs/research/experiment-plan.md): the model is the
 * {@link ExtendedLibraryGenerator}'s, under both hub policies, instead of {@link BenchmarkModel}; the
 * monolith is saved with the same {@code xmi:id}s as Tessera's partitions; Tessera's eviction is
 * installed with {@code installEviction} and runs on every load, as in an application, instead of the
 * harness calling {@code touch} and {@code onMemoryPressure} after each read; opening the model is timed
 * too, separately, since a cold read includes it; and reads follow references, so the model's locality
 * matters.
 *
 * <p>{@link PartitionSizeSweepScenario} uses the same reads at other partition sizes.
 */
public final class ColdRandomReadScenario implements Scenario {

    static final String NAME = "cold-random-read";
    static final long READ_SEED = 7;

    /** Per profile: sizes, reads K, hot branches W, budget B, and the access distributions. */
    private record Design(List<Long> sizes, int reads, int workingSet, int budget, List<String> distributions) {
    }

    private static final Map<Profile, Design> DESIGN = Map.of(
            Profile.SMOKE, new Design(List.of(500L), 50, 64, 4, Configuration.DISTRIBUTIONS),
            Profile.PILOT, new Design(List.of(10_000L, 1_000_000L), 200, 64, 16, List.of(Configuration.UNIFORM)),
            Profile.FULL, new Design(ScenarioSupport.FULL_SIZES, 200, 64, 16, Configuration.DISTRIBUTIONS));

    /** The locality conditions beside the default (medium), at this size, under {@code SHARDED}. */
    static final long LOCALITY_SIZE = 1_000_000L;

    @Override
    public String name() {
        return NAME;
    }

    /**
     * Every size, hub policy and distribution at medium locality; under the full profile also low and
     * high locality at {@value #LOCALITY_SIZE} objects, and the exploratory size, both under
     * {@code SHARDED}.
     */
    @Override
    public List<Configuration> configurations(Profile profile) {
        Design design = DESIGN.get(profile);
        List<Configuration> configs = new ArrayList<>();
        for (long size : design.sizes()) {
            for (HubPolicy hub : ScenarioSupport.HUB_POLICIES) {
                addModes(configs, profile, design, ScenarioSupport.model(hub, size), Configuration.LOCALITY_MEDIUM,
                        ScenarioSupport.COLD_FORKS);
            }
        }
        if (profile == Profile.FULL) {
            ExtendedLibraryGenerator.Config sharded = ScenarioSupport.model(HubPolicy.SHARDED, LOCALITY_SIZE);
            for (String locality : List.of(Configuration.LOCALITY_LOW, Configuration.LOCALITY_HIGH)) {
                addModes(configs, profile, design, sharded, locality, ScenarioSupport.COLD_FORKS);
            }
            addModes(configs, profile, design, ScenarioSupport.model(HubPolicy.SHARDED, ScenarioSupport.EXPLORATORY_SIZE),
                    Configuration.LOCALITY_MEDIUM, ScenarioSupport.EXPLORATORY_FORKS);
        }
        return ScenarioSupport.inAccessModes(configs, profile);
    }

    private static void addModes(List<Configuration> configs, Profile profile, Design design,
                                 ExtendedLibraryGenerator.Config model, String locality, int forks) {
        Map<String, String> params = Map.of("reads", Integer.toString(design.reads()),
                "read_seed", Long.toString(READ_SEED));
        for (String distribution : design.distributions()) {
            configs.add(cell(ScenarioSupport.configuration(NAME, Configuration.MONOLITH, ScenarioSupport.NONE, model,
                    null, null, params), profile, design, distribution, locality, forks));
            for (String mode : ScenarioSupport.SPLIT_MODES) {
                configs.add(cell(ScenarioSupport.configuration(NAME, mode, ScenarioSupport.BRANCH, model,
                        design.budget(), Configuration.PARTITIONS, params), profile, design, distribution, locality,
                        forks));
            }
        }
    }

    private static Configuration cell(Configuration config, Profile profile, Design design, String distribution,
                                      String locality, int forks) {
        return ScenarioSupport.forks(config.withWorkingSet(design.workingSet()).withAccessDistribution(distribution)
                .withLocality(locality), profile, forks);
    }

    @Override
    public void prepare(Configuration config, Path directory) throws IOException {
        ScenarioSupport.persist(config, directory);
    }

    @Override
    public void measure(Configuration config, Path directory, Recorder recorder) throws IOException {
        coldRandomRead(config, directory, recorder);
    }

    /**
     * Open cold and read. Records {@code open_time}, {@code read_time}, {@code open_read_time}, the
     * per-read latency percentiles, {@code resources_loaded} (distinct resources) and
     * {@code resources_reloaded} (loads of a resource evicted earlier), {@code resources_unloaded}, the
     * memory window (with {@code heap_peak}), the residency at the end and the model's realised locality.
     * Shared with {@link PartitionSizeSweepScenario}.
     */
    static void coldRandomRead(Configuration config, Path directory, Recorder recorder) throws IOException {
        ScenarioSupport.ColdModel cold = ScenarioSupport.coldModel(config, directory);
        int reads = config.intParam("reads");
        long seed = Long.parseLong(config.param("read_seed"));
        long[] latencies = new long[reads];
        LoadCounter loads = LoadCounter.attach(cold.resourceSet());

        ScenarioSupport.MemoryWindow window = ScenarioSupport.MemoryWindow.open();
        long start = System.nanoTime();
        EObject library = cold.open(); // monolith: everything; Tessera: the root partition
        long opened = System.nanoTime();
        long sink = ScenarioSupport.hotReads(cold, library, reads, config.workingSet(), config.accessDistribution(),
                seed, latencies);
        long end = System.nanoTime();
        window.operationDone();

        recorder.record("open_time", opened - start, "ns");
        recorder.record("read_time", end - opened, "ns");
        recorder.record("open_read_time", end - start, "ns");
        ScenarioSupport.recordReadLatencies(recorder, latencies);
        recordLoads(recorder, loads);
        window.close(recorder, cold.resourceSet());
        cold.recordResidency(recorder);
        cold.recordModel(recorder);
        if (sink == Long.MIN_VALUE) {
            throw new IllegalStateException("unreachable");
        }
    }

    /** {@code resources_loaded} (distinct), {@code resources_reloaded} and {@code resources_unloaded}. */
    static void recordLoads(Recorder recorder, LoadCounter loads) {
        recorder.record("resources_loaded", loads.distinctLoads(), "count");
        recorder.record("resources_reloaded", loads.reloads(), "count");
        recorder.record("resources_unloaded", loads.unloads(), "count");
    }
}
