// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.impl.FileURIHandlerImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.concurrency.ConflictException;
import com.humanfactor.emf.partitioning.store.InMemoryS3Api;
import com.humanfactor.emf.partitioning.store.S3PartitionStore;
import com.humanfactor.emf.partitioning.testutil.LibraryManagers;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * {@code refresh} after a split or a merge that the stored copy it reloads does not have.
 *
 * <ul>
 *   <li>A split and a merge point every reference to the objects they move at the objects' new partition, when
 *       they are called. A refresh after that reloaded a stored copy, whose references name the old one, and nothing
 *       pointed them at the new one again: the save stored them as they were, naming a partition that no longer
 *       held the object, or a file the save deleted. A session that had not loaded the partition holding the object
 *       could not resolve such a reference.</li>
 *   <li>A refresh of the partition a split came out of left the split's partition in place, beside the reloaded copy
 *       that holds its content: two copies of the same objects, both saved.</li>
 *   <li>A refresh after a save that stored a merge and then failed brought the merged partition back, beside the
 *       partition whose stored copy already held its content.</li>
 *   <li>Two more found by the equivalence property's refresh operation: a refresh that undid the merge of a
 *       partition never saved tried to load its stored copy, which did not exist; and a refresh that undid a merge
 *       left a split made since out of the merged content, beside the stored copy it loaded.</li>
 * </ul>
 *
 * <p>Findings 43 to 45 of docs/research/experiment-plan.md. Found by reading the save, not by the equivalence
 * property, which refreshed only after a conflict.
 *
 * <p>The model: a library with branches A and B, a partition each, one book each; A's book is related to B's, and
 * B's to A's.
 *
 * <p>Since 2.0 a split and a merge save (docs/adr/0012-split-and-merge-save.md). The unsaved cut these tests start
 * from is the one a split or a merge leaves when its own save fails; {@code promoteUnsaved} and {@code inlineUnsaved}
 * make it directly.
 */
class RefreshAfterRepartitionTest {

    @TempDir
    Path tmp;

    private LibraryMetamodel mm = new LibraryMetamodel();

    /** A's book, a partition of its own, is merged into A; B, whose book refers to it, is refreshed; then the save. */
    @Test
    void aReferrerRefreshedAfterAMergeIsNotSavedNamingTheDeletedFile() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager builder = LibraryManagers.branchFragmenting(base, mm);
        String bookPartitionId = builder.promoteUnsaved(book(builder.attachModel(rootId).root(), 0)).id();
        builder.save();

        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(rootId).root();
        book(root, 0); // loads A's partition and the book's
        Partition b = session.partitionOf(book(root, 1));
        session.inlineUnsaved(session.partitionById(bookPartitionId));
        session.refresh(b);
        session.save();

