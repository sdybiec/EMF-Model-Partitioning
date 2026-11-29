// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.granularity;

import com.humanfactor.emf.partitioning.core.Partition;

/**
 * Optional adaptive-granularity controller (spec §14). Watches per-partition
 * metrics and, with hysteresis, splits partitions that grew hot/large and merges
 * ones that cooled. <b>Off by default.</b>
 */
public interface GranularityController {

    /** Enable/disable adaptive re-partitioning (default: disabled, §14). */
    void setEnabled(boolean enabled);

    /** Record the latest metrics snapshot for a partition (§14.2). */
    void observe(Partition partition, PartitionMetrics metrics);

    /**
     * Decide what, if anything, to do with {@code partition} — <em>without</em>
     * applying it.
     *
     * <p>Pseudo-code (§14.4, size gated by cohesion, with anti-thrash):
     * <pre>
     *   if (!enabled || inCooldown(partition)) return NONE
     *   m = latestMetrics(partition)
     *   if (m.byteSize &gt; splitThreshold &amp;&amp; m.cohesion &lt; cohesionCeiling):
     *       return SPLIT            // large AND separable
     *   if (m.byteSize &lt; mergeThreshold):   // dead band: mergeThreshold &lt; splitThreshold
     *       return MERGE
     *   return NONE
     * </pre>
     */
    RepartitionAction evaluate(Partition partition);

    /**
     * Apply a decided action via the existing move + Layer-2 commit under locking,
     * using copy-on-write (§14.5). Records a cooldown to prevent thrashing.
     */
    void apply(Partition partition, RepartitionAction action);
}
