// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.ecore.EObject;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator;
import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.benchmark.runner.Profile;
import com.humanfactor.emf.partitioning.benchmark.runner.Recorder;
import com.humanfactor.emf.partitioning.benchmark.runner.Scenario;
import com.humanfactor.emf.partitioning.core.PartitionWalk;

/**
 * The full traversal (docs/research/experiment-plan.md, workstream 3; H1, exploratory): open the model cold and visit
 * every object once, with eviction on. Its time grows with N in every mode, as it must; what the plan asks of it is
 * that a split model's <em>memory</em> stays bounded by the budget B while it walks the whole model, where the
 * monolith holds all of it.
 *
 * <p>Each mode walks the way an application of it would:
 * <ul>
 *   <li>the monolith with {@code root.eAllContents()};</li>
 *   <li>the hand-split with {@code root.eAllContents()} too, which loads each partition as the walk reaches it through
 *       EMF's containment proxies, and its LRU evicts on every load;</li>
 *   <li>Tessera with {@code manager.walk(root)}, its walk that lets each partition go as it leaves it (ADR 0014).</li>
 * </ul>
 * The walk is one read ({@link ScenarioSupport.ColdModel#read}: under EMF Transaction, one read transaction). Every
 * object visited is counted and its class read, so the three modes must visit the same number of objects, which
 * {@code objects_visited} lets a reader check.
 *
 * <p>Recorded per iteration: {@code traversal_time}, {@code objects_visited}, the loads, distinct loads and unloads
 * of resources during the walk ({@link LoadCounter}), the memory window from just before the open to just after the
 * walk ({@code heap_peak} is the bound the plan asks about), and residency.
 */
public final class FullTraversalScenario implements Scenario {

    static final String NAME = "full-traversal";

    /** Per profile: sizes, and the split modes' budget in partitions. */
    private record Design(List<Long> sizes, int budget) {
    }

    private static final Map<Profile, Design> DESIGN = Map.of(
            Profile.SMOKE, new Design(List.of(2_000L), 4),
            Profile.FULL, new Design(ScenarioSupport.FULL_SIZES, 64));

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public List<Configuration> configurations(Profile profile) {
        Design design = DESIGN.get(profile);
        if (design == null) {
            return List.of(); // no pilot cells: the plan's pilot is the primary outcomes'
        }
        List<Configuration> configs = new ArrayList<>();
        for (long size : design.sizes()) {
            for (HubPolicy hub : ScenarioSupport.HUB_POLICIES) {
                ExtendedLibraryGenerator.Config model = ScenarioSupport.model(hub, size);
                configs.add(ScenarioSupport.forks(ScenarioSupport.configuration(NAME, Configuration.MONOLITH,
                        ScenarioSupport.NONE, model, null, null, Map.of()), profile, ScenarioSupport.EXPLORATORY_FORKS));
                for (String mode : ScenarioSupport.SPLIT_MODES) {
                    configs.add(ScenarioSupport.forks(ScenarioSupport.configuration(NAME, mode, ScenarioSupport.BRANCH,
                                    model, design.budget(), Configuration.PARTITIONS, Map.of()), profile,
                            ScenarioSupport.EXPLORATORY_FORKS));
                }
            }
        }
        return ScenarioSupport.inAccessModes(configs, profile);
    }

    @Override
    public void prepare(Configuration config, Path directory) throws IOException {
        ScenarioSupport.persist(config, directory);
    }

    @Override
    public void measure(Configuration config, Path directory, Recorder recorder) throws IOException {
        ScenarioSupport.ColdModel cold = ScenarioSupport.coldModel(config, directory);
        ScenarioSupport.MemoryWindow window = ScenarioSupport.MemoryWindow.open();
        EObject root = cold.open();
        LoadCounter counter = LoadCounter.attach(cold.resourceSet());
        long start = System.nanoTime();
        long[] walked = cold.read(() -> {
            long objects = 0;
            long sink = 0;
            if (cold.manager() != null) {
                try (PartitionWalk walk = cold.manager().walk(root)) {
                    while (walk.hasNext()) {
                        sink += walk.next().eClass().getClassifierID();
                        objects++;
                    }
                }
            } else {
                for (Iterator<EObject> all = root.eAllContents(); all.hasNext(); ) {
                    sink += all.next().eClass().getClassifierID();
                    objects++;
                }
            }
            return new long[] {objects, sink};
        });
        long traversalTime = System.nanoTime() - start;
        window.operationDone();

        recorder.record("traversal_time", traversalTime, "ns");
        recorder.record("objects_visited", walked[0], "count");
        recorder.record("partition_loads", counter.loads(), "count");
        recorder.record("partition_loads_distinct", counter.loads() - counter.reloads(), "count");
        recorder.record("partition_unloads", counter.unloads(), "count");
        window.close(recorder, cold.resourceSet());
        cold.recordResidency(recorder);
        if (walked[1] == Long.MIN_VALUE) {
            throw new IllegalStateException("unreachable");
        }
    }
}
