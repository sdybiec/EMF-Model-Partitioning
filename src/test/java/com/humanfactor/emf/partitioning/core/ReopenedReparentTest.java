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
import org.eclipse.emf.ecore.xmi.XMLResource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;

/**
 * Moving an object (not a fragment root) to another partition in a session that reopened the model with
 * {@code attachModel}, where most partitions are not loaded and referrers hold proxies. The equivalence
 * suite found each of these broken (docs/research/experiment-plan.md, workstream 5).
 *
 * <p>The model: branches A, B, C and D, one shelf each. Book X is on A's shelf. Book B (on B's shelf)
 * and book C (on C's shelf) reference X; book A2 (on A's shelf) references book D. The move takes X
 * from A to B, so B becomes both X's partition and a referrer whose proxy points at A.
 */
class ReopenedReparentTest {

    private static final int A = 0;
    private static final int B = 1;
    private static final int C = 2;
    private static final int D = 3;

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = new LibraryMetamodel();
    private URI base;
    private String rootId;
    private String[] branchIds;
    private String xId;

    @BeforeEach
    void persistModel() {
        base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager builder = manager();
        Resource mono = builder.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        EObject[] shelves = new EObject[4];
        for (int i = 0; i < 4; i++) {
            EObject branch = mm.create(mm.branch);
            mm.add(library, mm.branches, branch);
            shelves[i] = mm.create(mm.shelf);
            mm.add(branch, mm.shelves, shelves[i]);
        }
        EObject x = book(shelves[A], "X");
        EObject a2 = book(shelves[A], "A2");
        EObject b = book(shelves[B], "B");
        EObject c = book(shelves[C], "C");
        EObject d = book(shelves[D], "D");
        mm.add(b, mm.relatedBooks, x);
        mm.add(c, mm.relatedBooks, x);
        mm.add(a2, mm.relatedBooks, d);
        mono.getContents().add(library);

        rootId = builder.partition(mono).id();
        branchIds = mm.many(library, mm.branches).stream().map(br -> builder.partitionOf(br).id())
                .toArray(String[]::new);
        xId = ((XMLResource) x.eResource()).getID(x);
        builder.save();
    }

    /**
     * The save looks for loaded resources that reference X without resolving anything: resolving A's
     * reference to D would load D, and under an eviction budget each such load evicts a partition while
     * the scan walks it (it threw {@code ConcurrentModificationException}).
     */
    @Test
    void findingReferrersOfAMovedObjectResolvesNothing() {
        DefaultPartitionManager session = manager();
        EObject root = session.attachModel(rootId).root();
        moveXFromAToB(root);
        session.save();

        assertFalse(loaded(session, D), "A's reference to D stayed a proxy");
    }

    @Test
    void aMoveRewritesReferrersThatWereNotLoadedOrHeldProxies() {
        DefaultPartitionManager session = manager();
        EObject root = session.attachModel(rootId).root();
        moveXFromAToB(root);
        session.save();

        DefaultPartitionManager reopened = manager();
        EObject again = reopened.attachModel(rootId).root();
        EObject fromC = related(book(again, C, 0));
        assertFalse(fromC.eIsProxy(), "C was not loaded when X moved; its reference still resolves");
        assertEquals("X", mm.getName(fromC));
        EObject fromB = related(book(again, B, 0));
        assertFalse(fromB.eIsProxy(), "B, X's new partition, held a proxy to A; it resolves");
        assertSame(book(again, B, 1), fromB, "to the X now on B's shelf");
    }

    @Test
    void beforeTheSaveAProxyToTheOldPartitionStillResolves() {
        DefaultPartitionManager session = manager();
        EObject root = session.attachModel(rootId).root();
        moveXFromAToB(root);

        EObject fromC = related(book(root, C, 0)); // C's proxy still names A, which no longer holds X
        assertFalse(fromC.eIsProxy(), "IDs are unique in the model: X is found in the partition it moved to");
        assertSame(book(root, B, 1), fromC);
    }

    /**
     * Eviction before the save: B, holding the moved X, must not be unloaded until {@code save()} has
     * rewritten X's referrers; unloaded, X would be a proxy by then and they would keep naming A.
     */
    @Test
    void aPartitionAMovedObjectEnteredStaysResidentUntilTheSave() {
        DefaultPartitionManager session = manager();
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        session.installEviction(eviction);
        EObject root = session.attachModel(rootId).root();
        moveXFromAToB(root);

        eviction.setResidentBudget(1); // evict everything but the root
        eviction.onMemoryPressure();
        assertTrue(loaded(session, B), "B holds X, whose referrers are not yet updated");
        assertTrue(loaded(session, A), "A, which X left, is changed too: no pass outside an operation evicts it");
        session.save();
        eviction.onMemoryPressure();
        assertFalse(loaded(session, B), "after the save B can go");
        assertFalse(loaded(session, A), "and A");

        EObject again = manager().attachModel(rootId).root();
        assertEquals("X", mm.getName(related(book(again, C, 0))));
        assertSame(book(again, B, 1), related(book(again, B, 0)));
    }

    // --- helpers ------------------------------------------------------------------------------------

    private void moveXFromAToB(EObject root) {
        EObject x = book(root, A, 0);
        assertEquals(xId, ((XMLResource) x.eResource()).getID(x));
        mm.add(shelf(root, B), mm.books, x);
        assertTrue(mm.many(shelf(root, A), mm.books).size() == 1);
    }

    private DefaultPartitionManager manager() {
        DefaultPartitionManager m = new DefaultPartitionManager(base);
        m.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        m.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
        return m;
    }

    private EObject book(EObject shelf, String name) {
        EObject book = mm.create(mm.book);
        mm.setName(book, name);
        mm.add(shelf, mm.books, book);
        return book;
    }

    /** Navigates one element at a time: {@code get(i)} resolves only that element. */
    private EObject shelf(EObject root, int branch) {
        return mm.many(mm.many(root, mm.branches).get(branch), mm.shelves).get(0);
    }

    private EObject book(EObject root, int branch, int index) {
        return mm.many(shelf(root, branch), mm.books).get(index);
    }

    private EObject related(EObject book) {
        List<EObject> related = mm.many(book, mm.relatedBooks);
        return related.get(0);
    }

    private boolean loaded(DefaultPartitionManager m, int branch) {
        URI uri = new DefaultPartitionUriResolver(base).partitionResourceUri(branchIds[branch]);
        Resource resource = m.resourceSet().getResource(uri, false);
        return resource != null && resource.isLoaded();
    }
}
