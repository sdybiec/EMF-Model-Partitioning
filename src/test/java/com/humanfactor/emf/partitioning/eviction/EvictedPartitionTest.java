// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.eviction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.lang.ref.WeakReference;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.InternalEObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.util.InternalEList;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;

/**
 * What an evicted partition leaves behind (spec §7.3). Eviction unloads the partition's resource, and EMF's unload
 * turns its objects into proxies in place, leaving their containment lists as they were. So whatever the manager
 * still holds of the old tree keeps all of it in memory, and whatever it hands out from it is a dead proxy rather
 * than the object a reload brought back.
 */
class EvictedPartitionTest {

    @TempDir
    Path tmp;

    @Test
    void aReloadedPartitionHandsOutItsLiveRoot() {
        Fixture f = partitioned(3);
        Partition branch = f.branches().get(0);
        evictAllBut(f, f.root);
        assertFalse(branch.isLoaded());

        EObject reloaded = f.mgr.resolve(new DefaultPartitionUriResolver(f.base).proxyUri(branch.id(), branch.id()));

        assertTrue(branch.isLoaded());
        assertSame(reloaded, branch.root(), "root() is the object the reload brought back");
        assertFalse(branch.root().eIsProxy());
        assertSame(reloaded, f.mgr.partitionById(branch.id()).root());
    }

    @Test
    void aLoadNeverEvictsThePartitionBeingLoaded() {
        Fixture f = partitioned(3);
        evictAllBut(f, f.root);
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setProtectRoots(false);
        eviction.setResidentBudget(2);
        f.mgr.installEviction(eviction);
        eviction.pin(f.root);
        List<EObject> branches = f.mm.many(f.root.root(), f.mm.branches);
        eviction.pin(f.mgr.partitionOf(branches.get(0)));

        EObject second = branches.get(1); // the pinned root and first branch fill the budget

        assertFalse(second.eIsProxy(), "the load's own eviction pass spared it");
        assertTrue(f.mgr.partitionOf(second).isLoaded());
        EObject shelf = f.mm.many(second, f.mm.shelves).get(0);
        assertEquals("Book 1", f.mm.getName(f.mm.many(shelf, f.mm.books).get(0)));
    }

    @Test
    void attachingAnEvictedModelReturnsItsLiveRoot() {
        Fixture f = partitioned(2);
        evictAllBut(f, null);
        assertFalse(f.root.isLoaded());

        Partition attached = f.mgr.attachModel(f.root.id());

        assertFalse(attached.root().eIsProxy(), "attachModel(id).root() is navigable, not a dead proxy");
        assertSame(attached.resource().getContents().get(0), attached.root());
        assertEquals(2, f.mm.many(attached.root(), f.mm.branches).size());
    }

    @Test
    void anUnloadedPartitionsRootIsAProxyThatResolves() {
        Fixture f = partitioned(2);
        Partition branch = f.branches().get(0);
        String name = f.mm.getName(branch.root());
        evictAllBut(f, f.root);

        EObject proxy = branch.root();
        assertTrue(proxy.eIsProxy(), "while unloaded, root() is a proxy");
        assertSame(proxy, branch.root(), "the same one on every call");

        EObject resolved = f.mgr.resolve(((org.eclipse.emf.ecore.InternalEObject) proxy).eProxyURI());
        assertEquals(name, f.mm.getName(resolved));
        assertSame(resolved, branch.root());
    }

    @Test
    void anEvictedPartitionsObjectsCanBeCollected() {
        Fixture f = partitioned(3);
        Partition branch = f.branches().get(0);
        // Objects deep in the branch's tree, held only weakly here.
        EObject book = f.mm.many(f.mm.many(branch.root(), f.mm.shelves).get(0), f.mm.books).get(0);
        WeakReference<EObject> bookRef = new WeakReference<>(book);
        book = null;

        // Evict everything, so no loaded partition points into the branch either.
        evictAllBut(f, null);
        assertFalse(branch.isLoaded());

        assertTrue(collected(bookRef), "nothing in the manager keeps an evicted partition's objects alive");
    }

