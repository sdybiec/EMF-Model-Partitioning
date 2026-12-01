// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.ecore.resource.Resource;

import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.benchmark.runner.MemoryProbe;
import com.humanfactor.emf.partitioning.benchmark.runner.Profile;
import com.humanfactor.emf.partitioning.benchmark.runner.Recorder;
import com.humanfactor.emf.partitioning.benchmark.runner.Scenario;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;

/**
 * Granularity sweep, ported from {@link BenchmarkHarness}: the same model persisted and read at three
 * Tessera granularities, {@code coarse} (a partition per branch), {@code medium} (per shelf) and
 * {@code fine} (per book), with the monolith ({@code none}) as the baseline.
 *
 * <p>The harness measured persisting and reading in one JVM. Here they are two <b>phases</b>, each a
 * configuration of its own, so each is measured in JVMs that have done nothing else:
 * <ul>
 *   <li><b>persist</b>: build the model in memory (untimed), then time writing it: the monolith's one
 *       save, or Tessera's {@code partition()}, which writes every partition. Records
 *       {@code persist_time}, GC activity during it, {@code xmi_files} and {@code bytes_on_disk}.</li>
 *   <li><b>read</b>: open the persisted model cold and read {@value ColdRandomReadScenario#READS}
 *       random books, exactly as {@link ColdRandomReadScenario}, with a resident budget of
 *       {@value ColdRandomReadScenario#BUDGET} partitions for Tessera.</li>
 * </ul>
 * Both phases' rows share the configuration columns and are told apart by their metric names.
 *
 * <p>Sizes stop at about 10⁵ objects: the fine granularity has a partition per book, and the experiment
 * plan caps confirmatory runs at 10⁵ partitions ("Fine-grained partitions: cap").
 */
public final class GranularitySweepScenario implements Scenario {

    static final String NAME = "granularity-sweep";
    private static final List<String> GRANULARITIES = List.of("coarse", "medium", "fine");
    private static final List<String> PHASES = List.of("persist", "read");

    /** Branch counts per profile; a model has 1 + 45 × branches objects, and fine has ~45 × branches partitions. */
    private static final Map<Profile, List<Integer>> BRANCHES = Map.of(
            Profile.SMOKE, List.of(5),
            Profile.FULL, List.of(222, 667, 2_222));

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
            for (String phase : PHASES) {
                Map<String, String> params = Map.of("branches", Integer.toString(branches), "phase", phase,
                        "reads", Integer.toString(ColdRandomReadScenario.READS),
                        "read_seed", Long.toString(ColdRandomReadScenario.READ_SEED));
                Integer budget = phase.equals("read") ? ColdRandomReadScenario.BUDGET : null;
                configs.add(new Configuration(NAME, Configuration.MONOLITH, objects, "none", null, 0, 1, params));
                for (String granularity : GRANULARITIES) {
                    configs.add(new Configuration(NAME, Configuration.TESSERA, objects, granularity, budget, 0, 1,
                            params));
                }
            }
        }
        return configs;
    }

    @Override
    public void prepare(Configuration config, Path directory) throws IOException {
        if (config.param("phase").equals("read")) {
            ScenarioSupport.persist(config, directory, config.intParam("branches"));
        }
        // persist phase: nothing to prepare, the measured fork builds and writes the model itself
    }

    @Override
    public void measure(Configuration config, Path directory, Recorder recorder) throws IOException {
        if (config.param("phase").equals("read")) {
            ColdRandomReadScenario.coldRandomRead(config, directory, recorder);
        } else {
            persist(config, directory, recorder);
        }
    }

    private static void persist(Configuration config, Path directory, Recorder recorder) throws IOException {
        BenchmarkModel model = new BenchmarkModel();
        int branches = config.intParam("branches");
        Runnable write;
        if (config.mode().equals(Configuration.MONOLITH)) {
            Resource resource = UuidXmi.resourceSet(model).createResource(ScenarioSupport.monolithUri(directory));
            model.populate(resource, branches, ScenarioSupport.SHELVES, ScenarioSupport.BOOKS);
            write = () -> Bench.save(resource);
        } else {
            DefaultPartitionManager manager = ScenarioSupport.manager(ScenarioSupport.base(directory), model,
                    config.granularity());
            Resource source = manager.resourceSet()
                    .createResource(ScenarioSupport.base(directory).appendSegment("source.xmi"));
            model.populate(source, branches, ScenarioSupport.SHELVES, ScenarioSupport.BOOKS);
            write = () -> manager.partition(source); // splits and writes every partition
        }

        MemoryProbe.settledHeap(); // start from a collected heap, as every other measurement does
        MemoryProbe.GcSnapshot gcStart = MemoryProbe.gcSnapshot();
        long start = System.nanoTime();
        write.run();
        long elapsed = System.nanoTime() - start;
        MemoryProbe.GcSnapshot gc = MemoryProbe.gcSnapshot().minus(gcStart);

        recorder.record("persist_time", elapsed, "ns");
        ScenarioSupport.recordGc(recorder, gc);
        recorder.record("xmi_files", ScenarioSupport.xmiFiles(directory), "count");
        recorder.record("bytes_on_disk", ScenarioSupport.bytesOnDisk(directory), "bytes");
        if (!Files.isDirectory(directory)) {
            throw new IllegalStateException("unreachable");
        }
    }
}