        assertEquals(List.of(), PartitionInvariants.saved(session, 5));
        EObject reopened = LibraryManagers.branchFragmenting(base, mm).attachModel(rootId).root();
        EObject related = mm.many(book(reopened, 1), mm.relatedBooks).get(0); // before A's partition is loaded
        assertFalse(related.eIsProxy(), "B's reference to A's book resolves in a session that has not loaded A");
        assertEquals("A", mm.getName(related));
    }

    /** A's book becomes a partition; B, whose book refers to it, is refreshed; then the save. */
    @Test
    void aReferrerRefreshedAfterASplitIsNotSavedNamingTheOldPartition() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(rootId).root();
        Partition b = session.partitionOf(book(root, 1));
        session.promoteUnsaved(book(root, 0));
        session.refresh(b);
        session.save();

        assertEquals(List.of(), PartitionInvariants.saved(session, 5));
        EObject reopened = LibraryManagers.branchFragmenting(base, mm).attachModel(rootId).root();
        EObject related = mm.many(book(reopened, 1), mm.relatedBooks).get(0); // before the book's partition is loaded
        assertFalse(related.eIsProxy(), "B's reference to A's book resolves in a session that has not loaded it");
        assertEquals("A", mm.getName(related));
    }

    /**
     * A's book is a partition of its own, and names its shelf by a container reference. A is merged into the root;
     * the book's partition is refreshed; then the save, which deletes A's file.
     */
    @Test
    void aNestedPartitionRefreshedAfterAMergeIsNotSavedNamingTheDeletedFileAsItsParent() throws Exception {
        mm = new LibraryMetamodel();
        mm.addContainerReference(mm.books, "shelf"); // before any instance
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager builder = LibraryManagers.branchFragmenting(base, mm);
        String bookPartitionId = builder.promoteUnsaved(book(builder.attachModel(rootId).root(), 0)).id();
        builder.save();

        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(rootId).root();
        Partition a = session.partitionOf(mm.many(root, mm.branches).get(0));
        URI aUri = a.resource().getURI();
        session.inlineUnsaved(a);
        session.refresh(session.partitionById(bookPartitionId));
        session.save();

        assertFalse(Files.exists(Path.of(aUri.toFileString())), "the save deleted the merged partition's file");
        String stored = Files.readString(Path.of(session.partitionById(bookPartitionId).resource().getURI().toFileString()));
        assertFalse(stored.contains(aUri.lastSegment()), "the book's stored partition names the deleted file: " + stored);
        assertEquals(List.of(), PartitionInvariants.atRest(session, 5));
    }

    /**
     * A is merged into the root, and the save writes the root, with A's content in it, and then fails at a sidecar.
     * The merge is stored where a refresh reads it: a refresh of the root must not undo it.
     */
    @Test
    void aRefreshAfterASaveThatStoredAMergeAndThenFailedDoesNotBringTheMergedPartitionBack() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        boolean[] fail = {false};
        session.resourceSet().getURIConverter().getURIHandlers().add(0, new FileURIHandlerImpl() {
            @Override
            public OutputStream createOutputStream(URI uri, Map<?, ?> options) throws IOException {
                if (fail[0] && !uri.toString().contains("/partitions/") && !uri.toString().contains("/journal/")) {
                    fail[0] = false;
                    throw new IOException("disk full"); // the first sidecar write in place, after the partitions'
                }
                return super.createOutputStream(uri, options);
            }
        });
        EObject root = session.attachModel(rootId).root();
        Partition a = session.partitionOf(book(root, 0));
        String aId = a.id();
        Path aFile = Path.of(a.resource().getURI().toFileString());
        session.inlineUnsaved(a);
        fail[0] = true;
        session.save(); // committed (ADR 0018): the write that fails in place is finished later

        EObject fresh = session.refresh(session.partitionById(rootId));
        assertEquals("A", mm.getName(book(fresh, 0)), "the root's stored copy holds A's content");
        assertNull(session.partitionById(aId), "so the merged partition does not come back beside it");
        assertEquals(List.of(), PartitionInvariants.atRest(session, 5));
        session.save();
        assertFalse(Files.exists(aFile), "and the next save deletes its file");
    }

    /**
     * A's book becomes a partition; A, which the split took it out of, is refreshed; then the save. The split is one
     * of A's unsaved changes: left in place, the book's partition was saved beside A's stored copy, which holds the
     * book too, and B's reference and A's containment then led to two different books.
     */
    @Test
    void refreshingThePartitionASplitCameOutOfUndoesTheSplit() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(rootId).root();
        Partition a = session.partitionOf(book(root, 0));
        mm.many(book(root, 1), mm.relatedBooks).get(0); // B's reference to A's book, resolved
        String madeId = session.promoteUnsaved(book(root, 0)).id();

        session.refresh(a);
        assertNull(session.partitionById(madeId), "the split is undone with A's other unsaved changes");
        assertSame(book(root, 0), mm.many(book(root, 1), mm.relatedBooks).get(0), "B refers to the book A holds");
        assertEquals(List.of(), PartitionInvariants.atRest(session, 5));
        session.save();
        assertEquals(List.of(), PartitionInvariants.saved(session, 5));

        DefaultPartitionManager cold = LibraryManagers.branchFragmenting(base, mm);
        EObject reopened = cold.attachModel(rootId).root();
        assertSame(book(reopened, 0), mm.many(book(reopened, 1), mm.relatedBooks).get(0), "one book, not two");
        assertEquals(3, cold.modelPartitions(cold.partitionById(rootId)).size(), "the root's, A's and B's");
    }

    /**
     * Another session merges A's book, a partition of its own, back into A. This session, which has changed A,
     * conflicts and refreshes A: the copy it reloads holds the book, so the book's partition is no longer one.
     */
    @Test
    void aRefreshThatFindsAnotherSessionsMergeDropsTheMergedPartition() {
        URI base = URI.createURI("s3://tessera/models/lib");
        InMemoryS3Api bucket = new InMemoryS3Api("tessera");
        String rootId = persist(overStore(base, bucket), base);
        DefaultPartitionManager builder = overStore(base, bucket);
        String bookPartitionId = builder.promoteUnsaved(book(builder.attachModel(rootId).root(), 0)).id();
        builder.save();

        DefaultPartitionManager session = overStore(base, bucket);
        EObject root = session.attachModel(rootId).root();
        book(root, 0); // loads A's partition and the book's
        Partition a = session.partitionOf(mm.many(root, mm.branches).get(0));
        mm.setName(mm.many(root, mm.branches).get(0), "edited here");

        DefaultPartitionManager other = overStore(base, bucket);
        book(other.attachModel(rootId).root(), 0);
        other.inlineUnsaved(other.partitionById(bookPartitionId));
        other.save();

        assertThrows(ConflictException.class, session::save);
        session.refresh(a);
        assertNull(session.partitionById(bookPartitionId), "A's stored copy holds the book: it is no partition now");
        assertEquals(List.of(), PartitionInvariants.atRest(session, 5));
        mm.setName(book(root, 0), "edited after the refresh");
        session.save();
        assertEquals(List.of(), PartitionInvariants.saved(session, 5));

        EObject reopened = overStore(base, bucket).attachModel(rootId).root();
        assertEquals("edited after the refresh", mm.getName(book(reopened, 0)));
        assertSame(book(reopened, 0), mm.many(book(reopened, 1), mm.relatedBooks).get(0));
    }

    /**
     * A's book becomes a partition and is merged back, never saved; then A is refreshed. The merge queued a delete
     * of a stored copy the book's partition never had, and the refresh, undoing the merge, loaded it.
     */
    @Test
    void refreshingAfterASplitAndAMergeBeforeAnySaveLoadsNoFileThatWasNeverWritten() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(rootId).root();
        Partition a = session.partitionOf(book(root, 0));
        Partition made = session.promoteUnsaved(book(root, 0));
        session.inlineUnsaved(made);

        session.refresh(a);
        assertNull(session.partitionById(made.id()));
        assertEquals("A", mm.getName(book(root, 0)));
        assertEquals(List.of(), PartitionInvariants.atRest(session, 5));
        session.save();
        assertEquals(List.of(), PartitionInvariants.saved(session, 5));
    }

    /**
     * A is merged into the root, and then its book, now in the root's partition, becomes a partition of its own;
     * the root is refreshed. Undoing the merge loads A's stored copy, which holds the book itself: the split, made
     * since, is undone with it, or the book is stored twice.
     */
    @Test
    void refreshingUndoesASplitOutOfAPartitionItsUndoneMergeBringsBack() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(rootId).root();
        Partition a = session.partitionOf(book(root, 0));
        String aId = a.id();
        session.inlineUnsaved(a);
        Partition made = session.promoteUnsaved(book(root, 0));

        EObject fresh = session.refresh(session.partitionById(rootId)); // the root's objects are new ones now
        assertNull(session.partitionById(made.id()), "the split is undone with the merge");
        assertEquals(aId, session.partitionOf(book(fresh, 0)).id(), "the book is A's again");
        assertEquals(List.of(), PartitionInvariants.atRest(session, 5));
        session.save();
        assertEquals(List.of(), PartitionInvariants.saved(session, 5));

        DefaultPartitionManager cold = LibraryManagers.branchFragmenting(base, mm);
        EObject reopened = cold.attachModel(rootId).root();
        assertSame(book(reopened, 0), mm.many(book(reopened, 1), mm.relatedBooks).get(0), "one book, not two");
        assertEquals(3, cold.modelPartitions(cold.partitionById(rootId)).size(), "the root's, A's and B's");
    }

    /**
     * B's book becomes a partition. The save commits, then writes A, whose book refers to it, naming the book's new
     * partition, and fails writing B in place. The save is committed (ADR 0018): a refresh of B reads B as the save
     * left it, so the split stays, and the next save finishes writing it. A, evicted meanwhile, keeps a stored reference
     * that resolves.
     */
    @Test
    void aRefreshAfterASaveThatFailedWhileApplyingKeepsTheCommittedSplit() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        String[] fail = {null};
        session.resourceSet().getURIConverter().getURIHandlers().add(0, new FileURIHandlerImpl() {
            @Override
            public OutputStream createOutputStream(URI uri, Map<?, ?> options) throws IOException {
                if (uri.lastSegment().equals(fail[0])) {
                    fail[0] = null;
                    throw new IOException("disk full"); // nothing written
                }
                return super.createOutputStream(uri, options);
            }
        });
        EObject root = session.attachModel(rootId).root();
        Partition a = session.partitionOf(book(root, 0));
        Partition b = session.partitionOf(book(root, 1));
        mm.many(book(root, 0), mm.relatedBooks).get(0); // A's reference to B's book, resolved
        Partition made = session.promoteUnsaved(book(root, 1));
        fail[0] = b.resource().getURI().lastSegment(); // A is registered before B: written first
        session.save(); // committed (ADR 0018): the write that fails in place is finished later
        assertFalse(a.isDirty(), "A was written, naming the book's partition");
        a.resource().unload(); // evicted

        session.refresh(b);
        assertNotNull(session.partitionById(made.id()), "the save committed the split: a refresh does not undo it");
        session.save();
        assertEquals(List.of(), PartitionInvariants.saved(session, 5));

        EObject reopened = LibraryManagers.branchFragmenting(base, mm).attachModel(rootId).root();
        EObject related = mm.many(book(reopened, 0), mm.relatedBooks).get(0); // before B's partition is loaded
        assertFalse(related.eIsProxy(), "A's reference to B's book resolves");
        assertEquals("B", mm.getName(related));
    }

    /**
     * Branch A gets a first book that cites the book after it, a reference with an opposite; A is merged into the
     * root and saved, split out again, unsaved, and the root is refreshed. The root's stored copy names the later
     * book from the first by its ID, which EMF resolves as it loads. Finding 57: the load looked that ID up in the
     * other loaded partitions before it had read so far, found the copy in A's split, and pointed the reloaded book
     * at it, and the opposite with it. The refresh then dropped the split, and the citation with it.
     */
    @Test
    void aRefreshAfterAnUnsavedSplitResolvesTheReloadedCopysOwnReferences() {
        mm = new LibraryMetamodel();
        EReference cites = mm.addOppositeReferences(mm.book, "cites", mm.book, "citedBy"); // before any instance
        URI base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager builder = LibraryManagers.branchFragmenting(base, mm);
        String rootId = persist(builder, base);
        EObject built = builder.attachModel(rootId).root();
        EObject later = book(built, 0);
        EObject first = mm.create(mm.book);
        mm.setName(first, "A0");
        mm.many(later.eContainer(), mm.books).add(0, first);
        mm.add(first, cites, later);
        builder.save();
        builder.inlinePartition(builder.partitionOf(mm.many(built, mm.branches).get(0))); // saves

        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(rootId).root();
        session.promoteUnsaved(mm.many(root, mm.branches).get(0));
        session.refresh(session.partitionById(rootId));

        EObject reloaded = session.partitionById(rootId).root();
        List<EObject> books = mm.many(mm.many(mm.many(reloaded, mm.branches).get(0), mm.shelves).get(0), mm.books);
        assertEquals(List.of(books.get(1)), mm.many(books.get(0), cites), "the first book cites the later one");
        assertEquals(List.of(books.get(0)), mm.many(books.get(1), cites.getEOpposite()), "and is cited by it");
        assertEquals(List.of(), PartitionInvariants.atRest(session, 5));
    }

    private String persist(URI base) {
        return persist(LibraryManagers.branchFragmenting(base, mm), base);
    }

    private DefaultPartitionManager overStore(URI base, InMemoryS3Api bucket) {
        DefaultPartitionManager manager = LibraryManagers.branchFragmenting(base, mm);
        manager.installStore(new S3PartitionStore(bucket));
        return manager;
    }

    private String persist(DefaultPartitionManager builder, URI base) {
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
        mm.add(books[1], mm.relatedBooks, books[0]);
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
