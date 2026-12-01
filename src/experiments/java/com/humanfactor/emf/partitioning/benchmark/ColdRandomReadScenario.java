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
 * persisted model in a fresh JVM, then read {@value #READS} random books. The monolith must load the
 * whole model to read any of it; Tessera loads the partitions the reads touch and, with eviction
 * installed, keeps at most {@value #BUDGET} resident.
 *
 * <p>Differences from the harness, deliberate (docs/research/experiment-plan.md): the model is the
 * {@link ExtendedLibraryGenerator}'s, under both hub policies, instead of {@link BenchmarkModel}; the
 * monolith is saved with the same {@code xmi:id}s as Tessera's partitions; Tessera's eviction is
 * installed with {@code installEviction} and runs on every load, as in an application, instead of the
 * harness calling {@code touch} and {@code onMemoryPressure} after each read; and opening the model is
 * timed too, separately, since a cold read includes it.
 *
 * <p>See {@link ScenarioSupport#randomReads} for the read workload, and {@link PartitionSizeSweepScenario}
 * for the same reads at other partition sizes.
 */
public final class ColdRandomReadScenario implements Scenario {

    static final String NAME = "cold-random-read";
    static final int READS = 50;
    static final int BUDGET = 4;
    static final long READ_SEED = 7;

    /** Target model sizes per profile; each configuration takes the nearest whole number of branches. */
    private static final Map<Profile, List<Long>> SIZES = Map.of(
            Profile.SMOKE, List.of(500L),
            Profile.PILOT, List.of(10_000L, 1_000_000L),
            Profile.FULL, List.of(10_000L, 30_000L, 100_000L, 300_000L, 1_000_000L));

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public List<Configuration> configurations(Profile profile) {
        Map<String, String> params = Map.of("reads", Integer.toString(READS), "read_seed", Long.toString(READ_SEED));
        List<Configuration> configs = new ArrayList<>();
        for (long size : SIZES.get(profile)) {
            for (HubPolicy hub : ScenarioSupport.HUB_POLICIES) {
                ExtendedLibraryGenerator.Config model = ScenarioSupport.model(hub, size);
                configs.add(ScenarioSupport.configuration(NAME, Configuration.MONOLITH, ScenarioSupport.NONE, model,
                        null, null, params));
                for (String mode : ScenarioSupport.SPLIT_MODES) {
                    configs.add(ScenarioSupport.configuration(NAME, mode, ScenarioSupport.BRANCH, model,
                            BUDGET, Configuration.PARTITIONS, params));
                }
            }
        }
        return configs;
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
     * Open cold and read; records {@code open_time}, {@code read_time}, {@code open_read_time}, the
     * memory window, {@code resident_resources} and, for Tessera, {@code resident_bytes}. Shared with
     * {@link PartitionSizeSweepScenario}.
     */
    static void coldRandomRead(Configuration config, Path directory, Recorder recorder) throws IOException {
        ScenarioSupport.ColdModel cold = ScenarioSupport.coldModel(config, directory);
        int reads = config.intParam("reads");
        long seed = Long.parseLong(config.param("read_seed"));

        ScenarioSupport.MemoryWindow window = ScenarioSupport.MemoryWindow.open();
        long start = System.nanoTime();
        EObject library = cold.open(); // monolith: everything; Tessera: the root partition
        long opened = System.nanoTime();
        long sink = ScenarioSupport.randomReads(cold, library, reads, seed);
        long end = System.nanoTime();
        window.operationDone();

        recorder.record("open_time", opened - start, "ns");
        recorder.record("read_time", end - opened, "ns");
        recorder.record("open_read_time", end - start, "ns");
        window.close(recorder, cold.resourceSet());
        cold.recordResidency(recorder);
        if (sink == Long.MIN_VALUE) {
            throw new IllegalStateException("unreachable");
        }
    }
}
