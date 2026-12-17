// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.emf.common.command.BasicCommandStack;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.InternalEObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.xmi.XMLResource;
import org.eclipse.emf.edit.command.SetCommand;
import org.eclipse.emf.edit.domain.AdapterFactoryEditingDomain;
import org.eclipse.emf.edit.provider.ComposedAdapterFactory;
import org.eclipse.emf.edit.provider.ReflectiveItemProviderAdapterFactory;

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

    /** The book an editor keeps selected ({@link Op.Type#SELECT}), or {@code null}. */
    private EObject selection;
    /** The editing domain the editor's commands run in, over the resource set it was made for. */
    private AdapterFactoryEditingDomain editing;

    /** Keep {@code object}, as an editor keeps its selection; {@code null} clears it. */
    void select(EObject object) {
        selection = object;
    }

    /** The kept selection, as it was kept: on Tessera, possibly a dead copy. */
    EObject selection() {
        return selection;
    }

    /** The live object {@code object} stands for: on the monolith, itself; on Tessera, {@code manager.current}. */
    EObject current(EObject object) {
        return object;
    }

    /**
     * Set the kept book's title through EMF.Edit's command stack, as an editor adapted to Tessera does (ADR 0019): the
     * live object first, then a {@code SetCommand}. Nothing if there is no selection, or it was deleted. The command
     * stack reports a failure rather than logging it, as the adoption guide asks, so Tessera's throwing is seen.
     */
    void setSelectedTitle(String title) {
        EObject live = current(selection);
        if (live == null) {
            return;
        }
        ResourceSet resourceSet = live.eResource() == null ? null : live.eResource().getResourceSet();
        if (editing == null || editing.getResourceSet() != resourceSet) {
            BasicCommandStack stack = new BasicCommandStack() {
                @Override
                protected void handleError(Exception exception) {
                    throw exception instanceof RuntimeException runtime ? runtime : new IllegalStateException(exception);
                }
            };
            editing = new AdapterFactoryEditingDomain(
                    new ComposedAdapterFactory(new ReflectiveItemProviderAdapterFactory()), stack, resourceSet);
        }
        editing.getCommandStack().execute(SetCommand.create(editing, live, mm.bookTitle, title));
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

    /**
     * Where each of {@code ids} is in this arm's own model: its containment path of IDs from the root, below it.
     * {@code null} if one is not in the model. Walks the whole model, resolving as it goes.
     */
    java.util.Map<String, java.util.List<String>> pathsOf(java.util.Collection<String> ids) {
        return read(() -> {
            java.util.Set<String> wanted = new java.util.HashSet<>(ids);
            java.util.Map<String, java.util.List<String>> paths = new java.util.LinkedHashMap<>();
            for (var it = root().eAllContents(); it.hasNext() && paths.size() < wanted.size(); ) {
                EObject object = it.next();
                String id = idOf(object);
                if (wanted.contains(id)) {
                    java.util.List<String> path = new java.util.ArrayList<>();
                    for (EObject at = object; at != null && at.eContainer() != null; at = at.eContainer()) {
                        path.add(0, idOf(at));
                    }
                    paths.put(id, path);
                }
            }
            if (paths.size() < wanted.size()) {
                return null;
            }
            java.util.Map<String, java.util.List<String>> ordered = new java.util.LinkedHashMap<>();
            ids.forEach(id -> ordered.put(id, paths.get(id)));
            return ordered;
        });
    }

    /** Merge: inline the partition {@code object} roots into its parent's. A no-op where there is none. */
    void merge(EObject object) {
    }

    /**
     * Refresh: reload from storage the partition that holds {@code object}. The run calls it only when that drops
     * no edit, so it is a no-op for the monolith, and for a partition never saved, which has nothing to reload.
     */
    void refresh(EObject object) {
    }

    /**
     * Fail the {@code nth} storage write or delete from now ({@link FaultInjector}). Only Tessera's storage fails:
     * the monolith is the reference, so for it this is a no-op.
     */
    void armFault(int nth) {
    }

    /** Fail the {@code nth} storage read from now ({@link FaultInjector#armRead}): for the monolith, a no-op. */
    void armReadFault(int nth) {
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
        /** How every manager of this arm keeps its bookkeeping. */
        private final EquivalenceRun.Bookkeeping bookkeeping;
        /** The format every manager of this arm writes a new store's sidecars in. */
        private final EquivalenceRun.Sidecars sidecars;
        private DefaultPartitionManager manager;
        private DefaultEvictionManager eviction;
        private final List<Partition> held = new ArrayList<>();

        Tessera(LibraryMetamodel mm, Path dir, ExtendedLibraryGenerator.Config model, int budget) {
            this(mm, dir, model, budget, EquivalenceRun.Storage.FILE);
        }

        Tessera(LibraryMetamodel mm, Path dir, ExtendedLibraryGenerator.Config model, int budget,
                EquivalenceRun.Storage storage) {
            this(mm, dir, model, budget, storage, EquivalenceRun.Access.PLAIN, EquivalenceRun.Eviction.DEFAULT,
                    EquivalenceRun.Bookkeeping.MAP_BOOKKEEPING);
        }

        Tessera(LibraryMetamodel mm, Path dir, ExtendedLibraryGenerator.Config model, int budget,
                EquivalenceRun.Storage storage, EquivalenceRun.Access access, EquivalenceRun.Eviction evictionKind,
                EquivalenceRun.Bookkeeping bookkeeping) {
            this(mm, dir, model, budget, storage, access, evictionKind, bookkeeping,
                    EquivalenceRun.Sidecars.PROPERTIES_SIDECARS);
        }

        Tessera(LibraryMetamodel mm, Path dir, ExtendedLibraryGenerator.Config model, int budget,
                EquivalenceRun.Storage storage, EquivalenceRun.Access access, EquivalenceRun.Eviction evictionKind,
                EquivalenceRun.Bookkeeping bookkeeping, EquivalenceRun.Sidecars sidecars) {
            super("tessera", mm, dir);
            this.bookkeeping = bookkeeping;
            this.sidecars = sidecars;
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

        /** Run {@code hook} after each of this arm's storage writes and deletes ({@link FaultInjector#afterEachWrite}). */
        void afterEachWrite(Runnable hook) {
            faults.afterEachWrite(hook);
        }

        private DefaultPartitionManager newManager() {
            return newManager(true);
        }

        /** A manager over this arm's storage; {@code faulted}: with the injector in front of it. */
        private DefaultPartitionManager newManager(boolean faulted) {
            return newManager(faulted, access);
        }

        private DefaultPartitionManager newManager(boolean faulted, EquivalenceRun.Access access) {
            return managerOver(base, s3, faulted, access);
        }

        /** A manager over the storage at {@code over}, with {@code store} the object store there or {@code null}. */
        private DefaultPartitionManager managerOver(URI over, InMemoryS3Api store, boolean faulted,
                                                    EquivalenceRun.Access access) {
            DefaultPartitionManager m =
                    bookkeeping.construct(() -> sidecars.construct(
                            () -> new DefaultPartitionManager(over, accessStrategy(access))));
            if (store != null) {
                m.installStore(new S3PartitionStore(faulted ? faults.s3(store) : store));
            } else if (faulted) {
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
        void refresh(EObject object) {
            Partition partition = manager.partitionOf(object);
            if (partition != null && partition.isStored()) {
                manager.refresh(partition);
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

        @Override
        void armReadFault(int nth) {
            faults.armRead(nth);
        }

        /**
         * What another session's commit changed in the store ({@code OTHER}): the partitions whose stored copy it
         * changed or deleted, by ID, with their bytes now ({@code null} if deleted), and any other object it
         * changed, by key, with its bytes before and after ({@code null} where there was none). An object written
         * again with the same bytes is not a change.
         */
        record OtherCommit(java.util.Map<String, byte[]> partitions, java.util.Map<String, byte[][]> others) {
        }

        /**
         * Another session on the same object store, as another host would open one: a manager of its own attaches
         * the model, makes {@code edit} through the arm it is given, saves and is closed. Injected failures never
         * reach it. {@code null}, with nothing saved, if {@code edit} returns false: it had nothing to edit.
         */
        OtherCommit otherSession(java.util.function.Predicate<Arm> edit) {
            if (s3 == null) {
                throw new IllegalStateException("another session needs the object store");
            }
            DefaultPartitionManager other = newManager(false);
            other.attachModel(rootId);
            // After the open: an open finishes a save this session committed but could not finish writing in place
            // (its journal, ADR 0018). Those writes are this session's, not the other session's edit.
            java.util.Map<String, byte[]> before = contents();
            if (!edit.test(new OtherHost(mm, dir, other, base, rootId))) {
                return null;
            }
            other.save();
            java.util.Map<String, byte[]> after = contents();
            java.util.Set<String> keys = new java.util.TreeSet<>(before.keySet());
            keys.addAll(after.keySet());
            DefaultPartitionUriResolver resolver = new DefaultPartitionUriResolver(base);
            java.util.Map<String, byte[]> partitions = new java.util.TreeMap<>();
            java.util.Map<String, byte[][]> others = new java.util.TreeMap<>();
            for (String key : keys) {
                if (java.util.Arrays.equals(before.get(key), after.get(key))
                        || key.endsWith(".properties") && sameEntries(before.get(key), after.get(key))) {
                    continue; // unchanged, or written again with the same content (a sidecar's date comment aside)
                }
                String id = resolver.fragmentRootIdIfPartition(URI.createURI("s3://" + S3_BUCKET + "/" + key));
                if (id != null) {
                    partitions.put(id, after.get(key));
                } else {
                    others.put(key, new byte[][] {before.get(key), after.get(key)});
                }
            }
            return new OtherCommit(partitions, others);
        }

        /** Whether two sidecar shards, as stored, hold the same entries; {@code null} is no shard. */
        private static boolean sameEntries(byte[] a, byte[] b) {
            if (a == null || b == null) {
                return a == b;
            }
            java.util.Properties left = new java.util.Properties();
            java.util.Properties right = new java.util.Properties();
            try {
                left.load(new java.io.ByteArrayInputStream(a));
                right.load(new java.io.ByteArrayInputStream(b));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return left.equals(right);
        }

        /** The stored bytes of every object of the model, by key. */
        private java.util.Map<String, byte[]> contents() {
            java.util.Map<String, byte[]> contents = new java.util.TreeMap<>();
            for (String key : s3.list(S3_PREFIX + "/")) {
                contents.put(key, s3.get(key));
            }
            return contents;
        }

        /** The stored copy of partition {@code id}: its bytes in the store, or {@code null} if it has none. */
        byte[] stored(String id) {
            URI uri = new DefaultPartitionUriResolver(base).partitionResourceUri(id);
            String key = uri.path().substring(1);
            return s3.head(key).isPresent() ? s3.get(key) : null;
        }

        /** Disarm a fault that has not fired. */
        void disarmFault() {
            faults.disarm();
        }

        /** Disarm a read fault that has not fired: one armed for an operation that made fewer reads. */
        void disarmReadFault() {
            faults.disarmRead();
        }

        /**
         * Whether the object with this ID roots a partition of its own, to this session, loading nothing: one it has
         * registered, or one with a stored copy it has yet to load (and has not deleted: a copy it merged is hidden
         * from it until the save deletes it).
         */
        boolean rootsPartition(String id) {
            if (manager.partitionById(id) != null) {
                return true;
            }
            URI uri = new DefaultPartitionUriResolver(base).partitionResourceUri(id);
            return manager.resourceSet().getURIConverter().exists(uri, null);
        }

        /** Run the harness's own reads of this arm's state, out of the injected faults' reach. */
        <T> T unobserved(java.util.function.Supplier<T> body) {
            return faults.unobserved(body);
        }

        /** The injected read failures that have fired in this arm's sessions so far. */
        long writesFailed() {
            return faults.writesFailed();
        }

        long readsFailed() {
            return faults.readsFailed();
        }

        /** The storage reads this arm's sessions have made so far ({@link FaultInjector#readsSeen}). */
        long storageReads() {
            return faults.readsSeen();
        }

        /** The storage writes and deletes this arm's sessions have made so far ({@link FaultInjector#seen}). */
        long storageOps() {
            return faults.seen();
        }

        /**
         * The model as stored now: what a session that opened the store at this moment would read, were this one
         * to crash. Read whole, every reference resolved, by a manager of its own with plain access, which shares
         * nothing with this arm's session but the storage, and writes nothing.
         */
        List<String> storedDump() {
            DefaultPartitionManager fresh = newManager(false, EquivalenceRun.Access.PLAIN);
            return Dump.of(fresh.attachModel(rootId).root(), true);
        }

        /**
         * The stored model as a process would read it after a crash now: a copy of the storage, opened by a fresh
         * manager, which first recovers what an unfinished save left there. A copy, so the recovery leaves alone the
         * storage this session is still writing.
         */
        List<String> storedDumpAfterCrash() {
            return overRecoveredCopy(copy -> Dump.of(copy.manager().attachModel(rootId).root(), true));
        }

        /** A copy of the storage, opened by {@code manager} over {@code base}; its stored partition IDs on demand. */
        record Copy(DefaultPartitionManager manager, URI base, java.util.function.Supplier<java.util.Set<String>> stored) {
        }

        /** Whether a save of this session's left a journal to finish: committed, not yet applied in place. */
        boolean journalPending() {
            if (s3 != null) {
                return s3.list(S3_PREFIX + "/journal/").stream().anyMatch(key -> key.endsWith(".journal"));
            }
            Path journal = Path.of(base.toFileString()).resolve("journal");
            if (!Files.isDirectory(journal)) {
                return false;
            }
            try (var files = Files.list(journal)) {
                return files.anyMatch(file -> file.toString().endsWith(".journal"));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        /**
         * Run {@code body} over a copy of the storage as a fresh process opens it: a fresh manager, which recovers
         * what a save left unfinished, given with the copy's stored partition IDs once that recovery has run. A copy,
         * so the recovery leaves alone the storage this session is still writing.
         */
        <T> T overRecoveredCopy(java.util.function.Function<Copy, T> body) {
            if (s3 != null) {
                InMemoryS3Api copy = s3.copy();
                DefaultPartitionManager fresh = managerOver(base, copy, false, EquivalenceRun.Access.PLAIN);
                return body.apply(new Copy(fresh, base, () -> storedPartitionIds(copy, base)));
            }
            Path from = Path.of(base.toFileString());
            Path copy;
            try {
                copy = Files.createTempDirectory(from.getParent(), "crash-");
                try (var files = Files.walk(from)) {
                    for (Path file : (Iterable<Path>) files::iterator) {
                        Path to = copy.resolve(from.relativize(file).toString());
                        if (Files.isDirectory(file)) {
                            Files.createDirectories(to);
                        } else {
                            Files.copy(file, to);
                        }
                    }
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            try {
                URI over = URI.createFileURI(copy.toString());
                DefaultPartitionManager fresh = managerOver(over, null, false, EquivalenceRun.Access.PLAIN);
                return body.apply(new Copy(fresh, over, () -> storedPartitionIds(null, over)));
            } finally {
                try (var files = Files.walk(copy)) {
                    files.sorted(java.util.Comparator.reverseOrder()).forEach(file -> file.toFile().delete());
                } catch (IOException e) {
                    // a scratch copy under the run's directory, removed with it
                }
            }
        }

        DefaultPartitionManager manager() {
            return manager;
        }

        @Override
        EObject current(EObject object) {
            return manager.current(object);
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
            return storedPartitionIds(s3, base);
        }

        /** The partitions stored over {@code base}, in {@code s3} if not {@code null}, else in files. */
        private java.util.Set<String> storedPartitionIds(InMemoryS3Api s3, URI base) {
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

    /** Another session's view of the model, on a manager of its own ({@link Tessera#otherSession}). */
    private static final class OtherHost extends Arm {
        private final DefaultPartitionManager manager;
        private final URI base;
        private final String rootId;

        OtherHost(LibraryMetamodel mm, Path dir, DefaultPartitionManager manager, URI base, String rootId) {
            super("other session", mm, dir);
            this.manager = manager;
            this.base = base;
            this.rootId = rootId;
        }

        @Override
        EObject root() {
            URI uri = new DefaultPartitionUriResolver(base).partitionResourceUri(rootId);
            return manager.resourceSet().getResource(uri, true).getContents().get(0);
        }

        @Override
        void edit(Runnable edit) {
            manager.accessStrategy().write(edit);
        }

        @Override
        <T> T read(java.util.function.Supplier<T> read) {
            return manager.accessStrategy().read(read);
        }

        @Override
        void save() {
            manager.save();
        }

        @Override
        void reopen() {
            throw new UnsupportedOperationException("the other session is opened for one commit");
        }

        @Override
        void evictNow() {
        }
    }
}
