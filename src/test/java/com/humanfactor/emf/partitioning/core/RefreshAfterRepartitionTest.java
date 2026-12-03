// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.impl.FileURIHandlerImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.testutil.LibraryManagers;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * {@code refresh} between a split or a merge and the save that stores it. A split and a merge point every reference
 * to the objects they move at the objects' new partition, when they are called. A refresh after that reloads a stored
 * copy, whose references name the old one, and nothing points them at the new one again: the save stores them as
 * they are, naming a partition that no longer holds the object, or a file the save deletes.
 *
 * <p>Found by reading the save for docs/research/proposal-split-merge-save.md, not by the equivalence property, which
 * refreshes only after a conflict. <b>These tests fail on main: they are reproductions, with no fix yet.</b>
 *
 * <p>The model: a library with branches A and B, a partition each, one book each; A's book is related to B's, and
 * B's to A's.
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
        String bookPartitionId = builder.promoteToPartition(book(builder.attachModel(rootId).root(), 0)).id();
        builder.save();

        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(rootId).root();
        book(root, 0); // loads A's partition and the book's
        Partition b = session.partitionOf(book(root, 1));
        session.inlinePartition(session.partitionById(bookPartitionId));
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
        session.promoteToPartition(book(root, 0));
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
        String bookPartitionId = builder.promoteToPartition(book(builder.attachModel(rootId).root(), 0)).id();
        builder.save();

        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(rootId).root();
        Partition a = session.partitionOf(mm.many(root, mm.branches).get(0));
        URI aUri = a.resource().getURI();
        session.inlinePartition(a);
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
                if (fail[0] && !uri.toString().contains("/partitions/")) {
                    fail[0] = false;
                    throw new IOException("disk full"); // the first sidecar write, after the partitions'
                }
                return super.createOutputStream(uri, options);
            }
        });
        EObject root = session.attachModel(rootId).root();
        Partition a = session.partitionOf(book(root, 0));
        String aId = a.id();
        Path aFile = Path.of(a.resource().getURI().toFileString());
        session.inlinePartition(a);
        fail[0] = true;
        assertThrows(UncheckedIOException.class, session::save);

        EObject fresh = session.refresh(session.partitionById(rootId));
        assertEquals("A", mm.getName(book(fresh, 0)), "the root's stored copy holds A's content");
        assertNull(session.partitionById(aId), "so the merged partition does not come back beside it");
        assertEquals(List.of(), PartitionInvariants.atRest(session, 5));
        session.save();
        assertFalse(Files.exists(aFile), "and the next save deletes its file");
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
