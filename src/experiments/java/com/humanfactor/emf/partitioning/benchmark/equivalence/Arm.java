// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.InternalEObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.xmi.XMLResource;

import com.humanfactor.emf.partitioning.benchmark.LoadCounter;
import com.humanfactor.emf.partitioning.benchmark.UuidXmi;
import com.humanfactor.emf.partitioning.benchmark.XmiOptions;
import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator;
import com.humanfactor.emf.partitioning.benchmark.data.LibraryMetamodel;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.store.InMemoryS3Api;
import com.humanfactor.emf.partitioning.store.S3PartitionStore;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;

/**
 * One arm of the equivalence test (docs/research/experiment-plan.md, workstream 5): the same generated
 * model, with the same IDs, persisted and edited in one mode. Every arm opens its model cold from disk,
 * and is reached only through {@link #root()}, so operations look objects up afresh.
 */
abstract class Arm {

    final String name;
    final LibraryMetamodel mm;
    final Path dir;
    /**
     * The counter on the current resource set, and the totals of the ones before it. Only the current one
     * is kept: a counter's adapters keep a reference to what they were last attached to, so keeping every
     * counter kept every closed model reachable, which ran a deep-tier fork out of heap.
     */
    private LoadCounter counter;
    private long closedLoads;
    private long closedUnloads;

    Arm(String name, LibraryMetamodel mm, Path dir) {
        this.name = name;
        this.mm = mm;
        this.dir = dir;
    }

    /** The model's root, looked up afresh. */
    abstract EObject root();

    /** Save what changed. */
    abstract void save();

    /** Save, then drop everything in memory and open the model cold from disk. */
    abstract void reopen();

    /** Evict everything the arm can; a no-op for the monolith. */
    abstract void evictNow();

    /**
     * Split: make {@code object} the root of a partition of its own. Repartitioning must not change the
     * logical model, so it is a no-op for the monolith, and for an object that already roots a partition.
     */
    void split(EObject object) {
    }

    /** Merge: inline the partition {@code object} roots into its parent's. A no-op where there is none. */
    void merge(EObject object) {
    }

    /**
     * Fail the {@code nth} storage write or delete from now ({@link FaultInjector}). Only Tessera's storage fails:
     * the monolith is the reference, so for it this is a no-op.
     */
    void armFault(int nth) {
    }

    /**
     * Whether {@code a} and {@code b} live in the same partition: for the monolith, always. Read without
     * loading anything; used to tell moves within a partition from moves across partitions.
     */
    boolean samePartition(EObject a, EObject b) {
        return true;
    }

    /**
     * Run {@code work} with eviction suspended, then restore the budget. For the resolving dump, which
     * checks that persisted references resolve: resolving a long cross-partition list under a tight
     * budget can evict the list's own owner, and then its remaining entries cannot resolve from it.
     */
    <T> T unbounded(java.util.function.Supplier<T> work) {
        return work.get();
    }

    /** Keep the partition holding {@code object} resident until {@link #releaseHeld()}; a no-op where there is none. */
    void hold(EObject object) {
    }

    void releaseHeld() {
    }

    /** Resource loads and unloads so far, over every resource set the arm has used. */
    long loads() {
        return closedLoads + (counter == null ? 0 : counter.loads());
    }

    long unloads() {
        return closedUnloads + (counter == null ? 0 : counter.unloads());
    }

    void count(ResourceSet resourceSet) {
        if (counter != null) {
            closedLoads += counter.loads();
            closedUnloads += counter.unloads();
        }
        counter = LoadCounter.attach(resourceSet);
    }

    /** An object's persistent ID: its {@code xmi:id}, or a proxy's URI fragment, without resolving it. */
    /** Apply an application's edit: in a write transaction where the arm has one. */
    void edit(Runnable edit) {
        edit.run();
    }

    /** Whether the arm's last edit can be undone: never, but on an EMF Transaction cell. */
    boolean canUndo() {
        return false;
    }

    boolean canRedo() {
        return false;
    }

    void undo() {
        throw new UnsupportedOperationException(name + " has no undo");
    }

    void redo() {
        throw new UnsupportedOperationException(name + " has no redo");
    }

    /** Read the model: in a read transaction where the arm has one. */
    <T> T read(java.util.function.Supplier<T> read) {
        return read.get();
    }

    static String idOf(EObject object) {
        if (object == null) {
            return null;
        }
        if (object.eIsProxy()) {
            return ((InternalEObject) object).eProxyURI().fragment();
        }
        return object.eResource() instanceof XMLResource xml ? xml.getID(object) : null;
    }

