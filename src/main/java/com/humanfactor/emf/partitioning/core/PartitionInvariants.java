// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.InternalEObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.ecore.util.InternalEList;
import org.eclipse.emf.ecore.xmi.XMLResource;

import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.eviction.EvictionManager;
import com.humanfactor.emf.partitioning.maintenance.DefaultMaintenanceCore;
import com.humanfactor.emf.partitioning.uri.PartitionUriResolver;

/**
 * The rules a {@link DefaultPartitionManager}'s in-memory state keeps between its operations, checked
 * (docs/research/design-review.md). A check reads only: it resolves no proxy, loads nothing and changes nothing,
 * and its cost grows with the loaded partitions. It is a diagnostic, for tests and for a server that wants to
 * verify a long-lived session; a violation means a bug in Tessera, or an application that changed partition
 * resources behind the manager's back.
 *
 * <p><b>At rest</b>, between any two of the manager's operations:
 * <ul>
 *   <li><b>R1 registry</b>: each partition is found by its id and by its resource, its resource is in the
 *       resource set, at the URI its id names;</li>
 *   <li><b>R2 loaded shape</b>: a loaded partition has one root, not a proxy, carrying the partition's id, and
 *       the registry finds the partition by that root;</li>
 *   <li><b>R3 no unmanaged partition</b>: every loaded resource at a partition URI is a registered partition;</li>
 *   <li><b>R4 one model</b>: a partition belongs to the model of the partition holding its root, and to the
 *       model the catalog records for it;</li>
 *   <li><b>R5 linked</b>: a partition's root leads, by its containers, to the model's root, to a persisted
 *       parent (a proxy), or to an object whose removal is pending until the save; and the container it names
 *       holds it;</li>
 *   <li><b>R6 eviction accounting</b>: the eviction manager counts exactly the loaded partitions;</li>
 *   <li><b>R7 nothing left over</b>: no structural move holds partitions, and no operation is half done;</li>
 *   <li><b>R8 maintenance can run</b>: no new fragment root awaiting materialization has been evicted, nor a
 *       moved object whose referrers are still to be re-homed.</li>
 * </ul>
 *
 * <p><b>Saved</b>, right after {@link DefaultPartitionManager#save()}, also:
 * <ul>
 *   <li><b>S1 nothing pending</b>: no partition is dirty and no maintenance is pending;</li>
 *   <li><b>S2 references current</b>: every proxy in a loaded partition names the partition that holds its
 *       target now, one this model has; a containment proxy names a partition by its root;</li>
 *   <li><b>S3 cataloged</b>: the catalog records every partition, under its model.</li>
 * </ul>
 */
public final class PartitionInvariants {

    /** A manager's bookkeeping, as {@link DefaultPartitionManager#inspect} hands it over. */
    record State(ResourceSet resourceSet, PartitionUriResolver resolver, PartitionRegistry registry,
                 PartitionCatalog catalog, ReverseReferenceIndex index, DefaultMaintenanceCore maintenance,
                 EvictionManager eviction, boolean quiescent) {
    }

    private final State state;
    private final int limit;
    private final List<String> found = new ArrayList<>();

    private PartitionInvariants(State state, int limit) {
        this.state = state;
        this.limit = limit;
    }

    /** The violations of the at-rest rules (R1-R8), at most {@code limit}; empty if none. */
    public static List<String> atRest(DefaultPartitionManager manager, int limit) {
        return manager.inspect(state -> new PartitionInvariants(state, limit).checkAtRest().found);
    }

    /** The violations of the at-rest and the saved rules (R1-R8, S1-S3), at most {@code limit}; empty if none. */
    public static List<String> saved(DefaultPartitionManager manager, int limit) {
        return manager.inspect(state -> {
            PartitionInvariants check = new PartitionInvariants(state, limit).checkAtRest();
            check.checkSaved();
            return check.found;
        });
    }

    private PartitionInvariants checkAtRest() {
        Set<Resource> registeredResources = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<Resource> inResourceSet = Collections.newSetFromMap(new IdentityHashMap<>());
        inResourceSet.addAll(state.resourceSet().getResources());
        for (DefaultPartition partition : state.registry().everyEntry()) {
            registeredResources.add(partition.resource());
            registry(partition, inResourceSet);
            if (partition.isLoaded()) {
                loadedShape(partition);
                model(partition);
                linked(partition);
            } else {
                String recorded = state.catalog().modelIdOf(partition.id());
                if (recorded != null && !recorded.equals(partition.modelId())) {
                    add("R4 partition " + partition.id() + " is in model " + partition.modelId()
                            + ", the catalog says " + recorded);
                }
            }
        }
        for (Resource resource : List.copyOf(state.resourceSet().getResources())) {
            String id = state.resolver().fragmentRootIdIfPartition(resource.getURI());
            if (id != null && resource.isLoaded() && !registeredResources.contains(resource)) {
                add("R3 resource " + resource.getURI() + " is loaded at partition " + id + "'s URI but not managed");
            }
        }
        evictionAccounting();
        if (!state.quiescent()) {
            add("R7 an operation is half done: an id decided for a root not yet in its partition, or eviction"
                    + " deferred");
        }
        if (state.eviction() instanceof DefaultEvictionManager dem && dem.holdsOperands()) {
            add("R7 a structural move still holds partitions resident");
        }
        maintenanceCanRun();
        return this;
    }

