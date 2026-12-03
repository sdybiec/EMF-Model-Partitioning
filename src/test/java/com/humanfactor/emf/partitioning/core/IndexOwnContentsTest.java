// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.Set;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.impl.ExtensibleURIConverterImpl;
import org.eclipse.emf.ecore.xmi.XMLResource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.testutil.LibraryManagers;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * A partition's reverse-reference index entry names what the partition itself references (spec §9.4), whatever is
 * loaded. The scan that computes it walked a partition's contents without resolving, but a non-resolving walk still
 * descends into a child partition that is loaded: the library's entry took on its branches' references when they
 * were loaded at its save, and not otherwise. Two-session interleaving in the equivalence property found it, when a
 * session that had loaded the whole model saved the library.
 *
 * <p>The model: a library with branches A and B, a partition each, one book each; A's book is related to B's.
 */
class IndexOwnContentsTest {

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = new LibraryMetamodel();

    @Test
    void aPartitionsIndexEntryLeavesOutTheReferencesOfItsLoadedChildPartitions() {
        URI base = URI.createFileURI(tmp.toString());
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
        mm.add(books[0], mm.relatedBooks, books[1]); // A's book references B's
        mono.getContents().add(library);
        String rootId = builder.partition(mono).id();
        String aId = builder.partitionOf(books[0]).id();
        String bBookId = ((XMLResource) books[1].eResource()).getID(books[1]);
        builder.save();

        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        EObject root = session.attachModel(rootId).root();
        for (EObject branch : mm.many(root, mm.branches)) { // load both branches, and resolve A's reference
            mm.many(mm.many(mm.many(branch, mm.shelves).get(0), mm.books).get(0), mm.relatedBooks).size();
        }
        session.partitionById(rootId).resource().setModified(true); // only the library's partition is saved
        session.save();

        ReverseReferenceIndex index = new ReverseReferenceIndex(new ExtensibleURIConverterImpl(), base);
        assertEquals(Set.of(aId), index.referrers(bBookId),
                "only branch A's partition references B's book, not the library's, which holds A's");
    }
}
