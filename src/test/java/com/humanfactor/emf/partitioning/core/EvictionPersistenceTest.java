// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.impl.ExtensibleURIConverterImpl;
import org.eclipse.emf.ecore.xmi.XMLResource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;

/**
 * What eviction leaves behind, on disk and in memory, when it runs between edits and the save. The
 * equivalence property's checks of the persisted state (docs/research/experiment-plan.md, workstream 5)
 * found each of these:
 * <ul>
 *   <li>evicting a partition marked its parent modified, so a model just saved had a dirty partition;</li>
 *   <li>a partition first written by eviction, not by a save, was missing from the partition catalog;</li>
 *   <li>a merge dropped the merged partition's entry from the reverse-reference index, so a target of
 *       its references that moved before the next save kept a stale href in the referrer;</li>
 *   <li>a partition root moved and then evicted before the save was taken for removed from the model,
 *       and the save deleted its partition;</li>
 *   <li>eviction wrote a stale href, to an object moved since its target's partition was evicted, that a
 *       reference made since the last save held; reloaded, the reference was in its list twice;</li>
 *   <li>a merge deleted the merged partition's file while hrefs to an object moved out of it since the last
 *       save still named it, so until the save they resolved to nothing;</li>
 *   <li>removing a branch left a nested partition on disk when that partition was new and still loaded
 *       but the branch had been evicted and reloaded since: the reloaded branch holds a proxy for it, with
 *       no file yet to load.</li>
 * </ul>
 *
 * <p>The model: branches A to D, a partition each, one shelf each, one book on each shelf ("A" to "D").
 * Branches name their library by a container reference, the opposite of the library's branches, as in
 * the extended library; and a book's {@code cites} has {@code citedBy} as its opposite, as a writer's books
 * have a book's author.
 *
 * <p>Since 2.0 a split and a merge save (docs/adr/0012-split-and-merge-save.md). The unsaved cut these tests start
 * from is the one a split or a merge leaves when its own save fails; {@code promoteUnsaved} and {@code inlineUnsaved}
 * make it directly.
 */
class EvictionPersistenceTest {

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
    private String[] bookIds;
    private org.eclipse.emf.ecore.EReference cites;

    @BeforeEach
    void persistModel() {
        mm.addContainerReference(mm.branches, "library");
        cites = mm.addOppositeReferences(mm.book, "cites", mm.book, "citedBy");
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
        List<EObject> branches = mm.many(library, mm.branches);
        branchIds = branches.stream().map(b -> builder.partitionOf(b).id()).toArray(String[]::new);
        bookIds = branches.stream().map(b -> ((XMLResource) b.eResource()).getID(bookOf(b))).toArray(String[]::new);
        builder.save();
    }

    /** Evicting a partition puts a proxy for its root in its parent's list; that is not an edit of the parent. */
    @Test
    void evictingAPartitionLeavesItsParentClean() {
        DefaultPartitionManager session = manager();
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        session.installEviction(eviction);
        EObject root = session.attachModel(rootId).root();
        assertEquals("A", mm.getName(bookOf(mm.many(root, mm.branches).get(A))), "branch A is loaded");
        Partition rootPartition = session.partitionById(rootId);
        assertFalse(rootPartition.isDirty(), "loading A is not an edit of the root");

        eviction.setResidentBudget(1);
        eviction.onMemoryPressure();

        assertFalse(session.partitionById(branchIds[A]).isLoaded(), "A was evicted");
        assertFalse(rootPartition.isDirty(), "nor is evicting it");
    }

