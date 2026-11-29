// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.maintenance;

/**
 * Receives normalized deltas from a {@link DeltaSource} (spec §6.1).
 *
 * <p>The {@link MaintenanceCore} is the primary listener. Delivery cadence is the
 * source's concern: the plain change source calls {@link #onDelta} eagerly per
 * notification; the transaction change source calls it for each delta of a deduped
 * batch at the commit boundary.
 */
@FunctionalInterface
public interface DeltaListener {

    /** Handle one normalized change. */
    void onDelta(PartitionDelta delta);
}
