// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.concurrency;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

class ConcurrencyTest {

    @TempDir
    Path tmp;

    @Test
    void staleOptimisticSaveIsRejected() {
        ConcurrencyController controller = new DefaultConcurrencyController();
        controller.configure(ConcurrencyPolicy.OPTIMISTIC);
        Partition partition = new FakePartition("agg-1");

        assertEquals(1L, controller.verifyAndBump(partition, 0L), "first writer bumps 0 -> 1");
        assertThrows(ConflictException.class, () -> controller.verifyAndBump(partition, 0L),
                "second writer with a stale expected version is rejected (§10.2)");
        assertEquals(1L, controller.currentVersion(partition), "version unchanged after conflict");
        assertEquals(2L, controller.verifyAndBump(partition, 1L), "retry with fresh version succeeds");
    }

    @Test
    void writersOnDistinctPartitionsProceedInParallel() throws InterruptedException {
        ConcurrencyController controller = new DefaultConcurrencyController();
        Partition p1 = new FakePartition("p1");
        Partition p2 = new FakePartition("p2");

        // Each thread takes its partition's write lock, then both must meet at the
        // barrier while still holding their locks. If distinct partitions shared a
        // lock, one would block before the barrier and the await would time out.
        CountDownLatch bothHoldingLocks = new CountDownLatch(2);
        AtomicInteger metAtBarrier = new AtomicInteger();

        Thread t1 = new Thread(writer(controller, p1, bothHoldingLocks, metAtBarrier));
        Thread t2 = new Thread(writer(controller, p2, bothHoldingLocks, metAtBarrier));
        t1.start();
        t2.start();
        t1.join(2000);
        t2.join(2000);

        assertEquals(2, metAtBarrier.get(),
                "both writers held their locks simultaneously (independent locks, §10.1)");
    }

    @Test
    void managerBumpsVersionOfDirtyPartitionsOnSave() {
        LibraryMetamodel mm = new LibraryMetamodel();
        URI base = URI.createFileURI(tmp.toString());

        DefaultPartitionManager mgr = new DefaultPartitionManager(base);
        mgr.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        mgr.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());

        Resource mono = mgr.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        EObject branchA = mm.create(mm.branch);
        mm.setName(branchA, "A");
        mm.add(library, mm.branches, branchA);
        mono.getContents().add(library);

        Partition root = mgr.partition(mono);
        Partition partitionA = mgr.partitionOf(branchA);
        assertEquals(1L, root.version(), "initial save bumped the root partition 0 -> 1");
        assertEquals(1L, partitionA.version(), "initial save bumped branch A 0 -> 1");

        // Edit only the root partition (add another branch), then save.
        EObject branchC = mm.create(mm.branch);
        mm.setName(branchC, "C");
        mm.add(library, mm.branches, branchC);
        mgr.save();

        assertEquals(2L, root.version(), "root partition was dirty -> version bumped again");
        assertEquals(1L, partitionA.version(), "untouched branch A was not re-saved or bumped");
    }

    // --- helpers ------------------------------------------------------------

    private static Runnable writer(ConcurrencyController controller, Partition partition,
                                   CountDownLatch bothHoldingLocks, AtomicInteger metAtBarrier) {
        return () -> {
            ConcurrencyController.LockHandle handle = controller.acquireWrite(partition);
            try {
                bothHoldingLocks.countDown();
                if (bothHoldingLocks.await(1, TimeUnit.SECONDS)) {
                    metAtBarrier.incrementAndGet();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                handle.release();
            }
        };
    }

    /** Minimal {@link Partition} for exercising the controller in isolation. */
    private record FakePartition(String id) implements Partition {
        @Override
        public String modelId() {
            return id;
        }

        @Override
        public Resource resource() {
            return null;
        }

        @Override
        public EObject root() {
            return null;
        }

        @Override
        public boolean isLoaded() {
            return false;
        }

        @Override
        public boolean isDirty() {
            return false;
        }

        @Override
        public long version() {
            return 0L;
        }
    }
}