    /** Give a newly contained object its ID, in whichever resource it now belongs to. */
    static void assignId(EObject object, String id) {
        ((XMLResource) object.eResource()).setID(object, id);
    }

    /** Generate the model into {@code resource} and give every object its seed-derived ID. */
    static void generate(ExtendedLibraryGenerator.Config model, LibraryMetamodel mm, XMLResource resource) {
        resource.getContents().add(new ExtendedLibraryGenerator(mm).generate(model).system());
        ExtendedLibraryGenerator.assignIds(resource, model.seed());
    }

    static URI base(Path dir) {
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return URI.createFileURI(dir.toAbsolutePath().toString());
    }

    static void save(Resource resource) {
        try {
            resource.save(XmiOptions.SAVE);
        } catch (IOException e) {
            throw new UncheckedIOException("could not save " + resource.getURI(), e);
        }
    }

    // --- the two arms -----------------------------------------------------------------------------

    /** One XMI file. The reference arm: operations are generated from its state. */
    static final class Monolith extends Arm {

        private final URI uri;
        private XMLResource resource;
        /** Edits as commands on an editing domain, for undo: on an EMF Transaction cell; else {@code null}. */
        private final UndoDriver undo;
        private Object domain;

        Monolith(LibraryMetamodel mm, Path dir, ExtendedLibraryGenerator.Config model) {
            this(mm, dir, model, null);
        }

        Monolith(LibraryMetamodel mm, Path dir, ExtendedLibraryGenerator.Config model, UndoDriver undo) {
            super("monolith", mm, dir);
            this.undo = undo;
            uri = base(dir).appendSegment("monolith.xmi");
            XMLResource generated = (XMLResource) UuidXmi.resourceSet(mm.pkg).createResource(uri);
            generate(model, mm, generated);
            save(generated);
            open();
        }

        private void open() {
            ResourceSet resourceSet = UuidXmi.resourceSet(mm.pkg);
            count(resourceSet);
            resource = (XMLResource) resourceSet.getResource(uri, true);
            domain = undo == null ? null : undo.domainOver(resourceSet);
        }

        @Override
        void edit(Runnable edit) {
            if (undo == null) {
                edit.run();
            } else {
                undo.execute(domain, edit);
            }
        }

        @Override
        boolean canUndo() {
            return undo != null && undo.canUndo(domain);
        }

        @Override
        boolean canRedo() {
            return undo != null && undo.canRedo(domain);
        }

        @Override
        void undo() {
            undo.undo(domain);
        }

        @Override
        void redo() {
            undo.redo(domain);
        }

        /** The object with {@code id}, or {@code null}: the monolith's ID map is the oracle for paths. */
        EObject byId(String id) {
            return resource.getEObject(id);
        }

        XMLResource resource() {
            return resource;
        }

        @Override
        EObject root() {
            return resource.getContents().get(0);
        }

        @Override
        void save() {
            save(resource);
        }

        @Override
        void reopen() {
            save();
            open();
        }

        @Override
        void evictNow() {
        }
    }

    /**
     * Tessera, partitioned per branch, with a resident-partition budget. Opened with
     * {@code attachModel}, the documented way to reopen a model, so edits are observed and re-homing
     * runs. Operations that span partitions pin each one they touch, as the configuration guide asks of
     * code actively working with a partition, and unpin it straight after.
     */
    static final class Tessera extends Arm {

        private final int budget;
        private final EquivalenceRun.Storage storage;
        private final EquivalenceRun.Access access;
        private final EquivalenceRun.Eviction evictionKind;
        /** The application's edits as commands, for undo: on an EMF Transaction cell; else {@code null}. */
        private final UndoDriver undo;
        /** The object store's contents, kept across reopens as a real store would be; {@code null} on files. */
        private final InMemoryS3Api s3;
        /** Fails a write or delete when a {@code FAULT} operation arms it: in front of the files, or of {@link #s3}. */
        private final FaultInjector faults = new FaultInjector();
        private final URI base;
        private final String rootId;
        private DefaultPartitionManager manager;
        private DefaultEvictionManager eviction;
        private final List<Partition> held = new ArrayList<>();

        Tessera(LibraryMetamodel mm, Path dir, ExtendedLibraryGenerator.Config model, int budget) {
            this(mm, dir, model, budget, EquivalenceRun.Storage.FILE);
        }

        Tessera(LibraryMetamodel mm, Path dir, ExtendedLibraryGenerator.Config model, int budget,
                EquivalenceRun.Storage storage) {
            this(mm, dir, model, budget, storage, EquivalenceRun.Access.PLAIN, EquivalenceRun.Eviction.DEFAULT);
        }

