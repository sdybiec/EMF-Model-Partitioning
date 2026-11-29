// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.observability;

import java.util.Comparator;
import java.util.List;

/**
 * A point-in-time snapshot of the partition manager's operational statistics
 * (spec §12), for performance tuning. Global counters plus per-partition rows.
 *
 * @param partitionCount     number of partitions
 * @param residentCount      partitions currently loaded in memory
 * @param totalFileBytes     total persisted size across partitions
 * @param resolves           inter-partition resolutions requested (boundary crossings)
 * @param resolveMisses      resolutions that had to load the target partition
 * @param saves              partition saves performed
 * @param partitionsCreated  partitions materialized over the manager's lifetime
 * @param partitionsDeleted  partitions deleted (orphaned/merged) over its lifetime
 * @param partitions         per-partition rows
 */
public record PartitioningStatistics(
        int partitionCount,
        int residentCount,
        long totalFileBytes,
        long resolves,
        long resolveMisses,
        long saves,
        long partitionsCreated,
        long partitionsDeleted,
        List<PartitionStat> partitions) {

    /** Fraction of resolutions served without a reload (the key tuning number). 1.0 if none. */
    public double cacheHitRatio() {
        return resolves == 0 ? 1.0 : (double) (resolves - resolveMisses) / resolves;
    }

    /** The {@code n} largest partitions by persisted size — split candidates if hot. */
    public List<PartitionStat> largestPartitions(int n) {
        return partitions.stream()
                .sorted(Comparator.comparingLong(PartitionStat::fileBytes).reversed())
                .limit(n)
                .toList();
    }

    /** The {@code n} most-accessed partitions — the hot set. */
    public List<PartitionStat> hottestPartitions(int n) {
        return partitions.stream()
                .sorted(Comparator.comparingLong(PartitionStat::accessCount).reversed())
                .limit(n)
                .toList();
    }
}
