// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.multitenant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;
import com.humanfactor.emf.partitioning.uri.PartitionUriResolver;

/**
 * The manager can bound resident memory <b>automatically</b> once an eviction manager
 * is installed (spec §7.3): every partition materialized, loaded, or accessed is
 * accounted against the budget and eviction runs at each admission — no manual
 * {@code onMemoryPressure} call. Uses a fixed per-partition size so the byte-budget is
 * deterministic.
 */
class AutoEvictionTest {

    @TempDir
    Path tmp;

    private static final int BRANCHES = 4;   // 5 partitions per model
    private static final int BYTES_EACH = 100;

    /** Partitioning and navigating many models never exceeds the budget, with no manual call. */
    @Test
    void autoEvictionBoundsResidentOnLoad() {
        MultiTenantModels models = new MultiTenantModels(URI.createFileURI(tmp.toString()));
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setSizeEstimator(p -> BYTES_EACH);
        eviction.setResidentBudget(500); // 5 partitions
        models.mgr.installEviction(eviction);

        // Partition four models (20 partitions) — resident stays within budget throughout.
        for (int i = 0; i < 4; i++) {
            models.mgr.partition(models.buildModel("m" + i, BRANCHES).eResource());
            assertTrue(loaded(models) <= 5, "resident bounded after partitioning m" + i);
        }
        assertEquals(5, loaded(models), "resident sits at the budget, not the whole fleet");

        // Navigate an evicted partition: it reloads, and eviction keeps the cap.
        Partition evicted = models.mgr.partitions().stream()
                .filter(p -> !p.isLoaded()).findFirst().orElseThrow();
        PartitionUriResolver resolver = new DefaultPartitionUriResolver(models.base);
        EObject reloaded = models.mgr.resolve(resolver.proxyUri(evicted.id(), evicted.id()));
        assertFalse(reloaded.eIsProxy(), "evicted partition transparently reloaded");
        assertTrue(loaded(models) <= 5, "cap held after an on-demand reload");
    }

    /** A low-water mark frees down past the budget, leaving headroom (hysteresis). */
    @Test
    void lowWaterMarkFreesHeadroom() {
        MultiTenantModels models = new MultiTenantModels(URI.createFileURI(tmp.toString()));
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setSizeEstimator(p -> BYTES_EACH);
        eviction.setResidentBudget(500); // high-water: 5 partitions
        eviction.setLowWaterMark(300);   // free down to 3 when triggered
        models.mgr.installEviction(eviction);

        models.mgr.partition(models.buildModel("m0", BRANCHES).eResource()); // 5 resident (== budget, no trigger)
        assertEquals(5, loaded(models), "at the budget, hysteresis has not triggered");

        models.mgr.partition(models.buildModel("m1", BRANCHES).eResource()); // crosses budget → frees to low-water
        assertEquals(3, loaded(models), "crossing the budget freed down to the low-water mark");
    }

    /** Releasing and deleting models keeps eviction accounting consistent. */
    @Test
    void releaseAndDeleteForgetFromEviction() {
        MultiTenantModels models = new MultiTenantModels(URI.createFileURI(tmp.toString()));
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setSizeEstimator(p -> BYTES_EACH);
        eviction.setResidentBudget(1000); // 10 partitions — both models fit
        models.mgr.installEviction(eviction);

        EObject m0 = models.buildModel("m0", BRANCHES);
        EObject m1 = models.buildModel("m1", BRANCHES);
        models.mgr.partition(m0.eResource());
        models.mgr.partition(m1.eResource());
        assertEquals(10, loaded(models), "both models resident under the budget");

        Partition m0Root = models.mgr.partitionOf(m0);
        models.mgr.releaseModel(m0Root); // forgets m0 from eviction
        models.mgr.deleteModel(models.mgr.partitionOf(m1));

        assertEquals(0, models.mgr.partitions().size(), "everything torn down cleanly");

        // A fresh model still gets its full resident share — no phantom load left behind.
        models.mgr.partition(models.buildModel("m2", BRANCHES).eResource());
        assertEquals(5, loaded(models), "new model fully resident; eviction was not skewed by forgotten models");
    }

    private static int loaded(MultiTenantModels models) {
        return (int) models.mgr.partitions().stream().filter(Partition::isLoaded).count();
    }
}
