// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.concurrency;

import com.humanfactor.emf.partitioning.core.Partition;

/**
 * Coordinates concurrent access to partitions (spec §10). Serializes structural
 * mutation per partition and supports both pessimistic locking and optimistic
 * version checking, selected by {@link ConcurrencyPolicy}.
 *
 * <p>It also coordinates with eviction so a partition is never unloaded while
 * another thread resolves into it (§10.4).
 */
public interface ConcurrencyController {

    /** Choose the concurrency model. */
    void configure(ConcurrencyPolicy policy);

    /** Acquire a shared read lock on {@code partition} (PESSIMISTIC); many readers may share. */
    LockHandle acquireRead(Partition partition);

    /** Acquire an exclusive write lock on {@code partition} (PESSIMISTIC). */
    LockHandle acquireWrite(Partition partition);

    /**
     * Optimistic check-and-set at save (§10.2): if the current version equals
     * {@code expectedVersion}, bump it and return the new value; otherwise reject.
     *
     * @return the new (bumped) version
     * @throws ConflictException if the current version differs from {@code expectedVersion}
     */
    long verifyAndBump(Partition partition, long expectedVersion);

    /** The current version stamp for {@code partition} (0 if never bumped). */
    long currentVersion(Partition partition);

    /**
     * Discard all state (version stamp and lock) for {@code partition} — called when
     * a partition is deleted or released so its bookkeeping does not leak, and so a
     * later re-attach starts a fresh optimistic epoch (§10.2, §10.5).
     */
    void forget(Partition partition);

    /** A held lock; {@link #release()} frees it. */
    interface LockHandle {
        void release();
    }
}
