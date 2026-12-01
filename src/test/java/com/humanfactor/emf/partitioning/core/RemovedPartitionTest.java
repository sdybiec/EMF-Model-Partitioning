// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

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
 * A branch removed from the model between two saves, in a session that reopened the model with
 * {@code attachModel}. The save deletes the branch's partition (§9.3); until then the partition must not be
 * saved, and the save must delete the partitions inside it too. The equivalence property found both broken
 * (docs/research/experiment-plan.md, workstream 5):
 * <ul>
 *   <li>an eviction pass saved the removed branch's dirty partition, which still referenced a book removed
 *       after it, and the save failed on the reference to a detached object;</li>
 *   <li>the save deleted the removed branch's own partition, but not a book's partition inside it, which
 *       was left on disk and in the catalog, naming objects that were no longer in the model.</li>
 * </ul>
 *
 * <p>The model: branches A, B, C and D, one shelf each. Book A2 on A's shelf references book D on D's;
 * book T, also on A's shelf, is a partition of its own and references book X, on A's shelf too.
 */
class RemovedPartitionTest {

    private static final int A = 0;
    private static final int D = 3;

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = new LibraryMetamodel();
    private URI base;
    private String rootId;
    private String[] branchIds;
    private String tId;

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
        EObject t = book(shelves[A], "T");
        EObject d = book(shelves[D], "D");
        mm.add(a2, mm.relatedBooks, d);
        mm.add(t, mm.relatedBooks, x);
        mono.getContents().add(library);

        rootId = builder.partition(mono).id();
        branchIds = mm.many(library, mm.branches).stream().map(br -> builder.partitionOf(br).id())
                .toArray(String[]::new);
        builder.promoteToPartition(t);
        tId = ((XMLResource) t.eResource()).getID(t);
        builder.save();
    }

    /**
     * Branch A is edited and then removed, and book D, which A2 references, is removed after it. An eviction
     * pass must leave A's partition resident rather than save it: A2's reference names an object no longer
     * in any resource. The save then deletes A's partition.
     */
    @Test
    void anEvictionPassDoesNotSaveARemovedBranch() {
        DefaultPartitionManager session = manager();
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        session.installEviction(eviction);
        EObject root = session.attachModel(rootId).root();
        EObject a2 = book(root, A, 1);
        EObject d = book(root, D, 0);
        assertEquals("D", mm.getName(mm.many(a2, mm.relatedBooks).get(0)));
        mm.setName(a2, "A2, edited"); // A's partition is dirty
        Partition partitionA = session.partitionById(branchIds[A]);
        mm.many(root, mm.branches).remove(0);
        mm.many(mm.many(mm.many(root, mm.branches).get(D - 1), mm.shelves).get(0), mm.books).remove(d);

        eviction.setResidentBudget(1);
        assertDoesNotThrow(eviction::onMemoryPressure, "the pass does not save the removed branch");
        assertTrue(partitionA.isLoaded(), "it keeps the removed branch resident until the save");

        assertDoesNotThrow(session::save);
        assertFalse(Files.exists(partitionFile(branchIds[A])), "the save deleted the removed branch's partition");
        EObject again = manager().attachModel(rootId).root();
        assertEquals(3, mm.many(again, mm.branches).size());
        assertTrue(mm.many(mm.many(mm.many(again, mm.branches).get(D - 1), mm.shelves).get(0), mm.books).isEmpty(),
                "and D's book is gone");
    }

    /**
     * Branch A is removed while T, a partition inside it, has not been loaded in this session: A's shelf holds
     * T as a proxy. The save deletes A's partition and T's with it.
     */
    @Test
    void theSaveDeletesThePartitionsInsideARemovedBranch() {
        DefaultPartitionManager session = manager();
        EObject root = session.attachModel(rootId).root();
        EObject branchA = mm.many(root, mm.branches).get(A);
        assertFalse(mm.many(branchA, mm.shelves).isEmpty(), "A is loaded; T is not");
        assertTrue(Files.exists(partitionFile(tId)));
        mm.many(root, mm.branches).remove(A);

        session.save();

        assertFalse(Files.exists(partitionFile(branchIds[A])), "A's partition is deleted");
        assertFalse(Files.exists(partitionFile(tId)), "and so is T's, inside it");
        DefaultPartitionManager reopened = manager();
        EObject again = reopened.attachModel(rootId).root();
        assertEquals(3, mm.many(again, mm.branches).size());
        assertEquals(null, reopened.partitionById(tId), "T is no longer a partition of the model");
    }

    // --- helpers ------------------------------------------------------------------------------------

    private DefaultPartitionManager manager() {
        DefaultPartitionManager m = new DefaultPartitionManager(base);
        m.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        m.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
        return m;
    }

    private Path partitionFile(String id) {
        return Path.of(new DefaultPartitionUriResolver(base).partitionResourceUri(id).toFileString());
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
