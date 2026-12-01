// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.equivalence;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
import com.humanfactor.emf.partitioning.benchmark.handsplit.HandSplitModel;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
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
    /** Handles kept across operations, for the stale-handle condition. */
    final Map<String, EObject> handles = new HashMap<>();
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
        handles.clear(); // a new resource set: the old handles belong to a closed model
    }

    /** An object's persistent ID: its {@code xmi:id}, or a proxy's URI fragment, without resolving it. */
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

    // --- the three modes -----------------------------------------------------------------------------

    /** One XMI file. The reference arm: operations are generated from its state. */
    static final class Monolith extends Arm {

        private final URI uri;
        private XMLResource resource;

        Monolith(LibraryMetamodel mm, Path dir, ExtendedLibraryGenerator.Config model) {
            super("monolith", mm, dir);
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
        private final String rootId;
        private DefaultPartitionManager manager;
        private DefaultEvictionManager eviction;
        private final List<Partition> held = new ArrayList<>();

        Tessera(LibraryMetamodel mm, Path dir, ExtendedLibraryGenerator.Config model, int budget) {
            super("tessera", mm, dir);
            this.budget = budget;
            DefaultPartitionManager builder = newManager();
            XMLResource source = (XMLResource) builder.resourceSet().createResource(base(dir).appendSegment("source.xmi"));
            generate(model, mm, source);
            rootId = builder.partition(source).id();
            open();
        }

        private DefaultPartitionManager newManager() {
            DefaultPartitionManager m = new DefaultPartitionManager(base(dir));
            mm.registerIn(m.resourceSet());
            UuidXmi.useLoadOptions(m.resourceSet());
            m.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
            return m;
        }

        private void open() {
            manager = newManager();
            eviction = new DefaultEvictionManager();
            eviction.setResidentBudget(budget);
            manager.installEviction(eviction);
            count(manager.resourceSet());
            held.clear();
            manager.attachModel(rootId);
        }

        @Override
        EObject root() {
            URI uri = new DefaultPartitionUriResolver(base(dir)).partitionResourceUri(rootId);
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
    }

    /**
     * The hand-split baseline, with the same budget. It runs only operations it supports (no new or
     * removed fragment roots, no moves between resources, no cross-partition opposites), so its
     * sequences use {@link Op#HAND_SPLIT_TYPES}.
     */
    static final class HandSplit extends Arm {

        private final int budget;
        private final String rootId;
        private HandSplitModel model;

        HandSplit(LibraryMetamodel mm, Path dir, ExtendedLibraryGenerator.Config config, int budget) {
            super("hand-split", mm, dir);
            this.budget = budget;
            HandSplitModel builder = newModel();
            XMLResource source = (XMLResource) builder.resourceSet().createResource(base(dir).appendSegment("source.xmi"));
            generate(config, mm, source);
            rootId = builder.split(source);
            open();
        }

        private HandSplitModel newModel() {
            HandSplitModel m = new HandSplitModel(base(dir), List.of(mm.branches), XmiOptions.LOAD, XmiOptions.SAVE);
            mm.registerIn(m.resourceSet());
            return m;
        }

        private void open() {
            model = newModel();
            model.setBudget((long) budget, HandSplitModel.BudgetUnit.RESOURCES);
            count(model.resourceSet());
            model.open(rootId);
        }

        @Override
        EObject root() {
            return model.resourceSet().getResource(model.resourceUri(rootId), true).getContents().get(0);
        }

        @Override
        <T> T unbounded(java.util.function.Supplier<T> work) {
            model.setBudget(null, HandSplitModel.BudgetUnit.RESOURCES);
            try {
                return work.get();
            } finally {
                model.setBudget((long) budget, HandSplitModel.BudgetUnit.RESOURCES);
            }
        }

        @Override
        void save() {
            model.save();
        }

        @Override
        void reopen() {
            save();
            open();
        }

        @Override
        void evictNow() {
            model.setBudget(1L, HandSplitModel.BudgetUnit.RESOURCES); // the root is never unloaded
            model.setBudget((long) budget, HandSplitModel.BudgetUnit.RESOURCES);
        }
    }
}
