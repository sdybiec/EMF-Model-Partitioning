package com.humanfactor.emf.partitioning.core;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.xmi.XMLResource;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceImpl;

import com.humanfactor.emf.partitioning.access.ModelAccessStrategy;
import com.humanfactor.emf.partitioning.access.PlainModelAccessStrategy;
import com.humanfactor.emf.partitioning.concurrency.ConcurrencyController;
import com.humanfactor.emf.partitioning.concurrency.DefaultConcurrencyController;
import com.humanfactor.emf.partitioning.maintenance.DefaultMaintenanceCore;
import com.humanfactor.emf.partitioning.maintenance.NotificationDeltaSource;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;
import com.humanfactor.emf.partitioning.uri.PartitionUriResolver;

/**
 * Default {@link PartitionManager} (spec §3, §5). Owns a {@link ResourceSet}
 * whose XMI resources use UUIDs so cross-partition references and containment
 * proxies serialize as resolvable hrefs (§9.3), and performs the initial
 * partitioning walk (§5).
 *
 * <p>Partition boundaries are realized as EMF cross-document containment: a
 * fragmenting child is moved into its own resource while remaining referenced by
 * its parent (the containment reference is proxy-resolving, so the parent keeps
 * the child and serializes an href — spec §7.2).
 */
public final class DefaultPartitionManager implements PartitionManager {

    private final ResourceSet resourceSet;
    private final PartitionUriResolver resolver;
    private PartitioningStrategy strategy;

    private final Map<Resource, DefaultPartition> partitionsByResource = new LinkedHashMap<>();
    private final Map<String, DefaultPartition> partitionsById = new LinkedHashMap<>();
    private final Map<EObject, DefaultPartition> partitionsByRoot = new LinkedHashMap<>();

    private final NotificationDeltaSource changeSource = new NotificationDeltaSource();
    private final DefaultMaintenanceCore maintenanceCore;
    private final PlainModelAccessStrategy access;
    private final DefaultConcurrencyController concurrency = new DefaultConcurrencyController();
    private boolean maintenanceStarted;

    public DefaultPartitionManager(URI baseUri) {
        this.resourceSet = new ResourceSetImpl();
        installUuidXmiFactory(this.resourceSet);
        this.resolver = new DefaultPartitionUriResolver(Objects.requireNonNull(baseUri, "baseUri"));
        this.maintenanceCore = new DefaultMaintenanceCore(() -> strategy);
        this.access = new PlainModelAccessStrategy(changeSource);
        this.changeSource.subscribe(this.maintenanceCore);
        this.access.onCommitBoundary(this::reconcile);
    }

    /** The transaction-support strategy in use (spec §11); plain-EMF by default. */
    public ModelAccessStrategy accessStrategy() {
        return access;
    }

    /** The concurrency controller (spec §10) — per-partition locks + version stamps. */
    public ConcurrencyController concurrencyController() {
        return concurrency;
    }

    /** Whether edits since the last save await reconciliation (spec §6). */
    public boolean hasPendingMaintenance() {
        return maintenanceCore.hasPendingReconciliation();
    }

    @Override
    public void setStrategy(PartitioningStrategy strategy) {
        this.strategy = strategy;
    }

    @Override
    public ResourceSet resourceSet() {
        return resourceSet;
    }

    @Override
    public Partition partition(Resource monolithic) {
        Objects.requireNonNull(strategy, "strategy not set (call setStrategy first)");
        if (monolithic.getContents().isEmpty()) {
            throw new IllegalArgumentException("monolithic resource has no root object");
        }
        EObject root = monolithic.getContents().get(0);

        String rootId = newId();
        Resource rootResource = createPartitionResource(rootId);
        rootResource.getContents().add(root);          // move root out of the monolith
        setId(rootResource, root, rootId);
        DefaultPartition rootPartition = register(rootId, rootResource, root);

        fragmentChildren(root, rootResource);
        saveAll();
        startMaintenance();
        return rootPartition;
    }

    /**
     * Begin observing edits so partitioning is maintained incrementally (spec §6).
     * Attached after the initial migration so the migration's own moves are not
     * mistaken for user edits.
     */
    private void startMaintenance() {
        if (!maintenanceStarted) {
            resourceSet.eAdapters().add(changeSource);
            maintenanceStarted = true;
        }
    }

