// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

/**
 * What a write to a dead copy does: an object of a partition unloaded while the application kept a reference to it
 * ({@link StaleObjectException}). Set with {@code DefaultPartitionManager.setStaleWritePolicy}.
 */
public enum StaleWritePolicy {
    /**
     * Throw {@link StaleObjectException} on a write to an attribute, a containment or a one-way reference of a dead
     * copy (the default). Changes EMF itself makes to a dead copy's two-way references, keeping them consistent when a
     * live object changes the other end, are allowed: they are not the application's. So is, undetected, an
     * application's own write to a two-way reference held by a dead copy, which cannot be told from EMF's.
     */
    REJECT,
    /** Let the write change the dead copy and be lost, as EMF does. */
    IGNORE
}
