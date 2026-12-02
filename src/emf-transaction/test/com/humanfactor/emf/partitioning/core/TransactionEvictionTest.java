// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.access.EmfTransactionModelAccessStrategy;
import com.humanfactor.emf.partitioning.access.ModelAccessStrategy;
import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.testutil.LibraryManagers;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * Eviction while an EMF Transaction write transaction is open (spec §7.3, §11.3). The transaction's change
 * source delivers its notifications when it commits, so until then what it changed is not pending
 * maintenance. The equivalence property found that an eviction pass inside the transaction (an application
 * moving an object and then loading another partition before committing) saved and unloaded the partition
 * the object had moved into: the move, reported at the commit, then named a proxy, its referrers were never
 * rewritten, and after a cold reopen their references no longer resolved
 * (docs/research/experiment-plan.md, workstream 5).
 *
 * <p>The model: branches A, B and C, a partition each, one shelf each. Book X is on A's shelf; book R, on
 * B's, references X, and the reference is saved, so the reverse-reference index names B as X's referrer.
 *
 * <p>Compiled and run only under the {@code emf-transaction} Maven profile.
 */
class TransactionEvictionTest {

    private static final int A = 0;
    private static final int B = 1;
    private static final int C = 2;

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = new LibraryMetamodel();
    private URI base;
    private String rootId;

    @BeforeEach
    void persistModel() {
        base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager builder = LibraryManagers.branchFragmenting(base, mm);
        Resource mono = builder.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        EObject[] shelves = new EObject[3];
        for (int i = 0; i < 3; i++) {
            EObject branch = mm.create(mm.branch);
            mm.add(library, mm.branches, branch);
            shelves[i] = mm.create(mm.shelf);
            mm.add(branch, mm.shelves, shelves[i]);
        }
        EObject x = book(shelves[A], "X");
        EObject r = book(shelves[B], "R");
        mm.add(r, mm.relatedBooks, x);
        mono.getContents().add(library);
        rootId = builder.partition(mono).id();
        builder.save();
    }

    /**
     * Inside one write transaction, X moves to C's shelf and an eviction pass runs. C is dirty with the move,
     * which the change source has not delivered yet: eviction must keep it resident until the commit, and the
     * save must then re-home the move, so that R's reference resolves to X after a cold reopen.
     */
    @Test
    void anEvictionPassInsideAWriteTransactionKeepsItsChangesForTheSave() {
        DefaultPartitionManager session =
                LibraryManagers.branchFragmenting(base, mm, EmfTransactionModelAccessStrategy::over);
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        session.installEviction(eviction);
        ModelAccessStrategy access = session.accessStrategy();
        EObject root = session.attachModel(rootId).root();
        access.write(() -> {
            EObject x = bookOf(root, A, 0);
            assertEquals("X", mm.getName(x));
            mm.add(shelfOf(root, C), mm.books, x);
            Partition c = session.partitionOf(x);
            assertTrue(c.isDirty(), "C holds the moved book, unsaved");
            eviction.setResidentBudget(1);
            eviction.onMemoryPressure(); // inside the transaction, before the move is reported
            assertTrue(c.isLoaded(), "C stays resident while the transaction that changed it is open");
        });
        session.save();

        EObject again = LibraryManagers.branchFragmenting(base, mm).attachModel(rootId).root();
        EObject reference = mm.many(bookOf(again, B, 0), mm.relatedBooks).get(0);
        assertFalse(reference.eIsProxy(), "R's reference to X resolves after a cold reopen");
        assertEquals("X", mm.getName(reference));
        assertEquals(List.of("X"), mm.many(shelfOf(again, C), mm.books).stream().map(mm::getName).toList(),
                "and X is on C's shelf");
    }

    private EObject book(EObject shelf, String name) {
        EObject book = mm.create(mm.book);
        mm.setName(book, name);
        mm.add(shelf, mm.books, book);
        return book;
    }

    private EObject shelfOf(EObject root, int branch) {
        return mm.many(mm.many(root, mm.branches).get(branch), mm.shelves).get(0);
    }

    private EObject bookOf(EObject root, int branch, int index) {
        return mm.many(shelfOf(root, branch), mm.books).get(index);
    }
}
