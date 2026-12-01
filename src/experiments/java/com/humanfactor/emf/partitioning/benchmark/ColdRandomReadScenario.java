// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.ecore.EObject;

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
 * <p>Differences from the harness, deliberate (docs/research/experiment-plan.md): the monolith is
 * saved with UUIDs; Tessera's eviction is installed with {@code installEviction} and runs on every load,
 * as in an application, instead of the harness calling {@code touch} and {@code onMemoryPressure} after
 * each read; and opening the model is timed too, separately, since a cold read includes it.
 *
 * <p>See {@link ScenarioSupport#randomReads} for the read workload, and {@link GranularitySweepScenario}
 * for the same reads at the harness's other granularities.
 */
public final class ColdRandomReadScenario implements Scenario {

    static final String NAME = "cold-random-read";
    static final int READS = 50;
    static final int BUDGET = 4;
    static final long READ_SEED = 7;

    /** Branch counts per profile; a model has 1 + 45 × branches objects. */
    private static final Map<Profile, List<Integer>> BRANCHES = Map.of(
            Profile.SMOKE, List.of(5),
            Profile.FULL, List.of(222, 667, 2_222, 6_667, 22_222));

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public List<Configuration> configurations(Profile profile) {
        BenchmarkModel model = new BenchmarkModel();
        List<Configuration> configs = new ArrayList<>();
        for (int branches : BRANCHES.get(profile)) {
            long objects = model.objectCount(branches, ScenarioSupport.SHELVES, ScenarioSupport.BOOKS);
            Map<String, String> params = Map.of("branches", Integer.toString(branches),
                    "reads", Integer.toString(READS), "read_seed", Long.toString(READ_SEED));
            configs.add(new Configuration(NAME, Configuration.MONOLITH, objects, "none", null, 0, 1, params));
            configs.add(new Configuration(NAME, Configuration.TESSERA, objects, "coarse", BUDGET, 0, 1, params));
        }
        return configs;
    }

    @Override
    public void prepare(Configuration config, Path directory) throws IOException {
        ScenarioSupport.persist(config, directory, config.intParam("branches"));
    }

    @Override
    public void measure(Configuration config, Path directory, Recorder recorder) throws IOException {
        coldRandomRead(config, directory, recorder);
    }

    /**
     * Open cold and read; records {@code open_time}, {@code read_time}, {@code open_read_time}, the
     * memory window, and {@code resident_resources}. Shared with {@link GranularitySweepScenario}.
     */
    static void coldRandomRead(Configuration config, Path directory, Recorder recorder) throws IOException {
        ScenarioSupport.ColdModel cold = ScenarioSupport.coldModel(config, directory, config.evictionBudget());
        int reads = config.intParam("reads");
        long seed = Long.parseLong(config.param("read_seed"));

        ScenarioSupport.MemoryWindow window = ScenarioSupport.MemoryWindow.open();
        long start = System.nanoTime();
        EObject library = cold.open(); // monolith: everything; Tessera: the root partition
        long opened = System.nanoTime();
        long sink = ScenarioSupport.randomReads(cold.model(), library, reads, seed);
        long end = System.nanoTime();
        window.operationDone();

        recorder.record("open_time", opened - start, "ns");
        recorder.record("read_time", end - opened, "ns");
        recorder.record("open_read_time", end - start, "ns");
        window.close(recorder, cold.resourceSet());
        recorder.record("resident_resources", cold.loadedResources(), "count");
        if (sink == Long.MIN_VALUE) {
            throw new IllegalStateException("unreachable");
        }
    }
}
