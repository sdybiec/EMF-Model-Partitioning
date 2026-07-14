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
import com.humanfactor.emf.partitioning.eviction.FairEvictionManager;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;
import com.humanfactor.emf.partitioning.uri.PartitionUriResolver;

/**
 * Category 4 — <b>eviction fairness across models</b> sharing one resident budget
 * (spec §7.3, §10.5). A plain global LRU lets a hot model evict a cold model's
 * partitions to zero; {@link FairEvictionManager} guarantees each model a resident
 * floor so no model is starved.
 *
 * <p>Setup: three models of five partitions each (root + four branches), touched
 * coldest-first (m3, then m2, then m1) so m1 is hottest and m3 coldest.
 */
class EvictionFairnessTest {

    @TempDir
    Path tmp;

    private static final int BRANCHES = 4;         // 5 partitions per model
    private static final int PER_MODEL = 5;
    private static final List<String> NAMES = List.of("m1", "m2", "m3");

    /** The gap: a plain global LRU starves the coldest model to zero residency. */
    @Test
    void globalLruStarvesAColdModel() {
        MultiTenantModels models = threeModels();
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(7);

        touchColdestFirst(models, eviction);
        eviction.onMemoryPressure();

        Map<String, Long> resident = residentByModel(models);
        assertEquals(0L, resident.getOrDefault("m3", 0L), "the coldest model is evicted entirely");
        assertEquals(PER_MODEL, resident.getOrDefault("m1", 0L), "the hot model keeps all its partitions");
        assertEquals(7, totalResident(models), "trimmed to budget");
    }

    /** With no floor set (the default), the fairness manager degrades to plain LRU — no group is protected. */
    @Test
    void withoutAFloorFairEvictionIsPlainLru() {
        MultiTenantModels models = threeModels();
        FairEvictionManager eviction = new FairEvictionManager(p -> models.partitionToModel.get(p.id()));
        eviction.setResidentBudget(7);
        eviction.setProtectRoots(false);
        // deliberately no setMinResidentPerGroup → floor stays 0 → isProtected always false

        touchColdestFirst(models, eviction);
        eviction.onMemoryPressure();

        Map<String, Long> resident = residentByModel(models);
        assertEquals(0L, resident.getOrDefault("m3", 0L), "with no floor, the coldest model starves just like global LRU");
        assertEquals(PER_MODEL, resident.getOrDefault("m1", 0L), "the hot model keeps all its partitions");
        assertEquals(7, totalResident(models), "trimmed to budget");
    }

    /** The fix: a per-model floor keeps every model at least {@code floor} resident. */
    @Test
    void fairEvictionKeepsEachModelAFloor() {
        MultiTenantModels models = threeModels();
        FairEvictionManager eviction = new FairEvictionManager(p -> models.partitionToModel.get(p.id()));
        eviction.setResidentBudget(7);
        eviction.setProtectRoots(false); // isolate the fairness floor from automatic root protection
        eviction.setMinResidentPerGroup(2);

        touchColdestFirst(models, eviction);
        eviction.onMemoryPressure();

        Map<String, Long> resident = residentByModel(models);
        for (String name : NAMES) {
            assertTrue(resident.getOrDefault(name, 0L) >= 2,
                    name + " kept its floor (was " + resident.getOrDefault(name, 0L) + ")");
        }
        // Hot model still yields its coldest partitions; total stays within budget.
        assertEquals(7, totalResident(models), "budget honored once every floor is met");
        assertTrue(resident.get("m1") > resident.get("m3"), "the hot model still keeps more than the cold one");
    }

    /** Floors take priority over the budget when they cannot all fit under it. */
    @Test
    void floorsWinWhenBudgetTooSmallForEveryFloor() {
        MultiTenantModels models = threeModels();
        FairEvictionManager eviction = new FairEvictionManager(p -> models.partitionToModel.get(p.id()));
        eviction.setResidentBudget(1);          // far below groups × floor
        eviction.setProtectRoots(false); // isolate the fairness floor from automatic root protection
        eviction.setMinResidentPerGroup(2);

        touchColdestFirst(models, eviction);
        eviction.onMemoryPressure();

        Map<String, Long> resident = residentByModel(models);
        for (String name : NAMES) {
            assertEquals(2L, resident.getOrDefault(name, 0L), name + " retained exactly its floor");
        }
        assertEquals(6, totalResident(models), "floors (3×2) are preserved even above the budget of 1");
    }

    /** Fairness composes with pinning, and an evicted partition still reloads on access. */
    @Test
    void fairEvictionHonorsPinsAndReloads() {
        MultiTenantModels models = threeModels();
        FairEvictionManager eviction = new FairEvictionManager(p -> models.partitionToModel.get(p.id()));
        eviction.setResidentBudget(3);
        eviction.setMinResidentPerGroup(1);

        // Pin a cold-model partition that its floor would not otherwise protect.
        Partition pinned = models.mgr.partitions().stream()
                .filter(p -> "m3".equals(models.partitionToModel.get(p.id())))
                .findFirst().orElseThrow();
        eviction.pin(pinned);

        touchColdestFirst(models, eviction);
        eviction.onMemoryPressure();

        assertTrue(pinned.isLoaded(), "pinned partition never evicted, regardless of fairness");
        for (String name : NAMES) {
            assertTrue(residentByModel(models).getOrDefault(name, 0L) >= 1, name + " kept its floor");
        }

        // Reload an evicted partition through the manager — content intact (§7.3).
        Partition evicted = models.mgr.partitions().stream()
                .filter(p -> !p.isLoaded())
                .findFirst().orElseThrow();
        PartitionUriResolver resolver = new DefaultPartitionUriResolver(models.base);
        EObject reloaded = models.mgr.resolve(resolver.proxyUri(evicted.id(), evicted.id()));
        assertTrue(evicted.isLoaded(), "access re-resolved the evicted partition");
        assertTrue(reloaded != null && !reloaded.eIsProxy(), "reloaded to a real object");
    }

    // --- fixture / helpers --------------------------------------------------

    private MultiTenantModels threeModels() {
        MultiTenantModels models = new MultiTenantModels(URI.createFileURI(tmp.toString()));
        // Build every monolith before partitioning any, so maintenance never
        // observes another model's construction.
        Map<String, EObject> roots = new HashMap<>();
        for (String name : NAMES) {
            roots.put(name, models.buildModel(name, BRANCHES));
        }
        for (String name : NAMES) {
            models.partitionModel(name, roots.get(name));
        }
        return models;
    }

    /** Touch m3's partitions, then m2's, then m1's — so m1 is MRU and m3 LRU. */
    private void touchColdestFirst(MultiTenantModels models, EvictionManager eviction) {
        for (String name : List.of("m3", "m2", "m1")) {
            for (Partition p : models.mgr.partitions()) {
                if (name.equals(models.partitionToModel.get(p.id()))) {
                    eviction.touch(p);
                }
            }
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

    private static long totalResident(MultiTenantModels models) {
        return models.mgr.partitions().stream().filter(Partition::isLoaded).count();
    }
}
