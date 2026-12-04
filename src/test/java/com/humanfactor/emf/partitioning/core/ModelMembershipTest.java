// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.file.Path;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.ModelMembership.Standing;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;

/**
 * {@link ModelMembership}: each way an object can stand relative to its model, and the eviction saver's use of it.
 * The model: branches A to D, a partition each, one shelf each, one book on each shelf.
 */
class ModelMembershipTest {

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = new LibraryMetamodel();
    private URI base;
    private String rootId;
    private String[] branchIds;
    private DefaultPartitionManager session;
    private DefaultEvictionManager eviction;
    private EObject root;

    @BeforeEach
    void openPersistedModel() {
        base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager builder = manager();
        Resource mono = builder.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        for (int i = 0; i < 4; i++) {
            EObject branch = mm.create(mm.branch);
            mm.add(library, mm.branches, branch);
            EObject shelf = mm.create(mm.shelf);
            mm.add(branch, mm.shelves, shelf);
            EObject book = mm.create(mm.book);
            mm.setName(book, String.valueOf((char) ('A' + i)));
            mm.add(shelf, mm.books, book);
        }
        mono.getContents().add(library);
        rootId = builder.partition(mono).id();
        branchIds = mm.many(library, mm.branches).stream().map(b -> builder.partitionOf(b).id())
                .toArray(String[]::new);
        builder.save();

        session = manager();
        eviction = new DefaultEvictionManager();
        session.installEviction(eviction);
        root = session.attachModel(rootId).root();
    }

    @Test
    void aBookOfALoadedBranchIsInTheModel() {
        assertEquals(Standing.IN_MODEL, standing(bookOf(0)));
    }

    @Test
    void aBranchWhoseLibraryWasEvictedIsUnderAPersistedParent() {
        EObject a = branch(0);
        bookOf(0);
        eviction.setProtectRoots(false);
        eviction.pin(session.partitionOf(a));
        eviction.setResidentBudget(1);
        eviction.onMemoryPressure(); // the library goes; branch A stays, its container the library's dead copy
        assertFalse(session.partitionById(rootId).isLoaded(), "the library was evicted");
        assertEquals(Standing.UNDER_PERSISTED_PARENT, standing(a));
    }

    @Test
    void aBranchLoadedByItsUriIsUnlinked() {
        EObject d = loadByUri(3);
        assertNull(d.eContainer(), "not reached through the library");
        assertEquals(Standing.UNLINKED, standing(d));
        assertEquals(Standing.UNLINKED, standing(mm.many(d, mm.shelves).get(0)), "nor are its contents");
    }

    @Test
    void aRemovedBranchAndItsContentsAreRemoved() {
        EObject c = branch(2);
        EObject book = bookOf(2);
        mm.many(root, mm.branches).remove(c);
        assertEquals(Standing.REMOVED, standing(c));
        assertEquals(Standing.REMOVED, standing(book));
    }

    @Test
    void aRemovedBranchHeldOutsideTheModelIsRemoved() {
        EObject c = branch(2);
        EObject book = bookOf(2);
        mm.many(root, mm.branches).remove(c);
        mm.add(mm.create(mm.library), mm.branches, c); // held as EMF Transaction's change description holds a redo's
        assertEquals(Standing.REMOVED, standing(book));
    }

    @Test
    void aMovedBookIsInTheModel() {
        EObject book = bookOf(2);
        mm.add(shelfOf(0), mm.books, book); // a removal and an add
        assertEquals(Standing.IN_MODEL, standing(book));
    }

    @Test
    void anObjectHeldOutsideTheModelIsDetached() {
        EObject branch = branch(1);
        root.eSetDeliver(false); // no removal reaches maintenance
        try {
            mm.many(root, mm.branches).remove(branch);
        } finally {
            root.eSetDeliver(true);
        }
        EObject holder = mm.create(mm.library); // not the model's root, nor any partition's
        mm.add(holder, mm.branches, branch);
        assertEquals(Standing.DETACHED, standing(bookOf(branch)));
    }

    /**
     * A partition loaded by its URI and edited before navigation links it is in the model: under a budget, the pass
     * at the end of an operation saves the model and evicts it. It was taken for removed, and kept resident, dirty,
     * until the next save.
     */
    @Test
    void anEditedUnlinkedPartitionIsSavedAndEvicted() {
        EObject d = loadByUri(3);
        mm.setName(bookOf(d), "edited");
        Partition partition = session.partitionById(branchIds[3]);
        assertEquals(true, partition.isDirty());
        eviction.setResidentBudget(1);
        eviction.onMemoryPressure();
        assertTrue(partition.isLoaded(), "a pass outside an operation evicts no changed partition (since 2.0)");
        session.operation().close();
        assertFalse(partition.isLoaded(), "saved and evicted");

        EObject again = manager().attachModel(rootId).root();
        assertEquals("edited", mm.getName(bookOf(mm.many(again, mm.branches).get(3))), "and the edit persisted");
    }

    @Test
    void aRemovedEditedPartitionStaysResidentUntilTheSave() {
        EObject c = branch(2);
        mm.setName(bookOf(2), "edited");
        mm.many(root, mm.branches).remove(c);
        Partition partition = session.partitionById(branchIds[2]);
        eviction.setResidentBudget(1);
        eviction.onMemoryPressure();
        assertEquals(true, partition.isLoaded(), "removed since the last save: the save deletes it, eviction keeps it");
    }

    private Standing standing(EObject object) {
        return session.inspect(state -> new ModelMembership(state.bookkeeping(), state.maintenance().pendingRemovals(),
                state.maintenance().pendingMovesIncludingEvicted()).of(object));
    }

    private EObject loadByUri(int branch) {
        URI uri = new DefaultPartitionUriResolver(base).partitionResourceUri(branchIds[branch]);
        return session.resourceSet().getResource(uri, true).getContents().get(0); // as a referrer is loaded
    }

    private EObject branch(int index) {
        return mm.many(root, mm.branches).get(index);
    }

    private EObject shelfOf(int index) {
        return mm.many(branch(index), mm.shelves).get(0);
    }

    private EObject bookOf(int index) {
        return bookOf(branch(index));
    }

    private EObject bookOf(EObject branch) {
        return mm.many(mm.many(branch, mm.shelves).get(0), mm.books).get(0);
    }

    private DefaultPartitionManager manager() {
        DefaultPartitionManager m = new DefaultPartitionManager(base);
        m.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        m.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
        return m;
    }
}
