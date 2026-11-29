// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.store;

import static java.time.Duration.ZERO;
import static java.time.Duration.ofMillis;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

import com.humanfactor.emf.partitioning.coordination.LeaseLockService;
import com.humanfactor.emf.partitioning.coordination.LeaseLockService.Lease;
import com.humanfactor.emf.partitioning.coordination.LockUnavailableException;
import com.humanfactor.emf.partitioning.coordination.ObjectStoreLeaseLockService;

/**
 * A distributed lease lock built on the object store itself (spec §13.5-2): acquire/steal/release
 * via conditional PUT, exercised over the in-memory S3 with an injectable clock — no separate
 * coordination service.
 */
class ObjectStoreLeaseLockTest {

    private final InMemoryS3Api s3 = new InMemoryS3Api("tessera");
    private final AtomicLong clock = new AtomicLong(0);
    private final LeaseLockService host1 = new ObjectStoreLeaseLockService(s3, "locks", "host1", clock::get);
    private final LeaseLockService host2 = new ObjectStoreLeaseLockService(s3, "locks", "host2", clock::get);

    @Test
    void mutualExclusionOverTheObjectStore() {
        Lease l1 = host1.acquire("partition-A", ofMillis(10_000), ZERO);
        assertThrows(LockUnavailableException.class, () -> host2.acquire("partition-A", ofMillis(10_000), ZERO));

        l1.close();
        try (Lease l2 = host2.acquire("partition-A", ofMillis(10_000), ZERO)) {
            assertEquals("partition-A", l2.key(), "released via delete → another host acquires");
        }
    }

    @Test
    void expiredLockIsStolenViaConditionalPut() {
        Lease l1 = host1.acquire("partition-A", ofMillis(10_000), ZERO);
        assertTrue(l1.isValid());

        clock.set(10_001); // past TTL
        Lease l2 = host2.acquire("partition-A", ofMillis(10_000), ZERO); // If-Match steal of the expired object
        assertFalse(l1.isValid(), "the old holder is invalidated by the steal");
        assertThrows(LockUnavailableException.class, () -> l1.renew(ofMillis(1_000)),
                "renew's If-Match fails after the object was stolen");
        l2.close();
    }
}
