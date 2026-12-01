// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.lang.ref.Reference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Random;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;
import java.util.stream.Stream;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.xmi.XMLResource;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator;
import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.data.LibraryMetamodel;
import com.humanfactor.emf.partitioning.benchmark.handsplit.HandSplitModel;
import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.benchmark.runner.ExperimentRunner;
import com.humanfactor.emf.partitioning.benchmark.runner.MemoryProbe;
import com.humanfactor.emf.partitioning.benchmark.runner.Recorder;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.eviction.EvictionEstimators;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;

/**
 * What the scenarios share: describing a model of the {@link ExtendedLibraryGenerator} in a
 * {@link Configuration}, generating and persisting it in either mode and at either granularity, opening
 * it cold, the random-read workload, and the memory window around a timed operation.
 *
 * <p>A configuration's columns and parameters pin down its model completely: the hub policy and the
 * object implementation are columns; {@code branches}, {@code branch_objects} (objects per branch,
 * today's 8 : 40 : 15 : 25 mix scaled by {@link ExtendedLibraryGenerator.Config#withObjectsPerBranch}),
 * {@code region_size} and {@code data_seed} (the run seed, which the runner adds) are parameters. So every
 * mode, and every fork, generates the same objects with the same IDs.
 */
final class ScenarioSupport {

    /** The monolith's granularity: one file. */
    static final String NONE = "none";
    /** A partition per branch, and per writer region under hub policy {@code SHARDED}. */
    static final String BRANCH = "branch";
    /** A partition per branch and region, and one per book as well. */
    static final String BOOK = "book";

    /** Every scenario runs both hub policies (docs/research/experiment-plan.md, "Hub policy"). */
    static final List<HubPolicy> HUB_POLICIES = List.of(HubPolicy.ROOT, HubPolicy.SHARDED);

    /** The modes that split the model: every scenario runs them side by side, with the monolith. */
    static final List<String> SPLIT_MODES = List.of(Configuration.TESSERA, Configuration.HAND_SPLIT);

    /** Branches per writer region under {@link HubPolicy#SHARDED}. */
    static final int REGION_SIZE = 16;

    private static final String PREPARED = "prepared.properties";

    private ScenarioSupport() {
    }

    // --- describing a model in a configuration ------------------------------------------------------

    /**
     * Today's branch mix (89 objects a branch) under {@code hub}, with the branch count that brings the
     * model closest to {@code targetObjects}. The seed is a placeholder: the run's seed replaces it.
     */
    static ExtendedLibraryGenerator.Config model(HubPolicy hub, long targetObjects) {
        return ExtendedLibraryGenerator.Config.defaults(0, 1).withHubPolicy(hub, REGION_SIZE).withObjects(targetObjects);
    }

    /** As {@link #model(HubPolicy, long)}, with each branch scaled to {@code branchObjects} objects. */
    static ExtendedLibraryGenerator.Config model(HubPolicy hub, long targetObjects, int branchObjects) {
        return ExtendedLibraryGenerator.Config.defaults(0, 1).withHubPolicy(hub, REGION_SIZE)
                .withObjectsPerBranch(branchObjects).withObjects(targetObjects);
    }

    /**
     * A configuration measuring {@code model} in {@code mode} at {@code granularity} ({@link #NONE} for
     * the monolith), with no warmup and one measured iteration per fork: every sample is a JVM that has
     * never opened a model. Its implementation is {@link Configuration#DYNAMIC} until the run says
     * otherwise.
     */
    static Configuration configuration(String experiment, String mode, String granularity,
                                       ExtendedLibraryGenerator.Config model, Integer evictionBudget,
                                       String evictionBudgetUnit, Map<String, String> params) {
        if (mode.equals(Configuration.MONOLITH) != granularity.equals(NONE)) {
            throw new IllegalArgumentException("the monolith, and only the monolith, has granularity " + NONE);
        }
        Integer perPartition = switch (granularity) {
            case NONE -> null;
            case BRANCH -> model.objectsPerBranch();
            case BOOK -> 1;
            default -> throw new IllegalArgumentException("unknown granularity " + granularity);
        };
        Map<String, String> all = new TreeMap<>(params);
        all.put("branches", Integer.toString(model.branches()));
        all.put("branch_objects", Integer.toString(model.objectsPerBranch()));
        all.put("region_size", Integer.toString(model.regionSize()));
        return new Configuration(experiment, mode, model.expectedObjects(), granularity, evictionBudget,
                evictionBudgetUnit, model.hubPolicy().name().toLowerCase(Locale.ROOT), perPartition, Configuration.DYNAMIC, null, null, 0, 1, all);
    }

