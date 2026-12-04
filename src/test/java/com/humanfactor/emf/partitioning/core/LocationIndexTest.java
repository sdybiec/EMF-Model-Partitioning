// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.InternalEObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.util.InternalEList;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.testutil.LibraryManagers;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * The location index (docs/research/design-review.md, section 9, lever 2): where each object is stored, written by
 * the save from what each partition holds, and asked when a proxy names a partition that does not hold its target
 * and the partition that does is not loaded.
 *
 * <p>The model: a library with branches A and B, a partition each, one book each; book A relates to book B.
 */
class LocationIndexTest {

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = new LibraryMetamodel();

    @Test
    void theSaveRecordsWhereEachObjectIsStored() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(rootId).root();
        EObject bookB = book(root, 1);
        Partition b = session.partitionOf(bookB);

        assertEquals(b.id(), session.locationIndex.partitionOf(DefaultPartitionManager.idOf(bookB)),
                "a cold session finds where book B is stored, from the index alone");
        assertTrue(session.locationIndex.objectsOf(b.id()).contains(DefaultPartitionManager.idOf(bookB)));
        assertFalse(session.locationIndex.objectsOf(rootId).contains(DefaultPartitionManager.idOf(bookB)),
                "the root's entry names only what the root's partition holds, not its children's objects");
    }

    @Test
    void aProxyThatNamesTheWrongPartitionResolvesThroughTheIndex() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(rootId).root();
        EObject bookA = book(root, 0);
        Resource a = bookA.eResource();
        InternalEObject proxy = (InternalEObject) ((InternalEList<?>) bookA.eGet(mm.relatedBooks)).basicGet(0);
        assertTrue(proxy.eIsProxy(), "B's partition is not loaded: book A holds a proxy for book B");
        String bookBId = proxy.eProxyURI().fragment();
        // Out of date: the proxy names A's partition, which does not hold book B, as one would after book B moved
        // and nothing rewrote it. B's partition, which holds it, is not loaded.
        proxy.eSetProxyURI(a.getURI().appendFragment(bookBId));

        EObject resolved = mm.many(bookA, mm.relatedBooks).get(0);
        assertFalse(resolved.eIsProxy(), "the index says where book B is stored, and it is loaded from there");
        assertEquals("B", mm.getName(resolved));
        assertEquals(List.of(), PartitionInvariants.atRest(session, 5));
    }

    @Test
    void anObjectNoPartitionHoldsStaysAProxy() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(rootId).root();
        EObject bookA = book(root, 0);
        InternalEObject proxy = (InternalEObject) ((InternalEList<?>) bookA.eGet(mm.relatedBooks)).basicGet(0);
        proxy.eSetProxyURI(bookA.eResource().getURI().appendFragment("no-such-object"));

        assertNull(session.locationIndex.partitionOf("no-such-object"));
        assertTrue(mm.many(bookA, mm.relatedBooks).get(0).eIsProxy(), "nothing to find, nothing loaded");
    }

    @Test
    void aDeleteTakesThePartitionsEntryOutAndUndoingItPutsItBack() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(rootId).root();
        Partition a = session.partitionOf(book(root, 0));
        String bookAId = DefaultPartitionManager.idOf(book(root, 0));

        session.inlineUnsaved(a); // an unsaved merge: its delete is queued
        assertTrue(session.locationIndex.objectsOf(a.id()).isEmpty(), "the merged partition's entry is gone");
        session.releaseModel(session.partitionById(rootId)); // drops the merge, and undoes its delete
        assertEquals(a.id(), session.locationIndex.partitionOf(bookAId), "and is back with the stored copy");
    }

    private String persist(URI base) {
        DefaultPartitionManager builder = LibraryManagers.branchFragmenting(base, mm);
        Resource mono = builder.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        EObject[] books = new EObject[2];
        for (int i = 0; i < 2; i++) {
            EObject branch = mm.create(mm.branch);
            mm.add(library, mm.branches, branch);
            EObject shelf = mm.create(mm.shelf);
            mm.add(branch, mm.shelves, shelf);
            books[i] = mm.create(mm.book);
            mm.setName(books[i], String.valueOf((char) ('A' + i)));
            mm.add(shelf, mm.books, books[i]);
        }
        mm.add(books[0], mm.relatedBooks, books[1]);
        mono.getContents().add(library);
        String rootId = builder.partition(mono).id();
        builder.save();
        return rootId;
    }

    private EObject book(EObject root, int branch) {
        EObject shelf = mm.many(mm.many(root, mm.branches).get(branch), mm.shelves).get(0);
        return mm.many(shelf, mm.books).get(0);
    }
}
