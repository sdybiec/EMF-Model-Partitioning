// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.eviction;

/**
 * How the eviction manager treats partitions with unsaved changes (spec §7.3). Whatever the policy, only the
 * eviction pass at the end of an operation ({@code DefaultEvictionManager.operation()}) evicts a changed
 * partition; every other pass, such as the one a load runs, evicts unchanged partitions only (since 2.0).
 */
public enum DirtyPolicy {

    /**
     * At the end of an operation, if unchanged partitions alone cannot bring residency within budget, save the
     * model (the partition manager's {@code save()}), then evict (default).
     */
    SAVE_THEN_EVICT,

    /** Never evict a changed partition: changed partitions stay resident until the application saves. */
    REFUSE_DIRTY,

    /**
     * At the end of an operation, evict changed partitions too, discarding their unsaved changes. A partition never
     * saved is kept: discarding it would lose the partition itself.
     */
    FORCE
}
