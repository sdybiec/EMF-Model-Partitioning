// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.concurrency;

/**
 * Selects the concurrency model (spec §10.3).
 */
public enum ConcurrencyPolicy {

    /** Per-partition locking: one writer, many readers (§10.1). */
    PESSIMISTIC,

    /** Version stamp per partition; conflict detected at save (§10.2). */
    OPTIMISTIC,

    /** Locks for hot partitions, version stamps elsewhere (§10.3). */
    HYBRID
}