        Tessera(LibraryMetamodel mm, Path dir, ExtendedLibraryGenerator.Config model, int budget,
                EquivalenceRun.Storage storage, EquivalenceRun.Access access, EquivalenceRun.Eviction evictionKind) {
            super("tessera", mm, dir);
            this.budget = budget;
            this.storage = storage;
            this.access = access;
            this.evictionKind = evictionKind;
            this.undo = access == EquivalenceRun.Access.EMF_TRANSACTION ? UndoDriver.load() : null;
            this.s3 = storage == EquivalenceRun.Storage.S3 ? new InMemoryS3Api(S3_BUCKET) : null;
            this.base = storage == EquivalenceRun.Storage.S3
                    ? URI.createURI("s3://" + S3_BUCKET + "/" + S3_PREFIX) : base(dir);
            DefaultPartitionManager builder = newManager();
            XMLResource source = (XMLResource) builder.resourceSet().createResource(base(dir).appendSegment("source.xmi"));
            builder.accessStrategy().write(() -> generate(model, mm, source)); // an application's edit
            rootId = builder.partition(source).id();
            open();
        }

        /**
         * The access strategy's factory. EMF Transaction's is looked up by name: it is compiled only with
         * {@code -Pemf-transaction}, and the default build compiles this class without it.
         */
        private static java.util.function.Function<org.eclipse.emf.ecore.resource.ResourceSet,
                com.humanfactor.emf.partitioning.access.ModelAccessStrategy> accessStrategy(EquivalenceRun.Access access) {
            if (access == EquivalenceRun.Access.PLAIN) {
                return resourceSet -> new com.humanfactor.emf.partitioning.access.PlainModelAccessStrategy();
            }
            try {
                java.lang.reflect.Method over = Class.forName(EquivalenceRun.Access.TRANSACTION_STRATEGY)
                        .getMethod("over", org.eclipse.emf.ecore.resource.ResourceSet.class);
                return resourceSet -> {
                    try {
                        return (com.humanfactor.emf.partitioning.access.ModelAccessStrategy) over.invoke(null, resourceSet);
                    } catch (ReflectiveOperationException e) {
                        throw new IllegalStateException(e);
                    }
                };
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("EMF Transaction access needs -Pemf-transaction", e);
            }
        }

        /** How many groups the fair and weighted eviction managers divide partitions into. */
        static final int GROUPS = 3;

        /** Group a partition by a hash of its ID: stable across runs and JVMs. */
        static Object groupOf(Partition partition) {
            return Math.floorMod(partition.id().hashCode(), GROUPS);
        }

        private static DefaultEvictionManager newEviction(EquivalenceRun.Eviction kind) {
            return switch (kind) {
                case DEFAULT -> new DefaultEvictionManager();
                case FAIR -> {
                    com.humanfactor.emf.partitioning.eviction.FairEvictionManager fair =
                            new com.humanfactor.emf.partitioning.eviction.FairEvictionManager(Tessera::groupOf);
                    fair.setMinResidentPerGroup(1);
                    yield fair;
                }
                case WEIGHTED -> new com.humanfactor.emf.partitioning.eviction.WeightedEvictionManager(
                        Tessera::groupOf, group -> 1 + (Integer) group);
            };
        }

        @Override
        void edit(Runnable edit) {
            if (undo == null) {
                manager.accessStrategy().write(edit);
            } else {
                undo.execute(undo.domainOf(manager.accessStrategy()), edit); // a command, as an application's
            }
        }

        @Override
        boolean canUndo() {
            return undo != null && undo.canUndo(undo.domainOf(manager.accessStrategy()));
        }

        @Override
        boolean canRedo() {
            return undo != null && undo.canRedo(undo.domainOf(manager.accessStrategy()));
        }

        @Override
        void undo() {
            undo.undo(undo.domainOf(manager.accessStrategy()));
        }

        @Override
        void redo() {
            undo.redo(undo.domainOf(manager.accessStrategy()));
        }

        @Override
        <T> T read(java.util.function.Supplier<T> read) {
            return manager.accessStrategy().read(read);
        }

        EquivalenceRun.Access access() {
            return access;
        }

        private static final String S3_BUCKET = "tessera";
        private static final String S3_PREFIX = "models/equivalence";

        private DefaultPartitionManager newManager() {
            DefaultPartitionManager m = new DefaultPartitionManager(base, accessStrategy(access));
            if (s3 != null) {
                m.installStore(new S3PartitionStore(faults.s3(s3)));
            } else {
                m.resourceSet().getURIConverter().getURIHandlers().add(0, faults.fileHandler());
            }
            mm.registerIn(m.resourceSet());
            UuidXmi.useLoadOptions(m.resourceSet());
            m.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
            return m;
        }

