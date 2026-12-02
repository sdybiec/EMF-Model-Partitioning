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
import org.eclipse.emf.ecore.xmi.XMLResource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;

/**
 * Splitting and merging partitions (promote and inline, spec §14) while edits are still unsaved, in a
 * session that reopened the model with {@code attachModel}. The equivalence property found both broken
 * (docs/research/experiment-plan.md, workstream 5):
 * <ul>
 *   <li>a book moved and then promoted to a partition of its own before the save lost that partition:
 *       the save took the move's removal for a removal from the model and deleted it;</li>
 *   <li>a merge rewrote the proxies only of referrers the persisted reverse-reference index names, so
 *       a loaded referrer whose reference to the merged partition was made after the last save, and
 *       had become a proxy when that partition was evicted, kept naming the deleted partition.</li>
 * </ul>
 *
 * <p>The model, as {@link ReopenedReparentTest}'s: branches A, B, C and D, one shelf each. Book X is on
 * A's shelf, referenced by the books on B's and C's shelves; book A2, also on A's shelf, references
 * book D.
 */
class RepartitionPendingEditsTest {

    private static final int A = 0;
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
        EObject b = book(shelves[1], "B");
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
     * X moves to a new branch, which is not a partition until the save, and is then promoted to a
     * partition of its own. The move is a removal and an add; the save must not take the removal for X
     * leaving the model and delete the partition X now roots.
     */
    @Test
    void aMovedObjectPromotedBeforeTheSaveKeepsItsPartition() {
        DefaultPartitionManager session = manager();
        EObject root = session.attachModel(rootId).root();
        EObject branch = mm.create(mm.branch);
        mm.add(root, mm.branches, branch);
        EObject shelf = mm.create(mm.shelf);
        mm.add(branch, mm.shelves, shelf);
        EObject x = book(root, A, 0);
        mm.add(shelf, mm.books, x);
        session.promoteToPartition(x);
        session.save();

        assertTrue(Files.exists(partitionFile(xId)), "X's partition was saved, not deleted");
        EObject again = manager().attachModel(rootId).root();
        EObject moved = mm.many(mm.many(mm.many(again, mm.branches).get(4), mm.shelves).get(0), mm.books).get(0);
        assertFalse(moved.eIsProxy(), "the new branch's shelf still holds X");
        assertEquals("X", mm.getName(moved));
        EObject fromC = mm.many(book(again, C, 0), mm.relatedBooks).get(0);
        assertFalse(fromC.eIsProxy(), "and C's reference to X resolves");
        assertEquals("X", mm.getName(fromC));
    }

    /**
     * A2 gains a reference to C's book after the last save. C is evicted, so A2 holds it as a proxy to
     * C's partition, and C is then merged into the root's partition. The reverse-reference index does
     * not know A2's reference yet; the merge must rewrite A2's proxy all the same, or the save persists
     * an href to C's deleted partition.
     */
    @Test
    void aMergeRewritesAnUnsavedReferenceThatEvictionTurnedIntoAProxy() {
        DefaultPartitionManager session = manager();
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        session.installEviction(eviction);
        EObject root = session.attachModel(rootId).root();
        EObject a2 = book(root, A, 1);
        EObject c = book(root, C, 0);
        mm.add(a2, mm.relatedBooks, c); // unsaved: the index does not know it
        eviction.pin(session.partitionById(branchIds[A]));
        eviction.setResidentBudget(2); // the root and A
        eviction.onMemoryPressure();
        assertTrue(mm.many(a2, mm.relatedBooks).size() == 2);
        assertTrue(((org.eclipse.emf.ecore.util.InternalEList<?>) a2.eGet(mm.relatedBooks, false)).basicGet(1)
                instanceof EObject held && held.eIsProxy(), "C was evicted: A2 holds a proxy to it");

        session.inlinePartition(session.partitionById(branchIds[C]));
        session.save();

        assertFalse(read(partitionFile(branchIds[A])).contains(
                new DefaultPartitionUriResolver(base).partitionResourceUri(branchIds[C]).lastSegment()),
                "A2's href no longer names C's deleted partition");
        EObject again = manager().attachModel(rootId).root();
        List<EObject> related = mm.many(book(again, A, 1), mm.relatedBooks);
        assertEquals(2, related.size());
        assertFalse(related.get(1).eIsProxy(), "A2's reference to C's book resolves after the merge");
        assertEquals("C", mm.getName(related.get(1)));
    }

