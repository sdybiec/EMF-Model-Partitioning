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
     * Optimistic check at save (§10.2).
     *
     * <p>Pseudo-code:
     * <pre>
     *   current = store.versionToken(partition)
     *   if (current != expectedVersion) throw new ConflictException(...)
     *   store.bumpVersion(partition)                 // n → n+1
     * </pre>
     *
     * @throws ConflictException if the on-disk version differs from {@code expectedVersion}
     */
    void verifyAndBump(Partition partition, long expectedVersion);

    /** A held lock; {@link #release()} frees it. */
    interface LockHandle {
        void release();
    }
}
