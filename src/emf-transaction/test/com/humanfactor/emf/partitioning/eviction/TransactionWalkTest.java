// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.eviction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.ref.WeakReference;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.transaction.TransactionalEditingDomain;
import org.eclipse.emf.transaction.util.TransactionUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.access.EmfTransactionModelAccessStrategy;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.PartitionWalk;
import com.humanfactor.emf.partitioning.testutil.LibraryManagers;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * {@link DefaultPartitionManager#walk} under EMF Transaction, in a read transaction, as {@code eAllContents()} would
 * be read: every book read live, each a partition inside its branch's, at a budget of two partitions.
 */
class TransactionWalkTest {

    private static final int BRANCHES = 3;
    private static final int BOOKS = 3;

    @TempDir
    Path tmp;

    @Test
    void aWalkInAReadTransactionReadsEveryBookLiveUnderABudget() throws InterruptedException {
        LibraryMetamodel mm = new LibraryMetamodel();
        URI base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager builder = LibraryManagers.branchFragmenting(base, mm);
        Resource monolith = builder.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        List<EObject> books = new ArrayList<>();
        for (int b = 0; b < BRANCHES; b++) {
            EObject branch = mm.create(mm.branch);
            mm.add(library, mm.branches, branch);
            EObject shelf = mm.create(mm.shelf);
            mm.add(branch, mm.shelves, shelf);
            for (int k = 0; k < BOOKS; k++) {
                EObject book = mm.create(mm.book);
                mm.setName(book, "Book " + b + "." + k);
                mm.add(shelf, mm.books, book);
                books.add(book);
            }
        }
        monolith.getContents().add(library);
        String rootId = builder.partition(monolith).id();
        books.forEach(builder::promoteToPartition);
        builder.save();

        DefaultPartitionManager manager =
                LibraryManagers.branchFragmenting(base, mm, EmfTransactionModelAccessStrategy::over);
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(2);
        manager.installEviction(eviction);
        EObject root = manager.attachModel(rootId).root();
        TransactionalEditingDomain domain = TransactionUtil.getEditingDomain(manager.resourceSet());

        List<String> names = new ArrayList<>();
        int[] proxies = {0};
        domain.runExclusive(() -> {
            try (PartitionWalk walk = manager.walk(root)) {
                while (walk.hasNext()) {
                    EObject object = walk.next();
                    proxies[0] += object.eIsProxy() ? 1 : 0;
                    if (object.eClass() == mm.book) {
                        names.add(mm.getName(object));
                    }
                }
            }
        });
        assertEquals(0, proxies[0], "no object read is a proxy");
        assertEquals(BRANCHES * BOOKS, names.size(), "every book read: " + names);
        assertTrue(eviction.residentPartitions().size() <= 2, "back within the budget");
    }

    /**
     * EMF Transaction keeps every notification raised in a transaction until it closes, for its listeners, and the
     * notifications of a partition's load, of its unload and of its root's resolving in its parent's list all name the
     * root: a walk of the whole model in one read transaction kept every partition it had loaded alive until the read
     * closed, however many it evicted. The manager loads, unloads and resolves outside what the read records.
     */
    @Test
    void aWalkInAReadTransactionLetsGoOfWhatItEvictsBeforeTheReadCloses() throws InterruptedException {
        LibraryMetamodel mm = new LibraryMetamodel();
        URI base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager builder = LibraryManagers.branchFragmenting(base, mm);
        Resource monolith = builder.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        for (int b = 0; b < 6; b++) {
            EObject branch = mm.create(mm.branch);
            mm.setName(branch, "B" + b);
            mm.add(library, mm.branches, branch);
            EObject shelf = mm.create(mm.shelf);
            mm.add(branch, mm.shelves, shelf);
            mm.add(shelf, mm.books, mm.create(mm.book));
        }
        monolith.getContents().add(library);
        String rootId = builder.partition(monolith).id();
        builder.save();

        DefaultPartitionManager manager =
                LibraryManagers.branchFragmenting(base, mm, EmfTransactionModelAccessStrategy::over);
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(2);
        manager.installEviction(eviction);
        EObject root = manager.attachModel(rootId).root();
        TransactionalEditingDomain domain = TransactionUtil.getEditingDomain(manager.resourceSet());

        List<WeakReference<EObject>> branches = new ArrayList<>();
        boolean[] firstCollected = {false};
        domain.runExclusive(() -> {
            try (PartitionWalk walk = manager.walk(root)) {
                while (walk.hasNext()) {
                    EObject object = walk.next();
                    if (object.eClass() == mm.branch) {
                        branches.add(new WeakReference<>(object));
                    }
                }
            }
            firstCollected[0] = collected(branches.get(0)); // still inside the read
        });
        assertEquals(6, branches.size());
        assertTrue(firstCollected[0], "the first branch, evicted, is let go of while the read is still open");
    }

    private static boolean collected(WeakReference<?> ref) {
        for (int i = 0; i < 50 && ref.get() != null; i++) {
            System.gc();
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return ref.get() == null;
    }
}
