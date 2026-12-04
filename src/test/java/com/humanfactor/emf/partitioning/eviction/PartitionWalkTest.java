// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.eviction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Function;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.core.PartitionWalk;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * {@link DefaultPartitionManager#walk}: a walk that keeps loaded only the partitions it is inside (ADR 0014). The
 * model nests partitions: every book is a partition of its own inside its branch's, so a walk goes two partitions
 * deep below the root's.
 */
class PartitionWalkTest {

    private static final int BRANCHES = 6;
    private static final int BOOKS = 5;
    /** The partitions a walk is inside at most, below the root's: a branch's and a book's. */
    private static final int NESTING = 2;

    @TempDir
    Path tmp;

    private final LibraryMetamodel mm = new LibraryMetamodel();

    @Test
    void itVisitsWhatEAllContentsVisitsInTheSameOrder() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        List<String> expected = visit(manager(base).attachModel(rootId).root().eAllContents(), this::label);

        for (int budget : new int[] {2, 4, 8}) {
            DefaultPartitionManager session = manager(base);
            installBudget(session, budget);
            EObject root = session.attachModel(rootId).root();
            try (PartitionWalk walk = session.walk(root)) {
                assertEquals(expected, visit(walk, this::label), "at B = " + budget);
            }
        }
    }

    @Test
    void underABudgetItVisitsNoProxyAndKeepsAtMostTheBudgetAndWhatItIsIn() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        for (int budget : new int[] {2, 4, 8}) {
            DefaultPartitionManager session = manager(base);
            DefaultEvictionManager eviction = installBudget(session, budget);
            EObject root = session.attachModel(rootId).root();

            int proxies = 0;
            int books = 0;
            int peak = 0;
            try (PartitionWalk walk = session.walk(root)) {
                while (walk.hasNext()) {
                    EObject object = walk.next();
                    proxies += object.eIsProxy() ? 1 : 0;
                    books += object.eClass() == mm.book ? 1 : 0;
                    peak = Math.max(peak, eviction.residentPartitions().size());
                }
            }
            assertEquals(0, proxies, "no object visited is a proxy, at B = " + budget);
            assertEquals(BRANCHES * BOOKS, books, "every book visited, at B = " + budget);
            assertTrue(peak <= budget + NESTING, "at most B and what the walk is in, at B = " + budget + ": " + peak);
            assertTrue(eviction.residentPartitions().size() <= budget, "back within the budget once it is done");
        }
    }

    /** What the walk keeps loaded, against {@code eAllContents()} with the eviction manager's heuristics. */
    @Test
    void itKeepsNoMoreLoadedThanEAllContents() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        for (int budget : new int[] {2, 4, 8}) {
            int walked = peak(base, rootId, budget, true);
            int iterated = peak(base, rootId, budget, false);
            System.out.println("walk peak: B = " + budget + ": walk " + walked + ", eAllContents " + iterated);
            assertTrue(walked <= iterated, "at B = " + budget + ": walk " + walked + ", eAllContents " + iterated);
        }
    }

    @Test
    void pruningABranchLoadsNoneOfItsBooksAndLetsItGo() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = manager(base);
        installBudget(session, 2);
        List<URI> loaded = countLoads(session);
        EObject root = session.attachModel(rootId).root();

        List<String> books = new ArrayList<>();
        int branches = 0;
        try (PartitionWalk walk = session.walk(root)) {
            while (walk.hasNext()) {
                EObject object = walk.next();
                if (object.eClass() == mm.branch && branches++ > 0) {
                    walk.prune();
                } else if (object.eClass() == mm.book) {
                    books.add(mm.getName(object));
                }
            }
        }
        List<String> expected = new ArrayList<>();
        for (int k = 0; k < BOOKS; k++) {
            expected.add("Book 0." + k);
        }
        assertEquals(expected, books, "only branch 0's books");
        assertEquals(1 + 1 + BOOKS + BRANCHES - 1, loaded.size(),
                "the root's partition, branch 0's and its books', and each other branch's, but none of their books: "
                        + loaded);
    }

    @Test
    void closingAWalkPartWayLetsGoOfWhatItHeld() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persist(base);
        DefaultPartitionManager session = manager(base);
        DefaultEvictionManager eviction = installBudget(session, 2);
        EObject root = session.attachModel(rootId).root();

        try (PartitionWalk walk = session.walk(root)) {
            while (walk.hasNext()) {
                if (walk.next().eClass() == mm.book) {
                    break; // inside the root's, a branch's and a book's partition
                }
            }
            assertTrue(eviction.residentPartitions().size() > 2, "the walk holds what it is inside");
        }
        assertTrue(eviction.residentPartitions().size() <= 2, "back within the budget once it is closed");
        for (Partition each : eviction.residentPartitions()) {
            assertFalse(eviction.isHeld(each), "nothing held: " + each.id());
        }
    }

    // --- helpers ---------------------------------------------------------------------------------------------

    private int peak(URI base, String rootId, int budget, boolean walk) {
        DefaultPartitionManager session = manager(base);
        DefaultEvictionManager eviction = installBudget(session, budget);
        EObject root = session.attachModel(rootId).root();
        int peak = 0;
        Iterator<EObject> objects = walk ? session.walk(root) : root.eAllContents();
        while (objects.hasNext()) {
            objects.next();
            peak = Math.max(peak, eviction.residentPartitions().size());
        }
        return peak;
    }

    private String label(EObject object) {
        return object.eClass().getName() + (object.eClass() == mm.book ? " " + mm.getName(object) : "");
    }

    private static List<String> visit(Iterator<EObject> objects, Function<EObject, String> label) {
        List<String> visited = new ArrayList<>();
        while (objects.hasNext()) {
            visited.add(label.apply(objects.next()));
        }
        return visited;
    }

    /** The URIs of the resources loaded in {@code session} from now on, in order. */
    private static List<URI> countLoads(DefaultPartitionManager session) {
        List<URI> loaded = new ArrayList<>();
        org.eclipse.emf.common.notify.Adapter onLoad = new org.eclipse.emf.common.notify.impl.AdapterImpl() {
            @Override
            public void notifyChanged(org.eclipse.emf.common.notify.Notification n) {
                if (n.getFeatureID(Resource.class) == Resource.RESOURCE__IS_LOADED && n.getNewBooleanValue()) {
                    loaded.add(((Resource) n.getNotifier()).getURI());
                }
            }
        };
        session.resourceSet().getResources().forEach(each -> each.eAdapters().add(onLoad));
        session.resourceSet().eAdapters().add(new org.eclipse.emf.common.notify.impl.AdapterImpl() {
            @Override
            public void notifyChanged(org.eclipse.emf.common.notify.Notification n) {
                if (n.getNewValue() instanceof Resource added && !added.eAdapters().contains(onLoad)) {
                    added.eAdapters().add(onLoad);
                }
            }
        });
        return loaded;
    }

    private static DefaultEvictionManager installBudget(DefaultPartitionManager session, int budget) {
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(budget);
        session.installEviction(eviction);
        return eviction;
    }

    /** Every book a partition inside its branch's; returns the root's id. */
    private String persist(URI base) {
        DefaultPartitionManager builder = manager(base);
        Resource mono = builder.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        for (int b = 0; b < BRANCHES; b++) {
            EObject branch = mm.create(mm.branch);
            mm.add(library, mm.branches, branch);
            EObject shelf = mm.create(mm.shelf);
            mm.add(branch, mm.shelves, shelf);
            for (int k = 0; k < BOOKS; k++) {
                EObject book = mm.create(mm.book);
                mm.setName(book, "Book " + b + "." + k);
                mm.add(shelf, mm.books, book);
            }
        }
        mono.getContents().add(library);
        String rootId = builder.partition(mono).id();
        for (EObject branch : mm.many(library, mm.branches)) {
            for (EObject book : new ArrayList<>(mm.many(mm.many(branch, mm.shelves).get(0), mm.books))) {
                builder.promoteToPartition(book);
            }
        }
        builder.save();
        return rootId;
    }

    private DefaultPartitionManager manager(URI base) {
        DefaultPartitionManager m = new DefaultPartitionManager(base);
        m.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        m.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
        return m;
    }
}
