// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.observability;

/**
 * A per-partition statistics row (spec §12). All fields are cheap to obtain and do
 * not require loading the partition: {@code fileBytes} comes from the filesystem,
 * {@code loaded}/{@code dirty}/{@code version} from resource state, and
 * {@code accessCount} from a counter.
 *
 * @param id           the partition (fragment-root) id
 * @param fileBytes    persisted size on disk, or -1 if not yet persisted
 * @param loaded       whether the partition is currently resident
 * @param dirty        whether it has unsaved changes
 * @param version      optimistic version stamp (§10.2)
 * @param accessCount  times this partition was resolved/accessed via the manager
 */
public record PartitionStat(
        String id,
        long fileBytes,
        boolean loaded,
        boolean dirty,
        long version,
        long accessCount) {
}