    private void registry(DefaultPartition partition, Set<Resource> inResourceSet) {
        String id = partition.id();
        if (state.registry().byId(id) != partition) {
            add("R1 partition " + id + " is not found by its id");
        }
        if (state.registry().byResource(partition.resource()) != partition) {
            add("R1 partition " + id + " is not found by its resource");
        }
        if (!inResourceSet.contains(partition.resource())) {
            add("R1 partition " + id + "'s resource is not in the resource set");
        }
        URI expected = state.resolver().partitionResourceUri(id);
        if (!expected.equals(partition.resource().getURI())) {
            add("R1 partition " + id + "'s resource is at " + partition.resource().getURI() + ", not " + expected);
        }
    }

    private void loadedShape(DefaultPartition partition) {
        String id = partition.id();
        List<EObject> contents = partition.resource().getContents();
        if (contents.size() != 1) {
            add("R2 partition " + id + " is loaded with " + contents.size() + " roots");
            return;
        }
        EObject root = contents.get(0);
        if (root.eIsProxy()) {
            add("R2 partition " + id + "'s root is a proxy");
            return;
        }
        String rootId = idOf(root);
        if (!id.equals(rootId)) {
            add("R2 partition " + id + "'s root carries the id " + rootId);
        }
        if (state.registry().byRoot(root) != partition) {
            add("R2 partition " + id + " is not found by its root");
        }
        if (partition.root() != root) {
            add("R2 partition " + id + " records another root than its resource holds");
        }
    }

    private void model(DefaultPartition partition) {
        String recorded = state.catalog().modelIdOf(partition.id());
        if (recorded != null && !recorded.equals(partition.modelId())) {
            add("R4 partition " + partition.id() + " is in model " + partition.modelId() + ", the catalog says "
                    + recorded);
        }
        InternalEObject container = ((InternalEObject) partition.root()).eInternalContainer();
        if (container != null && !container.eIsProxy()) {
            DefaultPartition holder = state.registry().byResource(container.eResource());
            if (holder != null && !holder.modelId().equals(partition.modelId())) {
                add("R4 partition " + partition.id() + " is in model " + partition.modelId()
                        + ", but its root is held in partition " + holder.id() + " of model " + holder.modelId());
            }
        }
    }

    private void linked(DefaultPartition partition) {
        EObject root = partition.root();
        InternalEObject container = ((InternalEObject) root).eInternalContainer();
        boolean modelRoot = partition.id().equals(partition.modelId());
        if (modelRoot) {
            if (container != null) {
                add("R5 partition " + partition.id() + " roots model " + partition.modelId()
                        + " but its root has a container");
            }
            return;
        }
        if (container != null && !container.eIsProxy()) {
            EReference feature = root.eContainmentFeature(); // reads the container's class; never resolves
            if (feature == null || !holds(container, feature, root)) {
                add("R5 partition " + partition.id() + "'s root names a container that does not hold it");
            }
        }
        Set<EObject> removals = Collections.newSetFromMap(new IdentityHashMap<>());
        removals.addAll(state.maintenance().pendingRemovals());
        EObject top = root;
        for (int depth = 0; depth < 10_000; depth++) {
            if (removals.contains(top)) {
                return; // removed since the last save: the save deletes it
            }
            InternalEObject up = ((InternalEObject) top).eInternalContainer();
            if (up == null) {
                break;
            }
            if (up.eIsProxy()) {
                return; // under a persisted parent
            }
            top = up;
        }
        DefaultPartition owner = state.registry().byRoot(top);
        if (owner == null || !owner.id().equals(owner.modelId())) {
            add("R5 partition " + partition.id() + " is detached from its model, and no removal is pending");
        }
    }

    private void evictionAccounting() {
        if (!(state.eviction() instanceof DefaultEvictionManager dem)) {
            return;
        }
        Set<Partition> resident = Collections.newSetFromMap(new IdentityHashMap<>());
        resident.addAll(dem.residentPartitions());
        for (DefaultPartition partition : state.registry().snapshot()) {
            if (partition.isLoaded() && !resident.contains(partition)) {
                add("R6 partition " + partition.id() + " is loaded but not counted against the budget");
            }
        }
        for (Partition partition : resident) {
            if (state.registry().byId(partition.id()) != partition) {
                add("R6 partition " + partition.id() + " is counted against the budget but not registered");
            } else if (!partition.isLoaded()) {
                add("R6 partition " + partition.id() + " is counted against the budget but not loaded");
            }
        }
    }

