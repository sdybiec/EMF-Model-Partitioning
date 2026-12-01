// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.eclipse.emf.ecore.EObject;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator;
import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.data.LibraryMetamodel;
import com.humanfactor.emf.partitioning.benchmark.heap.HeapBreakdown;
import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.benchmark.runner.MemoryProbe;
import com.humanfactor.emf.partitioning.benchmark.runner.Profile;
import com.humanfactor.emf.partitioning.benchmark.runner.Recorder;
import com.humanfactor.emf.partitioning.benchmark.runner.Scenario;
import com.humanfactor.emf.partitioning.observability.PartitioningStatistics;
import com.sun.management.HotSpotDiagnosticMXBean;

/**
 * The heap broken into four terms (docs/research/experiment-plan.md, workstream 4): which part of the
 * heap grows with N at a fixed working set.
 *
 * <p>Each fork opens the model cold under an eviction budget B (split modes), then:
 * <ol>
 *   <li>touches a session history of H distinct branches, the W hot ones last, so the hot set is what
 *       is resident at the end (H = W: only the hot set; H = 10·W: nine times as many touched and, past B,
 *       evicted first). Touching a branch reads every book's title, which loads its partition;</li>
 *   <li>if R &gt; 0, keeps the first R books it read in an {@link ApplicationHolder}, across evictions,
 *       as an application holding objects would. The first, not the last: the last books read are the
 *       hot set's, still resident, while the first come from the start of the session, so at H &gt; B
 *       their partitions have been evicted by the checkpoint, which is the case term 4 is about;</li>
 *   <li>at the checkpoint, settles the heap and dumps the live heap with
 *       {@code HotSpotDiagnosticMXBean.dumpHeap(file, true)}, then analyses the dump in the same JVM
 *       ({@link HeapBreakdown}): dominator tree, first-match term rules, bytes per term and detail.</li>
 * </ol>
 *
 * <p>Metrics: {@code term_runtime}, {@code term_metadata}, {@code term_resident}, {@code term_application}
 * (bytes), {@code dump_live_bytes} (their sum), {@code dump_objects}, {@code dump_unreachable_bytes} (what
 * the dump holds that only weak or soft references reach, in no term); one {@code detail:<term>/<kind>}
 * metric per detail the dump has (for example {@code detail:metadata/ShardedSidecar} or
 * {@code detail:resident/proxy}); {@code proxies}; {@code heap_used_checkpoint}, the settled heap the
 * dump should match; {@code heap_before_open}, the plan's runtime term as a heap reading; and for
 * Tessera {@code registered_partitions} and {@code resident_partitions}.
 *
 * <p>Dump forks run at the <b>large heap</b> in every mode, labelled {@code heap_series} = {@code large}:
 * the analysis needs memory proportional to the dump, and a live dump's contents do not depend on the
 * heap size. They are never used for timing. The dump is deleted after the analysis, unless the
 * environment variable {@value #KEEP_DUMPS} names a directory to keep it in, for archiving or for
 * inspection with {@link HeapBreakdown#main}.
 */
public final class HeapBreakdownScenario implements Scenario {

    static final String NAME = "heap-breakdown";
    static final long HOT_SET_SEED = 19;
    static final int FORKS = 3;

    /** An environment variable naming a directory to keep every dump in, instead of deleting it. */
    static final String KEEP_DUMPS = "HEAP_BREAKDOWN_KEEP_DUMPS";

    /**
     * What the application holds across evictions: term 4. Its class name is the breakdown's holder rule,
     * so it must stay this class.
     */
    public static final class ApplicationHolder {
        final Deque<EObject> held = new ArrayDeque<>();
        final int capacity;

        ApplicationHolder(int capacity) {
            this.capacity = capacity;
        }

        void hold(EObject object) {
            if (held.size() < capacity) {
                held.addLast(object);
            }
        }
    }

    /** Per profile: sizes, working sets, budget, the H multipliers and the R values. */
    private record Design(List<Long> sizes, List<Integer> workingSets, int budget, List<Integer> historyFactors,
                          List<Integer> held) {
    }

    private static final Map<Profile, Design> DESIGN = Map.of(
            Profile.SMOKE, new Design(List.of(2_000L), List.of(1, 2), 4, List.of(1, 10), List.of(0, 50)),
            Profile.FULL, new Design(List.of(10_000L, 100_000L, 1_000_000L), List.of(1, 64), 64, List.of(1, 10),
                    List.of(0, 1_000)));

    @Override
    public String name() {
        return NAME;
    }

