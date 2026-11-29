// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.eviction;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;

import com.humanfactor.emf.partitioning.core.Partition;

/**
 * An {@link EvictionManager} that divides one shared resident budget between groups
 * (typically one group per domain model) <em>proportionally to a weight</em> — a
 * generalization of {@link FairEvictionManager}'s equal per-group floor (spec §7.3,
 * §10.5). A higher-weight (more important, or busier) model keeps a larger resident
 * share; a lower-weight model yields its partitions first under memory pressure.
 *
 * <p>Each group's quota is {@code budget × weight(group) / Σ weight(active groups)},
 * expressed in the manager's budget unit (partition count by default, or bytes when a
 * size estimator is set — {@link DefaultEvictionManager#setSizeEstimator}). The group's
 * most-recently-used partitions are protected up to that quota; everything else is
 * evicted in global LRU order exactly as in {@link DefaultEvictionManager}. Because the
 * quota is accumulated with {@link #sizeOf}, weighting composes with both count and byte
 * budgets.
 *
 * <p>Quotas are recomputed against the currently-resident groups, so the live budget is
 * shared only among models that are actually in use.
 */
public final class WeightedEvictionManager extends DefaultEvictionManager {

    private final Function<Partition, Object> groupOf;
    private final ToDoubleFunction<Object> weightOf;

    /**
     * @param groupClassifier maps a partition to its group key (its model); must not load it
     * @param weightOf        the (non-negative) weight of a group key; larger keeps more resident
     */
    public WeightedEvictionManager(Function<Partition, Object> groupClassifier, ToDoubleFunction<Object> weightOf) {
        this.groupOf = Objects.requireNonNull(groupClassifier, "groupClassifier");
        this.weightOf = Objects.requireNonNull(weightOf, "weightOf");
    }

    @Override
    protected boolean isProtected(Partition partition) {
        Object group = groupOf.apply(partition);
        double quota = quotaFor(group);
        if (quota <= 0) {
            return false;
        }
        // Protect the group's most-recently-used partitions up to its quota: sum the
        // sizes of same-group partitions more-recently-used than this one (residentInLruOrder
        // runs LRU -> MRU, so entries after it are fresher). Protected while under quota.
        long moreRecentInGroup = 0;
        boolean afterSelf = false;
        for (Partition other : residentInLruOrder()) {
            if (other.equals(partition)) {
                afterSelf = true;
                continue;
            }
            if (afterSelf && Objects.equals(groupOf.apply(other), group)) {
                moreRecentInGroup += sizeOf(other);
                if (moreRecentInGroup >= quota) {
                    return false; // this partition is beyond the group's quota — evictable
                }
            }
        }
        return true;
    }

    /** The budget share for {@code group}, proportional to its weight among resident groups. */
    private double quotaFor(Object group) {
        double totalWeight = 0;
        Set<Object> seen = new HashSet<>();
        for (Partition resident : residentInLruOrder()) {
            Object g = groupOf.apply(resident);
            if (seen.add(g)) {
                totalWeight += Math.max(0, weightOf.applyAsDouble(g));
            }
        }
        if (totalWeight <= 0) {
            return 0;
        }
        return budget() * Math.max(0, weightOf.applyAsDouble(group)) / totalWeight;
    }
}