    @Test
    void anEvictedPartitionsObjectsCanBeCollectedWhileItsParentStaysLoaded() {
        Fixture f = partitioned(3);
        Partition branch = f.branches().get(0);
        EObject book = f.mm.many(f.mm.many(branch.root(), f.mm.shelves).get(0), f.mm.books).get(0);
        WeakReference<EObject> bookRef = new WeakReference<>(book);
        book = null;

        // The usual case: the model's root partition stays resident, and its branches list keeps pointing at the
        // evicted branch's root.
        evictAllBut(f, f.root);
        assertFalse(branch.isLoaded());
        assertTrue(f.root.isLoaded());

        assertTrue(collected(bookRef), "the loaded parent does not keep the evicted branch's tree alive");
        assertTrue(branch.root().eIsProxy(), "the parent's list still holds the branch root, as a proxy");
        assertEquals(3, f.mm.many(f.root.root(), f.mm.branches).size(), "and the parent keeps all its branches");
    }

    /**
     * A partition that stays loaded may keep a cross-reference to an object of an evicted one: under the model
     * generator's {@code ROOT} hub policy, a writer in the root holds books from every branch. EMF's unload turns
     * the book into a proxy in place, and before each dead copy let go of its container, that proxy kept its shelf,
     * its branch and the rest of the evicted tree alive through its container chain: one dead copy of a branch
     * for every book held, every time the branch was loaded.
     */
    @Test
    void anObjectALoadedPartitionStillReferencesKeepsNoMoreOfItsEvictedTreeThanItself() {
        LibraryMetamodel mm = new LibraryMetamodel();
        EReference favourites = EcoreFactory.eINSTANCE.createEReference();
        favourites.setName("favourites");
        favourites.setEType(mm.book);
        favourites.setUpperBound(-1);
        mm.library.getEStructuralFeatures().add(favourites);
        Fixture f = partitioned(3, mm);
        Partition branch = f.branches().get(0);
        EObject shelf = mm.many(branch.root(), mm.shelves).get(0);
        EObject book = mm.many(shelf, mm.books).get(0);
        mm.add(f.root.root(), favourites, book); // the root partition refers to the branch's book
        WeakReference<EObject> shelfRef = new WeakReference<>(shelf);
        WeakReference<EObject> branchRef = new WeakReference<>(branch.root());
        shelf = null;

        evictAllBut(f, f.root);
        assertFalse(branch.isLoaded());
        assertTrue(f.root.isLoaded());

        @SuppressWarnings("unchecked")
        EObject held = ((InternalEList<EObject>) f.root.root().eGet(favourites, false)).basicGet(0);
        assertSame(book, held, "the loaded root still refers to the evicted book");
        assertTrue(held.eIsProxy());
        assertNull(((InternalEObject) held).eInternalContainer(), "the dead copy let go of its shelf");
        book = null;
        held = null;
        assertTrue(collected(shelfRef), "so the book the root holds does not keep its evicted shelf alive");
        assertTrue(collected(branchRef), "nor its branch");
        @SuppressWarnings("unchecked")
        List<EObject> resolved = (List<EObject>) f.root.root().eGet(favourites);
        assertEquals("Book 0", mm.getName(resolved.get(0)), "and the reference resolves to a reload");
    }

