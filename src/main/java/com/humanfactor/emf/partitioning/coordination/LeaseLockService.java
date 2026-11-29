// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.coordination;

import java.time.Duration;

/**
 * Cross-host <b>pessimistic</b> locking via lease-based distributed locks (spec §13.5-2), for
 * when optimistic ETag retries (§13.5) are not enough — e.g. a hot partition edited from many
 * hosts. A lease is an exclusive, <b>time-bounded</b> hold on a key: only one holder across the
 * fleet owns it, and it auto-expires after its TTL so a crashed holder's lock frees itself
 * (no permanent deadlock). Backed by a coordination service (etcd/ZooKeeper/Redis) or, with
 * {@link ObjectStoreLeaseLockService}, by the object store itself.
 *
 * <p>Typical use brackets a pessimistic edit section:
 * <pre>
 *   try (Lease lease = locks.acquire(partitionId, Duration.ofSeconds(30), Duration.ofSeconds(5))) {
 *       // load, edit, and save the partition — no other host holds it
 *   }
 * </pre>
 */
public interface LeaseLockService {

    /**
     * Acquire an exclusive lease on {@code key}, valid for {@code ttl}, blocking up to
     * {@code wait} for a conflicting holder to release or expire.
     *
     * @throws LockUnavailableException if the lease is not acquired within {@code wait}
     */
    Lease acquire(String key, Duration ttl, Duration wait);

    /** An owned lease; {@link #close()} releases it. Renew before the TTL elapses for long holds. */
    interface Lease extends AutoCloseable {

        /** The locked key. */
        String key();

        /** Extend the lease by {@code ttl} from now. @throws LockUnavailableException if lost (expired/stolen). */
        void renew(Duration ttl);

        /** Whether this holder still owns a live (un-expired, un-stolen) lease. */
        boolean isValid();

        /** Release the lease (idempotent; a no-op if already lost). */
        @Override
        void close();
    }
}
