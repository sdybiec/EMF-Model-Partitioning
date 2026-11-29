// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.granularity;

/**
 * A metrics snapshot for one partition, feeding the adaptive-granularity
 * controller's detection signals (spec §14.2).
 *
 * @param objectCount   number of objects resident in the partition
 * @param byteSize      serialized size in bytes
 * @param contention    write-contention indicator (lock-wait or optimistic abort rate)
 * @param hotness       access/load frequency indicator
 * @param cohesion      internal co-access/cross-link density (0..1); high cohesion
 *                      means splitting would convert many intra-refs to proxies (§14.4)
 */
public record PartitionMetrics(
        long objectCount,
        long byteSize,
        double contention,
        double hotness,
        double cohesion) {
}