    /**
     * The split modes in every cell (cells whose H exceeds the model's branches are left out); the
     * monolith, for terms 1 and 3 only, at W = H = 1 and R = 0.
     */
    @Override
    public List<Configuration> configurations(Profile profile) {
        Design design = DESIGN.get(profile);
        List<Configuration> configs = new ArrayList<>();
        if (design == null) {
            return configs; // no cells in this profile (the pilot)
        }
        for (long size : design.sizes()) {
            for (HubPolicy hub : ScenarioSupport.HUB_POLICIES) {
                ExtendedLibraryGenerator.Config model = ScenarioSupport.model(hub, size);
                configs.add(cell(ScenarioSupport.configuration(NAME, Configuration.MONOLITH, ScenarioSupport.NONE,
                        model, null, null, Map.of()), profile, 1, 1, 0));
                for (int w : design.workingSets()) {
                    for (int factor : design.historyFactors()) {
                        int h = w * factor;
                        if (h > model.branches()) {
                            continue;
                        }
                        for (int r : design.held()) {
                            for (String mode : ScenarioSupport.SPLIT_MODES) {
                                configs.add(cell(ScenarioSupport.configuration(NAME, mode, ScenarioSupport.BRANCH,
                                        model, design.budget(), Configuration.PARTITIONS, Map.of()), profile, w, h, r));
                            }
                        }
                    }
                }
            }
        }
        return configs;
    }

    private static Configuration cell(Configuration config, Profile profile, int w, int h, int r) {
        return ScenarioSupport.forks(config.withWorkingSet(w).withHistoryAndHeld(h, r)
                .withHeapSeries(Configuration.HEAP_LARGE), profile, FORKS);
    }

    @Override
    public void prepare(Configuration config, Path directory) throws IOException {
        ScenarioSupport.persist(config, directory);
    }

    @Override
    public void measure(Configuration config, Path directory, Recorder recorder) throws IOException {
        Path dump = directory.resolve("heap.hprof");
        measureAndDump(config, directory, recorder, dump);
        HeapBreakdown.Result result = new HeapBreakdown(ApplicationHolder.class.getName()).analyse(dump);
        String keep = System.getenv(KEEP_DUMPS);
        if (keep != null && !keep.isBlank()) { // archive the dump (the plan keeps dumps outside the repository)
            Path archive = Files.createDirectories(Path.of(keep));
            Files.move(dump, archive.resolve(config.cacheKey() + "-" + System.nanoTime() + ".hprof"));
        }
        Files.deleteIfExists(dump);
        for (int term = 1; term < HeapBreakdown.TERMS.size(); term++) {
            recorder.record("term_" + HeapBreakdown.TERMS.get(term), result.bytes(term), "bytes");
        }
        recorder.record("dump_live_bytes", result.totalBytes(), "bytes");
        recorder.record("dump_objects", result.objects(), "count");
        recorder.record("dump_unreachable_bytes", result.unreachableBytes(), "bytes");
        recorder.record("proxies", result.proxies(), "count");
        result.detailBytes().forEach((detail, bytes) -> recorder.record("detail:" + detail, bytes, "bytes"));
    }

    /**
     * Open, touch the session history, hold, settle and dump. Everything the workload built stays
     * reachable until the dump is written, and nothing of it outlives this method, so the analysis
     * afterwards has the heap to itself.
     */
    private static void measureAndDump(Configuration config, Path directory, Recorder recorder, Path dump)
            throws IOException {
        ScenarioSupport.ColdModel cold = ScenarioSupport.coldModel(config, directory);
        LibraryMetamodel mm = cold.mm();
        recorder.record("heap_before_open", MemoryProbe.settledHeap().usedBytes(), "bytes");
        EObject root = cold.open();

        int branches = cold.layout().branches();
        int w = config.workingSet();
        int h = config.sessionHistory();
        int[] order = ScenarioSupport.hotSet(branches, h, new Random(HOT_SET_SEED)); // H distinct branches
        ApplicationHolder application = new ApplicationHolder(config.applicationHeld());
        // The first W of the seeded order are the hot set; touch the others first, the hot set last.
        for (int i = w; i < order.length; i++) {
            touch(cold, mm, root, order[i], application);
        }
        for (int i = 0; i < w; i++) {
            touch(cold, mm, root, order[i], application);
        }

        recorder.record("heap_used_checkpoint", MemoryProbe.settledHeap().usedBytes(), "bytes");
        if (cold.manager() != null) {
            PartitioningStatistics statistics = cold.manager().statistics();
            recorder.record("registered_partitions", statistics.partitionCount(), "count");
            recorder.record("resident_partitions", statistics.residentCount(), "count");
        }
        ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class).dumpHeap(dump.toString(), true);
        java.lang.ref.Reference.reachabilityFence(application);
        java.lang.ref.Reference.reachabilityFence(cold);
        java.lang.ref.Reference.reachabilityFence(root);
    }

    /** Read every book's title in branch {@code b} (loading its partition), holding each book read. */
    private static void touch(ScenarioSupport.ColdModel cold, LibraryMetamodel mm, EObject root, int b,
                              ApplicationHolder application) {
        for (EObject book : mm.many(cold.branch(root, b), mm.books)) {
            if (book.eGet(mm.bookTitle) == null) {
                throw new IllegalStateException("a generated book has a title");
            }
            application.hold(book);
        }
    }
}
