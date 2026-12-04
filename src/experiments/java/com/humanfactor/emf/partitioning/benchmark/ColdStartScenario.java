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
 * Cold start to first access, ported from {@link ColdStartHarness} to the forked runner: open a
 * persisted model in a fresh JVM and read one book's title. The monolith loads the whole document;
 * Tessera loads the root partition plus the one branch partition holding the book.
 *
 * <p>Differences from the harness, all deliberate (docs/research/experiment-plan.md):
 * <ul>
 *   <li>The model is the {@link ExtendedLibraryGenerator}'s, under both hub policies, with a partition
 *       per branch (and per writer region), instead of {@link BenchmarkModel}.</li>
 *   <li>The monolith is saved with the same {@code xmi:id}s as Tessera's partitions, so both modes
 *       serialize the same information. The harness saved it without IDs.</li>
 *   <li>Memory is measured by the runner's memory method (settled heap, GC activity, RSS) rather than
 *       one forced-GC sample, and the model is built in a separate prepare fork, so the measured fork
 *       only ever opens it.</li>
 * </ul>
 */
public final class ColdStartScenario implements Scenario {

    static final String NAME = "cold-start";

    /** Target model sizes per profile; each configuration takes the nearest whole number of branches. */
    private static final Map<Profile, List<Long>> SIZES = Map.of(
            Profile.SMOKE, List.of(500L),
            Profile.PILOT, List.of(10_000L, 1_000_000L),
            Profile.FULL, ScenarioSupport.FULL_SIZES);

    @Override
    public String name() {
        return NAME;
    }

    /**
     * Every size under both hub policies, in all three modes; under the full profile, also the
     * exploratory size under {@code SHARDED} with {@value ScenarioSupport#EXPLORATORY_FORKS} forks.
     */
    @Override
    public List<Configuration> configurations(Profile profile) {
        List<Configuration> configs = new ArrayList<>();
        for (long size : SIZES.get(profile)) {
            for (HubPolicy hub : ScenarioSupport.HUB_POLICIES) {
                addModes(configs, profile, ScenarioSupport.model(hub, size), ScenarioSupport.COLD_FORKS);
            }
        }
        if (profile == Profile.FULL) {
            addModes(configs, profile, ScenarioSupport.model(HubPolicy.SHARDED, ScenarioSupport.EXPLORATORY_SIZE),
                    ScenarioSupport.EXPLORATORY_FORKS);
        }
        return ScenarioSupport.inAccessModes(configs, profile);
    }

    private static void addModes(List<Configuration> configs, Profile profile, ExtendedLibraryGenerator.Config model,
                                 int forks) {
        configs.add(ScenarioSupport.forks(ScenarioSupport.configuration(NAME, Configuration.MONOLITH,
                ScenarioSupport.NONE, model, null, null, Map.of()), profile, forks));
        for (String mode : ScenarioSupport.SPLIT_MODES) {
            configs.add(ScenarioSupport.forks(ScenarioSupport.configuration(NAME, mode, ScenarioSupport.BRANCH,
                    model, null, null, Map.of()), profile, forks));
        }
    }

    @Override
    public void prepare(Configuration config, Path directory) throws IOException {
        ScenarioSupport.persist(config, directory);
    }

    @Override
    public void measure(Configuration config, Path directory, Recorder recorder) throws IOException {
        // Everything that is not the model is set up before the baseline reading, so the retained delta
        // is the opened model alone.
        ScenarioSupport.ColdModel cold = ScenarioSupport.coldModel(config, directory);
        LoadCounter loads = LoadCounter.attach(cold.resourceSet());

        ScenarioSupport.MemoryWindow window = ScenarioSupport.MemoryWindow.open();
        long start = System.nanoTime();
        EObject library = cold.open(); // monolith: everything; Tessera: the root partition
        int titleLength = ScenarioSupport.firstAccess(cold, library); // Tessera: + one branch partition
        long elapsed = System.nanoTime() - start;
        window.operationDone();

        recorder.record("open_first_access_time", elapsed, "ns");
        recorder.record("resources_loaded", loads.distinctLoads(), "count");
        window.close(recorder, cold.resourceSet());
        cold.recordModel(recorder);
        if (titleLength < 0) {
            throw new IllegalStateException("unreachable");
        }
    }
}
