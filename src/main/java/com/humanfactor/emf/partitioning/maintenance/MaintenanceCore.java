// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.maintenance;

import java.util.Collection;

/**
 * The strategy-neutral maintenance core (spec §6.1). Consumes normalized deltas
 * and incrementally recomputes partition membership for the <em>affected subtree
 * only</em> — never the whole model. It never references {@code EContentAdapter}
 * directly, so both change sources (§11.2) drive identical logic.
 *
 * <p>This is phase 1 (recompute) of the two-phase timing (§6.3); phase 2
 * (enforcement) happens at the commit boundary via {@code PartitionManager.save()}.
 */
public interface MaintenanceCore extends DeltaListener {

    /**
     * Record one delta and incrementally recompute the affected subtree's
     * membership (the eager, plain-path entry point).
     *
     * <p>Pseudo-code (dispatch of §6.2):
     * <pre>
     *   switch (delta.kind):
     *     CONTAINMENT_ADD:
     *       if strategy.isFragmenting(delta.feature): markNewFragmentRoot(delta.object)
     *       else:                                     assign(delta.object, partitionOf(container))
     *     CONTAINMENT_REMOVE:
     *       if wasFragmentRoot(delta.object): markPartitionOrphaned(delta.object)
     *     MOVE:
     *       if crossesBoundary(delta): reHome(delta.object); markProxyRewrite(delta.object)
     *     CROSS_REFERENCE_SET / _UNSET:
     *       reconcileReferenceProxy(delta.object, delta.feature, delta.relatedContainer)
     * </pre>
     */
    @Override
    void onDelta(PartitionDelta delta);

    /**
     * Record a batch of deltas (the transaction-path entry point). Equivalent to
     * recomputing once over the deduped set at the commit boundary (§6.1).
     */
    void onBatch(Collection<PartitionDelta> batch);

    /**
     * The membership changes accumulated since the last enforcement — consumed by
     * {@code PartitionManager.save()} to create/delete/re-home partitions and
     * rewrite proxies (§6.3 enforcement phase).
     */
    boolean hasPendingReconciliation();
}