    /** The generator configuration {@code config} describes. */
    static ExtendedLibraryGenerator.Config generatorConfig(Configuration config) {
        long seed = Long.parseLong(config.param(ExperimentRunner.DATA_SEED_PARAM));
        return ExtendedLibraryGenerator.Config.defaults(seed, config.intParam("branches"))
                .withHubPolicy(HubPolicy.valueOf(config.hubPolicy().toUpperCase(Locale.ROOT)),
                        config.intParam("region_size"))
                .withObjectsPerBranch(config.intParam("branch_objects"));
    }

    /** The metamodel handles for {@code config}'s object implementation. */
    static LibraryMetamodel metamodel(Configuration config) {
        return config.implementation().equals(Configuration.GENERATED)
                ? LibraryMetamodel.generated() : LibraryMetamodel.dynamic();
    }

    // --- building and persisting -------------------------------------------------------------------

    /** The fragmenting features for a granularity: {@link #BRANCH} or {@link #BOOK}. */
    static List<EReference> fragmentingFeatures(LibraryMetamodel mm, String granularity) {
        return switch (granularity) {
            case BRANCH -> List.of(mm.branches);
            case BOOK -> List.of(mm.branches, mm.books);
            default -> throw new IllegalArgumentException("no Tessera strategy for granularity " + granularity);
        };
    }

    /** A Tessera manager at {@code base} with the strategy for {@code granularity}. */
    static DefaultPartitionManager manager(URI base, LibraryMetamodel mm, String granularity) {
        DefaultPartitionManager manager = new DefaultPartitionManager(base);
        mm.registerIn(manager.resourceSet());
        UuidXmi.useLoadOptions(manager.resourceSet()); // the same load options as the monolith
        PartitioningStrategy.Builder strategy = PartitioningStrategy.newBuilder();
        fragmentingFeatures(mm, granularity).forEach(strategy::fragmentOn);
        manager.setStrategy(strategy.build());
        return manager;
    }

    /** A hand-split model at {@code directory}, split at {@code granularity}, with the shared XMI options. */
    static HandSplitModel handSplit(LibraryMetamodel mm, Path directory, String granularity) {
        HandSplitModel model = new HandSplitModel(base(directory), fragmentingFeatures(mm, granularity),
                XmiOptions.LOAD, XmiOptions.SAVE);
        mm.registerIn(model.resourceSet());
        return model;
    }

    static URI base(Path directory) {
        return URI.createFileURI(directory.toAbsolutePath().toString());
    }

    static URI monolithUri(Path directory) {
        return URI.createFileURI(directory.resolve("monolith.xmi").toAbsolutePath().toString());
    }

    /**
     * Generate {@code config}'s model in memory, ready to be written under {@code directory}, and return
     * the write: the monolith's one save, Tessera's {@code partition()}, or the hand-split's
     * {@code split()}, the last two writing every partition and yielding the root's ID ({@code null} for
     * the monolith). Generating is not part of the write, so a caller can time the write alone.
     */
    static Supplier<String> build(Configuration config, Path directory) {
        LibraryMetamodel mm = metamodel(config);
        if (config.mode().equals(Configuration.MONOLITH)) {
            XMLResource resource = (XMLResource) UuidXmi.resourceSet(mm.pkg).createResource(monolithUri(directory));
            populate(config, mm, resource);
            return () -> {
                saveMonolith(resource);
                return null;
            };
        }
        if (config.mode().equals(Configuration.HAND_SPLIT)) {
            HandSplitModel model = handSplit(mm, directory, config.granularity());
            XMLResource source = (XMLResource) model.resourceSet()
                    .createResource(base(directory).appendSegment("source.xmi"));
            populate(config, mm, source);
            return () -> model.split(source); // moves every fragment to its own resource and saves them all
        }
        DefaultPartitionManager manager = manager(base(directory), mm, config.granularity());
        XMLResource source = (XMLResource) manager.resourceSet()
                .createResource(base(directory).appendSegment("source.xmi"));
        populate(config, mm, source);
        return () -> manager.partition(source).id(); // splits and writes every partition
    }

    /** Save the monolith's one resource with the shared save options. */
    static void saveMonolith(Resource resource) {
        try {
            resource.save(XmiOptions.SAVE);
        } catch (IOException e) {
            throw new UncheckedIOException("could not save " + resource.getURI(), e);
        }
    }

