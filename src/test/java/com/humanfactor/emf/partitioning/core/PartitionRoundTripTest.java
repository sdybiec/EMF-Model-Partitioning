// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;
import com.humanfactor.emf.partitioning.uri.PartitionUriResolver;

/**
 * End-to-end proof of the core idea (spec §5, §7): partition a monolithic model
 * into files along fragmenting boundaries, then — in a fresh manager simulating a
 * new process — lazily load partitions on demand and resolve a reference that
 * crosses a partition boundary.
 */
class PartitionRoundTripTest {

    @TempDir
    Path tmp;

    @Test
    void partitionsToFilesAndResolvesAcrossBoundariesAfterReload() {
        LibraryMetamodel mm = new LibraryMetamodel();
        URI base = URI.createFileURI(tmp.toString());

        // --- build a monolithic model -------------------------------------
        DefaultPartitionManager mgr = new DefaultPartitionManager(base);
        mgr.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        mgr.setStrategy(PartitioningStrategy.newBuilder()
                .fragmentOn(mm.branches)
                .fragmentOn(mm.catalogRef)
                .build());

        var mono = mgr.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        EObject branchA = mm.create(mm.branch);
        EObject branchB = mm.create(mm.branch);
        mm.setName(branchA, "A");
        mm.setName(branchB, "B");
        mm.add(library, mm.branches, branchA);
        mm.add(library, mm.branches, branchB);

        EObject shelfA = mm.create(mm.shelf);
        EObject shelfB = mm.create(mm.shelf);
        mm.add(branchA, mm.shelves, shelfA);
        mm.add(branchB, mm.shelves, shelfB);

        EObject bookA = mm.create(mm.book);
        EObject bookB = mm.create(mm.book);
        mm.setName(bookA, "Alpha");
        mm.setName(bookB, "Beta");
        mm.add(shelfA, mm.books, bookA);
        mm.add(shelfB, mm.books, bookB);

        // inter-partition cross-reference: Alpha (branch A) -> Beta (branch B)
        mm.add(bookA, mm.relatedBooks, bookB);
        mono.getContents().add(library);

        // --- partition -----------------------------------------------------
        Partition rootPartition = mgr.partition(mono);

        // Cross-document containment kept the parent link (spec §7.2).
        assertSame(branchA, bookA.eContainer().eContainer(),
                "book still contained by its branch after the move");
        // Disjoint: Alpha and Beta ended up in different partitions.
        assertNotSame(mgr.partitionOf(bookA), mgr.partitionOf(bookB),
                "books in different branches are in different partitions");
        // Non-fragmenting children stay with their branch.
        assertSame(mgr.partitionOf(shelfA), mgr.partitionOf(bookA));
        // One file per partition: root + branchA + branchB = 3 (no catalogs set).
        assertEquals(3, countPartitionFiles());

        // --- reload in a FRESH manager (new process) -----------------------
        DefaultPartitionManager reloaded = new DefaultPartitionManager(base);
        reloaded.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        PartitionUriResolver resolver = new DefaultPartitionUriResolver(base);

        var rootResource = reloaded.resourceSet()
                .getResource(resolver.partitionResourceUri(rootPartition.id()), true);
        EObject reLibrary = rootResource.getContents().get(0);

        // Navigate branches — each is a proxy that loads its partition on access.
        @SuppressWarnings("unchecked")
        List<EObject> branches = (List<EObject>) reLibrary.eGet(mm.branches);
        assertEquals(2, branches.size());
        EObject reBranchA = branches.stream()
                .filter(b -> "A".equals(mm.getName(b)))
                .findFirst()
                .orElseThrow();

        @SuppressWarnings("unchecked")
        List<EObject> shelvesA = (List<EObject>) reBranchA.eGet(mm.shelves);
        @SuppressWarnings("unchecked")
        List<EObject> booksA = (List<EObject>) shelvesA.get(0).eGet(mm.books);
        EObject reBookA = booksA.get(0);
        assertEquals("Alpha", mm.getName(reBookA));

        // Follow the inter-partition cross-reference into branch B's partition.
        @SuppressWarnings("unchecked")
        List<EObject> related = (List<EObject>) reBookA.eGet(mm.relatedBooks);
        EObject reBookB = related.get(0);
        assertFalse(reBookB.eIsProxy(), "cross-partition reference resolved on access (§7.2)");
        assertEquals("Beta", mm.getName(reBookB));
        assertNotSame(reBookA.eResource(), reBookB.eResource(),
                "the resolved target lives in a different partition file");
    }

    private int countPartitionFiles() {
        File partitionsDir = new File(tmp.toFile(), "partitions");
        File[] files = partitionsDir.listFiles((dir, n) -> n.endsWith(".xmi"));
        return files == null ? 0 : files.length;
    }
}
