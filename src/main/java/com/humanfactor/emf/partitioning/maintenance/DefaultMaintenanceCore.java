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
     * Whether {@code resource} holds an object whose reconciliation is pending: a new fragment root not
     * yet materialized, or an object added to containment (possibly moved in from another partition)
     * whose referrers are not yet updated. Reconciling either needs the object loaded, so such a
     * resource must not be unloaded before the next commit boundary (spec §6.3, §7.3).
     */
    public boolean hasPendingIn(Resource resource) {
        synchronized (lock) {
            return holdsAny(resource, pendingNewRoots) || holdsAny(resource, pendingReferenceUpdates);
        }
    }

    private static boolean holdsAny(Resource resource, Set<EObject> pending) {
        for (EObject object : pending) {
            if (!object.eIsProxy() && object.eResource() == resource) {
                return true;
            }
        }
        return false;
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
