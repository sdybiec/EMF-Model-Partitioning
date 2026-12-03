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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.testutil.LibraryManagers;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * A partition nested in a merged one names its parent by href, in its stored copy: an href to the merged
 * partition's file. The merge left it, so a later read of the child's container resolved a file that was gone,
 * which left an empty resource at that URI in the resource set; splitting the same object again then registered the
 * partition twice (finding 40). Two-session interleaving in the equivalence property found it, once merges were
 * left unsaved for longer.
 *
 * <p>The model: a library with branches A and B, a partition each, one book each; A's book is a partition too, and
 * a book names its shelf by a container reference.
 */
class MergeNestedPartitionTest {

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = new LibraryMetamodel();

    {
        mm.addContainerReference(mm.books, "shelf"); // so the book's partition names its shelf by href
    }

    @Test
    void aMergeRewritesWhereItsNestedPartitionsNameTheirParent() throws Exception {
        URI base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager builder = LibraryManagers.branchFragmenting(base, mm);
        String rootId = persist(builder, base);
        EObject built = builder.attachModel(rootId).root();
        String bookId = builder.promoteToPartition(book(built, 0)).id();
        builder.save();

        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(rootId).root();
        Partition a = session.partitionOf(mm.many(root, mm.branches).get(0));
        String aFile = a.resource().getURI().lastSegment();
        session.inlinePartition(a);
        session.save();

        Path bookFile = Path.of(session.partitionById(bookId).resource().getURI().toFileString());
        assertTrue(Files.exists(bookFile), bookFile.toString());
        assertFalse(Files.readString(bookFile).contains(aFile),
                "the book's partition no longer names the merged branch's file");
        assertEquals(List.of(), PartitionInvariants.atRest(session, 5));

        DefaultPartitionManager cold = LibraryManagers.branchFragmenting(base, mm);
        EObject reopened = cold.attachModel(rootId).root();
        assertEquals("A", mm.getName(book(reopened, 0)));
        assertEquals(List.of(), PartitionInvariants.atRest(cold, 5));
    }

    private String persist(DefaultPartitionManager builder, URI base) {
        Resource mono = builder.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        for (int i = 0; i < 2; i++) {
            EObject branch = mm.create(mm.branch);
            mm.add(library, mm.branches, branch);
            EObject shelf = mm.create(mm.shelf);
            mm.add(branch, mm.shelves, shelf);
            EObject book = mm.create(mm.book);
            mm.setName(book, String.valueOf((char) ('A' + i)));
            mm.add(shelf, mm.books, book);
        }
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