    /**
     * A book promoted to a partition of its own and evicted before the save. Before 2.0, eviction wrote it on its
     * own and the catalog, which says which model a partition belongs to, missed it. Now a pass outside an operation
     * leaves it resident, and the pass at the end of one saves the model before evicting it, so the catalog lists
     * it.
     */
    @Test
    void aPartitionEvictedBeforeItWasEverSavedIsCataloged() {
        DefaultPartitionManager session = manager();
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        session.installEviction(eviction);
        EObject root = session.attachModel(rootId).root();
        EObject book = bookOf(mm.many(root, mm.branches).get(A));
        session.promoteUnsaved(book);
        String bookPartition = session.partitionOf(book).id();

        eviction.setResidentBudget(1);
        eviction.onMemoryPressure();
        assertTrue(session.partitionById(bookPartition).isLoaded(), "a pass outside an operation leaves it");
        assertFalse(Files.exists(partitionFile(bookPartition)), "unwritten");

        session.operation().close(); // the pass between operations
        assertFalse(session.partitionById(bookPartition).isLoaded(), "the book's partition was evicted");
        assertTrue(Files.exists(partitionFile(bookPartition)), "once the model's save had written it");

        PartitionCatalog catalog = new PartitionCatalog(new ExtensibleURIConverterImpl(), base);
        assertEquals(rootId, catalog.modelIdOf(bookPartition), "the catalog lists it, in the root's model");
    }

    /**
     * Book A is its own partition and references book D. A is merged back into its branch, and book D then
     * moves to branch B. Until branch A is saved, which records its references, the index must still name a
     * referrer of book D: otherwise the move is not held for re-homing, eviction writes it out before the
     * save, and branch A's href keeps naming D's partition, which no longer holds book D.
     */
    @Test
    void aMergeKeepsTheMergedPartitionsReferencesIndexed() {
        DefaultPartitionManager builder = manager();
        EObject built = builder.attachModel(rootId).root();
        builder.promoteUnsaved(bookOf(mm.many(built, mm.branches).get(A)));
        builder.save();
        DefaultPartitionManager referrer = manager(); // the reference is indexed under book A's partition alone
        EObject linked = referrer.attachModel(rootId).root();
        EObject a = bookOf(mm.many(linked, mm.branches).get(A));
        mm.add(a, mm.relatedBooks, bookOf(mm.many(linked, mm.branches).get(D)));
        String aPartition = referrer.partitionOf(a).id();
        referrer.save();

        DefaultPartitionManager session = manager();
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        session.installEviction(eviction);
        EObject root = session.attachModel(rootId).root();
        EObject merged = bookOf(mm.many(root, mm.branches).get(A));
        assertEquals(aPartition, session.partitionOf(merged).id(), "book A roots its own partition");
        session.inlineUnsaved(session.partitionOf(merged));
        EObject d = bookOf(mm.many(root, mm.branches).get(D));
        mm.add(shelfOf(mm.many(root, mm.branches).get(B)), mm.books, d);
        eviction.pin(session.partitionById(branchIds[A]));
        eviction.setResidentBudget(2); // the root and branch A
        eviction.onMemoryPressure();
        session.save();

        assertFalse(read(partitionFile(branchIds[A])).contains(fileName(branchIds[D])),
                "branch A's href to book D no longer names D's partition");
        EObject again = manager().attachModel(rootId).root();
        EObject reference = mm.many(bookOf(mm.many(again, mm.branches).get(A)), mm.relatedBooks).get(0);
        assertFalse(reference.eIsProxy(), "book A's reference to book D resolves after a cold reopen");
        assertEquals("D", mm.getName(reference));
    }

    /**
     * Book A is its own partition. It moves to branch B's shelf, and its partition is evicted before the
     * save. Eviction puts a proxy for the book in B's shelf in place of the object the move recorded, which
     * is left with no container; the save must not take that for the book leaving the model.
     */
    @Test
    void aPartitionRootMovedAndThenEvictedKeepsItsPartition() {
        DefaultPartitionManager builder = manager();
        EObject built = builder.attachModel(rootId).root();
        builder.promoteUnsaved(bookOf(mm.many(built, mm.branches).get(A)));
        builder.save();
        String aPartition = bookIds[A];

        DefaultPartitionManager session = manager();
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        session.installEviction(eviction);
        EObject root = session.attachModel(rootId).root();
        EObject a = bookOf(mm.many(root, mm.branches).get(A));
        assertEquals(aPartition, session.partitionOf(a).id(), "book A roots its own partition");
        mm.add(shelfOf(mm.many(root, mm.branches).get(B)), mm.books, a);
        eviction.pin(session.partitionById(branchIds[A]));
        eviction.pin(session.partitionById(branchIds[B]));
        eviction.setResidentBudget(3);
        eviction.onMemoryPressure();
        assertFalse(session.partitionById(aPartition).isLoaded(), "book A's partition was evicted");
        session.save();

        assertTrue(Files.exists(partitionFile(aPartition)), "book A's partition was not deleted");
        EObject again = manager().attachModel(rootId).root();
        List<EObject> onB = mm.many(shelfOf(mm.many(again, mm.branches).get(B)), mm.books);
        assertEquals(List.of("B", "A"), onB.stream().map(mm::getName).toList(), "branch B's shelf holds book A");
        assertTrue(mm.many(shelfOf(mm.many(again, mm.branches).get(A)), mm.books).isEmpty(), "and A's is empty");
    }

