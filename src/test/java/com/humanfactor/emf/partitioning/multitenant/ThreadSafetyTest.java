// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.multitenant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;
import com.humanfactor.emf.partitioning.uri.PartitionUriResolver;

/**
 * Category 3 — <b>manager thread-safety</b> for a server serving many models from
 * one {@code ResourceSet} on many threads. Structural operations (partitioning a
 * model), proxy resolution (which triggers lazy loads), and statistics snapshots
 * must be safe to call concurrently, since both the manager's bookkeeping and
 * EMF's {@code ResourceSet} are otherwise not thread-safe.
 */
class ThreadSafetyTest {

    @TempDir
    Path tmp;

    private static final int MODELS = 8;
    private static final int BRANCHES = 3;

    /** Partitioning distinct models from many threads must not lose or corrupt partitions. */
    @Test
    void concurrentPartitionOfDistinctModelsIsConsistent() throws Exception {
        MultiTenantModels models = new MultiTenantModels(URI.createFileURI(tmp.toString()));

        // Build every monolith single-threaded first (EMF construction is not our concern here).
        List<EObject> roots = new ArrayList<>();
        for (int i = 0; i < MODELS; i++) {
            roots.add(models.buildModel("m" + i, BRANCHES));
        }

        List<Throwable> failures = new CopyOnWriteArrayList<>();
        runConcurrently(MODELS, i -> {
            try {
                models.mgr.partition(roots.get(i).eResource());
            } catch (Throwable t) {
                failures.add(t);
            }
        });

        assertTrue(failures.isEmpty(), "concurrent partition() threw: " + failures);
        int expected = MultiTenantModels.partitionsPerModel(BRANCHES) * MODELS;
        Set<String> ids = new java.util.HashSet<>();
        models.mgr.partitions().forEach(p -> ids.add(p.id()));
        assertEquals(expected, models.mgr.partitions().size(), "no partitions lost to a data race");
        assertEquals(expected, ids.size(), "no duplicate/overwritten partition ids");
    }

    /** Resolving proxies into different models from many threads must be safe and correct. */
    @Test
    void concurrentResolveAcrossModelsIsThreadSafe() throws Exception {
        URI base = URI.createFileURI(tmp.toString());
        MultiTenantModels models = new MultiTenantModels(base);
        for (int i = 0; i < MODELS; i++) {
            models.mgr.partition(models.buildModel("m" + i, BRANCHES).eResource());
        }
        models.mgr.save();

        // Map each non-root branch partition id to its expected branch name, then evict.
        Map<String, String> expectedName = new HashMap<>();
        Set<String> rootIds = new java.util.HashSet<>();
        for (Partition p : models.mgr.partitions()) {
            if (p.root().eClass() == models.mm.library) {
                rootIds.add(p.id());
            }
        }
        for (Partition p : models.mgr.partitions()) {
            if (!rootIds.contains(p.id())) {
                expectedName.put(p.id(), models.mm.getName(p.root()));
            }
        }
        for (Partition p : models.mgr.partitions()) {
            p.resource().unload(); // cold: every resolve is a real load
        }

        PartitionUriResolver resolver = new DefaultPartitionUriResolver(base);
        List<String> branchIds = new ArrayList<>(expectedName.keySet());
        Map<String, String> observed = new ConcurrentHashMap<>();
        List<Throwable> failures = new CopyOnWriteArrayList<>();

        runConcurrently(branchIds.size(), i -> {
            try {
                String id = branchIds.get(i);
                EObject resolved = models.mgr.resolve(resolver.proxyUri(id, id));
                assertFalse(resolved.eIsProxy());
                observed.put(id, models.mm.getName(resolved));
            } catch (Throwable t) {
                failures.add(t);
            }
        });

        assertTrue(failures.isEmpty(), "concurrent resolve threw: " + failures);
        assertEquals(expectedName, observed, "every branch resolved to the right model's data");
    }

    /** Taking statistics snapshots while another thread mutates the model must not throw. */
    @Test
    void snapshotsDuringStructuralChurnDoNotThrow() throws Exception {
        MultiTenantModels models = new MultiTenantModels(URI.createFileURI(tmp.toString()));
        models.mgr.partition(models.buildModel("seed", BRANCHES).eResource());

        List<Throwable> failures = new CopyOnWriteArrayList<>();
        AtomicBoolean writerDone = new AtomicBoolean(false);

        Thread writer = new Thread(() -> {
            try {
                for (int i = 0; i < MODELS; i++) {
                    models.mgr.partition(models.buildModel("churn" + i, BRANCHES).eResource());
                }
            } catch (Throwable t) {
                failures.add(t);
            } finally {
                writerDone.set(true);
            }
        });
        Thread reader = new Thread(() -> {
            try {
                while (!writerDone.get()) {
                    models.mgr.statistics();
                    models.mgr.partitions().forEach(Partition::id);
                }
            } catch (Throwable t) {
                failures.add(t);
            }
        });

        writer.start();
        reader.start();
        writer.join(10_000);
        reader.join(10_000);

        assertTrue(failures.isEmpty(), "concurrent snapshot/mutation threw: " + failures);
        assertTrue(writerDone.get(), "writer finished");
    }

    /** Run {@code n} tasks concurrently, all released from a barrier for maximum overlap. */
    private static void runConcurrently(int n, java.util.function.IntConsumer task) throws Exception {
        CyclicBarrier start = new CyclicBarrier(n);
        CountDownLatch done = new CountDownLatch(n);
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            final int index = i;
            Thread t = new Thread(() -> {
                try {
                    start.await();
                    task.accept(index);
                } catch (Exception e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
            threads.add(t);
            t.start();
        }
        assertTrue(done.await(30, TimeUnit.SECONDS), "tasks did not finish in time");
        for (Thread t : threads) {
            t.join(1000);
        }
    }
}