    /**
     * A metamodel whose containment has a container reference as its opposite (EMF's extended library has
     * {@code Library.parentBranch}) saves that reference in each child partition, as an {@code href} to the
     * parent. Reopened cold, a loaded branch's container is then a <em>proxy</em> for the parent, not the live
     * parent whose list holds the branch: EMF re-parents a resolved containment proxy only when the loaded object
     * has no container yet. Eviction must still find the live parent's list, or that list keeps the whole evicted
     * tree alive.
     */
    @Test
    void anEvictedPartitionsObjectsCanBeCollectedAfterAColdReopenWithAContainerReference() {
        LibraryMetamodel mm = new LibraryMetamodel();
        EReference parent = EcoreFactory.eINSTANCE.createEReference();
        parent.setName("library");
        parent.setEType(mm.library);
        parent.setEOpposite(mm.branches);
        mm.branches.setEOpposite(parent);
        mm.branch.getEStructuralFeatures().add(parent);
        Fixture saved = partitioned(3, mm);
        String rootId = saved.root.id();
        saved.mgr.save();

        DefaultPartitionManager fresh = new DefaultPartitionManager(saved.base);
        fresh.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        fresh.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
        Partition root = fresh.attachModel(rootId);
        EObject branch = mm.many(root.root(), mm.branches).get(0); // loads the branch's partition
        InternalEObject container = ((InternalEObject) branch).eInternalContainer();
        assertTrue(container != null && container.eIsProxy(), "the loaded branch's container is a proxy for the root");
        WeakReference<EObject> bookRef = new WeakReference<>(
                mm.many(mm.many(branch, mm.shelves).get(0), mm.books).get(0));
        WeakReference<EObject> branchRef = new WeakReference<>(branch);
        branch = null;
        container = null;

        evictAllBut(new Fixture(fresh, root, mm, saved.base), root);
        assertTrue(root.isLoaded());

        assertTrue(collected(bookRef), "the loaded root's list does not keep the evicted branch's tree alive");
        assertTrue(collected(branchRef), "nor the branch's old root object");
        EObject handle = ((InternalEList<EObject>) mm.many(root.root(), mm.branches)).basicGet(0);
        assertTrue(handle.eIsProxy(), "the root's list holds an empty proxy for the branch");
        assertSame(root.root(), handle.eContainer(), "contained by the live root");
        assertEquals("B0", mm.getName(mm.many(root.root(), mm.branches).get(0)), "which resolves to a reload");
    }

    @Test
    void removingAReloadedFragmentRootStillDeletesItsPartition() {
        Fixture f = partitioned(3);
        Partition branch = f.branches().get(0);
        String branchId = branch.id();
        evictAllBut(f, f.root);
        EObject library = f.root.root();
        f.mgr.attachModel(f.root.id()); // observe edits
        // Navigating reloads the branch: a new root object, which the user then removes.
        EObject live = f.mm.many(library, f.mm.branches).stream()
                .filter(b -> branchId.equals(new DefaultPartitionUriResolver(f.base).fragmentRootIdOf(b.eResource().getURI())))
                .findFirst().orElseThrow();
        assertFalse(live.eIsProxy());
        f.mm.many(library, f.mm.branches).remove(live);
        f.mgr.save();

        assertNull(f.mgr.partitionById(branchId), "the removed branch's partition is gone");
        assertFalse(new File(tmp.toFile(), "partitions/" + DefaultPartitionUriResolver.fileName(branchId) + ".xmi").exists());
    }

    @Test
    void removingAnEvictedFragmentRootWithoutLoadingItDeletesItsPartition() {
        Fixture f = partitioned(3);
        Partition branch = f.branches().get(0);
        String branchId = branch.id();
        evictAllBut(f, f.root);
        EObject library = f.root.root();
        f.mgr.attachModel(f.root.id()); // observe edits
        // The parent's list holds the evicted branch as a proxy; remove it as it is, without resolving it.
        @SuppressWarnings("unchecked")
        org.eclipse.emf.ecore.util.InternalEList<EObject> branches =
                (org.eclipse.emf.ecore.util.InternalEList<EObject>) library.eGet(f.mm.branches, false);
        int index = branches.basicIndexOf(branch.root());
        assertTrue(index >= 0, "the parent's list holds the root that stands for the evicted branch");
        branches.remove(index);
        f.mgr.save();

        assertNull(f.mgr.partitionById(branchId), "the removed branch's partition is gone");
        assertFalse(new File(tmp.toFile(), "partitions/" + DefaultPartitionUriResolver.fileName(branchId) + ".xmi").exists());
    }

