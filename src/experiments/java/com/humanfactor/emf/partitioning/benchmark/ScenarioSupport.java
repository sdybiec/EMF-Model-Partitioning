// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.Reference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.Random;
import java.util.stream.Stream;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;

import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.benchmark.runner.MemoryProbe;
import com.humanfactor.emf.partitioning.benchmark.runner.Recorder;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;

/**
 * What the scenario ports share: building and persisting a {@link BenchmarkModel} in either mode and
 * at any granularity, opening it cold, the random-read workload, and the memory window around a timed
 * operation.
 */
final class ScenarioSupport {

    /** Every port uses the harnesses' branch shape: 4 shelves of 10 books (1 + 45 × branches objects). */
    static final int SHELVES = 4;
    static final int BOOKS = 10;

    private static final String PREPARED = "prepared.properties";

    private ScenarioSupport() {
    }

    // --- building and persisting -------------------------------------------------------------------

    /**
     * The fragmenting features for a granularity, as in {@link BenchmarkHarness}: {@code coarse} is a
     * partition per branch, {@code medium} per shelf, {@code fine} per book.
     */
    static List<EReference> fragmentingFeatures(BenchmarkModel model, String granularity) {
        return switch (granularity) {
            case "coarse" -> List.of(model.branches);
            case "medium" -> List.of(model.branches, model.shelves);
            case "fine" -> List.of(model.branches, model.shelves, model.books);
            default -> throw new IllegalArgumentException("unknown granularity " + granularity);
        };
    }

    /** A Tessera manager at {@code base} with the strategy for {@code granularity}. */
    static DefaultPartitionManager manager(URI base, BenchmarkModel model, String granularity) {
        DefaultPartitionManager manager = new DefaultPartitionManager(base);
        manager.resourceSet().getPackageRegistry().put(model.pkg.getNsURI(), model.pkg);
        PartitioningStrategy.Builder strategy = PartitioningStrategy.newBuilder();
        fragmentingFeatures(model, granularity).forEach(strategy::fragmentOn);
        manager.setStrategy(strategy.build());
        return manager;
    }

    static URI base(Path directory) {
        return URI.createFileURI(directory.toAbsolutePath().toString());
    }

    static URI monolithUri(Path directory) {
        return URI.createFileURI(directory.resolve("monolith.xmi").toAbsolutePath().toString());
    }

    /** Build the model and persist it for {@code config}'s mode and granularity, under {@code directory}. */
    static void persist(Configuration config, Path directory, int branches) throws IOException {
        BenchmarkModel model = new BenchmarkModel();
        if (config.mode().equals(Configuration.MONOLITH)) {
            Resource resource = UuidXmi.resourceSet(model).createResource(monolithUri(directory));
            model.populate(resource, branches, SHELVES, BOOKS);
            Bench.save(resource);
        } else {
            DefaultPartitionManager manager = manager(base(directory), model, config.granularity());
            Resource source = manager.resourceSet().createResource(base(directory).appendSegment("source.xmi"));
            model.populate(source, branches, SHELVES, BOOKS);
            Partition root = manager.partition(source);
            Properties prepared = new Properties();
            prepared.setProperty("root", root.id());
            try (OutputStream out = Files.newOutputStream(directory.resolve(PREPARED))) {
                prepared.store(out, null);
            }
        }
    }

    // --- opening cold --------------------------------------------------------------------------------

    /** A model opened cold from disk: its resource set, the first resource to load, and its manager. */
    record ColdModel(BenchmarkModel model, ResourceSet resourceSet, URI first, DefaultPartitionManager manager) {

        /** Load the first resource (monolith: everything; Tessera: the root partition) and return the root. */
        EObject open() {
            return resourceSet.getResource(first, true).getContents().get(0);
        }

        long loadedResources() {
            return resourceSet.getResources().stream().filter(Resource::isLoaded).count();
        }
    }

    /**
     * Everything needed to open the persisted model, set up without loading it, so it stays outside the
     * measured window. Tessera gets a fresh manager; with a non-null {@code evictionBudget} it also gets
     * a {@link DefaultEvictionManager} with that resident-partition budget, installed through
     * {@link DefaultPartitionManager#installEviction}, so eviction runs on every load as it would in an
     * application.
     */
    static ColdModel coldModel(Configuration config, Path directory, Integer evictionBudget) throws IOException {
        BenchmarkModel model = new BenchmarkModel();
        if (config.mode().equals(Configuration.MONOLITH)) {
            return new ColdModel(model, UuidXmi.resourceSet(model), monolithUri(directory), null);
        }
        DefaultPartitionManager manager = manager(base(directory), model, config.granularity());
        if (evictionBudget != null) {
            DefaultEvictionManager eviction = new DefaultEvictionManager();
            eviction.setResidentBudget(evictionBudget);
            manager.installEviction(eviction);
        }
        Properties prepared = new Properties();
        try (InputStream in = Files.newInputStream(directory.resolve(PREPARED))) {
            prepared.load(in);
        }
        URI root = new DefaultPartitionUriResolver(base(directory)).partitionResourceUri(prepared.getProperty("root"));
        return new ColdModel(model, manager.resourceSet(), root, manager);
    }

