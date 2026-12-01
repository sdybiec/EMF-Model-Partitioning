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
 * Memory split into terms (docs/research/experiment-plan.md, workstream 4): which part of the heap grows
 * with the model's total size and which with the working set.
 *
 * <p>Each fork sets up an empty resource set and manager (Tessera) or hand-split model, reads the
 * settled heap ({@code M_runtime}), opens the model cold under an eviction budget B, and takes three
 * <b>checkpoints</b>, each a settled heap reading and a live heap dump split into terms
 * ({@link HeapBreakdown}):
 * <ol>
 *   <li>{@code cold}: just after the cold open (the root partition);</li>
 *   <li>{@code touched}: after touching the W hot branches (reading every book's title loads a
 *       branch's partition);</li>
 *   <li>{@code evicted}: after an eviction pass, touching W further branches, so the hot set is
 *       evicted. A model with fewer than 2·W branches touches the ones it has left
 *       ({@code pass_branches}).</li>
 * </ol>
 * B = W + 1, since the root counts toward the budget, so all W hot branches are resident at
 * {@code touched}. With R &gt; 0 an {@link ApplicationHolder} keeps the first R books read, across
 * evictions: by {@code evicted} they come from evicted partitions.
 *
 * <p>Metrics, each suffixed with its checkpoint ({@code @cold}, {@code @touched}, {@code @evicted}):
 * <ul>
 *   <li>{@code M_metadata}, {@code M_resident}, {@code M_application}: bytes per term;</li>
 *   <li>sub-terms: {@code M_resident.objects} (model objects of loaded partitions and loaded resources'
 *       ID maps), {@code M_resident.stubs} (proxy objects standing in for unloaded partitions, and the
 *       partition URIs they share: their count grows with the number of partitions),
 *       {@code M_resident.evicted_subtree} (the inside of a
 *       proxified tree: what an evicted partition leaves while its old root is still held), and one
 *       {@code M_metadata.<kind>} per metadata kind (a Tessera or hand-split class, unloaded resource
 *       handles, the resource set);</li>
 *   <li>{@code heap_used}: the settled heap; {@code M_residual}: {@code heap_used} minus
 *       {@code M_runtime} and the three terms, its own column rather than hidden; {@code dump_live}: the
 *       dump's strongly reachable total ({@code heap_used − dump_live} is the gap between the settled
 *       reading and the dump); {@code dump_runtime}: the dump's runtime objects, of which
 *       {@code dump_intern_pools} is EMF's global URI and string intern tables, which grow with the
 *       stubs; {@code dump_unreachable}: what only weak or soft references reach;</li>
 *   <li>{@code stubs}, the proxy count; for Tessera {@code registered_partitions} and
 *       {@code resident_partitions}.</li>
 * </ul>
 * And once per fork: {@code M_runtime} and {@code pass_branches}.
 *
 * <p>Dump forks run at the <b>large heap</b> in every mode, labelled {@code heap_series} = {@code large}:
 * the analysis needs memory in proportion to the dump, and a live dump's contents do not depend on the
 * heap size. They are never used for timing. Dumps are deleted after the analysis, unless the
 * environment variable {@value #KEEP_DUMPS} names a directory to keep them in, for archiving or for
 * inspection with {@link HeapBreakdown#main}.
 */
public final class HeapBreakdownScenario implements Scenario {

    static final String NAME = "heap-breakdown";
    static final long HOT_SET_SEED = 19;
    static final int FORKS = 3;
    static final List<String> CHECKPOINTS = List.of("cold", "touched", "evicted");

    /** An environment variable naming a directory to keep every dump in, instead of deleting it. */
    static final String KEEP_DUMPS = "HEAP_BREAKDOWN_KEEP_DUMPS";

    /**
     * What the application holds between operations: {@code M_application}. Its class name is the
     * breakdown's holder rule, so it must stay this class.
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

    /** Per profile: sizes, the working set W (B = W + 1), and the R values. */
    private record Design(List<Long> sizes, int workingSet, List<Integer> held) {
    }

    private static final Map<Profile, Design> DESIGN = Map.of(
            Profile.SMOKE, new Design(List.of(2_000L), 2, List.of(0, 50)),
            Profile.FULL, new Design(List.of(10_000L, 100_000L, 1_000_000L, ScenarioSupport.EXPLORATORY_SIZE), 64,
                    List.of(0, 1_000)));

    @Override
    public String name() {
        return NAME;
    }

    /** Tessera and the hand-split, at every size and hub policy, with and without held objects. */
    @Override
    public List<Configuration> configurations(Profile profile) {
        Design design = DESIGN.get(profile);
        List<Configuration> configs = new ArrayList<>();
        if (design == null) {
            return configs; // no cells in this profile (the pilot)
        }
        int w = design.workingSet();
        for (long size : design.sizes()) {
            for (HubPolicy hub : ScenarioSupport.HUB_POLICIES) {
                ExtendedLibraryGenerator.Config model = ScenarioSupport.model(hub, size);
                int history = Math.min(2 * w, model.branches());
                for (int r : design.held()) {
                    for (String mode : ScenarioSupport.SPLIT_MODES) {
                        configs.add(ScenarioSupport.forks(ScenarioSupport.configuration(NAME, mode,
                                ScenarioSupport.BRANCH, model, w + 1, Configuration.PARTITIONS, Map.of())
                                .withWorkingSet(w).withHistoryAndHeld(history, r)
                                .withHeapSeries(Configuration.HEAP_LARGE), profile, FORKS));
                    }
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
        ScenarioSupport.ColdModel cold = ScenarioSupport.coldModel(config, directory); // empty set and manager
        LibraryMetamodel mm = cold.mm();
        long runtime = MemoryProbe.settledHeap().usedBytes();
        recorder.record("M_runtime", runtime, "bytes");
        EObject root = cold.open();
        ApplicationHolder application = new ApplicationHolder(config.applicationHeld());
        int w = config.workingSet();
        int[] order = ScenarioSupport.hotSet(cold.layout().branches(), config.sessionHistory(),
                new Random(HOT_SET_SEED)); // the first W are the hot set, the rest the eviction pass
        recorder.record("pass_branches", order.length - w, "count");

        checkpoint("cold", config, directory, recorder, cold, runtime, application, root);
        for (int i = 0; i < w; i++) {
            touch(cold, mm, root, order[i], application);
        }
        checkpoint("touched", config, directory, recorder, cold, runtime, application, root);
        for (int i = w; i < order.length; i++) {
            touch(cold, mm, root, order[i], application);
        }
        checkpoint("evicted", config, directory, recorder, cold, runtime, application, root);
    }

    /** Settle, dump and split the heap, with everything the workload built still reachable. */
    private static void checkpoint(String name, Configuration config, Path directory, Recorder recorder,
                                   ScenarioSupport.ColdModel cold, long runtime, ApplicationHolder application,
                                   EObject root) throws IOException {
        String at = "@" + name;
        long used = MemoryProbe.settledHeap().usedBytes();
        if (cold.manager() != null) {
            PartitioningStatistics statistics = cold.manager().statistics();
            recorder.record("registered_partitions" + at, statistics.partitionCount(), "count");
            recorder.record("resident_partitions" + at, statistics.residentCount(), "count");
        }
        Path dump = directory.resolve("heap-" + name + ".hprof");
        ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class).dumpHeap(dump.toString(), true);
        java.lang.ref.Reference.reachabilityFence(application);
        java.lang.ref.Reference.reachabilityFence(root);

        HeapBreakdown.Result result = new HeapBreakdown(ApplicationHolder.class.getName()).analyse(dump);
        String keep = System.getenv(KEEP_DUMPS);
        if (keep != null && !keep.isBlank()) { // archive the dump (the plan keeps dumps outside the repository)
            Path archive = Files.createDirectories(Path.of(keep));
            Files.move(dump, archive.resolve(config.cacheKey() + "-" + name + "-" + System.nanoTime() + ".hprof"));
        }
        Files.deleteIfExists(dump);

        long metadata = result.bytes(2);
        long resident = result.bytes(3);
        long held = result.bytes(4);
        recorder.record("heap_used" + at, used, "bytes");
        recorder.record("M_metadata" + at, metadata, "bytes");
        recorder.record("M_resident" + at, resident, "bytes");
        recorder.record("M_application" + at, held, "bytes");
        recorder.record("M_residual" + at, used - runtime - metadata - resident - held, "bytes");
        recorder.record("dump_runtime" + at, result.bytes(1), "bytes");
        recorder.record("dump_intern_pools" + at, result.internPoolBytes(), "bytes");
        recorder.record("dump_live" + at, result.totalBytes(), "bytes");
        recorder.record("dump_unreachable" + at, result.unreachableBytes(), "bytes");
        recorder.record("stubs" + at, result.proxies(), "count");
        Map<String, Long> details = result.detailBytes();
        recorder.record("M_resident.objects" + at, details.getOrDefault("resident/model", 0L)
                + details.getOrDefault("resident/loaded-resource", 0L), "bytes");
        recorder.record("M_resident.stubs" + at, details.getOrDefault("resident/" + HeapBreakdown.PROXY, 0L), "bytes");
        recorder.record("M_resident.evicted_subtree" + at,
                details.getOrDefault("resident/" + HeapBreakdown.EVICTED, 0L), "bytes");
        details.forEach((detail, bytes) -> {
            if (detail.startsWith("metadata/")) {
                recorder.record("M_metadata." + detail.substring("metadata/".length()) + at, bytes, "bytes");
            }
        });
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
