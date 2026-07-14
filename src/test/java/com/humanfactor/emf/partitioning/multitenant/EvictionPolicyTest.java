package com.humanfactor.emf.partitioning.multitenant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.eviction.EvictionManager;
import com.humanfactor.emf.partitioning.eviction.WeightedEvictionManager;

/**
 * Extends category 4 (eviction fairness) with two composable policies built on the
 * {@code DefaultEvictionManager} extension points (spec §7.3, §10.5): <b>weighted
 * per-model quotas</b> (via the {@code isProtected} hook) and <b>byte-budgets</b>
 * (via the size estimator), including their composition.
 */
class EvictionPolicyTest {

    @TempDir
    Path tmp;

    private static final int BRANCHES = 4;     // 5 partitions per model
    private static final List<String> NAMES = List.of("m0", "m1", "m2");
    private static final int BYTES_EACH = 100;

    /** A shared budget is divided between models in proportion to their weight. */
    @Test
    void weightedQuotasDivideTheBudgetByWeight() {
        MultiTenantModels models = threeModels();
        Map<String, Double> weight = Map.of("m0", 3.0, "m1", 2.0, "m2", 1.0); // Σ = 6

        WeightedEvictionManager eviction = new WeightedEvictionManager(
                p -> models.partitionToModel.get(p.id()),
                group -> weight.getOrDefault(group, 0.0));
        eviction.setResidentBudget(6); // quotas: m0=3, m1=2, m2=1
        eviction.setProtectRoots(false); // isolate the weighted quota from automatic root protection

        touchAll(models, eviction);
        eviction.onMemoryPressure();

        Map<String, Long> resident = residentByModel(models);
        assertEquals(3L, resident.getOrDefault("m0", 0L), "weight 3 → 3 resident");
        assertEquals(2L, resident.getOrDefault("m1", 0L), "weight 2 → 2 resident");
        assertEquals(1L, resident.getOrDefault("m2", 0L), "weight 1 → 1 resident");
        assertEquals(6, totalResident(models), "budget honored");
    }

    /** When every group's weight is zero, no quota protects anyone — the manager degrades to plain LRU. */
    @Test
    void zeroWeightsLeaveNoQuotaAndFallBackToLru() {
        MultiTenantModels models = threeModels();
        WeightedEvictionManager eviction = new WeightedEvictionManager(
                p -> models.partitionToModel.get(p.id()),
                group -> 0.0); // total weight 0 → every quota is 0 → nothing protected

        eviction.setResidentBudget(7);
        eviction.setProtectRoots(false);

        touchAll(models, eviction);
        eviction.onMemoryPressure();

        assertEquals(7, totalResident(models), "trimmed straight to the budget with no quota protection");
    }

    /** A byte-budget evicts by summed size, not partition count. */
    @Test
    void byteBudgetEvictsBySize() {
        MultiTenantModels models = threeModels(); // 15 partitions
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setSizeEstimator(p -> BYTES_EACH);
        eviction.setResidentBudget(350); // 350 bytes → 3 partitions (300 ≤ 350 < 400)

        touchAll(models, eviction);
        eviction.onMemoryPressure();

        assertEquals(3, totalResident(models), "resident trimmed to the byte budget, not a count of 350");
        assertTrue((long) totalResident(models) * BYTES_EACH <= 350, "within the byte budget");
    }

    /** Weighting composes with a byte-budget: quotas are shares of the byte budget. */
    @Test
    void weightedByteBudgetComposes() {
        MultiTenantModels models = threeModels();
        Map<String, Double> weight = Map.of("m0", 3.0, "m1", 2.0, "m2", 1.0);

        WeightedEvictionManager eviction = new WeightedEvictionManager(
                p -> models.partitionToModel.get(p.id()),
                group -> weight.getOrDefault(group, 0.0));
        eviction.setSizeEstimator(p -> BYTES_EACH);
        eviction.setResidentBudget(600); // 600 bytes: quotas m0=300B(3), m1=200B(2), m2=100B(1)
        eviction.setProtectRoots(false); // isolate the weighted byte quota from automatic root protection

        touchAll(models, eviction);
        eviction.onMemoryPressure();

        Map<String, Long> resident = residentByModel(models);
        assertEquals(3L, resident.getOrDefault("m0", 0L));
        assertEquals(2L, resident.getOrDefault("m1", 0L));
        assertEquals(1L, resident.getOrDefault("m2", 0L));
        assertEquals(600, (long) totalResident(models) * BYTES_EACH, "resident bytes == budget");
    }

    // --- fixture / helpers --------------------------------------------------

    private MultiTenantModels threeModels() {
        MultiTenantModels models = new MultiTenantModels(URI.createFileURI(tmp.toString()));
        Map<String, EObject> roots = new HashMap<>();
        for (String name : NAMES) {
            roots.put(name, models.buildModel(name, BRANCHES));
        }
        for (String name : NAMES) {
            models.partitionModel(name, roots.get(name));
        }
        return models;
    }

    private void touchAll(MultiTenantModels models, EvictionManager eviction) {
        for (Partition p : models.mgr.partitions()) {
            eviction.touch(p);
        }
    }

    private static Map<String, Long> residentByModel(MultiTenantModels models) {
        Map<String, Long> resident = new HashMap<>();
        for (Partition p : models.mgr.partitions()) {
            if (p.isLoaded()) {
                resident.merge(models.partitionToModel.get(p.id()), 1L, Long::sum);
            }
        }
        return resident;
    }

    private static int totalResident(MultiTenantModels models) {
        return (int) models.mgr.partitions().stream().filter(Partition::isLoaded).count();
    }
}