    /**
     * Book B cites book A, a reference made since the last save, which the index does not know. A's branch is
     * evicted, so B holds a proxy to book A in A's partition; book A then moves onto B's shelf, and B's branch
     * is evicted. Its file must not name A's partition for book A: reloaded, book A's {@code citedBy}, saved
     * in the same file, adds A to B's {@code cites} beside the proxy, and B cites A twice.
     */
    @Test
    void evictionWritesNoStaleHrefToAMovedObject() {
        DefaultPartitionManager session = manager();
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        session.installEviction(eviction);
        EObject root = session.attachModel(rootId).root();
        EObject b = bookOf(mm.many(root, mm.branches).get(B));
        mm.add(b, cites, bookOf(mm.many(root, mm.branches).get(A)));
        eviction.pin(session.partitionById(branchIds[B]));
        eviction.setResidentBudget(2); // the root and branch B
        eviction.onMemoryPressure();
        assertTrue(session.partitionById(branchIds[A]).isLoaded(), "A's branch, changed, stays outside an operation");
        session.operation().close(); // the pass between operations saves the model, then evicts
        assertFalse(session.partitionById(branchIds[A]).isLoaded(), "A's branch was evicted");

        EObject a = bookOf(mm.many(root, mm.branches).get(A));
        mm.add(shelfOf(mm.many(root, mm.branches).get(B)), mm.books, a);
        eviction.unpin(session.partitionById(branchIds[B]));
        eviction.setResidentBudget(1);
        session.operation().close();
        assertFalse(session.partitionById(branchIds[B]).isLoaded(), "B's branch was evicted too");

        assertFalse(read(partitionFile(branchIds[B])).contains(fileName(branchIds[A])),
                "B's file names no location in A's partition");
        List<EObject> onB = mm.many(shelfOf(mm.many(root, mm.branches).get(B)), mm.books);
        assertEquals(List.of("B", "A"), onB.stream().map(mm::getName).toList());
        assertEquals(List.of("A"), mm.many(onB.get(0), cites).stream().map(mm::getName).toList(),
                "B cites A once");
        session.save();
        EObject again = manager().attachModel(rootId).root();
        EObject cold = bookOf(mm.many(again, mm.branches).get(B));
        assertEquals(List.of("A"), mm.many(cold, cites).stream().map(mm::getName).toList(),
                "and once after a cold reopen");
    }

