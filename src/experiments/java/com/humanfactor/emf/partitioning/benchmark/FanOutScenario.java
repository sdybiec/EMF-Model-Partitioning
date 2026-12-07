// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator;
import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.data.LibraryMetamodel;
import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.benchmark.runner.Profile;
import com.humanfactor.emf.partitioning.benchmark.runner.Recorder;
import com.humanfactor.emf.partitioning.benchmark.runner.Scenario;

/**
 * The fan-out traversal (docs/research/experiment-plan.md, workstream 3; H1, exploratory): {@code WorkloadDriver}'s
 * {@code TRAVERSE}, through {@code author.books}. Open the model cold, then for each of a fixed sample of the model's
 * <em>shared</em> writers read the title of every book the writer wrote. {@code Writer.books} is the opposite of
 * {@code Book.author}, and a book whose author is shared lives in its own branch, so one writer's books span many
 * branch partitions: the working set is not fixed, which is why the plan keeps this workload out of the fixed-W
 * conditions and studies it on its own.
 *
 * <p>How far a writer's books spread is the hub policy's doing. Under {@code ROOT} the model's 20 shared writers are in
 * the root, and every branch draws its cross-partition authors from them, so a writer's books spread over every
 * branch and their number grows with the model: the fan-out grows with N. Under {@code SHARDED} each writer region
 * (16 branches) has writers of its own, so a writer's books stay in its region's branches: the fan-out is bounded,
 * whatever N.
 *
 * <p>The sample is {@code writers} distinct shared writers drawn uniformly from a fixed seed, under {@code ROOT}
 * among the root's, under {@code SHARDED} among every region's, picked by position, so no region is loaded to choose.
 * Each writer is one read ({@link ScenarioSupport.ColdModel#read}: under EMF Transaction, a read transaction of its
 * own), timed on its own. Tessera and the hand-split run under a budget of B resident partitions, so a writer whose
 * books span more than B partitions makes them evict and reload.
 *
 * <p>Recorded per iteration: {@code fan_out_time} (every writer) and {@code writer_time_p50} and {@code _max};
 * {@code books_visited}; {@code partitions_touched}, the distinct partitions the visited books were in (the realised
 * working set; 1 for the monolith); the loads, distinct loads and unloads of resources during the traversal
 * ({@link LoadCounter}); the memory window from just before the open to just after the traversal; and residency.
 */
public final class FanOutScenario implements Scenario {

    static final String NAME = "fan-out";
    static final long WRITER_SEED = 19;

    /** Per profile: sizes, writers sampled, and the split modes' budget in partitions. */
    private record Design(List<Long> sizes, int writers, int budget) {
    }

    private static final Map<Profile, Design> DESIGN = Map.of(
            Profile.SMOKE, new Design(List.of(2_000L), 2, 4),
            Profile.FULL, new Design(ScenarioSupport.FULL_SIZES, 8, 64));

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
        Map<String, String> params = Map.of("writers", Integer.toString(design.writers()),
                "writer_seed", Long.toString(WRITER_SEED));
        List<Configuration> configs = new ArrayList<>();
        for (long size : design.sizes()) {
            for (HubPolicy hub : ScenarioSupport.HUB_POLICIES) {
                ExtendedLibraryGenerator.Config model = ScenarioSupport.model(hub, size);
                configs.add(ScenarioSupport.forks(ScenarioSupport.configuration(NAME, Configuration.MONOLITH,
                        ScenarioSupport.NONE, model, null, null, params), profile, ScenarioSupport.EXPLORATORY_FORKS));
                for (String mode : ScenarioSupport.SPLIT_MODES) {
                    configs.add(ScenarioSupport.forks(ScenarioSupport.configuration(NAME, mode, ScenarioSupport.BRANCH,
                                    model, design.budget(), Configuration.PARTITIONS, params), profile,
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
        LibraryMetamodel mm = cold.mm();
        int sharedWriters = ExtendedLibraryGenerator.Config.defaults(0, 1).sharedWriters();
        List<int[]> sample = sample(cold.layout(), sharedWriters, config.intParam("writers"),
                Long.parseLong(config.param("writer_seed")));

        ScenarioSupport.MemoryWindow window = ScenarioSupport.MemoryWindow.open();
        EObject root = cold.open();
        LoadCounter counter = LoadCounter.attach(cold.resourceSet());
        long[] times = new long[sample.size()];
        long[] visited = new long[1];
        Set<URI> touched = new HashSet<>();
        long sink = 0;
        long start = System.nanoTime();
        for (int i = 0; i < sample.size(); i++) {
            int[] pick = sample.get(i);
            long t0 = System.nanoTime();
            sink += cold.read(() -> {
                EObject writer = writer(cold, root, pick);
                List<EObject> books = mm.many(writer, mm.writerBooks);
                long titles = 0;
                for (int b = 0; b < books.size(); b++) { // by index: a load may evict, and set proxies in the list
                    EObject book = books.get(b);
                    titles += String.valueOf(book.eGet(mm.bookTitle)).length();
                    Resource resource = book.eResource();
                    if (resource != null) {
                        touched.add(resource.getURI());
                    }
                    visited[0]++;
                }
                return titles;
            });
            times[i] = System.nanoTime() - t0;
        }
        long fanOutTime = System.nanoTime() - start;
        window.operationDone();

        recorder.record("fan_out_time", fanOutTime, "ns");
        Arrays.sort(times);
        recorder.record("writer_time_p50", ReadMixScenario.percentile(times, times.length, 0.50), "ns");
        recorder.record("writer_time_max", times[times.length - 1], "ns");
        recorder.record("books_visited", visited[0], "count");
        recorder.record("partitions_touched", touched.size(), "count");
        recorder.record("partition_loads", counter.loads(), "count");
        recorder.record("partition_loads_distinct", counter.loads() - counter.reloads(), "count");
        recorder.record("partition_unloads", counter.unloads(), "count");
        window.close(recorder, cold.resourceSet());
        cold.recordResidency(recorder);
        if (sink == Long.MIN_VALUE) {
            throw new IllegalStateException("unreachable");
        }
    }

    /**
     * {@code count} distinct shared writers, each as {position of its library among the root's branches, or -1 for the
     * root itself; its index among that library's writers}, drawn uniformly from {@code seed}. Under {@code SHARDED}
     * the regions' positions come from {@code layout}, so choosing loads nothing.
     */
    static List<int[]> sample(ScenarioSupport.BranchLayout layout, int sharedWriters, int count, long seed) {
        int regions = layout.sharded() ? (layout.branches() + layout.regionSize() - 1) / layout.regionSize() : 1;
        int pool = regions * sharedWriters;
        if (count > pool) {
            throw new IllegalArgumentException(count + " writers asked of " + pool + " shared ones");
        }
        Random random = new Random(seed);
        Set<Integer> drawn = new LinkedHashSet<>();
        while (drawn.size() < count) {
            drawn.add(random.nextInt(pool));
        }
        List<int[]> sample = new ArrayList<>();
        for (int draw : drawn) {
            int region = draw / sharedWriters;
            int library = layout.sharded() ? region * (layout.regionSize() + 1) : -1;
            sample.add(new int[] {library, draw % sharedWriters});
        }
        return sample;
    }

    private static EObject writer(ScenarioSupport.ColdModel cold, EObject root, int[] pick) {
        LibraryMetamodel mm = cold.mm();
        EObject library = pick[0] < 0 ? root : mm.many(root, mm.branches).get(pick[0]);
        return mm.many(library, mm.writers).get(pick[1]);
    }
}