    private void maintenanceCanRun() {
        for (EObject root : state.maintenance().pendingNewRoots()) {
            if (root.eIsProxy()) {
                add("R8 a new fragment root awaiting its partition was evicted: "
                        + ((InternalEObject) root).eProxyURI());
            }
        }
        for (EObject moved : state.maintenance().pendingMovesIncludingEvicted()) {
            if (!moved.eIsProxy()) {
                continue;
            }
            String id = ((InternalEObject) moved).eProxyURI().fragment();
            if (id != null && !state.index().referrers(id).isEmpty()) {
                add("R8 object " + id + " moved, and was evicted before its referrers " + state.index().referrers(id)
                        + " were re-homed");
            }
        }
    }

    private void checkSaved() {
        if (state.maintenance().hasPendingReconciliation()) {
            add("S1 maintenance is pending");
        }
        Map<String, DefaultPartition> holderOf = new HashMap<>();
        List<DefaultPartition> loaded = new ArrayList<>();
        for (DefaultPartition partition : state.registry().snapshot()) {
            if (partition.isDirty()) {
                add("S1 partition " + partition.id() + " is dirty");
            }
            String cataloged = state.catalog().modelIdOf(partition.id());
            if (cataloged == null) {
                add("S3 partition " + partition.id() + " is not in the catalog");
            }
            if (partition.isLoaded() && partition.resource() instanceof XMLResource xml) {
                loaded.add(partition);
                for (String objectId : xml.getIDToEObjectMap().keySet()) {
                    holderOf.put(objectId, partition);
                }
            }
        }
        for (DefaultPartition partition : loaded) {
            referencesCurrent(partition, holderOf);
        }
    }

    private void referencesCurrent(DefaultPartition partition, Map<String, DefaultPartition> holderOf) {
        List<EObject> objects = new ArrayList<>();
        for (var it = EcoreUtil.getAllContents(partition.resource(), false); it.hasNext(); ) {
            objects.add((EObject) it.next());
        }
        Set<String> reported = new LinkedHashSet<>();
        for (EObject object : objects) {
            if (object.eIsProxy()) {
                InternalEObject proxy = (InternalEObject) object;
                URI uri = proxy.eProxyURI();
                String named = uri == null ? null : state.resolver().fragmentRootIdIfPartition(uri.trimFragment());
                if (named == null || !named.equals(uri.fragment())) {
                    add("S2 partition " + partition.id() + " holds a containment proxy that names no partition root: "
                            + uri);
                } else if (!known(named)) {
                    add("S2 partition " + partition.id() + " contains partition " + named
                            + ", which this model does not have");
                }
                continue;
            }
            for (EReference reference : object.eClass().getEAllReferences()) {
                if (reference.isContainment() || reference.isContainer() || !reference.isChangeable()) {
                    continue;
                }
                Object value = object.eGet(reference, false);
                if (reference.isMany()) {
                    for (var values = ((InternalEList<?>) value).basicIterator(); values.hasNext(); ) {
                        current(partition, values.next(), holderOf, reported);
                    }
                } else {
                    current(partition, value, holderOf, reported);
                }
            }
        }
    }

    private void current(DefaultPartition partition, Object value, Map<String, DefaultPartition> holderOf,
                         Set<String> reported) {
        if (!(value instanceof InternalEObject target) || !target.eIsProxy() || target.eProxyURI() == null) {
            return;
        }
        URI uri = target.eProxyURI();
        String objectId = uri.fragment();
        String named = state.resolver().fragmentRootIdIfPartition(uri.trimFragment());
        if (named == null) {
            if (reported.add(uri.toString())) {
                add("S2 partition " + partition.id() + " references " + uri + ", which is in no partition");
            }
            return;
        }
        DefaultPartition holder = objectId == null ? null : holderOf.get(objectId);
        if (holder != null && !holder.id().equals(named)) {
            if (reported.add(uri.toString())) {
                add("S2 partition " + partition.id() + " references " + objectId + " in partition " + named
                        + ", but it is in partition " + holder.id());
            }
        } else if (holder == null && !known(named) && reported.add(uri.toString())) {
            add("S2 partition " + partition.id() + " references " + objectId + " in partition " + named
                    + ", which this model does not have");
        }
    }

    /** Whether this session knows partition {@code id}: registered, or recorded in the catalog. */
    private boolean known(String id) {
        return state.registry().byId(id) != null || state.catalog().modelIdOf(id) != null;
    }

    @SuppressWarnings("unchecked")
    private static boolean holds(InternalEObject container, EReference feature, EObject child) {
        Object value = container.eGet(feature, false);
        if (feature.isMany()) {
            for (var it = ((InternalEList<EObject>) value).basicIterator(); it.hasNext(); ) {
                if (it.next() == child) {
                    return true;
                }
            }
            return false;
        }
        return value == child;
    }

    private static String idOf(EObject object) {
        return object.eResource() instanceof XMLResource xml ? xml.getID(object) : null;
    }

    private void add(String violation) {
        if (found.size() < limit) {
            found.add(violation);
        }
    }
}
