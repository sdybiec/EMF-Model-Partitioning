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
 * Eviction budget against I/O, ported from {@link EvictionBudgetHarness}: one fixed Tessera model read
 * randomly under a range of resident-partition budgets. A small budget keeps memory low but forces
 * reloads; a large one loads each partition once. The knee is where more budget stops buying speed.
 *
 * <p>The model is opened cold, untimed; then the timed part is the random reads alone, as in the
 * harness. Differences from the harness, deliberate (docs/research/experiment-plan.md): eviction is
 * installed with {@code installEviction} and runs on every load, as in an application, instead of the
 * harness calling {@code touch} and {@code onMemoryPressure} after each read; and each read touches a
 * random book of the chosen branch (the workload of {@link ScenarioSupport#randomReads}), where the
 * harness only touched the branch. Tessera only: the monolith has no budget.
 */
public final class EvictionBudgetScenario implements Scenario {

    static final String NAME = "eviction-budget";
    static final long READ_SEED = 11;

    /** Per profile: branches in the model, random reads, and the budgets swept. */
    private record Design(int branches, int reads, List<Integer> budgets) {
    }

    private static final Map<Profile, Design> DESIGN = Map.of(
            Profile.SMOKE, new Design(8, 40, List.of(1, 4)),
            Profile.FULL, new Design(64, 400, List.of(1, 2, 4, 8, 16, 32, 64)));

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public List<Configuration> configurations(Profile profile) {
        Design design = DESIGN.get(profile);
        long objects = new BenchmarkModel().objectCount(design.branches(), ScenarioSupport.SHELVES,
                ScenarioSupport.BOOKS);
        Map<String, String> params = Map.of("branches", Integer.toString(design.branches()),
                "reads", Integer.toString(design.reads()), "read_seed", Long.toString(READ_SEED));
        List<Configuration> configs = new ArrayList<>();
        for (int budget : design.budgets()) {
            configs.add(new Configuration(NAME, Configuration.TESSERA, objects, "coarse", budget, 0, 1, params));
        }
        return configs;
    }

    @Override
    public void prepare(Configuration config, Path directory) throws IOException {
        ScenarioSupport.persist(config, directory, config.intParam("branches"));
    }

    @Override
    public void measure(Configuration config, Path directory, Recorder recorder) throws IOException {
        ScenarioSupport.ColdModel cold = ScenarioSupport.coldModel(config, directory, config.evictionBudget());
        EObject library = cold.open(); // the root partition, untimed
        int reads = config.intParam("reads");
        long seed = Long.parseLong(config.param("read_seed"));

        ScenarioSupport.MemoryWindow window = ScenarioSupport.MemoryWindow.open();
        long start = System.nanoTime();
        long sink = ScenarioSupport.randomReads(cold.model(), library, reads, seed);
        long elapsed = System.nanoTime() - start;
        window.operationDone();

        recorder.record("read_time", elapsed, "ns");
        window.close(recorder, cold.resourceSet());
        recorder.record("resident_resources", cold.loadedResources(), "count");
        if (sink == Long.MIN_VALUE) {
            throw new IllegalStateException("unreachable");
        }
    }
}