    @Test
    void evictingAPartitionUnloadedByHandNeverOverwritesItsFile() throws Exception {
        Fixture f = partitioned(2);
        Partition branch = f.branches().get(0);
        Path file = Path.of(branch.resource().getURI().toFileString());
        byte[] before = java.nio.file.Files.readAllBytes(file);

        DefaultEvictionManager eviction = new DefaultEvictionManager(); // SAVE_THEN_EVICT, the default
        eviction.setProtectRoots(false);
        f.mgr.installEviction(eviction); // tracks every resident partition
        // What Tessera's own tutorial and demo do to drop a partition: unload its resource directly. That leaves
        // the partition in the eviction manager's resident set, and, because unloading removes the contents of a
        // modification-tracking resource, marks the resource modified.
        branch.resource().unload();
        eviction.setResidentBudget(0);
        eviction.onMemoryPressure();

        assertTrue(java.util.Arrays.equals(before, java.nio.file.Files.readAllBytes(file)),
                "the partition's file is untouched, not replaced by an empty model");
        assertFalse(branch.isDirty(), "an unloaded partition has nothing unsaved");
        f.mgr.installEviction(null); // a zero budget would evict the branch again as it reloads
        EObject reloaded = f.mgr.resolve(new DefaultPartitionUriResolver(f.base).proxyUri(branch.id(), branch.id()));
        assertEquals("B0", f.mm.getName(reloaded));
    }

    @Test
    void inliningAnEvictedPartitionLoadsItFirst() {
        Fixture f = partitioned(2);
        Partition branch = f.branches().get(0);
        String branchId = branch.id();
        evictAllBut(f, f.root);
        assertFalse(branch.isLoaded());

        f.mgr.inlinePartition(branch);
        f.mgr.save();

        assertNull(f.mgr.partitionById(branchId));
        EObject library = f.root.root();
        EObject inlined = f.mm.many(library, f.mm.branches).stream()
                .filter(b -> "B0".equals(f.mm.getName(b))).findFirst().orElseThrow();
        assertSame(f.root.resource(), inlined.eResource(), "the branch now lives in the root partition");
        assertEquals(1, f.mm.many(inlined, f.mm.shelves).size(), "with its subtree");
    }

    // ---- fixture ------------------------------------------------------------------------------

    private record Fixture(DefaultPartitionManager mgr, Partition root, LibraryMetamodel mm, URI base) {
        List<Partition> branches() {
            return mgr.partitions().stream().filter(p -> !p.id().equals(root.id())).toList();
        }
    }

    /** A library with {@code branchCount} branches, each its own partition holding a shelf with a book. */
    private Fixture partitioned(int branchCount) {
        return partitioned(branchCount, new LibraryMetamodel());
    }

    private Fixture partitioned(int branchCount, LibraryMetamodel mm) {
        URI base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager mgr = new DefaultPartitionManager(base);
        mgr.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        mgr.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());

        Resource mono = mgr.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        for (int i = 0; i < branchCount; i++) {
            EObject branch = mm.create(mm.branch);
            mm.setName(branch, "B" + i);
            EObject shelf = mm.create(mm.shelf);
            EObject book = mm.create(mm.book);
            mm.setName(book, "Book " + i);
            mm.add(shelf, mm.books, book);
            mm.add(branch, mm.shelves, shelf);
            mm.add(library, mm.branches, branch);
        }
        mono.getContents().add(library);
        Partition root = mgr.partition(mono);
        return new Fixture(mgr, root, mm, base);
    }

    /** Evicts every partition but {@code keep} (none if null) through a real eviction manager. */
    private static void evictAllBut(Fixture f, Partition keep) {
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setProtectRoots(false);
        eviction.setResidentBudget(keep == null ? 0 : 1);
        if (keep != null) {
            eviction.pin(keep);
        }
        f.mgr.installEviction(eviction);
        f.mgr.partitions().forEach(eviction::touch);
        eviction.onMemoryPressure();
        f.mgr.installEviction(null);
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
