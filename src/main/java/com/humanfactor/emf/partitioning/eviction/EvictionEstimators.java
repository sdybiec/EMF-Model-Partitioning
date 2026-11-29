// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.eviction;

import java.io.File;
import java.util.function.ToLongFunction;

import com.humanfactor.emf.partitioning.core.Partition;

/**
 * Ready-made partition size estimators for byte-budget eviction (spec §7.3), for use
 * with {@link DefaultEvictionManager#setSizeEstimator}.
 *
 * <p>These derive a partition's size from its persisted (on-disk) XMI file. On-disk
 * size is cheap and load-safe, but a <em>loaded</em> EMF model occupies noticeably more
 * heap than its serialized form (object headers, feature lists, adapters). So a
 * byte-<em>budget</em> should use {@link #heapBytes} with an expansion factor calibrated
 * for your metamodel — measure resident heap against on-disk bytes once and use that
 * ratio. Underestimating here is what lets a byte-budget silently overshoot.
 */
public final class EvictionEstimators {

    /**
     * A conservative default multiplier from on-disk XMI bytes to resident heap.
     * Loaded EMF graphs commonly occupy several times their serialized size; calibrate
     * for your metamodel rather than relying on this.
     */
    public static final double DEFAULT_EXPANSION_FACTOR = 4.0;

    private EvictionEstimators() {
    }

    /** Persisted (on-disk) size of a partition in bytes; {@code 0} if not yet persisted. */
    public static ToLongFunction<Partition> fileBytes() {
        return partition -> {
            String path = partition.resource().getURI().toFileString();
            if (path == null) {
                return 0L;
            }
            File file = new File(path);
            return file.exists() ? file.length() : 0L;
        };
    }

    /** Estimated resident heap = on-disk bytes × {@link #DEFAULT_EXPANSION_FACTOR}. */
    public static ToLongFunction<Partition> heapBytes() {
        return heapBytes(DEFAULT_EXPANSION_FACTOR);
    }

    /**
     * Estimated resident heap = on-disk bytes × {@code expansionFactor} (spec §7.3).
     * Calibrate {@code expansionFactor} for your metamodel.
     */
    public static ToLongFunction<Partition> heapBytes(double expansionFactor) {
        if (expansionFactor <= 0) {
            throw new IllegalArgumentException("expansionFactor must be positive: " + expansionFactor);
        }
        ToLongFunction<Partition> onDisk = fileBytes();
        return partition -> (long) (onDisk.applyAsLong(partition) * expansionFactor);
    }
}