    /** Generate the model into {@code resource} and give every object its seed-derived {@code xmi:id}. */
    private static void populate(Configuration config, LibraryMetamodel mm, XMLResource resource) {
        ExtendedLibraryGenerator.Config model = generatorConfig(config);
        resource.getContents().add(new ExtendedLibraryGenerator(mm).generate(model).system());
        int objects = ExtendedLibraryGenerator.assignIds(resource, model.seed());
        if (objects != config.modelSizeObjects()) {
            throw new IllegalStateException(config.label() + ": generated " + objects + " objects, expected "
                    + config.modelSizeObjects());
        }
    }

    /** Build the model and persist it for {@code config}'s mode and granularity, under {@code directory}. */
    static void persist(Configuration config, Path directory) throws IOException {
        String root = build(config, directory).get();
        if (root != null) {
            Properties prepared = new Properties();
            prepared.setProperty("root", root);
            try (OutputStream out = Files.newOutputStream(directory.resolve(PREPARED))) {
                prepared.store(out, null);
            }
        }
    }

    // --- opening cold --------------------------------------------------------------------------------

    /**
     * Where branch {@code b} sits among the root's {@code branches}, which under {@link HubPolicy#SHARDED}
     * also holds a writer region before every {@code regionSize} branches. Computed, so a workload can
     * pick a branch without loading the partitions it skips.
     */
    record BranchLayout(int branches, boolean sharded, int regionSize) {

        static BranchLayout of(Configuration config) {
            return new BranchLayout(config.intParam("branches"),
                    config.hubPolicy().equals(HubPolicy.SHARDED.name().toLowerCase(Locale.ROOT)),
                    config.intParam("region_size"));
        }

        int index(int branch) {
            return sharded ? branch + branch / regionSize + 1 : branch;
        }
    }

    /**
     * A model opened cold from disk: its resource set, the first resource to load, Tessera's manager or
     * the hand-split model (both {@code null} for the monolith), and the root partition's ID.
     */
    record ColdModel(LibraryMetamodel mm, BranchLayout layout, ResourceSet resourceSet, URI first,
                     DefaultPartitionManager manager, HandSplitModel handSplit, String rootId) {

        /**
         * Load the first resource (monolith: everything; Tessera and hand-split: the root partition) and
         * return the root. Tessera opens with {@code attachModel}, the documented way to reopen a
         * persisted model (configuration guide, "re-open a model already partitioned"): it loads the root
         * and starts observing edits, so a save runs Tessera's maintenance as it would in an application.
         */
        EObject open() {
            if (handSplit != null) {
                return handSplit.open(first); // the hand-split pins its root resource
            }
            if (manager != null) {
                return manager.attachModel(rootId).root();
            }
            return resourceSet.getResource(first, true).getContents().get(0);
        }

        /** Whether the model is split into partitions (Tessera or hand-split). */
        boolean split() {
            return manager != null || handSplit != null;
        }

        /** Save what changed, the way each mode does: the monolith's one file, or the modified partitions. */
        void save() {
            if (manager != null) {
                manager.save();
            } else if (handSplit != null) {
                handSplit.save();
            } else {
                saveMonolith(resourceSet.getResource(first, false));
            }
        }

        /** Branch {@code b} of the opened {@code root}; in Tessera, loads its partition. */
        EObject branch(EObject root, int b) {
            return mm.many(root, mm.branches).get(layout.index(b));
        }

        long loadedResources() {
            return resourceSet.getResources().stream().filter(Resource::isLoaded).count();
        }

        /**
         * On-disk bytes of the loaded resources other than the first: for Tessera and the hand-split, the
         * resident partitions a {@link Configuration#BYTES} budget counts. The monolith's is 0, its one
         * resource being the first.
         */
        long residentBytes() throws IOException {
            long total = 0;
            for (Resource resource : resourceSet.getResources()) {
                if (resource.isLoaded() && !resource.getURI().equals(first) && resource.getURI().isFile()) {
                    total += Files.size(Path.of(resource.getURI().toFileString()));
                }
            }
            return total;
        }

        /** Record {@code resident_resources} and, for a split model, {@code resident_bytes}. */
        void recordResidency(Recorder recorder) throws IOException {
            recorder.record("resident_resources", loadedResources(), "count");
            if (split()) {
                recorder.record("resident_bytes", residentBytes(), "bytes");
            }
        }
    }

