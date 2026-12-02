// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.maintenance;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.resource.Resource;

import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;

/**
 * Default strategy-neutral {@link MaintenanceCore} (spec §6). Consumes normalized
 * deltas and accumulates the membership changes that the enforcement phase
 * ({@code PartitionManager.save()}) must reconcile — new fragment roots created
 * under fragmenting edges, and objects removed from containment (candidate
 * orphaned partitions).
 *
 * <p>The strategy is supplied lazily so it may be reconfigured; a delta for a
 * non-fragmenting or non-containment feature contributes no new partition.
 *
 * <p><b>Thread-safety.</b> {@link #onDelta} runs on the EMF notification thread, so
 * with the plain-EMF change source it fires from whichever thread performs a content
 * edit. Concurrent edits to distinct partitions (spec §10.1) therefore record deltas
 * concurrently; all mutation and drain of the pending sets is guarded by a monitor so
 * that recording stays consistent. (Which threads may edit which partition is still
 * governed by per-partition locking; this only protects the shared bookkeeping.)
 */
public final class DefaultMaintenanceCore implements MaintenanceCore {

    private final Supplier<PartitioningStrategy> strategy;
    private final Object lock = new Object();
    private final Set<EObject> pendingNewRoots = new LinkedHashSet<>();
    private final Set<EObject> pendingRemovals = new LinkedHashSet<>();
    private final Set<EObject> pendingReferenceUpdates = new LinkedHashSet<>();

    public DefaultMaintenanceCore(Supplier<PartitioningStrategy> strategy) {
        this.strategy = Objects.requireNonNull(strategy, "strategy");
    }

    @Override
    public void onDelta(PartitionDelta delta) {
        synchronized (lock) {
            switch (delta.kind()) {
                case CONTAINMENT_ADD -> {
                    // Any add may be a reparent that changed the object's partition, so
                    // its referrers' proxies may need rewriting (§9.4).
                    pendingReferenceUpdates.add(delta.object());
                    if (isFragmenting(delta.feature())) {
                        pendingNewRoots.add(delta.object());
                    }
                }
                case CONTAINMENT_REMOVE -> pendingRemovals.add(delta.object());
                // CROSS_REFERENCE_* are handled by EMF serialization at save; the
                // referring resource is already marked dirty by its own SET/UNSET.
                default -> { }
            }
        }
    }

    @Override
    public void onBatch(Collection<PartitionDelta> batch) {
        synchronized (lock) {
            batch.forEach(this::onDelta);
        }
    }

    @Override
    public boolean hasPendingReconciliation() {
        synchronized (lock) {
            return !pendingNewRoots.isEmpty() || !pendingRemovals.isEmpty() || !pendingReferenceUpdates.isEmpty();
        }
    }

    /**
     * Whether {@code resource} holds a new fragment root not yet materialized. Materializing it needs it
     * loaded, so such a resource must not be unloaded before the next commit boundary (spec §6.3, §7.3).
     */
    public boolean hasPendingNewRootIn(Resource resource) {
        synchronized (lock) {
            return pendingNewRoots.stream().anyMatch(o -> !o.eIsProxy() && o.eResource() == resource);
        }
    }

    /**
     * The objects in {@code resource} moved there since the last drain: removed from one container and
     * added to another, as EMF signals a move. Each may have changed partition, leaving its referrers'
     * hrefs naming the old one until the commit boundary rewrites them (§9.4).
     */
    public List<EObject> pendingMovesIn(Resource resource) {
        synchronized (lock) {
            return pendingReferenceUpdates.stream()
                    .filter(o -> pendingRemovals.contains(o) && !o.eIsProxy() && o.eResource() == resource)
                    .toList();
        }
    }

    /**
     * Every object moved since the last drain that is still loaded, in whichever resource: as
     * {@link #pendingMovesIn}, for all resources.
     */
    public List<EObject> pendingMoves() {
        synchronized (lock) {
            return pendingReferenceUpdates.stream()
                    .filter(o -> pendingRemovals.contains(o) && !o.eIsProxy() && o.eResource() != null)
                    .toList();
        }
    }

    /**
     * The objects that became fragment roots since the last drain, not yet materialized: a snapshot, for
     * consistency checks. Reconciling one needs it loaded (spec §6.3, §7.3).
     */
    public List<EObject> pendingNewRoots() {
        synchronized (lock) {
            return List.copyOf(pendingNewRoots);
        }
    }

    /** The objects removed from containment since the last drain: a snapshot, for consistency checks. */
    public List<EObject> pendingRemovals() {
        synchronized (lock) {
            return List.copyOf(pendingRemovals);
        }
    }

    /**
     * Every object moved since the last drain, loaded or not: as {@link #pendingMoves()}, with the moved objects
     * an eviction has since turned into proxies. A snapshot, for consistency checks.
     */
    public List<EObject> pendingMovesIncludingEvicted() {
        synchronized (lock) {
            return pendingReferenceUpdates.stream().filter(pendingRemovals::contains).toList();
        }
    }

    /** Take and clear the objects that became fragment roots (new partitions). */
    public List<EObject> drainNewFragmentRoots() {
        synchronized (lock) {
            List<EObject> drained = new ArrayList<>(pendingNewRoots);
            pendingNewRoots.clear();
            return drained;
        }
    }

    /** Take and clear the objects removed from containment (candidate orphans). */
    public List<EObject> drainRemovals() {
        synchronized (lock) {
            List<EObject> drained = new ArrayList<>(pendingRemovals);
            pendingRemovals.clear();
            return drained;
        }
    }

    /** Take and clear objects added to containment (possible reparents needing proxy rewrite). */
    public List<EObject> drainReferenceUpdates() {
        synchronized (lock) {
            List<EObject> drained = new ArrayList<>(pendingReferenceUpdates);
            pendingReferenceUpdates.clear();
            return drained;
        }
    }

    private boolean isFragmenting(EStructuralFeature feature) {
        PartitioningStrategy current = strategy.get();
        return current != null
                && feature instanceof EReference ref
                && current.isFragmenting(ref);
    }
}
