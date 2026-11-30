// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.multitenant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;
import com.humanfactor.emf.partitioning.uri.PartitionUriResolver;

/**
 * Category 5 — <b>model lifecycle &amp; leaks</b> for a long-lived server that adds
 * and removes many models over its lifetime (spec §10.5). Deleting a model must
 * reclaim every per-model structure (registry maps, access counters, files, and
 * reverse-index entries), leave other models intact, and churn to a flat baseline.
 */
class ModelLifecycleTest {

    @TempDir
    Path tmp;

    /** Deleting a model reclaims all of its structures and leaves other models usable. */
    @Test
    @SuppressWarnings("unchecked")
    void deletingAModelReclaimsEverythingAndSparesOthers() throws Exception {
        MultiTenantModels models = new MultiTenantModels(URI.createFileURI(tmp.toString()));
        EObject m1 = models.buildModel("m1", 3);
        EObject m2 = models.buildModel("m2", 3);
        models.mgr.partition(m1.eResource());
        models.mgr.partition(m2.eResource());

        // Exercise both models so per-partition access counters exist for each.
        PartitionUriResolver resolver = new DefaultPartitionUriResolver(models.base);
        Partition m1Root = models.mgr.partitionOf(m1);
        Partition m2Root = models.mgr.partitionOf(m2);
        for (Partition p : models.mgr.partitions()) {
            models.mgr.resolve(resolver.proxyUri(p.id(), p.id()));
        }
        models.mgr.save();

        Set<String> m1Ids = ids(models.mgr.modelPartitions(m1Root));
        int totalBefore = models.mgr.partitions().size();
        assertEquals(8, totalBefore, "2 models × (root + 3 branches)");

        models.mgr.deleteModel(m1Root);

        // m1 is gone from memory and disk.
        for (String id : m1Ids) {
            assertFalse(new File(tmp.toFile(), "partitions/" + DefaultPartitionUriResolver.fileName(id) + ".xmi").exists(),
                    "m1 partition file " + id + " deleted");
            assertTrue(models.mgr.partitionById(id) == null, "m1 partition " + id + " unregistered");
        }
        assertEquals(4, models.mgr.partitions().size(), "only m2's partitions remain");
        assertEquals(4, models.mgr.statistics().partitionCount(), "statistics reflect only m2");

        // The reverse-reference index no longer mentions any m1 partition.
        Path index = Path.of(tmp.toString(), "xref-index.properties");
        if (Files.exists(index)) {
            String text = Files.readString(index);
            for (String id : m1Ids) {
                assertFalse(text.contains(id), "reverse index still references deleted m1 partition " + id);
            }
        }

        // m2 stays fully usable: edit, save, and resolve across a boundary.
        EObject branch = models.mm.create(models.mm.branch);
        models.mm.setName(branch, "m2-B3");
        models.mm.add(m2, models.mm.branches, branch);
        models.mgr.save();
        assertEquals(5, models.mgr.modelPartitions(m2Root).size(), "m2 grew independently after m1's deletion");
        List<EObject> m2Branches = (List<EObject>) m2.eGet(models.mm.branches);
        assertFalse(m2Branches.isEmpty(), "m2 still navigable");
    }

    /** Releasing a model frees memory but keeps it persisted on the store. */
    @Test
    void releasingAModelFreesMemoryButKeepsFiles() {
        MultiTenantModels models = new MultiTenantModels(URI.createFileURI(tmp.toString()));
        EObject m1 = models.buildModel("m1", 3);
        models.mgr.partition(m1.eResource());
        Partition m1Root = models.mgr.partitionOf(m1);
        Set<String> m1Ids = ids(models.mgr.modelPartitions(m1Root));

        models.mgr.releaseModel(m1Root);

        assertEquals(0, models.mgr.partitions().size(), "registry pruned by release");
        assertEquals(0, models.mgr.resourceSet().getResources().size(), "resource-set handles dropped");
        for (String id : m1Ids) {
            assertTrue(new File(tmp.toFile(), "partitions/" + DefaultPartitionUriResolver.fileName(id) + ".xmi").exists(),
                    "release keeps the persisted file " + id);
        }
    }

    /** Many add/use/delete cycles return the manager to a flat baseline — no leak. */
    @Test
    void churningModelsDoesNotLeak() {
        MultiTenantModels models = new MultiTenantModels(URI.createFileURI(tmp.toString()));
        PartitionUriResolver resolver = new DefaultPartitionUriResolver(models.base);

        for (int cycle = 0; cycle < 200; cycle++) {
            EObject library = models.buildModel("churn" + cycle, 3);
            models.mgr.partition(library.eResource());
            Partition root = models.mgr.partitionOf(library);

            // Use: resolve a branch (populates an access counter) and save.
            String branchId = ids(models.mgr.modelPartitions(root)).stream()
                    .filter(id -> !id.equals(root.id())).findFirst().orElseThrow();
            models.mgr.resolve(resolver.proxyUri(branchId, branchId));
            models.mgr.save();

            models.mgr.deleteModel(root);

            // Baseline restored after every cycle — nothing accumulates.
            assertEquals(0, models.mgr.partitions().size(), "no partitions retained after cycle " + cycle);
            assertEquals(0, models.mgr.retainedAccessCounters(), "no access counters leaked after cycle " + cycle);
            assertEquals(0, models.mgr.resourceSet().getResources().size(),
                    "no resource-set handles leaked after cycle " + cycle);
            assertEquals(0, partitionFileCount(), "no partition files left after cycle " + cycle);
        }

        // Every partition ever created was deleted.
        assertEquals(models.mgr.statistics().partitionsCreated(), models.mgr.statistics().partitionsDeleted(),
                "created and deleted partition counts balance");
        assertTrue(models.mgr.statistics().partitionsCreated() >= 200 * 4, "churn actually ran");
    }

    // --- helpers ------------------------------------------------------------

    private static Set<String> ids(java.util.Collection<Partition> partitions) {
        return partitions.stream().map(Partition::id).collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new));
    }

    private int partitionFileCount() {
        File dir = new File(tmp.toFile(), "partitions");
        File[] files = dir.listFiles((d, n) -> n.endsWith(".xmi"));
        return files == null ? 0 : files.length;
    }
}
