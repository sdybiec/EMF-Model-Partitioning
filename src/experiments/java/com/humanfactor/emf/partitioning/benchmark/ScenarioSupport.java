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
import com.humanfactor.emf.partitioning.benchmark.runner.Profile;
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

    /** Each of {@code configs} in each of the run's {@link WorkloadAccess#modes}, side by side. */
    static List<Configuration> inAccessModes(List<Configuration> configs, Profile profile) {
        return inAccessModes(configs, profile, config -> true);
    }

    /**
     * Each of {@code configs} that {@code measuresAccess} accepts in each of the run's {@link WorkloadAccess#modes}, side by
     * side; the others with plain access only.
     */
    static List<Configuration> inAccessModes(List<Configuration> configs, Profile profile,
                                             java.util.function.Predicate<Configuration> measuresAccess) {
        List<String> modes = WorkloadAccess.modes(profile);
        List<Configuration> all = new java.util.ArrayList<>();
        for (Configuration config : configs) {
            for (String mode : measuresAccess.test(config) ? modes : List.of(Configuration.PLAIN)) {
                all.add(config.withAccessMode(mode));
            }
        }
        return all;
    }

    /** Branches per writer region under {@link HubPolicy#SHARDED}. */
    static final int REGION_SIZE = 16;

    /** The plan's model sizes (docs/research/experiment-plan.md, workstream 3). */
    static final List<Long> FULL_SIZES = List.of(10_000L, 30_000L, 100_000L, 300_000L, 1_000_000L);

    /** The exploratory size, run in the cold experiments only, under {@code SHARDED}, with fewer forks. */
    static final long EXPLORATORY_SIZE = 3_000_000L;

    /** Forks for the exploratory cells. */
    static final int EXPLORATORY_FORKS = 5;

    /** The plan's fork floor for cold single-shot timings. */
    static final int COLD_FORKS = 20;

    /** The plan's fork floor for warm timings (5 warmup and 20 measured iterations each). */
    static final int WARM_FORKS = 10;

    /**
     * {@code config} with its own fork count under the full profile, which the runner uses unless
     * {@code --forks} overrides it. Other profiles keep their default (smoke 1, pilot 30).
     */
    static Configuration forks(Configuration config, Profile profile, int forks) {
        return profile == Profile.FULL ? config.withParam(ExperimentRunner.FORKS_PARAM, Integer.toString(forks)) : config;
    }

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
                evictionBudgetUnit, model.hubPolicy().name().toLowerCase(Locale.ROOT), perPartition, Configuration.DYNAMIC,
                null, null, 0, 1, all).withLocality(Configuration.LOCALITY_MEDIUM);
    }

    /**
     * The generator's cross-partition probability for a locality: the chance that a book's author, or a
     * loan's item, is taken from another partition. {@code high} keeps 95% of them inside their
     * partition, {@code medium} (the generator's default) 80%, {@code low} 50%.
     */
    static double crossPartitionProbability(String locality) {
        return switch (locality == null ? Configuration.LOCALITY_MEDIUM : locality) {
            case Configuration.LOCALITY_HIGH -> 0.05;
            case Configuration.LOCALITY_MEDIUM -> 0.2;
            case Configuration.LOCALITY_LOW -> 0.5;
            default -> throw new IllegalArgumentException("unknown locality " + locality);
        };
    }

    /** The generator configuration {@code config} describes. */
    static ExtendedLibraryGenerator.Config generatorConfig(Configuration config) {
        long seed = Long.parseLong(config.param(ExperimentRunner.DATA_SEED_PARAM));
        return ExtendedLibraryGenerator.Config.defaults(seed, config.intParam("branches"))
                .withHubPolicy(HubPolicy.valueOf(config.hubPolicy().toUpperCase(Locale.ROOT)),
                        config.intParam("region_size"))
                .withObjectsPerBranch(config.intParam("branch_objects"))
                .withCrossPartitionProbability(crossPartitionProbability(config.locality()));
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

    /** A Tessera manager at {@code base} with the strategy for {@code granularity}, with plain access. */
    static DefaultPartitionManager manager(URI base, LibraryMetamodel mm, String granularity) {
        return manager(base, mm, granularity, null);
    }

    /**
     * A Tessera manager at {@code base} with the strategy for {@code granularity}, with {@code config}'s access
     * strategy ({@link WorkloadAccess#tesseraStrategy}; plain if {@code config} is {@code null}).
     */
    static DefaultPartitionManager manager(URI base, LibraryMetamodel mm, String granularity, Configuration config) {
        DefaultPartitionManager manager = config == null ? new DefaultPartitionManager(base)
                : new DefaultPartitionManager(base, WorkloadAccess.tesseraStrategy(config));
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
    static Build build(Configuration config, Path directory) {
        LibraryMetamodel mm = metamodel(config);
        // The share of references inside their partition, by the configuration's partitions (the monolith's
        // by branch partitions, so all modes of one model report the same share).
        String partitioning = config.granularity().equals(NONE) ? BRANCH : config.granularity();
        if (config.mode().equals(Configuration.MONOLITH)) {
            XMLResource resource = (XMLResource) UuidXmi.resourceSet(mm.pkg).createResource(monolithUri(directory));
            populate(config, mm, resource);
            return new Build(() -> {
                saveMonolith(resource);
                return null;
            }, intraPartitionShare(resource.getContents().get(0), fragmentingFeatures(mm, partitioning)));
        }
        if (config.mode().equals(Configuration.HAND_SPLIT)) {
            HandSplitModel model = handSplit(mm, directory, config.granularity());
            XMLResource source = (XMLResource) model.resourceSet()
                    .createResource(base(directory).appendSegment("source.xmi"));
            populate(config, mm, source);
            double share = intraPartitionShare(source.getContents().get(0), fragmentingFeatures(mm, partitioning));
            return new Build(() -> model.split(source), share); // moves every fragment to its own resource and saves them all
        }
        DefaultPartitionManager manager = manager(base(directory), mm, config.granularity());
        XMLResource source = (XMLResource) manager.resourceSet()
                .createResource(base(directory).appendSegment("source.xmi"));
        populate(config, mm, source);
        double share = intraPartitionShare(source.getContents().get(0), fragmentingFeatures(mm, partitioning));
        return new Build(() -> manager.partition(source).id(), share); // splits and writes every partition
    }

    /**
     * A generated model ready to be written: {@link #write} saves it (the monolith's one save, Tessera's
     * {@code partition()}, the hand-split's {@code split()}) and returns the root partition's ID, or
     * {@code null} for the monolith. {@link #intraShare} is the share of its cross-references whose
     * target sits in the referrer's own partition.
     */
    record Build(Supplier<String> write, double intraShare) {
    }

    /**
     * The share of {@code root}'s cross-references (every non-containment, non-container, non-derived
     * reference value) whose target is in the referrer's own partition, with partitions cut at
     * {@code fragmenting}: the generator's locality as realised in this model.
     */
    static double intraPartitionShare(EObject root, List<EReference> fragmenting) {
        Map<EObject, EObject> partitionOf = new java.util.IdentityHashMap<>();
        partitionOf.put(root, root);
        List<EObject> objects = new java.util.ArrayList<>();
        objects.add(root);
        for (var it = root.eAllContents(); it.hasNext(); ) {
            EObject object = it.next();
            partitionOf.put(object, fragmenting.contains(object.eContainmentFeature())
                    ? object : partitionOf.get(object.eContainer()));
            objects.add(object);
        }
        long inside = 0;
        long total = 0;
        for (EObject object : objects) {
            for (EReference reference : object.eClass().getEAllReferences()) {
                if (reference.isContainment() || reference.isContainer() || reference.isDerived()) {
                    continue;
                }
                Object value = object.eGet(reference);
                for (Object target : reference.isMany() ? (List<?>) value : java.util.Collections.singletonList(value)) {
                    if (target instanceof EObject eTarget) {
                        total++;
                        if (partitionOf.get(eTarget) == partitionOf.get(object)) {
                            inside++;
                        }
                    }
                }
            }
        }
        return total == 0 ? 1.0 : (double) inside / total;
    }

    /**
     * A model built and written in this JVM, still live: its root, and how this mode saves what changed.
     * For Tessera and the hand-split this is the session that split the model, so every partition is
     * loaded and (in Tessera) registered: the plan's <em>build-session</em>, where a cold-opened model is
     * the <em>cold-open</em> session.
     */
    record Session(LibraryMetamodel mm, EObject root, BranchLayout layout, ResourceSet resourceSet, Runnable save) {

        /** Branch {@code b} of the root. */
        EObject branch(int b) {
            return mm.many(root, mm.branches).get(layout.index(b));
        }
    }

    /** Generate {@code config}'s model, write it under {@code directory}, and keep the session that wrote it. */
    static Session buildSession(Configuration config, Path directory) {
        LibraryMetamodel mm = metamodel(config);
        BranchLayout layout = BranchLayout.of(config);
        if (config.mode().equals(Configuration.MONOLITH)) {
            XMLResource resource = (XMLResource) UuidXmi.resourceSet(mm.pkg).createResource(monolithUri(directory));
            populate(config, mm, resource);
            saveMonolith(resource);
            return new Session(mm, resource.getContents().get(0), layout, resource.getResourceSet(),
                    () -> saveMonolith(resource));
        }
        if (config.mode().equals(Configuration.HAND_SPLIT)) {
            HandSplitModel model = handSplit(mm, directory, config.granularity());
            XMLResource source = (XMLResource) model.resourceSet()
                    .createResource(base(directory).appendSegment("source.xmi"));
            populate(config, mm, source);
            String rootId = model.split(source);
            return new Session(mm, model.resourceSet().getResource(model.resourceUri(rootId), false).getContents().get(0),
                    layout, model.resourceSet(), model::save);
        }
        DefaultPartitionManager manager = manager(base(directory), mm, config.granularity());
        XMLResource source = (XMLResource) manager.resourceSet()
                .createResource(base(directory).appendSegment("source.xmi"));
        populate(config, mm, source);
        Partition root = manager.partition(source);
        return new Session(mm, root.root(), layout, manager.resourceSet(), manager::save);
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
        Build build = build(config, directory);
        String root = build.write().get();
        Properties prepared = new Properties();
        if (root != null) {
            prepared.setProperty("root", root);
        }
        prepared.setProperty("intra_share", Double.toString(build.intraShare()));
        try (OutputStream out = Files.newOutputStream(directory.resolve(PREPARED))) {
            prepared.store(out, null);
        }
    }

    /** The prepared model's facts written by {@link #persist}. */
    static Properties prepared(Path directory) throws IOException {
        Properties prepared = new Properties();
        try (InputStream in = Files.newInputStream(directory.resolve(PREPARED))) {
            prepared.load(in);
        }
        return prepared;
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
     * the hand-split model (both {@code null} for the monolith), the root partition's ID, and how the
     * workload reaches the model ({@link WorkloadAccess}).
     */
    record ColdModel(LibraryMetamodel mm, BranchLayout layout, ResourceSet resourceSet, URI first,
                     DefaultPartitionManager manager, HandSplitModel handSplit, String rootId, double intraShare,
                     WorkloadAccess access) {

        /** Run {@code read} as the configuration's access mode reads: directly, or in a read transaction. */
        <T> T read(Supplier<T> read) {
            return access.read(read);
        }

        /** Run {@code edit} as the configuration's access mode edits: directly, or as a command. */
        void edit(Runnable edit) {
            access.edit(edit);
        }

        /**
         * Load the first resource (monolith: everything; Tessera and hand-split: the root partition) and
         * return the root. Tessera opens with {@code attachModel}, the documented way to reopen a
         * persisted model (configuration guide, "re-open a model already partitioned"): it loads the root
         * and starts observing edits, so a save runs Tessera's maintenance as it would in an application.
         * Under EMF Transaction it runs its own transactions; the monolith and the hand-split load in a read
         * transaction, which EMF Transaction allows.
         */
        EObject open() {
            if (handSplit != null) {
                return read(() -> handSplit.open(first)); // the hand-split pins its root resource
            }
            if (manager != null) {
                return manager.attachModel(rootId).root();
            }
            return read(() -> resourceSet.getResource(first, true).getContents().get(0));
        }

        /** Whether the model is split into partitions (Tessera or hand-split). */
        boolean split() {
            return manager != null || handSplit != null;
        }

        /**
         * Save what changed, the way each mode does: the monolith's one file, or the modified partitions. Under
         * EMF Transaction, Tessera's save runs its own transactions; the monolith and the hand-split save in a
         * read transaction, as EMF Transaction asks of a save.
         */
        void save() {
            if (manager != null) {
                manager.save();
            } else if (handSplit != null) {
                read(() -> {
                    handSplit.save();
                    return null;
                });
            } else {
                read(() -> {
                    saveMonolith(resourceSet.getResource(first, false));
                    return null;
                });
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

        /**
         * Record the model's realised locality: {@code intra_partition_reference_share}, the share of its
         * cross-references that stay inside their partition (computed when the model was prepared).
         */
        void recordModel(Recorder recorder) {
            recorder.record("intra_partition_reference_share", intraShare, "ratio");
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
     *
     * <p>Under {@link Configuration#EMF_TRANSACTION}, every mode gets an editing domain before anything loads:
     * the monolith and the hand-split EMF Transaction's own over their resource sets, Tessera its
     * {@code EmfTransactionModelAccessStrategy}'s, with the eviction manager installed before any edit, as the
     * configuration guide asks (§4).
     */
    static ColdModel coldModel(Configuration config, Path directory) throws IOException {
        LibraryMetamodel mm = metamodel(config);
        BranchLayout layout = BranchLayout.of(config);
        Properties prepared = prepared(directory);
        double intraShare = Double.parseDouble(prepared.getProperty("intra_share", "NaN"));
        if (config.mode().equals(Configuration.MONOLITH)) {
            ResourceSet resourceSet = UuidXmi.resourceSet(mm.pkg);
            return new ColdModel(mm, layout, resourceSet, monolithUri(directory), null, null, null, intraShare,
                    WorkloadAccess.over(config, resourceSet));
        }
        String rootId = prepared.getProperty("root");
        if (config.mode().equals(Configuration.HAND_SPLIT)) {
            HandSplitModel model = handSplit(mm, directory, config.granularity());
            if (config.evictionBudget() != null) {
                model.setBudget(config.evictionBudget().longValue(), config.evictionBudgetUnit().equals(Configuration.BYTES)
                        ? HandSplitModel.BudgetUnit.BYTES : HandSplitModel.BudgetUnit.RESOURCES);
            }
            return new ColdModel(mm, layout, model.resourceSet(), model.resourceUri(rootId), null, model, rootId,
                    intraShare, WorkloadAccess.over(config, model.resourceSet()));
        }
        DefaultPartitionManager manager = manager(base(directory), mm, config.granularity(), config);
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
        return new ColdModel(mm, layout, manager.resourceSet(), root, manager, null, rootId, intraShare,
                WorkloadAccess.of(config, manager.accessStrategy()));
    }

    // --- the workloads -------------------------------------------------------------------------------

    /**
     * First access: branch 0's first book's title. In Tessera this loads branch 0's partition, and at
     * granularity {@link #BOOK} the book's too.
     *
     * @return the title's length, so the read cannot be optimised away
     */
    static int firstAccess(ColdModel cold, EObject root) {
        return cold.read(() -> {
            EObject book = cold.mm().many(cold.branch(root, 0), cold.mm().books).get(0);
            return String.valueOf(book.eGet(cold.mm().bookTitle)).length();
        });
    }

    /**
     * The read workload of the cold random-read and eviction-budget experiments: {@code reads} times,
     * pick a branch from a <em>hot set</em> of {@code workingSet} branches (seeded; every branch if the
     * model has fewer), by {@code distribution}, then one of its books or loans uniformly, read one
     * attribute, and follow each of its cross-references one hop: a book's author (a writer's name), a
     * loan's item (a book's title) and borrower (a last name). Writer regions are never picked.
     *
     * <p>The hot set keeps the working set the same at every model size. Under {@link Configuration#ZIPF}
     * the hot branches are ranked in their seeded order and drawn with probability proportional to
     * 1/rank ({@value #ZIPF_EXPONENT}). Following references is what makes the model's locality matter:
     * the target may sit in another partition, which Tessera and the hand-split must then load. Each read is
     * one {@link ColdModel#read}: under EMF Transaction, a read transaction of its own, as an application
     * reading in response to a request runs one, and its latency includes it.
     *
     * @param latencies receives each read's latency in ns, in order; {@code reads} long
     * @return a value derived from every value read, so the reads cannot be optimised away
     */
    static long hotReads(ColdModel cold, EObject root, int reads, int workingSet, String distribution, long seed,
                         long[] latencies) {
        Random random = new Random(seed);
        int[] hot = hotSet(cold.layout().branches(), workingSet, new Random(seed ^ 0x5DEECE66DL));
        double[] cumulative = distribution.equals(Configuration.ZIPF) ? zipfCumulative(hot.length) : null;
        long sink = 0;
        for (int i = 0; i < reads; i++) {
            long start = System.nanoTime();
            int rank = cumulative == null ? random.nextInt(hot.length) : draw(cumulative, random.nextDouble());
            sink += cold.read(() -> hotRead(cold, root, hot[rank], random));
            latencies[i] = System.nanoTime() - start;
        }
        return sink;
    }

    /** One read of {@link #hotReads}: a book or loan of branch {@code b}, and the references it follows. */
    private static long hotRead(ColdModel cold, EObject root, int b, Random random) {
        LibraryMetamodel mm = cold.mm();
        EObject branch = cold.branch(root, b);
        List<EObject> books = mm.many(branch, mm.books);
        List<EObject> loans = mm.many(branch, mm.loans);
        int pick = random.nextInt(books.size() + loans.size());
        long sink = 0;
        if (pick < books.size()) {
            EObject book = books.get(pick);
            sink += hash(book.eGet(mm.bookTitle));
            EObject author = (EObject) book.eGet(mm.bookAuthor);
            sink += author == null ? 0 : hash(author.eGet(mm.writerName));
        } else {
            EObject loan = loans.get(pick - books.size());
            sink += hash(loan.eGet(mm.loanDueDate));
            EObject item = (EObject) loan.eGet(mm.loanItem);
            sink += item == null ? 0 : hash(item.eGet(mm.bookTitle));
            EObject borrower = (EObject) loan.eGet(mm.loanBorrower);
            sink += borrower == null ? 0 : hash(borrower.eGet(mm.personLastName));
        }
        return sink;
    }

    /** The Zipf exponent of the {@link Configuration#ZIPF} access distribution. */
    static final double ZIPF_EXPONENT = 1.0;

    /** {@code size} distinct branch indices of {@code branches}, in a seeded order (all of them if fewer). */
    static int[] hotSet(int branches, int size, Random random) {
        int[] all = new int[branches];
        for (int b = 0; b < branches; b++) {
            all[b] = b;
        }
        for (int b = branches - 1; b > 0; b--) { // Fisher-Yates
            int j = random.nextInt(b + 1);
            int swap = all[b];
            all[b] = all[j];
            all[j] = swap;
        }
        return java.util.Arrays.copyOf(all, Math.min(size, branches));
    }

    private static double[] zipfCumulative(int n) {
        double[] cumulative = new double[n];
        double total = 0;
        for (int k = 1; k <= n; k++) {
            total += 1.0 / Math.pow(k, ZIPF_EXPONENT);
            cumulative[k - 1] = total;
        }
        for (int k = 0; k < n; k++) {
            cumulative[k] /= total;
        }
        return cumulative;
    }

    private static int draw(double[] cumulative, double u) {
        int index = java.util.Arrays.binarySearch(cumulative, u);
        return Math.min(index >= 0 ? index : -index - 1, cumulative.length - 1);
    }

    private static long hash(Object value) {
        return value == null ? 0 : value.hashCode();
    }

    /**
     * Record per-read latency percentiles ({@code read_latency_p50}, {@code _p95}, {@code _p99},
     * {@code _max}) from {@link #hotReads}'s latencies.
     */
    static void recordReadLatencies(Recorder recorder, long[] latencies) {
        long[] sorted = latencies.clone();
        java.util.Arrays.sort(sorted);
        recorder.record("read_latency_p50", percentile(sorted, 0.50), "ns");
        recorder.record("read_latency_p95", percentile(sorted, 0.95), "ns");
        recorder.record("read_latency_p99", percentile(sorted, 0.99), "ns");
        recorder.record("read_latency_max", sorted[sorted.length - 1], "ns");
    }

    /** Nearest-rank percentile of sorted values. */
    static long percentile(long[] sorted, double p) {
        int rank = (int) Math.ceil(p * sorted.length);
        return sorted[Math.max(0, Math.min(sorted.length - 1, rank - 1))];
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
     * The memory readings around one timed operation: settled heap and RSS before, GC counters and the
     * peak heap occupancy over the operation, and on {@link #close} settled heap and RSS after, recorded
     * under the same metric names in every scenario.
     */
    static final class MemoryWindow {

        private final MemoryProbe.ProcessMemory rssBefore;
        private final MemoryProbe.HeapReading before;
        private final MemoryProbe.GcSnapshot gcStart;
        private final MemoryProbe.PeakHeap peak;
        private MemoryProbe.GcSnapshot gcDuring;
        private long peakBytes;

        private MemoryWindow() {
            rssBefore = MemoryProbe.processMemory();
            before = MemoryProbe.settledHeap();
            gcStart = MemoryProbe.gcSnapshot(); // after the settle, so its collections are not counted
            peak = MemoryProbe.PeakHeap.open(); // likewise
        }

        /** Take the "before" readings; start timing straight after. */
        static MemoryWindow open() {
            return new MemoryWindow();
        }

        /** Call straight after the timed operation, before anything else allocates. */
        void operationDone() {
            gcDuring = MemoryProbe.gcSnapshot().minus(gcStart);
            peakBytes = peak.close();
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
            recorder.record("heap_peak", peakBytes, "bytes");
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
