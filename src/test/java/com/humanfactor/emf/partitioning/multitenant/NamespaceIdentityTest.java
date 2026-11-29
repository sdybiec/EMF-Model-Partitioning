// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.multitenant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.Partition;

/**
 * Category 2 — <b>namespace &amp; identity separation</b> for many models in one
 * {@code ResourceSet}. Distinct models must map to distinct partition files, must
 * never resolve into one another, and a fragment-root id collision across models
 * must be rejected rather than silently overwriting a file.
 */
class NamespaceIdentityTest {

    @TempDir
    Path tmp;

    /** Two independent models get disjoint partition files and disjoint ids. */
    @Test
    void distinctModelsGetDistinctPartitionFiles() {
        MultiTenantModels models = new MultiTenantModels(URI.createFileURI(tmp.toString()));
        EObject m1 = models.buildModel("m1", 3);
        EObject m2 = models.buildModel("m2", 3);
        models.mgr.partition(m1.eResource());
        models.mgr.partition(m2.eResource());

        Set<String> ids = new HashSet<>();
        for (Partition p : models.mgr.partitions()) {
            assertTrue(ids.add(p.id()), "partition id " + p.id() + " must be unique across models");
        }
        int expected = MultiTenantModels.partitionsPerModel(3) * 2;
        assertEquals(expected, ids.size(), "each model contributed its own partitions");

        File dir = new File(tmp.toFile(), "partitions");
        File[] files = dir.listFiles((d, n) -> n.endsWith(".xmi"));
        assertEquals(expected, files == null ? 0 : files.length,
                "one distinct file per partition — no cross-model file collision");
    }

    /**
     * Two models that mint the same fragment-root id would map to the same
     * {@code partitions/{id}.xmi} file. That must be rejected fail-fast, not
     * silently overwrite the first model's data.
     */
    @Test
    void collidingFragmentRootIdAcrossModelsIsRejected() {
        MultiTenantModels models = new MultiTenantModels(URI.createFileURI(tmp.toString()));
        EObject m1 = models.buildModel("m1", 2);
        EObject m2 = models.buildModel("m2", 2);

        // Force both model roots to the same persisted id.
        models.forceId(m1, "collision-root");
        models.forceId(m2, "collision-root");

        models.mgr.partition(m1.eResource());
        assertThrows(IllegalStateException.class, () -> models.mgr.partition(m2.eResource()),
                "a duplicate fragment-root id across models must be rejected, not overwrite the file");
    }

    /**
     * The reverse-reference index is a single shared file, but it is keyed by
     * (globally unique) object id — so re-homing an object in one model must only
     * touch that model's referrers, never another model's partitions.
     */
    @Test
    void reHomingInOneModelLeavesAnotherModelsReferrersUntouched() {
        MultiTenantModels models = new MultiTenantModels(URI.createFileURI(tmp.toString()));
        EObject m1 = models.buildModel("m1", 3);
        EObject m2 = models.buildModel("m2", 3);
        models.mgr.partition(m1.eResource());
        models.mgr.partition(m2.eResource());
        models.mgr.save();

        Map<String, Long> before = new HashMap<>();
        models.mgr.partitions().forEach(p -> before.put(p.id(), p.version()));

        Set<String> m2Ids = new HashSet<>();
        for (EObject b : models.branchesOf(m2)) {
            m2Ids.add(models.mgr.partitionOf(b).id());
        }
        m2Ids.add(models.mgr.partitionOf(m2).id());

        // Re-home a shelf in m1 (promote to its own partition). This rewrites m1
        // referrers via the shared reverse-reference index.
        List<EObject> m1Branches = models.branchesOf(m1);
        models.mgr.promoteToPartition(firstShelf(models, m1Branches.get(1)));
        models.mgr.save();

        // No m2 partition was re-saved or bumped by m1's re-home.
        for (Partition p : models.mgr.partitions()) {
            if (m2Ids.contains(p.id())) {
                assertEquals(before.get(p.id()), p.version(),
                        "m2 partition " + p.id() + " must be untouched by m1's re-home");
            }
        }
    }

    private static EObject firstShelf(MultiTenantModels models, EObject branch) {
        @SuppressWarnings("unchecked")
        List<EObject> shelves = (List<EObject>) branch.eGet(models.mm.shelves);
        return shelves.get(0);
    }
}
