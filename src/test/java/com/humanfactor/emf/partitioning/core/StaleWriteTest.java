// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.resource.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * Writes to dead copies (docs/research/design-review.md, item 5): an object of a partition unloaded while a
 * reference to it was kept. The model: branches A to D, a partition each, one shelf each, one book on each shelf;
 * book A cites book B, {@code citedBy} its opposite.
 */
class StaleWriteTest {

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = new LibraryMetamodel();
    private EReference cites;
    private URI base;
    private String rootId;
    private DefaultPartitionManager session;
    private DefaultEvictionManager eviction;
    private EObject root;

    @BeforeEach
    void openPersistedModel() {
        cites = mm.addOppositeReferences(mm.book, "cites", mm.book, "citedBy");
        base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager builder = manager();
        Resource mono = builder.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        EObject[] books = new EObject[4];
        for (int i = 0; i < 4; i++) {
            EObject branch = mm.create(mm.branch);
            mm.add(library, mm.branches, branch);
            EObject shelf = mm.create(mm.shelf);
            mm.add(branch, mm.shelves, shelf);
            books[i] = mm.create(mm.book);
            mm.setName(books[i], String.valueOf((char) ('A' + i)));
            mm.add(shelf, mm.books, books[i]);
        }
        mm.add(books[0], cites, books[1]);
        mono.getContents().add(library);
        rootId = builder.partition(mono).id();
        builder.save();

        session = manager();
        eviction = new DefaultEvictionManager();
        session.installEviction(eviction);
        root = session.attachModel(rootId).root();
    }

    @Test
    void aWriteToAnAttributeOfADeadCopyIsRejected() {
        EObject b = bookOf(1);
        evictAllBut(); // B's partition goes; b is a dead copy
        assertTrue(b.eIsProxy());
        assertThrows(StaleObjectException.class, () -> mm.setName(b, "lost"));
    }

    /**
     * The exception names the dead copy and the feature written, so an application can say which element the lost
     * change was for, and find its live copy.
     */
    @Test
    void theRejectionNamesTheDeadCopyAndTheFeature() {
        EObject b = bookOf(1);
        evictAllBut();
        StaleObjectException stale = assertThrows(StaleObjectException.class, () -> mm.setName(b, "lost"));
        assertSame(b, stale.object());
        assertEquals("name", stale.feature().getName());
        EObject live = session.current(stale.object());
        assertFalse(live.eIsProxy());
        assertEquals("B", mm.getName(live));
    }

    @Test
    void aWriteToAContainmentOfADeadCopyIsRejected() {
        EObject shelf = mm.many(mm.many(root, mm.branches).get(1), mm.shelves).get(0);
        evictAllBut();
        assertThrows(StaleObjectException.class, () -> mm.add(shelf, mm.books, mm.create(mm.book)));
    }

    /**
     * A one-way reference has no other end for EMF to keep consistent, so a write to it on a dead copy is always the
     * application's, and was lost without a sign. A batch import found it, linking each batch's books from a book
     * whose partition had been evicted between batches: only the first batch's links were stored.
     */
    @Test
    void aWriteToAOneWayReferenceOfADeadCopyIsRejected() {
        EObject b = bookOf(1);
        EObject c = bookOf(2);
        evictAllBut();
        StaleObjectException stale = assertThrows(StaleObjectException.class, () -> mm.add(b, mm.relatedBooks, c));
        assertEquals("relatedBooks", stale.feature().getName());
        assertEquals(0, mm.many(bookOf(1), mm.relatedBooks).size(), "and nothing was linked");
    }

    @Test
    void aOneWayReferenceStaysWritableOnALiveObject() {
        EObject b = bookOf(1);
        mm.add(b, mm.relatedBooks, bookOf(2));
        session.save();
        assertEquals(1, mm.many(bookOf(1), mm.relatedBooks).size());
    }

    /**
     * A's citation of B is a two-way reference. Removing it from A, a live object, makes EMF update B's end too,
     * on B's dead copy if B's partition was evicted: that is EMF keeping the reference consistent, not the
     * application writing to a dead copy, and it passes.
     */
    @Test
    void emfKeepingATwoWayReferenceConsistentOnADeadCopyPasses() {
        EObject a = bookOf(0);
        mm.many(a, cites).size(); // A's citation of B, resolved: B's live object
        try (DefaultEvictionManager.Hold held = session.hold(a)) {
            evictAllBut(); // B goes; A, held, keeps B's dead copy in its list
            mm.many(a, cites).clear(); // and the inverse update reaches B's dead copy
        }
        assertEquals(0, mm.many(a, cites).size());
    }

    /**
     * Book A is a partition of its own; its shelf's partition, branch A's, is evicted and loaded again while A stays.
     * A's container is then the shelf's dead copy, until {@code eContainer()} resolves it to the live shelf and moves
     * A there: EMF's doing, which passes. The equivalence property found it, removing such a book.
     */
    @Test
    void emfMovingALiveChildOffItsDeadContainerPasses() {
        EObject a = bookOf(0);
        Partition book = session.promoteToPartition(a);
        session.save();
        try (DefaultEvictionManager.Hold held = session.hold(a)) {
            evictAllBut(); // branch A goes, book A stays
        }
        assertTrue(((org.eclipse.emf.ecore.InternalEObject) a).eInternalContainer().eIsProxy(), "a dead copy");
        EObject shelf = a.eContainer(); // resolves, and moves A to the live shelf
        assertTrue(!shelf.eIsProxy() && mm.many(shelf, mm.books).contains(a));
        mm.many(shelf, mm.books).remove(a); // and the application's removal reaches the live shelf
        session.save();
        assertEquals(0, mm.many(mm.many(mm.many(manager().attachModel(rootId).root(), mm.branches).get(0), mm.shelves)
                .get(0), mm.books).size(), "removed for good: " + book.id());
    }

    @Test
    void aWriteToAReleasedModelsObjectIsRejected() {
        EObject c = bookOf(2);
        session.releaseModel(session.partitionById(rootId));
        assertThrows(StaleObjectException.class, () -> mm.setName(c, "lost"));
    }

    @Test
    void ignoredStaleWritesAreLostAsBefore() {
        session.setStaleWritePolicy(StaleWritePolicy.IGNORE);
        EObject b = bookOf(1);
        evictAllBut();
        mm.setName(b, "lost"); // no exception
        assertEquals("B", mm.getName(bookOf(1)), "the live object never saw it");
    }

    private void evictAllBut() {
        eviction.setResidentBudget(1);
        eviction.onMemoryPressure();
        eviction.setResidentBudget(Long.MAX_VALUE);
    }

    private EObject bookOf(int branch) {
        return mm.many(mm.many(mm.many(root, mm.branches).get(branch), mm.shelves).get(0), mm.books).get(0);
    }

    private DefaultPartitionManager manager() {
        DefaultPartitionManager m = new DefaultPartitionManager(base);
        m.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        m.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
        return m;
    }
}
