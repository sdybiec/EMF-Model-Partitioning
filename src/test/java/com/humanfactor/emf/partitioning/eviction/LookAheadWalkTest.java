// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.eviction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.emf.common.util.TreeIterator;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.examples.extlib.Book;
import com.humanfactor.emf.partitioning.examples.extlib.ExtlibFactory;
import com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage;
import com.humanfactor.emf.partitioning.examples.extlib.Library;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;

/**
 * Whole-model walks under the tightest budget, B = 2: the root and one branch partition (spec §7.3). EMF's
 * content iterators resolve one element ahead. About to return a branch, a walk's iterator resolves the next
 * branch, and that load's eviction pass must not evict the branch the walk has not yet received: the walk
 * would visit its evicted tree, every object a proxy with its last-loaded values, and any write through one
 * would be lost. The contract characterization of workstream 5 found it (docs/research/experiment-plan.md).
 *
 * <p>The model is the extended library's, partitioned by branch, as the experiments partition it, and, in
 * the nested case, every book a partition of its own inside its branch's. A branch names its parent ({@code parentBranch}, the opposite of the containment), so
 * a branch partition loaded from disk is linked to the root as it loads, and its admission pass runs at once.
 *
 * (A partition with no container reference is linked only after its load returns, and its pass waits for the
 * next admission, which spares it: {@code NestedPartitionWalkTest} covers that case.)
 */
class LookAheadWalkTest {

    private static final int BRANCHES = 5;
    private static final int BOOKS = 3;

    @TempDir
    Path tmp;

    private final ExtlibFactory factory = ExtlibFactory.eINSTANCE;
    private URI base;
    private String rootId;

    @BeforeEach
    void persistModel() {
        base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager builder = manager();
        Resource mono = builder.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        Library library = factory.createLibrary();
        for (int b = 0; b < BRANCHES; b++) {
            Library branch = factory.createLibrary();
            branch.setName("Branch " + b);
            library.getBranches().add(branch);
            for (int k = 0; k < BOOKS; k++) {
                Book book = factory.createBook();
                book.setTitle("Book " + b + "." + k);
                branch.getBooks().add(book);
            }
        }
        mono.getContents().add(library);
        rootId = builder.partition(mono).id();
        builder.save();
    }

    @Test
    void eAllContentsVisitsNoEvictedObject() {
        assertWalkReadsEveryBook(open().eAllContents());
    }

    @Test
    void aResolvingGetAllContentsVisitsNoEvictedObject() {
        assertWalkReadsEveryBook(EcoreUtil.getAllContents(open(), true));
    }

    /**
     * With every book a partition inside its branch's: the walk's iterator over the branches has resolved
     * the next branch before the walk goes into the previous one, and the book loads inside it must not
     * evict that branch.
     */
    @Test
    void eAllContentsOverNestedPartitionsVisitsNoEvictedObject() {
        DefaultPartitionManager builder = manager();
        Library library = (Library) builder.attachModel(rootId).root();
        for (Library branch : library.getBranches()) {
            for (Book book : List.copyOf(branch.getBooks())) {
                builder.promoteToPartition(book);
            }
        }
        builder.save();
        assertWalkReadsEveryBook(open().eAllContents());
    }

    private EObject open() {
        DefaultPartitionManager session = manager();
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(2);
        session.installEviction(eviction);
        return session.attachModel(rootId).root();
    }

    private void assertWalkReadsEveryBook(TreeIterator<EObject> walk) {
        List<String> names = new ArrayList<>();
        int proxies = 0;
        while (walk.hasNext()) {
            EObject object = walk.next();
            if (object.eIsProxy()) {
                proxies++;
            } else if (object instanceof Book book) {
                names.add(book.getTitle());
            }
        }
        assertEquals(0, proxies, "no object visited is a proxy of an evicted partition");
        assertEquals(BRANCHES * BOOKS, names.size(), "every book read: " + names);
        assertTrue(names.contains("Book " + (BRANCHES - 1) + "." + (BOOKS - 1)), names.toString());
    }

    private DefaultPartitionManager manager() {
        DefaultPartitionManager m = new DefaultPartitionManager(base);
        m.resourceSet().getPackageRegistry().put(ExtlibPackage.eNS_URI, ExtlibPackage.eINSTANCE);
        m.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(ExtlibPackage.Literals.LIBRARY__BRANCHES).build());
        return m;
    }
}
