// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;
import com.humanfactor.emf.partitioning.uri.PartitionUriResolver;

/**
 * Reparenting a subtree across partitions through a non-fragmenting containment
 * reference (spec §6, §9.4): the object follows its new container's partition,
 * and any cross-references to it stay resolvable after reload.
 */
class ReparentTest {

    @TempDir
    Path tmp;

    private LibraryMetamodel mm;
    private DefaultPartitionManager mgr;
    private URI base;

    @Test
    @SuppressWarnings("unchecked")
    void reparentMovesObjectToNewContainersPartition() {
        setUp();
        Resource mono = mgr.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        EObject branchA = mm.create(mm.branch);
        EObject branchB = mm.create(mm.branch);
        mm.add(library, mm.branches, branchA);
        mm.add(library, mm.branches, branchB);
        EObject shelfA = mm.create(mm.shelf);
        EObject shelfB = mm.create(mm.shelf);
        mm.add(branchA, mm.shelves, shelfA);
        mm.add(branchB, mm.shelves, shelfB);
        EObject bookX = mm.create(mm.book);
        mm.setName(bookX, "X");
        mm.add(shelfA, mm.books, bookX);
        mono.getContents().add(library);

        mgr.partition(mono);
        String idA = mgr.partitionOf(branchA).id();
        String idB = mgr.partitionOf(branchB).id();

        // Reparent bookX from shelf A to shelf B (non-fragmenting 'books' reference).
        ((List<EObject>) shelfB.eGet(mm.books)).add(bookX);
        assertSame(mgr.partitionOf(branchB), mgr.partitionOf(bookX),
                "bookX follows its new container into branch B's partition");
        mgr.save();

        PartitionUriResolver resolver = new DefaultPartitionUriResolver(base);
        DefaultPartitionManager reloaded = freshManager();

        EObject reBranchB = reloaded.resourceSet()
                .getResource(resolver.partitionResourceUri(idB), true).getContents().get(0);
        List<EObject> booksInB = booksOfFirstShelf(reBranchB);
        assertEquals(1, booksInB.size());
        assertEquals("X", mm.getName(booksInB.get(0)), "bookX now persisted in branch B");

        EObject reBranchA = reloaded.resourceSet()
                .getResource(resolver.partitionResourceUri(idA), true).getContents().get(0);
        assertTrue(booksOfFirstShelf(reBranchA).isEmpty(), "bookX no longer in branch A");
    }

    @Test
    @SuppressWarnings("unchecked")
    void reparentingACrossReferencedObjectKeepsReferenceResolvable() {
        setUp();
        Resource mono = mgr.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        EObject branchA = mm.create(mm.branch);
        EObject branchB = mm.create(mm.branch);
        EObject branchC = mm.create(mm.branch);
        mm.add(library, mm.branches, branchA);
        mm.add(library, mm.branches, branchB);
        mm.add(library, mm.branches, branchC);
        EObject shelfA = mm.create(mm.shelf);
        EObject shelfB = mm.create(mm.shelf);
        EObject shelfC = mm.create(mm.shelf);
        mm.add(branchA, mm.shelves, shelfA);
        mm.add(branchB, mm.shelves, shelfB);
        mm.add(branchC, mm.shelves, shelfC);
        EObject bookX = mm.create(mm.book);
        EObject bookC = mm.create(mm.book);
        mm.setName(bookX, "X");
        mm.add(shelfA, mm.books, bookX);
        mm.add(shelfC, mm.books, bookC);
        mm.add(bookC, mm.relatedBooks, bookX); // branch C references bookX in branch A
        mono.getContents().add(library);

        mgr.partition(mono);
        String idC = mgr.partitionOf(branchC).id();

        // Move bookX from branch A to branch B; branch C's proxy must be rewritten.
        ((List<EObject>) shelfB.eGet(mm.books)).add(bookX);
        mgr.save();

        PartitionUriResolver resolver = new DefaultPartitionUriResolver(base);
        DefaultPartitionManager reloaded = freshManager();
        EObject reBranchC = reloaded.resourceSet()
                .getResource(resolver.partitionResourceUri(idC), true).getContents().get(0);
        EObject reBookC = booksOfFirstShelf(reBranchC).get(0);
        EObject reBookX = ((List<EObject>) reBookC.eGet(mm.relatedBooks)).get(0);

        assertFalse(reBookX.eIsProxy(), "cross-reference to the reparented object still resolves (§9.4)");
        assertEquals("X", mm.getName(reBookX));
    }