    /**
     * Enforcement phase (spec §6.3): materialize partitions for objects that
     * became fragment roots since the last save, and delete partitions whose root
     * was removed from containment.
     */
    private void reconcile() {
        for (EObject newRoot : maintenanceCore.drainNewFragmentRoots()) {
            if (partitionsByRoot.containsKey(newRoot)) {
                continue; // already its own partition
            }
            String id = newId();
            Resource resource = createPartitionResource(id);
            resource.getContents().add(newRoot); // cross-document containment (§7.2)
            setId(resource, newRoot, id);
            register(id, resource, newRoot);
            fragmentChildren(newRoot, resource); // handle nested fragmenting edges
        }
        for (EObject removed : maintenanceCore.drainRemovals()) {
            DefaultPartition orphan = partitionsByRoot.get(removed);
            if (orphan != null) {
                deletePartition(orphan);
            }
        }
        // A reparent may have changed an object's partition; rewrite referrers' proxies (§9.4).
        for (EObject reparented : maintenanceCore.drainReferenceUpdates()) {
            markInboundReferencesDirty(reparented);
        }
    }

    /**
     * Recursively walk containment children, moving fragmenting children into new
     * partitions and keeping the rest in the current partition (spec §5).
     */
    private void fragmentChildren(EObject object, Resource currentResource) {
        for (EReference containment : object.eClass().getEAllContainments()) {
            for (EObject child : childrenOf(object, containment)) {
                String childId = newId();
                if (strategy.isFragmenting(containment)) {
                    Resource childResource = createPartitionResource(childId);
                    childResource.getContents().add(child); // cross-document containment (§7.2)
                    setId(childResource, child, childId);
                    register(childId, childResource, child);
                    fragmentChildren(child, childResource);
                } else {
                    setId(currentResource, child, childId);
                    fragmentChildren(child, currentResource);
                }
            }
        }
    }

    @Override
    public Partition partitionOf(EObject object) {
        return partitionsByResource.get(object.eResource());
    }

    /**
     * Promote a contained object to its own partition — an instance-level dynamic
     * root (spec §14.1). Reuses the migration mechanics: the object is moved into a
     * new resource via cross-document containment, so its parent keeps the link and
     * re-serializes it as an href. Call {@link #save()} to persist.
     */
    public Partition promoteToPartition(EObject object) {
        DefaultPartition existing = partitionsByRoot.get(object);
        if (existing != null) {
            return existing; // already its own partition
        }
        EObject container = object.eContainer();
        Resource parentResource = container != null ? container.eResource() : object.eResource();

        String id = newId();
        Resource resource = createPartitionResource(id);
        resource.getContents().add(object); // cross-document containment (§7.2)
        setId(resource, object, id);
        if (parentResource != null) {
            parentResource.setModified(true); // parent now references via href
        }
        DefaultPartition partition = register(id, resource, object);
        fragmentChildren(object, resource);
        markInboundReferencesDirty(object); // partitions that reference the moved subtree (§9.4)
        return partition;
    }

    /**
     * Inline a partition back into its parent (spec §14.3 merge): the root reverts
     * to its container's resource and the partition file is deleted. Call
     * {@link #save()} to persist the parent's now-inline content.
     */
    public void inlinePartition(Partition partition) {
        EObject root = partition.root();
        EObject container = root.eContainer();
        if (container == null) {
            throw new IllegalStateException("cannot inline the top-level root partition");
        }
        Resource parentResource = container.eResource();
        partition.resource().getContents().remove(root); // reverts to parent's resource
        parentResource.setModified(true);
        markInboundReferencesDirty(root); // partitions that reference the moved subtree (§9.4)
        deletePartition((DefaultPartition) partition);
    }

    /**
     * Mark every <em>loaded</em> partition that cross-references an object in
     * {@code moved}'s subtree as dirty, so on save its proxy href is rewritten to
     * the object's new partition (spec §9.4). Without this, a re-homed object
     * leaves dangling proxies in the partitions that referenced its old location.
     *
     * <p>Only loaded partitions are scanned, and proxies are <em>not</em> resolved,
     * so this preserves lazy loading. Referrers that are currently unloaded are not
     * updated here; full coverage across an unloaded model would require a
     * persisted reverse-reference index (future work).
     */
    private void markInboundReferencesDirty(EObject moved) {
        Set<EObject> subtree = new HashSet<>();
        subtree.add(moved);
        for (var it = moved.eAllContents(); it.hasNext(); ) {
            subtree.add(it.next());
        }
        for (Resource resource : new ArrayList<>(resourceSet.getResources())) {
            if (resource.isLoaded() && referencesAny(resource, subtree)) {
                resource.setModified(true);
            }
        }
    }

