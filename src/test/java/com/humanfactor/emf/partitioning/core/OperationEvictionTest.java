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

import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * Operations (docs/research/design-review.md, item 3): inside one, eviction keeps the partitions it changes loaded
 * and evicts only unchanged ones; its end runs a pass, which evicts unchanged partitions first and, if that is not
 * enough, saves the model and evicts the changed ones. Outside one, eviction evicts only unchanged partitions, so a
 * changed one stays until the next save or the end of the next operation (since 2.0). The model: branches A to D, a
 * partition each, one shelf each, one book on each shelf; a budget of 2, the library and one branch.
 */
class OperationEvictionTest {

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = new LibraryMetamodel();
    private URI base;
    private String rootId;
    private DefaultPartitionManager session;
    private DefaultEvictionManager eviction;
    private EObject root;

    @BeforeEach
    void openPersistedModel() {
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
        builder.save();

        session = manager();
        eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(2);
        session.installEviction(eviction);
        root = session.attachModel(rootId).root();
    }

    @Test
    void insideAnOperationAChangedPartitionStaysAndUnchangedOnesGo() {
        Partition a;
        try (DefaultEvictionManager.Operation op = session.operation()) {
            mm.setName(bookOf(0), "edited");
            a = session.partitionOf(bookOf(0));
            for (int i = 1; i < 4; i++) {
                bookOf(i); // reads, each load a pass
            }
            assertTrue(a.isLoaded() && a.isDirty(), "A, changed, stays loaded and unsaved");
            assertTrue(loaded().size() <= 4, "unchanged partitions were evicted along the way: " + loaded());
            assertTrue(eviction.isInOperation());
        }
        assertEquals(List.of(rootId, a.id()), loaded(), "its end evicted the unchanged partitions, which was enough");
        assertTrue(a.isDirty(), "so nothing was saved");
    }

    @Test
    void theEndOfAnOperationSavesWhenOnlyChangedPartitionsAreLeftToEvict() {
        Partition a;
        Partition b;
        try (DefaultEvictionManager.Operation op = session.operation()) {
            mm.setName(bookOf(0), "edited");
            mm.setName(bookOf(1), "edited too");
            a = session.partitionOf(bookOf(0));
            b = session.partitionOf(bookOf(1));
            bookOf(2);
            bookOf(3);
        }
        assertFalse(a.isLoaded(), "its end saved the model and evicted A, the least recently used");
        assertTrue(b.isLoaded() && !b.isDirty(), "B, saved, stays within the budget");
        assertEquals("edited", coldName(0), "and both edits persisted");
        assertEquals("edited too", coldName(1));
    }

    @Test
    void outsideAnOperationAChangedPartitionStaysUntilTheSave() {
        mm.setName(bookOf(0), "edited");
        Partition a = session.partitionOf(bookOf(0));
        for (int i = 1; i < 4; i++) {
            bookOf(i);
        }
        assertTrue(a.isLoaded() && a.isDirty(), "no pass outside an operation saves or evicts it (since 2.0)");
        assertTrue(loaded().size() <= 4, "unchanged partitions were evicted along the way: " + loaded());
        session.save();
        assertFalse(a.isLoaded(), "the save's end evicted it, now unchanged");
        assertEquals("edited", coldName(0));
    }

    @Test
    void aPlainWriteIsAnOperation() {
        Partition[] a = new Partition[1];
        session.accessStrategy().write(() -> {
            mm.setName(bookOf(0), "edited");
            mm.setName(bookOf(1), "edited too");
            a[0] = session.partitionOf(bookOf(0));
            for (int i = 2; i < 4; i++) {
                bookOf(i);
            }
            assertTrue(a[0].isLoaded() && a[0].isDirty(), "A stays loaded inside the write");
        });
        assertFalse(a[0].isLoaded(), "and goes once the write is done");
        assertEquals("edited", coldName(0));
        assertFalse(eviction.isInOperation());
    }

    @Test
    void operationsNestAndOnlyTheOutermostEndRunsAPass() {
        Partition a;
        try (DefaultEvictionManager.Operation outer = session.operation()) {
            try (DefaultEvictionManager.Operation inner = session.operation()) {
                mm.setName(bookOf(0), "edited");
                mm.setName(bookOf(1), "edited too");
                a = session.partitionOf(bookOf(0));
                bookOf(2);
            }
            assertTrue(a.isLoaded(), "the inner end runs no pass that could save A");
            assertTrue(eviction.isInOperation());
        }
        assertFalse(a.isLoaded());
    }

    @Test
    void anOperationLeftOpenBreaksTheInvariants() {
        DefaultEvictionManager.Operation open = session.operation();
        assertTrue(PartitionInvariants.atRest(session, 10).contains("R7 an operation is still open"));
        open.close();
        assertEquals(List.of(), PartitionInvariants.atRest(session, 10));
    }

    private List<String> loaded() {
        return session.partitions().stream().filter(Partition::isLoaded).map(Partition::id).toList();
    }

    private EObject bookOf(int branch) {
        return mm.many(mm.many(mm.many(root, mm.branches).get(branch), mm.shelves).get(0), mm.books).get(0);
    }

    private String coldName(int branch) {
        EObject again = manager().attachModel(rootId).root();
        return mm.getName(mm.many(mm.many(mm.many(again, mm.branches).get(branch), mm.shelves).get(0), mm.books).get(0));
    }

    private DefaultPartitionManager manager() {
        DefaultPartitionManager m = new DefaultPartitionManager(base);
        m.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        m.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
        return m;
    }
}