    /**
     * Several objects reparented in one save, each referenced from another loaded partition: the save scans the loaded
     * partitions once for all of them (design review, section 14), and marks exactly the referrers a scan per object
     * would, so every reference still resolves after a reopen.
     */
    @Test
    @SuppressWarnings("unchecked")
    void severalReparentsInOneSaveKeepEveryReferenceResolvable() {
        setUp();
        Resource mono = mgr.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        EObject[] branches = new EObject[5]; // A holds the books, B receives them, C and D refer to them, E to none
        EObject[] shelves = new EObject[5];
        for (int i = 0; i < 5; i++) {
            branches[i] = mm.create(mm.branch);
            shelves[i] = mm.create(mm.shelf);
            mm.add(library, mm.branches, branches[i]);
            mm.add(branches[i], mm.shelves, shelves[i]);
        }
        EObject bookX = mm.create(mm.book);
        EObject bookY = mm.create(mm.book);
        mm.setName(bookX, "X");
        mm.setName(bookY, "Y");
        mm.add(shelves[0], mm.books, bookX);
        mm.add(shelves[0], mm.books, bookY);
        EObject bookC = mm.create(mm.book);
        EObject bookD = mm.create(mm.book);
        EObject bookE = mm.create(mm.book);
        mm.add(shelves[2], mm.books, bookC);
        mm.add(shelves[3], mm.books, bookD);
        mm.add(shelves[4], mm.books, bookE);
        mm.add(bookC, mm.relatedBooks, bookX);
        mm.add(bookD, mm.relatedBooks, bookY);
        mono.getContents().add(library);
        mgr.partition(mono);
        String idC = mgr.partitionOf(branches[2]).id();
        String idD = mgr.partitionOf(branches[3]).id();

        // Both books move to branch B in one save; C refers to X, D to Y, E to neither.
        ((List<EObject>) shelves[1].eGet(mm.books)).add(bookX);
        ((List<EObject>) shelves[1].eGet(mm.books)).add(bookY);
        mgr.crossReferences.markInboundReferencesDirty(List.of(bookX, bookY));
        assertTrue(mgr.partitionOf(branches[2]).resource().isModified(), "C refers to X: marked");
        assertTrue(mgr.partitionOf(branches[3]).resource().isModified(), "D refers to Y: marked");
        assertFalse(mgr.partitionOf(branches[4]).resource().isModified(), "E refers to neither: not marked");
        mgr.save();

        PartitionUriResolver resolver = new DefaultPartitionUriResolver(base);
        DefaultPartitionManager reloaded = freshManager();
        for (String[] referrer : new String[][] {{idC, "X"}, {idD, "Y"}}) {
            EObject reBranch = reloaded.resourceSet()
                    .getResource(resolver.partitionResourceUri(referrer[0]), true).getContents().get(0);
            EObject referred = ((List<EObject>) booksOfFirstShelf(reBranch).get(0).eGet(mm.relatedBooks)).get(0);
            assertFalse(referred.eIsProxy(), referrer[1] + " still resolves (§9.4)");
            assertEquals(referrer[1], mm.getName(referred));
        }
    }

    // --- helpers ------------------------------------------------------------

    private void setUp() {
        mm = new LibraryMetamodel();
        base = URI.createFileURI(tmp.toString());
        mgr = freshManager();
        mgr.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
    }

    private DefaultPartitionManager freshManager() {
        DefaultPartitionManager m = new DefaultPartitionManager(base);
        m.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        return m;
    }

    @SuppressWarnings("unchecked")
    private List<EObject> booksOfFirstShelf(EObject branch) {
        EObject shelf = ((List<EObject>) branch.eGet(mm.shelves)).get(0);
        return (List<EObject>) shelf.eGet(mm.books);
    }
}
