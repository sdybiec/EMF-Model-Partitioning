// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.eviction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.eclipse.emf.common.notify.impl.AdapterImpl;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.core.StaleObjectException;
import com.humanfactor.emf.partitioning.core.StaleWritePolicy;
import com.humanfactor.emf.partitioning.examples.extlib.Book;
import com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage;
import com.humanfactor.emf.partitioning.examples.extlib.Library;
import com.humanfactor.emf.partitioning.examples.tutorial.SampleLibrary;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;

/**
 * References kept across evictions ({@link DefaultPartitionManager#hold}). Eviction unloads a partition with
 * EMF's {@code unload()}, which turns its objects into proxies in place: a reference kept across it reads
 * stale values, loses writes, is no longer {@code ==} to what navigation returns, and has lost its adapters.
 * A hold keeps the partitions of the objects it names resident, so their references stay live. The contract
 * characterization of workstream 5 recorded the stale behaviour (docs/research/experiment-plan.md).
 */
class EvictionHoldTest {

    private static final int BRANCHES = 6;

    @TempDir
    Path tmp;

    private URI base;
    private String rootId;
    private DefaultPartitionManager session;
    private DefaultEvictionManager eviction;
    private Library root;

    @BeforeEach
    void openUnderABudget() {
        base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager builder = manager();
        Resource monolith = builder.resourceSet().createResource(base.appendSegment("library.xmi"));
        monolith.getContents().add(SampleLibrary.build(BRANCHES, 4));
        rootId = builder.partition(monolith).id();
        builder.save();

        session = manager();
        eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(2); // the root and one branch
        session.installEviction(eviction);
        root = (Library) session.attachModel(rootId).root();
    }

    @Test
    void aHeldObjectStaysLiveAcrossEvictions() {
        Book book = firstBook();
        AdapterImpl adapter = new AdapterImpl();
        book.eAdapters().add(adapter);
        try (DefaultEvictionManager.Hold held = session.hold(book)) {
            readEveryBranch();
            eviction.onMemoryPressure();
            assertFalse(book.eIsProxy(), "the held book's partition was not evicted");
            assertSame(book, firstBook(), "navigation returns the same object");
            assertTrue(book.eAdapters().contains(adapter), "with its adapter");
            book.setTitle("Edited while held");
        }
        session.save();
        Library reopened = (Library) manager().attachModel(rootId).root();
        assertEquals("Edited while held", reopened.getBranches().get(0).getBooks().get(0).getTitle(),
                "the write through the held reference was saved");

        readEveryBranch();
        eviction.onMemoryPressure();
        assertTrue(book.eIsProxy(), "once the hold is closed, the partition is evictable again");
    }

    /** Why a hold is needed: the same reference, kept across the same loads without one. */
    @Test
    void withoutAHoldAReferenceKeptAcrossAnEvictionIsStale() {
        Book book = firstBook();
        String title = book.getTitle();
        AdapterImpl adapter = new AdapterImpl();
        book.eAdapters().add(adapter);
        readEveryBranch();
        eviction.onMemoryPressure();

        assertTrue(book.eIsProxy(), "the reference is a proxy now");
        assertEquals(title, book.getTitle(), "reading the last-loaded value");
        assertFalse(book.eAdapters().contains(adapter), "its adapter is gone");
        Book again = firstBook();
        assertNotSame(book, again, "navigation returns a new object");
        assertFalse(again.eAdapters().contains(adapter), "without the adapter");
        StaleObjectException rejected = assertThrows(StaleObjectException.class, () -> book.setTitle("Lost"),
                "a write through the stale reference would be lost: it is rejected");
        assertTrue(rejected.getMessage().contains("Book.title"), rejected.getMessage());
        assertNotEquals("Lost", firstBook().getTitle(), "and the live object is untouched");
    }

    /** With stale writes ignored, as EMF does, the same write is lost without a word. */
    @Test
    void withStaleWritesIgnoredTheWriteIsLostSilently() {
        session.setStaleWritePolicy(StaleWritePolicy.IGNORE);
        Book book = firstBook();
        readEveryBranch();
        eviction.onMemoryPressure();
        assertTrue(book.eIsProxy());
        book.setTitle("Lost");
        assertNotEquals("Lost", firstBook().getTitle(), "a write through the stale reference is lost");
    }

    @Test
    void holdsAreCountedAndLeavePinsAlone() {
        Book book = firstBook();
        Partition partition = session.partitionOf(book);
        DefaultEvictionManager.Hold first = session.hold(book);
        DefaultEvictionManager.Hold second = session.hold(book);
        first.close();
        first.close(); // closing twice does nothing
        assertTrue(eviction.isHeld(partition), "the second hold still holds it");
        readEveryBranch();
        eviction.onMemoryPressure();
        assertFalse(book.eIsProxy());
        second.close();
        assertFalse(eviction.isHeld(partition));

        eviction.pin(partition);
        session.hold(book).close();
        readEveryBranch();
        eviction.onMemoryPressure();
        assertFalse(book.eIsProxy(), "closing a hold does not unpin what the caller pinned");
        eviction.unpin(partition);
    }

    @Test
    void aProxyCannotBeHeld() {
        Book book = firstBook();
        readEveryBranch();
        eviction.onMemoryPressure();
        assertTrue(book.eIsProxy());
        assertThrows(IllegalArgumentException.class, () -> session.hold(book));
    }

    @Test
    void withNoEvictionManagerAHoldDoesNothing() {
        DefaultPartitionManager unbounded = manager();
        Library model = (Library) unbounded.attachModel(rootId).root();
        Book book = model.getBranches().get(0).getBooks().get(0);
        unbounded.hold(book).close();
        assertFalse(book.eIsProxy());
    }

    private Book firstBook() {
        return root.getBranches().get(0).getBooks().get(0);
    }

    private void readEveryBranch() {
        for (Library branch : root.getBranches()) {
            branch.getBooks().size(); // resolve → load
        }
    }

    private DefaultPartitionManager manager() {
        DefaultPartitionManager m = new DefaultPartitionManager(base);
        m.resourceSet().getPackageRegistry().put(ExtlibPackage.eNS_URI, ExtlibPackage.eINSTANCE);
        m.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(ExtlibPackage.Literals.LIBRARY__BRANCHES).build());
        return m;
    }
}
