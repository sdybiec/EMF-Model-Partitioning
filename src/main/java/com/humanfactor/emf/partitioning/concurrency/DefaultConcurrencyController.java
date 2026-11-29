// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.concurrency;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

import com.humanfactor.emf.partitioning.core.Partition;

/**
 * Default {@link ConcurrencyController} (spec §10). Provides a per-partition
 * read/write lock (one writer, many readers — §10.1) and an optimistic version
 * stamp checked at save (§10.2). Different partitions use independent locks, so
 * writers on distinct partitions never contend.
 */
public final class DefaultConcurrencyController implements ConcurrencyController {

    private final Map<String, ReadWriteLock> locks = new ConcurrentHashMap<>();
    private final Map<String, Long> versions = new ConcurrentHashMap<>();

    @SuppressWarnings("unused")
    private volatile ConcurrencyPolicy policy = ConcurrencyPolicy.PESSIMISTIC;

    @Override
    public void configure(ConcurrencyPolicy policy) {
        this.policy = Objects.requireNonNull(policy, "policy");
    }

    @Override
    public LockHandle acquireRead(Partition partition) {
        Lock lock = lockFor(partition).readLock();
        lock.lock();
        return lock::unlock;
    }

    @Override
    public LockHandle acquireWrite(Partition partition) {
        Lock lock = lockFor(partition).writeLock();
        lock.lock();
        return lock::unlock;
    }

    @Override
    public long verifyAndBump(Partition partition, long expectedVersion) {
        // compute() is atomic per key, so the check-and-set cannot race.
        return versions.compute(partition.id(), (id, current) -> {
            long value = current == null ? 0L : current;
            if (value != expectedVersion) {
                throw new ConflictException("stale version for partition " + id
                        + ": expected " + expectedVersion + " but was " + value);
            }
            return value + 1;
        });
    }

    @Override
    public long currentVersion(Partition partition) {
        return versions.getOrDefault(partition.id(), 0L);
    }

    @Override
    public void forget(Partition partition) {
        versions.remove(partition.id());
        locks.remove(partition.id());
    }

    private ReadWriteLock lockFor(Partition partition) {
        return locks.computeIfAbsent(partition.id(), id -> new ReentrantReadWriteLock());
    }
}