    /**
     * As above, with the referrer in the partition the merge moves the book into: a book T on A's shelf
     * is its own partition; A2, also in A, gains a reference to T after the last save; T's partition is
     * evicted and then merged back into A. The index does not know A2's reference, and A2's proxy names
     * T's deleted partition unless the merge rewrites it.
     */
    @Test
    void aMergeIntoTheReferrersOwnPartitionRewritesItsUnsavedProxy() {
        DefaultPartitionManager builder = manager();
        EObject built = builder.attachModel(rootId).root();
        EObject t = book(mm.many(mm.many(built, mm.branches).get(A), mm.shelves).get(0), "T");
        builder.promoteToPartition(t);
        String tId = ((XMLResource) t.eResource()).getID(t);
        builder.save();

        DefaultPartitionManager session = manager();
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        session.installEviction(eviction);
        EObject root = session.attachModel(rootId).root();
        EObject a2 = book(root, A, 1);
        EObject target = book(root, A, 2);
        assertEquals("T", mm.getName(target));
        mm.add(a2, mm.relatedBooks, target); // unsaved: the index does not know it
        eviction.pin(session.partitionById(branchIds[A]));
        eviction.setResidentBudget(2);
        eviction.onMemoryPressure();
        assertTrue(((org.eclipse.emf.ecore.util.InternalEList<?>) a2.eGet(mm.relatedBooks, false)).basicGet(1)
                instanceof EObject held && held.eIsProxy(), "T was evicted: A2 holds a proxy to it");

        session.inlinePartition(session.partitionById(tId));
        session.save();

        // A2's href must name where T now is, A's own partition: T's partition file is gone. (A lookup
        // across loaded partitions would still find T by its ID, which hid this.)
        String saved = read(partitionFile(branchIds[A]));
        assertFalse(saved.contains(new DefaultPartitionUriResolver(base).partitionResourceUri(tId).lastSegment()),
                "no href names T's deleted partition");
        EObject again = manager().attachModel(rootId).root();
        List<EObject> related = mm.many(book(again, A, 1), mm.relatedBooks);
        assertEquals(2, related.size(), "one reference to T, not two");
        assertFalse(related.get(1).eIsProxy(), "A2's reference to T resolves after the merge");
        assertEquals("T", mm.getName(related.get(1)));
    }

    // --- helpers ------------------------------------------------------------------------------------

    /**
     * A book of a new branch promoted to a partition of its own before the save keeps its own ids when the
     * save makes the branch a partition: the branch's partition records only the objects it holds. It recorded
     * the book's, and those of the book's contents, in its ID map, though they are in the book's partition.
     */
    @Test
    void aNewBranchsPartitionRecordsNoIdsOfAPartitionPromotedInIt() {
        DefaultPartitionManager session = manager();
        EObject root = session.attachModel(rootId).root();
        EObject branch = mm.create(mm.branch);
        mm.add(root, mm.branches, branch);
        EObject shelf = mm.create(mm.shelf);
        mm.add(branch, mm.shelves, shelf);
        EObject promoted = book(shelf, "P");
        session.promoteToPartition(promoted);
        session.save();

        XMLResource branchPartition = (XMLResource) session.partitionOf(branch).resource();
        assertTrue(session.partitionOf(promoted).resource() != branchPartition, "the book is a partition of its own");
        branchPartition.getIDToEObjectMap().forEach((id, object) -> assertTrue(object.eResource() == branchPartition,
                () -> "the branch's partition records " + id + ", which is in " + object.eResource().getURI()));
        assertEquals(session.partitionOf(promoted).id(), ((XMLResource) promoted.eResource()).getID(promoted),
                "the book's id is its partition's");
    }

    private DefaultPartitionManager manager() {
        DefaultPartitionManager m = new DefaultPartitionManager(base);
        m.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        m.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
        return m;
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

    private EObject book(EObject shelf, String name) {
        EObject book = mm.create(mm.book);
        mm.setName(book, name);
        mm.add(shelf, mm.books, book);
        return book;
    }

    private EObject book(EObject root, int branch, int index) {
        return mm.many(mm.many(mm.many(root, mm.branches).get(branch), mm.shelves).get(0), mm.books).get(index);
    }
}
