// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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
 * A split and a merge are saves (docs/adr/0012-split-and-merge-save.md): each saves what is unsaved, changes the cut,
 * and saves again, so it returns with the model saved, or throws what a save throws.
 *
 * <p>The model: a library with branches A and B, a partition each; A has two books, B one; A's first book is related
 * to B's, and B's to A's first.
 */
class SplitMergeSaveTest {

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = new LibraryMetamodel();

    @Test
    void aSplitSavesTheUnsavedEditsAndTheNewPartition() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(rootId).root();
        mm.setName(book(root, 1, 0), "edited"); // in B's partition, which the split does not touch

        Partition made = session.promoteToPartition(book(root, 0, 0));
        assertTrue(made.isStored(), "the new partition is stored");
        assertTrue(Files.exists(fileOf(made)));
        assertEquals(List.of(), PartitionInvariants.saved(session, 5), "the model is saved");

        EObject reopened = LibraryManagers.branchFragmenting(base, mm).attachModel(rootId).root();
        assertEquals("edited", mm.getName(book(reopened, 1, 0)), "the edit was saved with it");
        assertSame(book(reopened, 0, 0), mm.many(book(reopened, 1, 0), mm.relatedBooks).get(0));
    }

    @Test
    void aMergeDeletesTheMergedPartitionsStoredCopyBeforeItReturns() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(rootId).root();
        Partition a = session.partitionOf(book(root, 0, 0));
        Path aFile = fileOf(a);

        session.inlinePartition(a);
        assertNull(session.partitionById(a.id()));
        assertFalse(Files.exists(aFile), "the merge saved, and deleted the merged copy last");
        assertEquals(List.of(), PartitionInvariants.saved(session, 5));
        EObject reopened = LibraryManagers.branchFragmenting(base, mm).attachModel(rootId).root();
        assertEquals("A0", mm.getName(book(reopened, 0, 0)));
    }

    @Test
    void anObjectThatAlreadyRootsAPartitionIsReturnedAndNothingIsSaved() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(rootId).root();
        EObject branchA = mm.many(root, mm.branches).get(0);
        Partition a = session.partitionOf(branchA);
        mm.setName(book(root, 1, 0), "edited");
        Partition b = session.partitionOf(book(root, 1, 0));

        assertSame(a, session.promoteToPartition(branchA));
        assertTrue(b.isDirty(), "no repartitioning, so no save");
    }

    @Test
    void aBatchOfSplitsUnderOneParentWritesThatParentOnce() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        List<String> written = new ArrayList<>();
        session.resourceSet().getURIConverter().getURIHandlers().add(0, new FileURIHandlerImpl() {
            @Override
            public OutputStream createOutputStream(URI uri, Map<?, ?> options) throws IOException {
                written.add(uri.lastSegment());
                return super.createOutputStream(uri, options);
            }
        });
        EObject root = session.attachModel(rootId).root();
        Partition a = session.partitionOf(book(root, 0, 0));
        String aFile = a.resource().getURI().lastSegment();

        List<Partition> made = session.promoteToPartitions(List.of(book(root, 0, 0), book(root, 0, 1)));
        assertEquals(2, made.size());
        assertEquals(1, written.stream().filter(aFile::equals).count(), "A, the parent, written once: " + written);
        assertEquals(List.of(), PartitionInvariants.saved(session, 5));
    }

    @Test
    void whenTheFirstSaveFailsTheCutIsUnchanged() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        String[] fail = {null};
        session.resourceSet().getURIConverter().getURIHandlers().add(0, failing(fail));
        EObject root = session.attachModel(rootId).root();
        mm.setName(book(root, 1, 0), "edited");
        fail[0] = session.partitionOf(book(root, 1, 0)).resource().getURI().lastSegment();
        EObject book = book(root, 0, 0); // loads A's partition, before the count
        int partitions = session.partitions().size();

        assertThrows(UncheckedIOException.class, () -> session.promoteToPartition(book));
        assertEquals(partitions, session.partitions().size(), "nothing was split");
        assertSame(session.partitionOf(mm.many(root, mm.branches).get(0)), session.partitionOf(book(root, 0, 0)));
        session.save();
        assertEquals(List.of(), PartitionInvariants.saved(session, 5));
    }

    @Test
    void whenTheSecondSaveFailsTheNextSaveCompletesTheSplit() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        String[] fail = {null};
        session.resourceSet().getURIConverter().getURIHandlers().add(0, failing(fail));
        EObject root = session.attachModel(rootId).root();
        Partition a = session.partitionOf(book(root, 0, 0));
        fail[0] = a.resource().getURI().lastSegment(); // the parent: written only by the second save

        assertThrows(UncheckedIOException.class, () -> session.promoteToPartition(book(root, 0, 0)));
        Partition made = session.partitionOf(book(root, 0, 0));
        assertFalse(made == a, "the cut is changed in memory");
        session.save();
        assertEquals(List.of(), PartitionInvariants.saved(session, 5));
        EObject reopened = LibraryManagers.branchFragmenting(base, mm).attachModel(rootId).root();
        assertEquals("A0", mm.getName(book(reopened, 0, 0)));
        assertSame(book(reopened, 0, 0), mm.many(book(reopened, 1, 0), mm.relatedBooks).get(0));
    }

    @Test
    void theTopLevelRootIsRefusedBeforeAnythingIsSaved() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(rootId).root();
        mm.setName(book(root, 1, 0), "edited");
        Partition b = session.partitionOf(book(root, 1, 0));

        assertThrows(IllegalStateException.class, () -> session.inlinePartition(session.partitionById(rootId)));
        assertTrue(b.isDirty(), "nothing saved");
    }

    /**
     * A file handler whose write of the file named in {@code fail} fails once, writing nothing: the first write of its
     * bytes, which since the save journal (ADR 0018) is the save staging them, before it commits.
     */
    private static FileURIHandlerImpl failing(String[] fail) {
        return new FileURIHandlerImpl() {
            @Override
            public OutputStream createOutputStream(URI uri, Map<?, ?> options) throws IOException {
                String name = uri.lastSegment();
                if (fail[0] != null && (name.equals(fail[0]) || name.endsWith("." + fail[0] + ".staged"))) {
                    fail[0] = null;
                    throw new IOException("disk full");
                }
                return super.createOutputStream(uri, options);
            }
        };
    }

    private String persist(URI base) {
        DefaultPartitionManager builder = LibraryManagers.branchFragmenting(base, mm);
        Resource mono = builder.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        EObject[][] books = new EObject[2][];
        for (int i = 0; i < 2; i++) {
            EObject branch = mm.create(mm.branch);
            mm.add(library, mm.branches, branch);
            EObject shelf = mm.create(mm.shelf);
            mm.add(branch, mm.shelves, shelf);
            books[i] = new EObject[i == 0 ? 2 : 1];
            for (int j = 0; j < books[i].length; j++) {
                books[i][j] = mm.create(mm.book);
                mm.setName(books[i][j], String.valueOf((char) ('A' + i)) + j);
                mm.add(shelf, mm.books, books[i][j]);
            }
        }
        mm.add(books[0][0], mm.relatedBooks, books[1][0]);
        mm.add(books[1][0], mm.relatedBooks, books[0][0]);
        mono.getContents().add(library);
        String rootId = builder.partition(mono).id();
        builder.save();
        return rootId;
    }

    private EObject book(EObject root, int branch, int index) {
        EObject shelf = mm.many(mm.many(root, mm.branches).get(branch), mm.shelves).get(0);
        return mm.many(shelf, mm.books).get(index);
    }

    private static Path fileOf(Partition partition) {
        return Path.of(partition.resource().getURI().toFileString());
    }
}
