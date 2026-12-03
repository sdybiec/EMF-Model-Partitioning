// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Path;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.access.EmfTransactionModelAccessStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryManagers;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * The same {@link DefaultPartitionManager} driven by the EMF Transaction strategy
 * (spec §11): initial partitioning runs inside transactions, an edit made through
 * a write transaction is picked up by the batched change source, and {@code save()}
 * materializes the new partition — proving the manager is strategy-agnostic.
 *
 * <p>Compiled and run only under the {@code emf-transaction} Maven profile.
 */
class ManagerUnderTransactionStrategyTest {

    @TempDir
    Path tmp;

    @Test
    void partitionsAndMaintainsUnderTheTransactionStrategy() {
        LibraryMetamodel mm = new LibraryMetamodel();
        URI base = URI.createFileURI(tmp.toString());

        DefaultPartitionManager mgr =
                LibraryManagers.branchFragmenting(base, mm, EmfTransactionModelAccessStrategy::over);

        // The resource set is wrapped in a transactional domain, so build the model
        // inside a write transaction.
        Resource[] monoHolder = new Resource[1];
        EObject[] libraryHolder = new EObject[1];
        mgr.accessStrategy().write(() -> {
            Resource mono = mgr.resourceSet().createResource(base.appendSegment("monolith.xmi"));
            EObject library = mm.create(mm.library);
            EObject branchA = mm.create(mm.branch);
            mm.setName(branchA, "A");
            mm.add(library, mm.branches, branchA);
            mono.getContents().add(library);
            monoHolder[0] = mono;
            libraryHolder[0] = library;
        });

        Partition root = mgr.partition(monoHolder[0]);
        int before = countPartitionFiles(); // root + branch A = 2
        assertEquals(2, before);

        // Edit through a write transaction; the batched change source feeds maintenance.
        EObject library = libraryHolder[0];
        EObject[] branchCHolder = new EObject[1];
        mgr.accessStrategy().write(() -> {
            EObject branchC = mm.create(mm.branch);
            mm.setName(branchC, "C");
            mm.add(library, mm.branches, branchC);
            branchCHolder[0] = branchC;
        });
        assertTrue(mgr.hasPendingMaintenance(), "batched delta recorded the new fragment root");

        mgr.save();

        assertEquals(before + 1, countPartitionFiles(), "new partition materialized under transactions");
        // Model reads must run inside a read transaction.
        Partition branchCPartition = mgr.accessStrategy().read(() -> mgr.partitionOf(branchCHolder[0]));
        assertNotSame(root, branchCPartition, "the new branch is its own partition");
    }

    /**
     * A split and a merge save (docs/adr/0012-split-and-merge-save.md), and a save inside an open write transaction
     * would write partitions whose changes maintenance has not seen: both are refused there, and work after the
     * commit.
     */
    @Test
    void aSplitOrAMergeIsRefusedInsideAWriteTransaction() {
        LibraryMetamodel mm = new LibraryMetamodel();
        URI base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager mgr =
                LibraryManagers.branchFragmenting(base, mm, EmfTransactionModelAccessStrategy::over);
        Resource[] monoHolder = new Resource[1];
        EObject[] shelfHolder = new EObject[1];
        mgr.accessStrategy().write(() -> {
            Resource mono = mgr.resourceSet().createResource(base.appendSegment("monolith.xmi"));
            EObject library = mm.create(mm.library);
            EObject branch = mm.create(mm.branch);
            mm.add(library, mm.branches, branch);
            EObject shelf = mm.create(mm.shelf);
            mm.add(branch, mm.shelves, shelf);
            mono.getContents().add(library);
            monoHolder[0] = mono;
            shelfHolder[0] = shelf;
        });
        mgr.partition(monoHolder[0]);
        mgr.save();
        EObject shelf = shelfHolder[0];

        IllegalStateException split = assertThrows(IllegalStateException.class,
                () -> mgr.accessStrategy().write(() -> mgr.promoteToPartition(shelf)));
        assertTrue(split.getMessage().contains("write transaction"), split.getMessage());
        Partition made = mgr.promoteToPartition(shelf); // after the commit
        assertTrue(made.isStored());
        assertThrows(IllegalStateException.class, () -> mgr.accessStrategy().write(() -> mgr.inlinePartition(made)));
        mgr.inlinePartition(made);
        assertEquals(2, countPartitionFiles(), "the root's and the branch's");
    }

    private int countPartitionFiles() {
        File dir = new File(tmp.toFile(), "partitions");
        File[] files = dir.listFiles((d, n) -> n.endsWith(".xmi"));
        return files == null ? 0 : files.length;
    }
}