        private void open() {
            manager = newManager();
            eviction = newEviction(evictionKind);
            eviction.setResidentBudget(budget);
            manager.installEviction(eviction);
            if (undo != null) {
                undo.setUndoHistoryPartitionLimit(manager.accessStrategy(), budget); // B = 4 exercises its trimming
            }
            count(manager.resourceSet());
            held.clear();
            manager.attachModel(rootId);
        }

        @Override
        EObject root() {
            URI uri = new DefaultPartitionUriResolver(base).partitionResourceUri(rootId);
            return manager.resourceSet().getResource(uri, true).getContents().get(0);
        }

        @Override
        void hold(EObject object) {
            if (object == null || object.eIsProxy()) {
                return;
            }
            Partition partition = manager.partitionOf(object);
            if (partition != null) {
                eviction.pin(partition);
                held.add(partition);
            }
        }

        @Override
        void releaseHeld() {
            held.forEach(eviction::unpin);
            held.clear();
            eviction.onMemoryPressure(); // back within budget once nothing is pinned
        }

        @Override
        <T> T unbounded(java.util.function.Supplier<T> work) {
            eviction.setResidentBudget(Long.MAX_VALUE);
            try {
                return work.get();
            } finally {
                eviction.setResidentBudget(budget);
                eviction.onMemoryPressure();
            }
        }

        @Override
        void save() {
            manager.save();
        }

        @Override
        void reopen() {
            save();
            open();
        }

        @Override
        void evictNow() {
            eviction.setResidentBudget(1);
            eviction.onMemoryPressure();
            eviction.setResidentBudget(budget);
        }

        @Override
        void split(EObject object) {
            manager.promoteToPartition(object); // returns the existing partition if it already roots one
        }

        @Override
        void merge(EObject object) {
            Partition partition = manager.partitionOf(object);
            if (partition != null && partition.root() == object && object.eContainer() != null) {
                manager.inlinePartition(partition);
            }
        }

        @Override
        boolean samePartition(EObject a, EObject b) {
            return !a.eIsProxy() && !b.eIsProxy() && a.eResource() == b.eResource();
        }

        @Override
        void armFault(int nth) {
            faults.arm(nth);
        }

        /** Disarm a fault that has not fired. */
        void disarmFault() {
            faults.disarm();
        }

        DefaultPartitionManager manager() {
            return manager;
        }

        DefaultEvictionManager eviction() {
            return eviction;
        }

        EquivalenceRun.Storage storage() {
            return storage;
        }

        URI base() {
            return base;
        }

        String rootId() {
            return rootId;
        }

        /** The partitions the storage holds, by ID: partition files, or partition objects in the store. */
        java.util.Set<String> storedPartitionIds() {
            DefaultPartitionUriResolver resolver = new DefaultPartitionUriResolver(base);
            java.util.Set<String> ids = new java.util.TreeSet<>();
            if (s3 != null) {
                for (String key : s3.list(S3_PREFIX + "/")) {
                    String id = resolver.fragmentRootIdIfPartition(URI.createURI("s3://" + S3_BUCKET + "/" + key));
                    if (id != null) {
                        ids.add(id);
                    }
                }
                return ids;
            }
            Path partitions = Path.of(resolver.partitionResourceUri(rootId).trimSegments(1).toFileString());
            try (var files = Files.list(partitions)) {
                files.forEach(file -> {
                    String id = resolver.fragmentRootIdIfPartition(URI.createFileURI(file.toString()));
                    if (id != null) {
                        ids.add(id);
                    }
                });
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return ids;
        }

        /** Resident partitions: loaded, of this model. */
        long resident() {
            return manager.partitions().stream().filter(Partition::isLoaded).count();
        }

        /**
         * The IDs of the libraries in the model root's partition: the root, and any branch merged into it.
         * Read from the root's branch list without resolving, so it loads nothing.
         */
        java.util.Set<String> librariesInRootPartition() {
            EObject root = root();
            java.util.Set<String> ids = new java.util.HashSet<>();
            ids.add(idOf(root));
            for (Object branch : ((org.eclipse.emf.ecore.util.InternalEList<?>) root.eGet(mm.branches, false)).basicList()) {
                EObject library = (EObject) branch;
                if (!library.eIsProxy() && library.eResource() == root.eResource()) {
                    ids.add(idOf(library));
                }
            }
            return ids;
        }
    }
}