    private static boolean referencesAny(Resource resource, Set<EObject> targets) {
        for (var it = resource.getAllContents(); it.hasNext(); ) {
            EObject source = it.next();
            for (EReference ref : source.eClass().getEAllReferences()) {
                if (ref.isContainment() || ref.isContainer()) {
                    continue;
                }
                Object value = source.eGet(ref, false); // do not resolve proxies
                if (ref.isMany()) {
                    for (Object element : (Collection<?>) value) {
                        if (element instanceof EObject e && !e.eIsProxy() && targets.contains(e)) {
                            return true;
                        }
                    }
                } else if (value instanceof EObject e && !e.eIsProxy() && targets.contains(e)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public EObject resolve(URI proxyUri) {
        return resourceSet.getEObject(proxyUri, true);
    }

    @Override
    public void save() {
        if (maintenanceStarted) {
            access.fireCommitBoundary(); // enforcement phase (§6.3)
        }
        saveAll();
    }

    /** The partition with the given fragment-root id, if known to this manager. */
    public Partition partitionById(String id) {
        return partitionsById.get(id);
    }

    /** All partitions currently known to this manager (a snapshot). */
    public Collection<Partition> partitions() {
        return List.copyOf(partitionsByResource.values());
    }

    // --- helpers ------------------------------------------------------------

    private Resource createPartitionResource(String fragmentRootId) {
        Resource resource = resourceSet.createResource(resolver.partitionResourceUri(fragmentRootId));
        resource.setTrackingModification(true); // so isModified reflects edits (§6.3, §10.2)
        return resource;
    }

    private DefaultPartition register(String id, Resource resource, EObject root) {
        DefaultPartition partition = new DefaultPartition(id, resource, root);
        partitionsByResource.put(resource, partition);
        partitionsById.put(id, partition);
        partitionsByRoot.put(root, partition);
        return partition;
    }

    private void deletePartition(DefaultPartition partition) {
        try {
            partition.resource().delete(Collections.emptyMap());
        } catch (IOException e) {
            throw new UncheckedIOException("failed to delete orphaned partition", e);
        }
        partitionsByResource.remove(partition.resource());
        partitionsById.remove(partition.id());
        partitionsByRoot.remove(partition.root());
    }

    /** Persist only dirty partitions and bump their version stamps (§6.3, §10.2). */
    private void saveAll() {
        try {
            for (Map.Entry<Resource, DefaultPartition> entry : partitionsByResource.entrySet()) {
                Resource resource = entry.getKey();
                if (!resource.isModified()) {
                    continue; // not dirty — nothing to persist (§6.3)
                }
                DefaultPartition partition = entry.getValue();
                resource.save(Collections.emptyMap()); // tracking resets isModified to false
                partition.setVersion(concurrency.verifyAndBump(partition, partition.version()));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("failed to persist partitions", e);
        }
    }

    private static void setId(Resource resource, EObject object, String id) {
        ((XMLResource) resource).setID(object, id);
    }

    @SuppressWarnings("unchecked")
    private static List<EObject> childrenOf(EObject object, EReference containment) {
        Object value = object.eGet(containment);
        if (containment.isMany()) {
            return new ArrayList<>((Collection<EObject>) value);
        }
        return value == null ? List.of() : List.of((EObject) value);
    }

    private static String newId() {
        return "p-" + UUID.randomUUID();
    }

    private static void installUuidXmiFactory(ResourceSet resourceSet) {
        Resource.Factory uuidFactory = new XMIResourceFactoryImpl() {
            @Override
            public Resource createResource(URI uri) {
                return new XMIResourceImpl(uri) {
                    @Override
                    protected boolean useUUIDs() {
                        return true;
                    }
                };
            }
        };
        Map<String, Object> extensionToFactory =
                resourceSet.getResourceFactoryRegistry().getExtensionToFactoryMap();
        extensionToFactory.put("xmi", uuidFactory);
        extensionToFactory.put(Resource.Factory.Registry.DEFAULT_EXTENSION, uuidFactory);
    }
}
