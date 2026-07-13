package com.humanfactor.emf.partitioning.multitenant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * Hardening — <b>re-attaching a released model</b> into a live manager (spec §10.5).
 * After {@link DefaultPartitionManager#releaseModel} (or a cold reload) a model must
 * be able to come back under full management: {@code attachModel} plus register-on-load
 * re-adopt its partitions so statistics, eviction, and deletion see them again.
 */
class ModelReattachTest {

    @TempDir
    Path tmp;

    @Test
    @SuppressWarnings("unchecked")
    void releasedModelReAttachesAndBecomesFullyManagedAgain() {
        MultiTenantModels models = new MultiTenantModels(URI.createFileURI(tmp.toString()));
        LibraryMetamodel mm = models.mm;
        EObject m1 = models.buildModel("m1", 3);
        models.mgr.partition(m1.eResource());
        Partition root = models.mgr.partitionOf(m1);
        String rootId = root.id();
        models.mgr.save();
        int fullCount = models.mgr.modelPartitions(root).size(); // root + 3 branches

        models.mgr.releaseModel(root);
        assertEquals(0, models.mgr.partitions().size(), "release dropped all in-memory bookkeeping");

        // Re-attach: only the root is managed until the rest is navigated (lazy).
        Partition reRoot = models.mgr.attachModel(rootId);
        assertNotNull(reRoot, "root re-attached");
        assertEquals(1, models.mgr.partitions().size(), "lazily attached — root only");

        // Navigate the model: each branch partition re-attaches as it loads.
        EObject library = reRoot.root();
        List<EObject> branches = (List<EObject>) library.eGet(mm.branches);
        for (EObject branch : branches) {
            assertFalse(branch.eIsProxy(), "branch resolved on navigation");
            branch.eGet(mm.shelves); // force the branch partition to load
        }
        assertEquals(fullCount, models.mgr.partitions().size(), "all partitions re-attached after navigation");
        assertEquals(fullCount, models.mgr.modelPartitions(reRoot).size(), "grouped back under the model");
        assertEquals(fullCount, models.mgr.statistics().partitionCount(), "statistics see the re-attached model");

        // Fully managed: editable (a new branch materializes) and deletable.
        EObject extra = mm.create(mm.branch);
        mm.setName(extra, "B3");
        mm.add(library, mm.branches, extra);
        models.mgr.save();
        assertEquals(fullCount + 1, models.mgr.modelPartitions(reRoot).size(), "edit after re-attach materialized");

        models.mgr.deleteModel(reRoot);
        assertEquals(0, models.mgr.partitions().size(), "re-attached model deletes cleanly");
        assertEquals(0, partitionFileCount(), "all files removed");
    }

    /** Deleting a re-attached model removes even partitions that were never re-loaded. */
    @Test
    void deletingAReAttachedModelRemovesUnloadedPartitionsViaCatalog() {
        MultiTenantModels models = new MultiTenantModels(URI.createFileURI(tmp.toString()));
        EObject m1 = models.buildModel("m1", 3);
        models.mgr.partition(m1.eResource());
        Partition root = models.mgr.partitionOf(m1);
        String rootId = root.id();
        models.mgr.save();
        assertEquals(4, partitionFileCount(), "root + 3 branch files");

        models.mgr.releaseModel(root);
        Partition reRoot = models.mgr.attachModel(rootId); // root only; branches stay on disk, unloaded

        models.mgr.deleteModel(reRoot);

        assertEquals(0, partitionFileCount(), "unloaded branch partitions deleted via the catalog");
        assertEquals(0, models.mgr.partitions().size());
    }

    /** A fresh manager (new process) that navigates a persisted model auto-manages it. */
    @Test
    @SuppressWarnings("unchecked")
    void freshManagerAutoManagesNavigatedPartitions() {
        URI base = URI.createFileURI(tmp.toString());
        MultiTenantModels models = new MultiTenantModels(base);
        LibraryMetamodel mm = models.mm;
        EObject m1 = models.buildModel("m1", 3);
        models.mgr.partition(m1.eResource());
        String rootId = models.mgr.partitionOf(m1).id();
        models.mgr.save();

        // Simulate a new process: a brand-new manager over the same store.
        DefaultPartitionManager fresh = new DefaultPartitionManager(base);
        fresh.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        fresh.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
        assertEquals(0, fresh.partitions().size(), "starts empty");

        Partition reRoot = fresh.attachModel(rootId);
        EObject library = reRoot.root();
        for (EObject branch : (List<EObject>) library.eGet(mm.branches)) {
            branch.eGet(mm.shelves);
        }
        assertEquals(4, fresh.partitions().size(), "navigated partitions are now managed in the fresh manager");
    }

    private int partitionFileCount() {
        File dir = new File(tmp.toFile(), "partitions");
        File[] files = dir.listFiles((d, n) -> n.endsWith(".xmi"));
        return files == null ? 0 : files.length;
    }
}
