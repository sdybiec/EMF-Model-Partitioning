// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.util.ArrayList;
import java.util.Collection;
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
 *   <li><b>R5 linked</b>: a partition's root is in its model or removed since the last save, as
 *       {@link ModelMembership} judges; and the container it names holds it. A root with no container is <em>unlinked</em>, loaded by its URI rather than through its
 *       parent: then its parent, if loaded, holds a proxy for it, which navigation resolves to it;</li>
 *   <li><b>R6 eviction accounting</b>: the eviction manager counts exactly the loaded partitions;</li>
 *   <li><b>R7 nothing left over</b>: no structural move holds partitions, no operation scope is open, and no
 *       operation is half done;</li>
 *   <li><b>R8 maintenance can run</b>: no new fragment root awaiting materialization has been evicted; and a
 *       moved object that was evicted, which the save no longer re-homes, is named at its old partition by no
 *       loaded partition;</li>
 *   <li><b>R9 ID maps</b>: a loaded partition's ID map names only objects the partition holds;</li>
 *   <li><b>R10 lifecycle</b>: a registered partition is new, loaded or evicted ({@link PartitionState}), and is
 *       loaded exactly when its state says so.</li>
 * </ul>
 *
 * <p>Under ADR 0015's EMF bookkeeping, the rules about the bookkeeping alone (R10, R6, R7's open scopes and the
 * catalog's side of R4) are EMF constraints on the bookkeeping model, checked by EMF's {@code Diagnostician}
 * ({@link EmfBookkeeping#validate}); the rules that also read the managed model are checked here.
 *
 * <p><b>Saved</b>, right after {@link DefaultPartitionManager#save()}, also:
 * <ul>
 *   <li><b>S1 nothing pending</b>: no partition is dirty and no maintenance is pending;</li>
 *   <li><b>S2 references current</b>: every proxy in a loaded partition resolves to the partition that holds its
 *       target now, one this model has, whatever partition its URI names (design review, section 9, lever 2: the
 *       location is derived, {@link DefaultPartitionManager#currentLocation}); a containment proxy names a partition
 *       by its root;</li>
 *   <li><b>S3 cataloged</b>: the catalog records every partition, under its model;</li>
 *   <li><b>S4 stored</b>: no partition is new: every one has a stored copy;</li>
 *   <li><b>S5 located</b>: the location index names exactly the objects each loaded partition holds.</li>
 * </ul>
 */
public final class PartitionInvariants {

    /** A manager's bookkeeping, as {@link DefaultPartitionManager#inspect} hands it over. */
    record State(ResourceSet resourceSet, PartitionUriResolver resolver, Bookkeeping bookkeeping,
                 PartitionCatalog catalog, ReverseReferenceIndex index, LocationIndex locations,
                 java.util.function.UnaryOperator<URI> currentLocation, DefaultMaintenanceCore maintenance,
                 EvictionManager eviction, Map<String, String> containingPartition, boolean quiescent) {
    }

    private final State state;
    private final ModelMembership membership;
    private final int limit;
    private final List<String> found = new ArrayList<>();

    private PartitionInvariants(State state, int limit) {
        this.state = state;
        this.membership = new ModelMembership(state.bookkeeping(), state.maintenance().pendingRemovals(),
                state.maintenance().pendingMovesIncludingEvicted());
        this.limit = limit;
    }

    /** The violations of the at-rest rules (R1-R10), at most {@code limit}; empty if none. */
    public static List<String> atRest(DefaultPartitionManager manager, int limit) {
        return manager.inspect(state -> new PartitionInvariants(state, limit).checkAtRest().found);
    }

    /** The violations of the at-rest and the saved rules (R1-R10, S1-S5), at most {@code limit}; empty if none. */
    public static List<String> saved(DefaultPartitionManager manager, int limit) {
        return manager.inspect(state -> {
            PartitionInvariants check = new PartitionInvariants(state, limit).checkAtRest();
            check.checkSaved();
            return check.found;
        });
    }

    private PartitionInvariants checkAtRest() {
        EmfBookkeeping modelled = state.bookkeeping() instanceof EmfBookkeeping emf ? emf : null;
        Set<Resource> registeredResources = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<Resource> inResourceSet = Collections.newSetFromMap(new IdentityHashMap<>());
        inResourceSet.addAll(state.resourceSet().getResources());
        for (DefaultPartition partition : state.bookkeeping().everyEntry()) {
            registeredResources.add(partition.resource());
            registry(partition, inResourceSet);
            if (modelled == null) {
                lifecycle(partition);
            }
            if (partition.isLoaded()) {
                loadedShape(partition);
                model(partition, modelled == null);
                linked(partition);
            } else if (modelled == null) {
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
        if (modelled != null) {
            Map<Object, Object> context = new HashMap<>();
            context.put(EmfBookkeeping.CATALOG, state.catalog());
            if (state.eviction() instanceof DefaultEvictionManager dem) {
                context.put(EmfBookkeeping.RESIDENT, dem.residentPartitions());
            }
            modelled.validate(context).forEach(this::add);
        } else {
            evictionAccounting();
        }
        if (!state.quiescent()) {
            add("R7 an operation is half done: an id decided for a root not yet in its partition, or eviction"
                    + " deferred");
        }
        if (modelled == null && state.eviction() instanceof DefaultEvictionManager dem && dem.holdsOperands()) {
            add("R7 a structural move still holds partitions resident");
        }
        if (modelled == null && state.eviction() instanceof DefaultEvictionManager dem && dem.isInOperation()) {
            add("R7 an operation is still open");
        }
        maintenanceCanRun();
        return this;
    }

    private void lifecycle(DefaultPartition partition) {
        PartitionState state = partition.state();
        boolean loaded = partition.resource().isLoaded();
        if (state == PartitionState.DELETED || state == PartitionState.RELEASED) {
            add("R10 partition " + partition.id() + " is registered but " + state);
        } else if (loaded != (state != PartitionState.EVICTED)) {
            add("R10 partition " + partition.id() + " is " + state + " but " + (loaded ? "loaded" : "not loaded"));
        }
    }

    private void registry(DefaultPartition partition, Set<Resource> inResourceSet) {
        String id = partition.id();
        if (state.bookkeeping().byId(id) != partition) {
            add("R1 partition " + id + " is not found by its id");
        }
        if (state.bookkeeping().byResource(partition.resource()) != partition) {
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
        if (state.bookkeeping().byRoot(root) != partition) {
            add("R2 partition " + id + " is not found by its root");
        }
        if (partition.root() != root) {
            add("R2 partition " + id + " records another root than its resource holds");
        }
        if (partition.resource() instanceof XMLResource xml) {
            xml.getIDToEObjectMap().forEach((objectId, object) -> {
                if (object.eResource() != xml) {
                    add("R9 partition " + id + "'s ID map names " + objectId + ", which is "
                            + (object.eResource() == null ? "in no resource" : "in " + object.eResource().getURI()));
                }
            });
        }
    }

    /** R4: the model of the partition holding its root, and the catalog's side, unless the bookkeeping checks it. */
    private void model(DefaultPartition partition, boolean catalogSide) {
        String recorded = catalogSide ? state.catalog().modelIdOf(partition.id()) : null;
        if (recorded != null && !recorded.equals(partition.modelId())) {
            add("R4 partition " + partition.id() + " is in model " + partition.modelId() + ", the catalog says "
                    + recorded);
        }
        InternalEObject container = ((InternalEObject) partition.root()).eInternalContainer();
        if (container != null && !container.eIsProxy()) {
            DefaultPartition holder = state.bookkeeping().byResource(container.eResource());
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
        switch (membership.of(root)) {
            case IN_MODEL, UNDER_PERSISTED_PARENT, REMOVED -> { } // in the model, or the save deletes it
            case UNLINKED -> {
                if (container != null) {
                    return; // under a partition that is itself unlinked: its own check covers it
                }
                // Loaded by its URI (a referrer being re-homed, say), not through its parent, which links it when
                // navigation resolves its proxy for it. Unless that parent is loaded and holds no such proxy, nor does
                // a subtree removed since the last save, which the save deletes it with (finding 61).
                String parentId = state.containingPartition().get(partition.id());
                DefaultPartition parent = parentId == null ? null : state.bookkeeping().byId(parentId);
                if (parent != null && parent.isLoaded() && !holdsProxyFor(parent.resource().getContents(), partition.id())
                        && !holdsProxyFor(state.maintenance().pendingRemovals(), partition.id())) {
                    add("R5 partition " + partition.id() + " is detached from its model: its parent " + parentId
                            + " is loaded and holds neither it nor a proxy for it, and no removal is pending");
                }
            }
            case DETACHED -> add("R5 partition " + partition.id()
                    + " is detached from its model, and no removal is pending");
        }
    }

    /** Whether {@code parent} holds a containment proxy for partition {@code childId}'s root. Resolves nothing. */
    /** Whether {@code roots} or their content, walked without resolving, hold a proxy for partition {@code childId}. */
    private boolean holdsProxyFor(Collection<? extends EObject> roots, String childId) {
        for (var it = EcoreUtil.getAllContents(roots, false); it.hasNext(); ) {
            EObject object = (EObject) it.next();
            if (object.eIsProxy()) {
                it.prune();
                URI uri = ((InternalEObject) object).eProxyURI();
                if (uri != null && childId.equals(state.resolver().fragmentRootIdIfPartition(uri.trimFragment()))) {
                    return true;
                }
            }
        }
        return false;
    }

    private void evictionAccounting() {
        if (!(state.eviction() instanceof DefaultEvictionManager dem)) {
            return;
        }
        Set<Partition> resident = Collections.newSetFromMap(new IdentityHashMap<>());
        resident.addAll(dem.residentPartitions());
        for (DefaultPartition partition : state.bookkeeping().snapshot()) {
            if (partition.isLoaded() && !resident.contains(partition)) {
                add("R6 partition " + partition.id() + " is loaded but not counted against the budget");
            }
        }
        for (Partition partition : resident) {
            if (state.bookkeeping().byId(partition.id()) != partition) {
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
        // A moved object that was evicted is no longer re-homed at the save (only loaded moves are), so no loaded
        // partition may still name its old partition. (One that roots its own partition kept its partition; and
        // one loaded again since is a live object, which the save's check of references covers.)
        Map<String, DefaultPartition> holderOf = holders();
        for (EObject moved : state.maintenance().pendingMovesIncludingEvicted()) {
            if (!moved.eIsProxy()) {
                continue;
            }
            URI uri = ((InternalEObject) moved).eProxyURI();
            String id = uri == null ? null : uri.fragment();
            String now = uri == null ? null : state.resolver().fragmentRootIdIfPartition(uri.trimFragment());
            if (id == null || now == null || now.equals(id) || holderOf.containsKey(id)) {
                continue;
            }
            for (DefaultPartition partition : state.bookkeeping().snapshot()) {
                if (!partition.isLoaded() || partition.id().equals(now)) {
                    continue;
                }
                forEachCrossReferenceProxy(partition, proxyUri -> {
                    URI derived = state.currentLocation().apply(proxyUri); // where it resolves (lever 2)
                    String named = state.resolver().fragmentRootIdIfPartition(derived.trimFragment());
                    if (id.equals(proxyUri.fragment()) && named != null && !named.equals(now)) {
                        add("R8 object " + id + " moved to partition " + now + " and was evicted, but partition "
                                + partition.id() + " still names it in partition " + named
                                + ": nothing re-homes it now");
                    }
                });
            }
        }
    }

    private static void forEachCrossReferenceProxy(DefaultPartition partition,
                                                   java.util.function.Consumer<URI> action) {
        List<EObject> objects = new ArrayList<>();
        for (var it = EcoreUtil.getAllContents(partition.resource(), false); it.hasNext(); ) {
            EObject object = (EObject) it.next();
            if (object.eIsProxy()) {
                it.prune();
            } else {
                objects.add(object);
            }
        }
        for (EObject object : objects) {
            for (EReference reference : object.eClass().getEAllReferences()) {
                if (reference.isContainment() || reference.isContainer() || !reference.isChangeable()) {
                    continue;
                }
                Object value = object.eGet(reference, false);
                if (reference.isMany()) {
                    for (var values = ((InternalEList<?>) value).basicIterator(); values.hasNext(); ) {
                        if (values.next() instanceof InternalEObject target && target.eIsProxy()
                                && target.eProxyURI() != null) {
                            action.accept(target.eProxyURI());
                        }
                    }
                } else if (value instanceof InternalEObject target && target.eIsProxy() && target.eProxyURI() != null) {
                    action.accept(target.eProxyURI());
                }
            }
        }
    }

    private void checkSaved() {
        if (state.maintenance().hasPendingReconciliation()) {
            add("S1 maintenance is pending");
        }
        for (DefaultPartition partition : state.bookkeeping().snapshot()) {
            if (partition.isDirty()) {
                add("S1 partition " + partition.id() + " is dirty");
            }
            String cataloged = state.catalog().modelIdOf(partition.id());
            if (cataloged == null) {
                add("S3 partition " + partition.id() + " is not in the catalog");
            }
            if (partition.state() == PartitionState.NEW) {
                add("S4 partition " + partition.id() + " has never been saved");
            }
            if (partition.isLoaded()) {
                Set<String> holds = LocationIndex.objectIdsOf(partition.resource());
                Set<String> recorded = state.locations().objectsOf(partition.id());
                if (!holds.equals(recorded)) {
                    Set<String> missing = new java.util.TreeSet<>(holds);
                    missing.removeAll(recorded);
                    Set<String> extra = new java.util.TreeSet<>(recorded);
                    extra.removeAll(holds);
                    add("S5 the location index is out of date for partition " + partition.id() + ": missing "
                            + missing + ", extra " + extra);
                }
            }
        }
        Map<String, DefaultPartition> holderOf = holders();
        for (DefaultPartition partition : state.bookkeeping().snapshot()) {
            if (partition.isLoaded()) {
                referencesCurrent(partition, holderOf);
            }
        }
    }

    /** Object id to the loaded partition that holds the object: by the resource it is in, not by ID maps. */
    private Map<String, DefaultPartition> holders() {
        Map<String, DefaultPartition> holderOf = new HashMap<>();
        for (DefaultPartition partition : state.bookkeeping().snapshot()) {
            if (partition.isLoaded() && partition.resource() instanceof XMLResource xml) {
                xml.getIDToEObjectMap().forEach((objectId, object) -> {
                    if (object.eResource() == xml) {
                        holderOf.put(objectId, partition);
                    }
                });
            }
        }
        return holderOf;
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
        URI uri = state.currentLocation().apply(target.eProxyURI()); // where it resolves, not what it says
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
        return state.bookkeeping().byId(id) != null || state.catalog().modelIdOf(id) != null;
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
