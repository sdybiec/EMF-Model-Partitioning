// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.impl.ExtensibleURIConverterImpl;
import org.eclipse.emf.ecore.resource.impl.FileURIHandlerImpl;
import org.eclipse.emf.ecore.xmi.XMLResource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.testutil.LibraryManagers;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * A merge is an unsaved change until the save, which deletes the merged partition's stored copy (finding 39), and two
 * ways of dropping unsaved changes must drop it too. A refresh of the partition that took in the merged content
 * reloaded a stored copy that names the merged partition's file, which this session then hid and the save deleted:
 * the content was lost. A release of the model kept the stored copy, but not the merged partition's catalog and index
 * entries, which the next save wrote without it.
 *
 * <p>The model: a library with branches A and B, a partition each, one book each; A's book is related to B's, and
 * B's to A's.
 *
 * <p>Since 2.0 a split and a merge save (docs/adr/0012-split-and-merge-save.md). The unsaved cut these tests start
 * from is the one a split or a merge leaves when its own save fails; {@code promoteUnsaved} and {@code inlineUnsaved}
 * make it directly.
 */
class UnsavedMergeUndoTest {

    @TempDir
    Path tmp;

    private LibraryMetamodel mm = new LibraryMetamodel();

    @Test
    void refreshingThePartitionAMergeWentIntoUndoesTheMerge() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(rootId).root();
        Partition a = session.partitionOf(book(root, 0));
        String aId = a.id();
        Path aFile = fileOf(a);
        mm.many(book(root, 1), mm.relatedBooks).get(0); // B's reference to A's book, resolved
        session.inlineUnsaved(a);
        assertNull(session.partitionById(aId));

        EObject fresh = session.refresh(session.partitionById(rootId));
        assertNotNull(session.partitionById(aId), "the merged partition is back");
        assertEquals("A", mm.getName(book(fresh, 0)));
        assertEquals(List.of(), PartitionInvariants.atRest(session, 5));

        session.save();
        assertTrue(Files.exists(aFile), "the save kept its stored copy");
        DefaultPartitionManager cold = LibraryManagers.branchFragmenting(base, mm);
        EObject reopened = cold.attachModel(rootId).root();
        EObject related = mm.many(book(reopened, 1), mm.relatedBooks).get(0); // before A's partition is loaded
        assertEquals("A", mm.getName(related), "B's reference names A's partition again");
        assertEquals(rootId, new PartitionCatalog(new ExtensibleURIConverterImpl(), base).modelIdOf(aId));
    }

    @Test
    void releasingTheModelAfterAnUnsavedMergeKeepsTheMergedPartitionsSidecarEntries() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(rootId).root();
        Partition a = session.partitionOf(book(root, 0));
        String aId = a.id();
        String bBookId = idOf(book(root, 1));
        session.inlineUnsaved(a);

        session.releaseModel(session.partitionById(rootId));
        session.save(); // writes the sidecar shards the merge changed

        assertEquals(rootId, new PartitionCatalog(new ExtensibleURIConverterImpl(), base).modelIdOf(aId),
                "the catalog still lists the merged partition");
        assertTrue(new ReverseReferenceIndex(new ExtensibleURIConverterImpl(), base).referrers(bBookId).contains(aId),
                "and the index still names it as B's book's referrer");
        EObject reopened = LibraryManagers.branchFragmenting(base, mm).attachModel(rootId).root();
        assertEquals("A", mm.getName(book(reopened, 0)));
    }

    @Test
    void releasingTheModelKeepsADeleteItsSaveCommitted() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        boolean[] fail = {true};
        session.resourceSet().getURIConverter().getURIHandlers().add(0, new FileURIHandlerImpl() {
            @Override
            public void delete(URI uri, Map<?, ?> options) throws IOException {
                if (fail[0] && uri.toString().contains("/partitions/")) {
                    fail[0] = false;
                    throw new IOException("permission denied");
                }
                super.delete(uri, options);
            }
        });
        EObject root = session.attachModel(rootId).root();
        Partition a = session.partitionOf(book(root, 0));
        Path aFile = fileOf(a);
        session.inlineUnsaved(a);
        assertThrows(UncheckedIOException.class, session::save, "the save wrote everything, then failed to delete");

        session.releaseModel(session.partitionById(rootId));
        session.save();
        assertFalse(Files.exists(aFile), "the merge was saved: the next save still deletes the stored copy");
    }

    /**
     * As {@link #refreshingThePartitionAMergeWentIntoUndoesTheMerge}, with A's book a partition of its own that names
     * its shelf by a container reference: the merge pointed that reference at the root's partition (finding 40), and
     * the refresh must point it back at A's.
     */
    @Test
    void refreshingUndoesTheMergeForANestedPartitionsContainerReferenceToo() throws Exception {
        mm = new LibraryMetamodel();
        mm.addContainerReference(mm.books, "shelf"); // before any instance
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager builder = LibraryManagers.branchFragmenting(base, mm);
        String bookId = builder.promoteUnsaved(book(builder.attachModel(rootId).root(), 0)).id();
        builder.save();

        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(rootId).root();
        Partition a = session.partitionOf(mm.many(root, mm.branches).get(0));
        String aFile = a.resource().getURI().lastSegment();
        String rootFile = session.partitionById(rootId).resource().getURI().lastSegment();
        session.inlineUnsaved(a);
        session.refresh(session.partitionById(rootId));
        assertEquals(List.of(), PartitionInvariants.atRest(session, 5));
        session.save();

        String stored = Files.readString(fileOf(session.partitionById(bookId)));
        assertTrue(stored.contains(aFile) && !stored.contains(rootFile), "the book's partition names A's: " + stored);
        EObject reopened = LibraryManagers.branchFragmenting(base, mm).attachModel(rootId).root();
        assertEquals("A", mm.getName(book(reopened, 0)));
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

    private static String idOf(EObject object) {
        return ((XMLResource) object.eResource()).getID(object);
    }

    private static Path fileOf(Partition partition) {
        return Path.of(partition.resource().getURI().toFileString());
    }
}
