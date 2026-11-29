// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.eviction;

/**
 * How the eviction manager treats a least-recently-used partition that has
 * unsaved changes (spec §7.3).
 */
public enum DirtyPolicy {

    /** Save the partition, then unload it (default). */
    SAVE_THEN_EVICT,

    /** Skip dirty partitions; only evict clean ones. */
    REFUSE_DIRTY,

    /** Unload immediately, discarding unsaved changes. */
    FORCE
}
