// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.coordination;

import static java.time.Duration.ZERO;
import static java.time.Duration.ofMillis;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;

import org.eclipse.emf.common.util.URI;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.coordination.LeaseLockService.Lease;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;

/**
 * Cross-host pessimistic lease locking (spec §13.5-2). Two services share one coordination
 * store but have distinct owner ids — modelling two hosts — and an injectable clock makes TTL
 * expiry and lock-stealing deterministic.
 */
class LeaseLockServiceTest {

    private final ConcurrentMap<String, InMemoryLeaseLockService.Held> shared = new ConcurrentHashMap<>();
    private final AtomicLong clock = new AtomicLong(0);
    private final LeaseLockService host1 = new InMemoryLeaseLockService(shared, "host1", clock::get);
    private final LeaseLockService host2 = new InMemoryLeaseLockService(shared, "host2", clock::get);

    @Test
    void oneHolderAtATimeAcrossHosts() {
        Lease l1 = host1.acquire("p", ofMillis(10_000), ZERO);
        assertThrows(LockUnavailableException.class, () -> host2.acquire("p", ofMillis(10_000), ZERO),
                "a second host cannot take a held lease");

        l1.close(); // release
        try (Lease l2 = host2.acquire("p", ofMillis(10_000), ZERO)) {
            assertEquals("p", l2.key(), "the lease frees on release");
        }
    }

    @Test
    void expiredLeaseIsStolenAndTheOldHolderIsInvalidated() {
        Lease l1 = host1.acquire("p", ofMillis(10_000), ZERO); // expires at t=10000
        assertThrows(LockUnavailableException.class, () -> host2.acquire("p", ofMillis(10_000), ZERO),
                "held and not yet expired");

        clock.set(10_001); // TTL elapsed — a crashed holder's lock frees itself
        Lease l2 = host2.acquire("p", ofMillis(10_000), ZERO);
        assertEquals("p", l2.key(), "another host takes the expired lease");
        assertFalse(l1.isValid(), "the original holder no longer owns it");
        assertThrows(LockUnavailableException.class, () -> l1.renew(ofMillis(1_000)),
                "a lost lease cannot be renewed");
        l2.close();
    }

    @Test
    void renewExtendsTheHold() {
        Lease l1 = host1.acquire("p", ofMillis(10_000), ZERO);
        clock.set(9_000);
        l1.renew(ofMillis(10_000)); // now expires at t=19000

        clock.set(11_000); // past the original TTL, within the renewed one
        assertThrows(LockUnavailableException.class, () -> host2.acquire("p", ofMillis(10_000), ZERO),
                "still held after renew");
        assertTrue(l1.isValid());
        l1.close();
    }

    @Test
    void managerLockPartitionAcquiresAndReleases(@TempDir Path tmp) {
        DefaultPartitionManager manager = new DefaultPartitionManager(URI.createFileURI(tmp.toString()));
        manager.installLockService(host1);

        try (var lease = manager.lockPartition("part-1", ofMillis(30_000), ZERO)) {
            assertEquals("part-1", lease.key());
            assertThrows(LockUnavailableException.class, () -> host2.acquire("part-1", ofMillis(1_000), ZERO),
                    "another host is locked out while the manager holds the partition");
        }
        host2.acquire("part-1", ofMillis(1_000), ZERO).close(); // released after the try-with-resources
    }
}
