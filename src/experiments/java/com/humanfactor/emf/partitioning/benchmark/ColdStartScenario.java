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
 * Cold start to first access, ported from {@link ColdStartHarness} to the forked runner: open a
 * persisted model in a fresh JVM and read one book's title. The monolith loads the whole document;
 * Tessera loads the root partition plus the one branch partition holding the book.
 *
 * <p>Differences from the harness, both deliberate (docs/research/experiment-plan.md):
 * <ul>
 *   <li>The monolith is saved with UUIDs ({@code xmi:id}), like Tessera's partitions, so both modes
 *       serialize the same information. The harness saved it without IDs.</li>
 *   <li>Memory is measured by the runner's memory method (settled heap, GC activity, RSS) rather than
 *       one forced-GC sample, and the model is built in a separate prepare fork, so the measured fork
 *       only ever opens it.</li>
 * </ul>
 *
 * <p>The model is {@link BenchmarkModel} (library, branches, shelves, books), as in the harness; the
 * experiments move to the extended {@code LibraryDataGenerator} once it exists.
 */
public final class ColdStartScenario implements Scenario {

    static final String NAME = "cold-start";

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
            Map<String, String> params = Map.of("branches", Integer.toString(branches));
            // Cold by construction: no warmup, one measured iteration per fork, so every sample is a
            // JVM that has never opened a model.
            configs.add(new Configuration(NAME, Configuration.MONOLITH, objects, "none", null, 0, 1, params));
            configs.add(new Configuration(NAME, Configuration.TESSERA, objects, "coarse", null, 0, 1, params));
        }
        return configs;
    }

    @Override
    public void prepare(Configuration config, Path directory) throws IOException {
        ScenarioSupport.persist(config, directory, config.intParam("branches"));
    }

    @Override
    public void measure(Configuration config, Path directory, Recorder recorder) throws IOException {
        // Everything that is not the model is set up before the baseline reading, so the retained delta
        // is the opened model alone.
        ScenarioSupport.ColdModel cold = ScenarioSupport.coldModel(config, directory, null);
        BenchmarkModel model = cold.model();

        ScenarioSupport.MemoryWindow window = ScenarioSupport.MemoryWindow.open();
        long start = System.nanoTime();
        EObject library = cold.open(); // monolith: everything; Tessera: the root partition
        EObject book = Bench.firstBook(model, library); // Tessera: + one branch partition
        int titleLength = String.valueOf(book.eGet(model.bookTitle)).length();
        long elapsed = System.nanoTime() - start;
        window.operationDone();

        recorder.record("open_first_access_time", elapsed, "ns");
        window.close(recorder, cold.resourceSet());
        if (titleLength < 0) {
            throw new IllegalStateException("unreachable");
        }
    }
}
