// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

/**
 * What a write to a dead copy does: an object of a partition unloaded while the application kept a reference to it
 * ({@link StaleObjectException}). Set with {@code DefaultPartitionManager.setStaleWritePolicy}.
 */
public enum StaleWritePolicy {
    /**
     * Throw {@link StaleObjectException} on a write to an attribute or a containment of a dead copy (the default).
     * Changes EMF itself makes to a dead copy's non-containment references, keeping a two-way reference consistent
     * when a live object changes its end, are allowed: they are not the application's.
     */
    REJECT,
    /** Let the write change the dead copy and be lost, as EMF does. */
    IGNORE
}
