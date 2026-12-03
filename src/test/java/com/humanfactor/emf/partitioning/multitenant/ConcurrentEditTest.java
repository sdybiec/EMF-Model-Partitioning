// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.multitenant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.Partition;

/**
 * Hardening — <b>edits from many threads + maintenance recording</b> (spec §10.4, §6). With the plain-EMF change
 * source, an edit's notification records maintenance deltas on the editing thread. Several threads edit their own
 * models, each edit in an operation, as the thread contract asks (docs/adr/0013-one-thread-at-a-time.md): the
 * operations interleave one at a time, and every new fragment root any thread made is reconciled at the save.
 * Before 2.0, the threads edited with no operation, which the contract no longer allows.
 */
class ConcurrentEditTest {

    @TempDir
    Path tmp;

    private static final int MODELS = 4;
    private static final int ADDS_PER_MODEL = 25;

    @RepeatedTest(5)
    void concurrentEditsToDistinctModelsAllReconcile() throws Exception {
        MultiTenantModels models = new MultiTenantModels(URI.createFileURI(tmp.toString()));

        // Build every model, then partition each (maintenance attaches at the first
        // partition; building first keeps construction unobserved).
        List<EObject> libraries = new ArrayList<>();
        for (int i = 0; i < MODELS; i++) {
            libraries.add(models.buildModel("m" + i, 2));
        }
        libraries.forEach(lib -> models.mgr.partition(lib.eResource()));
        int before = models.mgr.partitions().size();

        // Each thread adds many branches to its OWN model's library, one operation at a time.
        CyclicBarrier start = new CyclicBarrier(MODELS);
        CountDownLatch done = new CountDownLatch(MODELS);
        List<Throwable> failures = new CopyOnWriteArrayList<>();
        for (int i = 0; i < MODELS; i++) {
            EObject library = libraries.get(i);
            String name = "m" + i;
            new Thread(() -> {
                try {
                    start.await();
                    for (int k = 0; k < ADDS_PER_MODEL; k++) {
                        try (var op = models.mgr.operation()) {
                            EObject branch = models.mm.create(models.mm.branch);
                            models.mm.setName(branch, name + "-extra" + k);
                            models.mm.add(library, models.mm.branches, branch);
                        }
                    }
                } catch (Throwable t) {
                    failures.add(t);
                } finally {
                    done.countDown();
                }
            }).start();
        }
        assertTrue(done.await(30, TimeUnit.SECONDS), "edits finished");
        assertTrue(failures.isEmpty(), "concurrent edits threw: " + failures);

        // Reconcile: every recorded new fragment root becomes a partition — none lost.
        models.mgr.save();

        int expected = before + MODELS * ADDS_PER_MODEL;
        assertEquals(expected, models.mgr.partitions().size(),
                "every concurrently-added branch was recorded and reconciled to a partition");
        long extras = models.mgr.partitions().stream()
                .map(Partition::root)
                .filter(root -> root.eClass() == models.mm.branch)
                .map(models.mm::getName)
                .filter(n -> n != null && n.contains("-extra"))
                .count();
        assertEquals(MODELS * ADDS_PER_MODEL, extras, "no added branch was dropped by a recording race");
    }
}