    /**
     * Everything needed to open the persisted model, set up without loading it, so it stays outside the
     * measured window. Tessera gets a fresh manager; where {@code config} has an eviction budget it also
     * gets a {@link DefaultEvictionManager} with that budget, installed through
     * {@link DefaultPartitionManager#installEviction}, so eviction runs on every load as it would in an
     * application.
     *
     * <p>A {@link Configuration#BYTES} budget counts each resident partition's on-disk bytes
     * ({@link EvictionEstimators#fileBytes}), <b>except the root partition's</b>, which counts 0. The
     * root is held resident whatever the budget (the eviction manager protects an in-use model's root),
     * and its size depends on the partition count and the hub policy, since it holds a proxy for each
     * child partition and, under {@code ROOT}, the shared writers. Counting it would give every level
     * of a sweep a different budget for the partitions the workload actually reads.
     *
     * <p>The hand-split gets the same budget in the same unit, counted the same way: the root resource
     * counts 1 in a partition budget and 0 in a byte budget, and is never unloaded.
     */
    static ColdModel coldModel(Configuration config, Path directory) throws IOException {
        LibraryMetamodel mm = metamodel(config);
        BranchLayout layout = BranchLayout.of(config);
        if (config.mode().equals(Configuration.MONOLITH)) {
            return new ColdModel(mm, layout, UuidXmi.resourceSet(mm.pkg), monolithUri(directory), null, null, null);
        }
        Properties prepared = new Properties();
        try (InputStream in = Files.newInputStream(directory.resolve(PREPARED))) {
            prepared.load(in);
        }
        String rootId = prepared.getProperty("root");
        if (config.mode().equals(Configuration.HAND_SPLIT)) {
            HandSplitModel model = handSplit(mm, directory, config.granularity());
            if (config.evictionBudget() != null) {
                model.setBudget(config.evictionBudget().longValue(), config.evictionBudgetUnit().equals(Configuration.BYTES)
                        ? HandSplitModel.BudgetUnit.BYTES : HandSplitModel.BudgetUnit.RESOURCES);
            }
            return new ColdModel(mm, layout, model.resourceSet(), model.resourceUri(rootId), null, model, rootId);
        }
        DefaultPartitionManager manager = manager(base(directory), mm, config.granularity());
        if (config.evictionBudget() != null) {
            DefaultEvictionManager eviction = new DefaultEvictionManager();
            eviction.setResidentBudget(config.evictionBudget());
            if (config.evictionBudgetUnit().equals(Configuration.BYTES)) {
                ToLongFunction<Partition> onDisk = EvictionEstimators.fileBytes();
                eviction.setSizeEstimator(partition -> partition.id().equals(rootId) ? 0 : onDisk.applyAsLong(partition));
            }
            manager.installEviction(eviction);
        }
        URI root = new DefaultPartitionUriResolver(base(directory)).partitionResourceUri(rootId);
        return new ColdModel(mm, layout, manager.resourceSet(), root, manager, null, rootId);
    }

    // --- the workloads -------------------------------------------------------------------------------

    /**
     * First access: branch 0's first book's title. In Tessera this loads branch 0's partition, and at
     * granularity {@link #BOOK} the book's too.
     *
     * @return the title's length, so the read cannot be optimised away
     */
    static int firstAccess(ColdModel cold, EObject root) {
        EObject book = cold.mm().many(cold.branch(root, 0), cold.mm().books).get(0);
        return String.valueOf(book.eGet(cold.mm().bookTitle)).length();
    }

    /**
     * The cold random-access read: {@code reads} times, pick a random branch and a random book in it, and
     * read the book's title. Writer regions are never picked. In Tessera, touching a branch loads its
     * partition (and at granularity {@link #BOOK} the book's), and the installed eviction manager keeps
     * resident partitions within budget.
     *
     * @return a value derived from every title read, so the reads cannot be optimised away
     */
    static long randomReads(ColdModel cold, EObject root, int reads, long seed) {
        LibraryMetamodel mm = cold.mm();
        Random random = new Random(seed);
        long sink = 0;
        for (int i = 0; i < reads; i++) {
            List<EObject> books = mm.many(cold.branch(root, random.nextInt(cold.layout().branches())), mm.books);
            if (books.isEmpty()) {
                continue;
            }
            Object title = books.get(random.nextInt(books.size())).eGet(mm.bookTitle);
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
