// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.eviction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * Walking a model whose partitions nest, under a tight eviction budget (spec §7.3). A walk navigates
 * parent to child: loading a child partition must not evict the partitions the walk is inside. EMF's
 * unload proxifies a partition's objects in place, so a walk still iterating an evicted parent's lists
 * carries on in a dead tree, and each element there is a proxy that cannot resolve from its proxied
 * owner. The equivalence property found this once splits nested book partitions inside branch
 * partitions (docs/research/experiment-plan.md, workstream 5).
 */
class NestedPartitionWalkTest {

    private static final int BRANCHES = 3;
    private static final int BOOKS = 4;

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = new LibraryMetamodel();

    @Test
    void aWalkUnderABudgetSeesEveryObjectOfNestedPartitions() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);

        DefaultPartitionManager session = manager(base);
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(2); // the root and one more: every load evicts
        session.installEviction(eviction);
        EObject root = session.attachModel(rootId).root();

        List<String> names = new ArrayList<>();
        for (EObject branch : mm.many(root, mm.branches)) {
            for (EObject book : mm.many(mm.many(branch, mm.shelves).get(0), mm.books)) {
                assertFalse(book.eIsProxy(), "a book read during the walk is loaded, not a dead proxy");
                names.add(mm.getName(book));
            }
        }
        assertEquals(BRANCHES * BOOKS, names.size());
        for (int b = 0; b < BRANCHES; b++) {
            for (int k = 0; k < BOOKS; k++) {
                assertTrue(names.contains("Book " + b + "." + k), "Book " + b + "." + k + " read with its name: " + names);
            }
        }
    }

    /**
     * As above, with the walk's branch resident before the walk reaches its books, and another branch loaded
     * since: reading branch 1's books loads no branch, and the load before them was of branch 0. Loading a
     * book partition must still spare branch 1. EMF links a partition loaded through a containment proxy to
     * its container only once the load returns, so the pass at that load cannot see the branch it is in.
     */
    @Test
    void aWalkSparesTheBranchItIsInWhenAnotherBranchLoadedLast() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = manager(base);
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(3);
        session.installEviction(eviction);
        EObject root = session.attachModel(rootId).root();
        List<EObject> branches = mm.many(root, mm.branches);
        EObject walked = branches.get(1);
        assertFalse(mm.many(walked, mm.shelves).isEmpty(), "branch 1 is loaded");
        assertFalse(mm.many(branches.get(0), mm.shelves).isEmpty(), "then branch 0: the budget is full");

        List<String> names = new ArrayList<>();
        for (EObject book : mm.many(mm.many(walked, mm.shelves).get(0), mm.books)) {
            assertFalse(book.eIsProxy(), "a book read during the walk is loaded, not a dead proxy");
            names.add(mm.getName(book));
        }
        List<String> expected = new ArrayList<>();
        for (int k = 0; k < BOOKS; k++) {
            expected.add("Book 1." + k);
        }
        assertEquals(expected, names, "every book of branch 1 read with its name");
    }

    /**
     * As above, with a pass put off when the walk reaches branch 1: the last load was of a book in branch 0,
     * which was not linked to its shelf when its pass ran. The pass of the first book load in branch 1 is
     * then not put off again, and it must still spare branch 1. The manager knows which partition's list
     * holds the book's proxy, branch 1, and says so.
     */
    @Test
    void aWalkSparesTheBranchItIsInAfterAPassWasPutOff() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = manager(base);
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(4); // the root, both branches and book 0.0: the budget is full
        session.installEviction(eviction);
        EObject root = session.attachModel(rootId).root();
        List<EObject> branches = mm.many(root, mm.branches);
        EObject walked = branches.get(1);
        assertFalse(mm.many(walked, mm.shelves).isEmpty(), "branch 1 is loaded");
        EObject other = mm.many(mm.many(branches.get(0), mm.shelves).get(0), mm.books).get(0);
        assertEquals("Book 0.0", mm.getName(other), "then branch 0, and a book partition in it");
        assertTrue(session.partitionOf(walked).isLoaded(), "branch 1 is still resident when the walk goes in");

        List<String> names = new ArrayList<>();
        for (EObject book : mm.many(mm.many(walked, mm.shelves).get(0), mm.books)) {
            assertFalse(book.eIsProxy(), "a book read during the walk is loaded, not a dead proxy");
            names.add(mm.getName(book));
        }
        List<String> expected = new ArrayList<>();
        for (int k = 0; k < BOOKS; k++) {
            expected.add("Book 1." + k);
        }
        assertEquals(expected, names, "every book of branch 1 read with its name");
    }

    /**
     * {@code eAllContents} over the nested partitions at B = 2, the root and one more. EMF's content
     * iterators resolve one element ahead at every level: returning branch 0, the walk's iterator has
     * already resolved branch 1, and the walk then goes into branch 0, whose book loads must not evict
     * branch 1 before the walk gets back to it; and inside a shelf, likewise for the next book.
     */
    @Test
    void eAllContentsAtABudgetOfTwoVisitsNoEvictedObject() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = manager(base);
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(2);
        session.installEviction(eviction);
        EObject root = session.attachModel(rootId).root();

        List<String> names = new ArrayList<>();
        int proxies = 0;
        for (var walk = root.eAllContents(); walk.hasNext(); ) {
            EObject object = walk.next();
            if (object.eIsProxy()) {
                proxies++;
            } else if (object.eClass() == mm.book) {
                names.add(mm.getName(object));
            }
        }
        assertEquals(0, proxies, "no object visited is a proxy of an evicted partition");
        assertEquals(BRANCHES * BOOKS, names.size(), "every book read with its name: " + names);
    }

    /** Persist the model of the first test, every book a partition inside its branch's; return the root id. */
    private String persist(URI base) {
        DefaultPartitionManager builder = manager(base);
        Resource mono = builder.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        for (int b = 0; b < BRANCHES; b++) {
            EObject branch = mm.create(mm.branch);
            mm.add(library, mm.branches, branch);
            EObject shelf = mm.create(mm.shelf);
            mm.add(branch, mm.shelves, shelf);
            for (int k = 0; k < BOOKS; k++) {
                EObject book = mm.create(mm.book);
                mm.setName(book, "Book " + b + "." + k);
                mm.add(shelf, mm.books, book);
            }
        }
        mono.getContents().add(library);
        String rootId = builder.partition(mono).id();
        for (EObject branch : mm.many(library, mm.branches)) {
            for (EObject book : new ArrayList<>(mm.many(mm.many(branch, mm.shelves).get(0), mm.books))) {
                builder.promoteToPartition(book);
            }
        }
        builder.save();
        return rootId;
    }

    private DefaultPartitionManager manager(URI base) {
        DefaultPartitionManager m = new DefaultPartitionManager(base);
        m.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        m.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
        return m;
    }
}
