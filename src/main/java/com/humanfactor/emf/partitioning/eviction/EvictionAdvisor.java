// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.eviction;

import com.humanfactor.emf.partitioning.core.Partition;

/**
 * An application's say in which partitions an eviction pass takes (ADR 0019): a partition it reports in use, such as
 * one an editor shows, is evicted only when the budget cannot be kept otherwise. Advice, not a veto: the budget still
 * holds, and pins and holds remain the way to keep a partition loaded whatever the budget.
 *
 * <p>Called once a pass for each partition the pass may evict, with the eviction manager's lock held: it must be
 * cheap, and must not call into the partition or eviction manager.
 *
 * @since 2.5.0
 */
@FunctionalInterface
public interface EvictionAdvisor {

    /** Whether the application is using {@code partition} now. */
    boolean inUse(Partition partition);
}
