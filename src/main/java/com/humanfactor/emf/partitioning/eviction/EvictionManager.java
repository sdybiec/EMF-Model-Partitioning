// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.eviction;

import com.humanfactor.emf.partitioning.core.Partition;

/**
 * Caps resident memory by unloading least-recently-used partitions (spec §7.3).
 * Unloading replaces a partition's objects with proxies, so later access
 * re-resolves without breaking live references.
 */
public interface EvictionManager {

    /** Resident-partition budget that drives eviction (count or estimated bytes). */
    void setResidentBudget(long budget);

    /** How to handle dirty LRU candidates. */
    void setDirtyPolicy(DirtyPolicy policy);

    /** Mark a partition most-recently-used. */
    void touch(Partition partition);

    /**
     * Pin a partition so it cannot be evicted — used while an active transaction
     * (or in-flight resolution) references it (§7.3, §11).
     */
    void pin(Partition partition);

    /** Release a pin. */
    void unpin(Partition partition);

    /**
     * Stop tracking {@code partition} entirely — called when it is released or deleted
     * so it no longer counts toward resident load or holds a stale reference (§7.3, §10.5).
     */
    void forget(Partition partition);

    /**
     * Run eviction until resident usage is within budget.
     *
     * <p>Pseudo-code (§7.3). A pass like this one, outside an operation's end, evicts only unchanged
     * partitions; changed ones leave memory at a save, or in the pass at the end of an operation
     * ({@code DefaultEvictionManager.operation()}), as the dirty policy says:
     * <pre>
     *   while (resident &gt; budget):
     *     p = lruCandidateSkipping(pinned, held, changed)
     *     if (p == null) break                       // nothing evictable
     *     unload(p)
     *   // only at the end of an operation, while still over budget:
     *   switch (dirtyPolicy):
     *     SAVE_THEN_EVICT: save(); evict as above     // the partition manager's whole save
     *     REFUSE_DIRTY:    nothing
     *     FORCE:           unload changed, stored partitions   // discards their changes
     * </pre>
     */
    void onMemoryPressure();
}