    /**
     * Book C, on C's shelf, references book A; book A moves to B's shelf, and A's branch is then merged into the
     * root's partition, whose file the save then deletes. C's reference is a proxy to A's partition, and keeps that
     * URI (design review, section 11): it must resolve where book A is now, not through A's file. Resolving it
     * through the file would create an empty resource for the deleted file, which under EMF Transaction stays in the
     * resource set marked loaded and hides the partition when a split creates it again. The save then writes C's
     * href where book A is.
     */
    @Test
    void aMergeLeavesNoHrefToItsDeletedFileForAnObjectMovedOutOfIt() {
        DefaultPartitionManager builder = manager();
        EObject built = builder.attachModel(rootId).root();
        mm.add(bookOf(mm.many(built, mm.branches).get(C)), mm.relatedBooks, bookOf(mm.many(built, mm.branches).get(A)));
        builder.save();

        DefaultPartitionManager session = manager();
        EObject root = session.attachModel(rootId).root();
        EObject c = bookOf(mm.many(root, mm.branches).get(C));
        assertTrue(((org.eclipse.emf.ecore.util.InternalEList<?>) c.eGet(mm.relatedBooks, false)).basicGet(0)
                instanceof EObject proxy && proxy.eIsProxy(), "C holds book A as a proxy to A's partition");
        EObject a = bookOf(mm.many(root, mm.branches).get(A));
        mm.add(shelfOf(mm.many(root, mm.branches).get(B)), mm.books, a);
        session.inlineUnsaved(session.partitionById(branchIds[A]));
        assertTrue(Files.exists(partitionFile(branchIds[A])), "the merge leaves A's partition file for the save");

        EObject reference = mm.many(c, mm.relatedBooks).get(0);
        assertFalse(reference.eIsProxy(), "before the save, C's reference resolves to book A");
        assertEquals("A", mm.getName(reference));
        Resource aFile = session.resourceSet().getResource(partitionUri(branchIds[A]), false);
        assertTrue(aFile == null || !aFile.isLoaded(), "resolving it made no resource for A's partition: " + aFile);
        session.save();
        assertFalse(Files.exists(partitionFile(branchIds[A])), "the save deleted A's partition file");
        assertFalse(read(partitionFile(branchIds[C])).contains(fileName(branchIds[A])),
                "the save wrote C's href where book A is now");
        EObject again = manager().attachModel(rootId).root();
        EObject cold = mm.many(bookOf(mm.many(again, mm.branches).get(C)), mm.relatedBooks).get(0);
        assertEquals("A", mm.getName(cold), "and after the save and a cold reopen");
    }

    /**
     * Book A is promoted to a partition of its own and kept loaded, unsaved, while its branch is evicted and
     * reloaded: the reloaded branch holds a proxy for book A, whose partition has no file yet. Removing the
     * branch must remove book A's partition with it, not save it as an orphan.
     */
    @Test
    void removingABranchRemovesANewNestedPartitionItsReloadHoldsAsAProxy() {
        DefaultPartitionManager session = manager();
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        session.installEviction(eviction);
        EObject root = session.attachModel(rootId).root();
        EObject a = bookOf(mm.many(root, mm.branches).get(A));
        session.promoteUnsaved(a);
        Partition book = session.partitionOf(a);
        eviction.pin(book);
        eviction.setResidentBudget(1);
        eviction.onMemoryPressure();
        // Before 2.0 this pass saved and evicted A's branch, changed by the split, while book A's partition was
        // still unsaved; the branch, reloaded, then held book A as a proxy to a file not yet written.
        assertTrue(session.partitionById(branchIds[A]).isLoaded(), "A's branch, changed, stays until a save");
        assertTrue(book.isLoaded() && !Files.exists(partitionFile(book.id())), "book A's partition is loaded, unsaved");

        EObject branch = mm.many(root, mm.branches).get(A);
        mm.many(root, mm.branches).remove(branch);
        eviction.unpin(book);
        session.save();

        assertFalse(Files.exists(partitionFile(book.id())), "book A's partition was not saved as an orphan");
        PartitionCatalog catalog = new PartitionCatalog(new ExtensibleURIConverterImpl(), base);
        assertEquals(null, catalog.modelIdOf(book.id()), "nor left in the catalog");
    }

    // --- helpers ------------------------------------------------------------------------------------

    private DefaultPartitionManager manager() {
        DefaultPartitionManager m = new DefaultPartitionManager(base);
        m.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        m.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
        return m;
    }

    private EObject shelfOf(EObject branch) {
        return mm.many(branch, mm.shelves).get(0);
    }

    private EObject bookOf(EObject branch) {
        return mm.many(shelfOf(branch), mm.books).get(0);
    }

    private String fileName(String partitionId) {
        return new DefaultPartitionUriResolver(base).partitionResourceUri(partitionId).lastSegment();
    }

    private URI partitionUri(String id) {
        return new DefaultPartitionUriResolver(base).partitionResourceUri(id);
    }

    private Path partitionFile(String id) {
        return Path.of(new DefaultPartitionUriResolver(base).partitionResourceUri(id).toFileString());
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
