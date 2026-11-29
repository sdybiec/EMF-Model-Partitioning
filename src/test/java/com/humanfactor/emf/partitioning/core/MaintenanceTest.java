// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Path;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * Incremental maintenance under modification (spec §6): after a model is
 * partitioned, adding a child through a fragmenting reference must produce a new
 * partition at the next save.
 */
class MaintenanceTest {

    @TempDir
    Path tmp;

    @Test
    void addingFragmentingChildMaterializesNewPartitionOnSave() {
        LibraryMetamodel mm = new LibraryMetamodel();
        URI base = URI.createFileURI(tmp.toString());

        DefaultPartitionManager mgr = new DefaultPartitionManager(base);
        mgr.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        mgr.setStrategy(PartitioningStrategy.newBuilder()
                .fragmentOn(mm.branches)
                .fragmentOn(mm.catalogRef)
                .build());

        Resource mono = mgr.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        EObject branchA = mm.create(mm.branch);
        mm.setName(branchA, "A");
        mm.add(library, mm.branches, branchA);
        mono.getContents().add(library);

        mgr.partition(mono);
        int before = countPartitionFiles();     // root + branchA = 2
        assertEquals(2, before);
        assertFalse(mgr.hasPendingMaintenance(), "no edits yet");

        // --- user edit: add a new branch (fragmenting) with a nested subtree ---
        EObject branchC = mm.create(mm.branch);
        mm.setName(branchC, "C");
        EObject shelfC = mm.create(mm.shelf);
        EObject bookC = mm.create(mm.book);
        mm.setName(bookC, "Gamma");
        mm.add(shelfC, mm.books, bookC);
        mm.add(branchC, mm.shelves, shelfC);
        mm.add(library, mm.branches, branchC);   // fragmenting edge -> pending new root

        assertTrue(mgr.hasPendingMaintenance(), "adapter recorded the new fragment root");

        mgr.save();

        assertEquals(before + 1, countPartitionFiles(), "a new partition file was materialized");
        assertFalse(mgr.hasPendingMaintenance(), "reconciliation cleared the pending set");
        assertNotSame(mgr.partitionOf(branchC), mgr.partitionOf(library),
                "the new branch is its own partition, not the root's");
        assertSame(mgr.partitionOf(bookC), mgr.partitionOf(branchC),
                "non-fragmenting descendants stay with the new branch");
    }

    private int countPartitionFiles() {
        File partitionsDir = new File(tmp.toFile(), "partitions");
        File[] files = partitionsDir.listFiles((dir, n) -> n.endsWith(".xmi"));
        return files == null ? 0 : files.length;
    }
}
