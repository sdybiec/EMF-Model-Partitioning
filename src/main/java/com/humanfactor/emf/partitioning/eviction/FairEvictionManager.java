// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.eviction;

import java.util.Objects;
import java.util.function.Function;

import com.humanfactor.emf.partitioning.core.Partition;

/**
 * An {@link EvictionManager} that keeps eviction <em>fair across groups</em> —
 * typically one group per domain model when many models share a resident budget
 * (spec §7.3, §10.5). A plain global LRU lets a hot model push a cold model's
 * partitions out entirely, because the cold partitions sit at the LRU head; under
 * memory pressure the cold model can be starved to zero residency.
 *
 * <p>This manager guarantees each group a <em>minimum resident floor</em>: the
 * {@code minResidentPerGroup} most-recently-used partitions of every group are
 * protected from eviction. Everything else is evicted in global LRU order exactly
 * as in {@link DefaultEvictionManager}. So a cold model always retains its floor,
 * while a hot model still yields its coldest partitions first.
 *
 * <p>Floors take priority over the (soft) resident budget: if protecting every
 * group's floor leaves the resident set above budget, eviction stops rather than
 * violate a floor. Size the budget for at least {@code groups × floor} to keep the
 * budget effective.
 *
 * <p>The group of a partition is supplied by a classifier (e.g. the model's
 * root-partition id) so grouping needs no object loading.
 */
public final class FairEvictionManager extends DefaultEvictionManager {

    private final Function<Partition, Object> groupOf;
    private long minResidentPerGroup;

    /**
     * @param groupClassifier maps a partition to its group key (its model); must
     *                        not load the partition
     */
    public FairEvictionManager(Function<Partition, Object> groupClassifier) {
        this.groupOf = Objects.requireNonNull(groupClassifier, "groupClassifier");
    }

    /** Each group keeps at least this many of its most-recently-used partitions resident. */
    public void setMinResidentPerGroup(long floor) {
        this.minResidentPerGroup = Math.max(0, floor);
    }

    @Override
    protected boolean isProtected(Partition partition) {
        if (minResidentPerGroup <= 0) {
            return false;
        }
        Object group = groupOf.apply(partition);
        // Protect the group's MRU floor: a partition is protected when fewer than
        // `floor` same-group partitions are more-recently-used than it. residentInLruOrder
        // runs LRU -> MRU, so entries after `partition` are the more-recent ones.
        long moreRecentInGroup = 0;
        boolean afterSelf = false;
        for (Partition p : residentInLruOrder()) {
            if (p.equals(partition)) {
                afterSelf = true;
                continue;
            }
            if (afterSelf && Objects.equals(groupOf.apply(p), group)) {
                moreRecentInGroup++;
                if (moreRecentInGroup >= minResidentPerGroup) {
                    return false; // enough fresher siblings exist; this one is evictable
                }
            }
        }
        return true; // within its group's most-recently-used floor
    }
}