    // --- the random-read workload --------------------------------------------------------------------

    /**
     * The harnesses' cold random-access read: {@code reads} times, pick a random branch, a random shelf
     * in it and a random book on that, and read the book's title. In Tessera, touching a branch loads
     * its partition (and, at finer granularity, the shelf's and book's), and the installed eviction
     * manager keeps resident partitions within budget.
     *
     * @return a value derived from every title read, so the reads cannot be optimised away
     */
    @SuppressWarnings("unchecked")
    static long randomReads(BenchmarkModel model, EObject library, int reads, long seed) {
        List<EObject> branches = (List<EObject>) library.eGet(model.branches);
        Random random = new Random(seed);
        long sink = 0;
        for (int i = 0; i < reads && !branches.isEmpty(); i++) {
            EObject branch = branches.get(random.nextInt(branches.size()));
            List<EObject> shelves = (List<EObject>) branch.eGet(model.shelves);
            if (shelves.isEmpty()) {
                continue;
            }
            List<EObject> books = (List<EObject>) shelves.get(random.nextInt(shelves.size())).eGet(model.books);
            if (books.isEmpty()) {
                continue;
            }
            Object title = books.get(random.nextInt(books.size())).eGet(model.bookTitle);
            sink += title == null ? 0 : title.hashCode();
        }
        return sink;
    }

    // --- files ---------------------------------------------------------------------------------------

    /** XMI files under {@code directory}: the monolith's one file, or Tessera's partition files. */
    static long xmiFiles(Path directory) throws IOException {
        try (Stream<Path> walk = Files.walk(directory)) {
            return walk.filter(p -> p.toString().endsWith(".xmi")).count();
        }
    }

    /** Total size of every file under {@code directory}, sidecars included (apparent size, not blocks). */
    static long bytesOnDisk(Path directory) throws IOException {
        try (Stream<Path> walk = Files.walk(directory)) {
            long total = 0;
            for (Path path : walk.filter(Files::isRegularFile).toList()) {
                total += Files.size(path);
            }
            return total;
        }
    }

    // --- the memory window ---------------------------------------------------------------------------

    /**
     * The memory readings around one timed operation: settled heap and RSS before, GC counters from just
     * before the operation, and on {@link #close} settled heap and RSS after, recorded under the same
     * metric names in every scenario.
     */
    static final class MemoryWindow {

        private final MemoryProbe.ProcessMemory rssBefore;
        private final MemoryProbe.HeapReading before;
        private final MemoryProbe.GcSnapshot gcStart;
        private MemoryProbe.GcSnapshot gcDuring;

        private MemoryWindow() {
            rssBefore = MemoryProbe.processMemory();
            before = MemoryProbe.settledHeap();
            gcStart = MemoryProbe.gcSnapshot(); // after the settle, so its collections are not counted
        }

        /** Take the "before" readings; start timing straight after. */
        static MemoryWindow open() {
            return new MemoryWindow();
        }

        /** Call straight after the timed operation, before anything else allocates. */
        void operationDone() {
            gcDuring = MemoryProbe.gcSnapshot().minus(gcStart);
        }

        /** Take the "after" readings with {@code live} still reachable, and record every memory metric. */
        void close(Recorder recorder, Object live) {
            if (gcDuring == null) {
                operationDone();
            }
            MemoryProbe.HeapReading after = MemoryProbe.settledHeap();
            MemoryProbe.ProcessMemory rssAfter = MemoryProbe.processMemory();
            Reference.reachabilityFence(live); // what the operation built must still be live at the reading
            recorder.record("heap_used_before", before.usedBytes(), "bytes");
            recorder.record("heap_used_after", after.usedBytes(), "bytes");
            recorder.record("heap_retained_delta", after.usedBytes() - before.usedBytes(), "bytes");
            recorder.record("heap_settle_rounds_before", before.rounds(), "count");
            recorder.record("heap_settle_rounds_after", after.rounds(), "count");
            recorder.record("heap_settled", before.settled() && after.settled() ? 1 : 0, "flag");
            recordGc(recorder, gcDuring);
            rssBefore.rssBytes().ifPresent(v -> recorder.record("rss_before", v, "bytes"));
            rssAfter.rssBytes().ifPresent(v -> recorder.record("rss_after", v, "bytes"));
            rssAfter.peakRssBytes().ifPresent(v -> recorder.record("rss_peak", v, "bytes"));
        }
    }

    static void recordGc(Recorder recorder, MemoryProbe.GcSnapshot gc) {
        recorder.record("gc_pause_count", gc.pauseCount(), "count");
        recorder.record("gc_pause_time", gc.pauseMillis(), "ms");
        recorder.record("gc_concurrent_count", gc.concurrentCount(), "count");
        recorder.record("gc_concurrent_time", gc.concurrentMillis(), "ms");
    }
}
