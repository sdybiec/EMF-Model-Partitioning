// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.eviction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;
import com.humanfactor.emf.partitioning.uri.PartitionUriResolver;

/**
 * LRU eviction bounds resident memory (spec §7.3) while keeping the model usable:
 * an evicted partition re-resolves transparently on next access.
 */
class EvictionTest {

    @TempDir
    Path tmp;

    @Test
    void evictsColdestToBudgetAndReloadsOnAccess() {
        Fixture f = partitioned(4); // root + 4 branches = 5 partitions
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(2);
        eviction.pin(f.root); // keep the root loaded so we can navigate from it

        f.mgr.partitions().forEach(eviction::touch);
        assertEquals(5, loadedCount(f));

        eviction.onMemoryPressure();

        assertEquals(2, loadedCount(f), "resident set trimmed to budget");
        assertTrue(f.root.isLoaded(), "pinned root survived");

        Partition evicted = f.mgr.partitions().stream()
                .filter(p -> !p.isLoaded())
                .findFirst()
                .orElseThrow();

        PartitionUriResolver resolver = new DefaultPartitionUriResolver(f.base);
        EObject reloaded = f.mgr.resolve(resolver.proxyUri(evicted.id(), evicted.id()));

        assertEquals(f.idToName.get(evicted.id()), f.mm.getName(reloaded),
                "content intact after transparent reload");
        assertTrue(evicted.isLoaded(), "access re-resolved the evicted partition (§7.3)");
    }

    @Test
    void refuseDirtyPolicyProtectsUnsavedPartitions() {
        Fixture f = partitioned(3); // 4 partitions
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(1);
        eviction.setDirtyPolicy(DirtyPolicy.REFUSE_DIRTY);

        f.mgr.partitions().forEach(p -> ((Resource) p.resource()).setModified(true));
        f.mgr.partitions().forEach(eviction::touch);

        eviction.onMemoryPressure();

        assertEquals(4, loadedCount(f), "no dirty partition evicted under REFUSE_DIRTY");
    }

    @Test
    void aPassOutsideAnOperationEvictsNoChangedPartition() {
        Fixture f = partitioned(3); // root + 3 branches = 4 partitions
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(1);
        eviction.setProtectRoots(false);

        Partition clean = f.mgr.partitions().stream()
                .filter(p -> !p.id().equals(f.root.id())).findFirst().orElseThrow();
        f.mgr.partitions().stream().filter(p -> p != clean)
                .forEach(p -> ((Resource) p.resource()).setModified(true));
        f.mgr.partitions().forEach(eviction::touch);

        eviction.onMemoryPressure(); // as a load's pass: unbracketed edits are not saved or lost (since 2.0)

        assertFalse(clean.isLoaded(), "the unchanged partition was evicted");
        assertEquals(3, loadedCount(f), "every changed partition stays resident until a save or an operation ends");
    }

    @Test
    void saveThenEvictKeepsChangedPartitionsWhoseSaveConflicts() {
        Fixture f = partitioned(3); // root + 3 branches = 4 partitions
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(1);
        eviction.setProtectRoots(false); // isolate the save mechanic from root protection
        eviction.setDirtyPolicy(DirtyPolicy.SAVE_THEN_EVICT);
        int[] saves = {0};
        eviction.setSaver(() -> { // a store CAS conflict: nothing saved (must stay)
            saves[0]++;
            return false;
        });

        f.mgr.partitions().forEach(p -> ((Resource) p.resource()).setModified(true)); // all dirty
        f.mgr.partitions().forEach(eviction::touch);

        eviction.operation().close(); // the pass between operations

        assertEquals(1, saves[0], "the pass asked for one save");
        assertEquals(4, loadedCount(f), "changed partitions whose save conflicts are kept resident, not clobbered (§13.5)");
    }

    @Test
    void saveThenEvictWithTheDefaultSaverPersistsAndEvictsDirtyPartitionsBetweenOperations() {
        Fixture f = partitioned(3); // root + 3 branches = 4 partitions
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(1);
        eviction.setProtectRoots(false); // isolate the save-then-evict mechanic from root protection
        // Default policy is SAVE_THEN_EVICT and the default saver actually writes each changed partition (no
        // custom saver injected): this exercises the real persist-before-evict path.

        f.mgr.partitions().forEach(p -> ((Resource) p.resource()).setModified(true)); // all dirty
        f.mgr.partitions().forEach(eviction::touch);

        try (DefaultEvictionManager.Operation op = eviction.operation()) {
            eviction.onMemoryPressure(); // inside the operation: nothing changed goes
            assertEquals(4, loadedCount(f), "an operation's changes stay loaded until it ends");
        }

        assertEquals(1, loadedCount(f),
                "the end of the operation saved the changed partitions and evicted them to budget");
    }

    @Test
    void forceDiscardsChangesOnlyBetweenOperations() {
        Fixture f = partitioned(3); // root + 3 branches = 4 partitions, all stored
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(1);
        eviction.setProtectRoots(false);
        eviction.setDirtyPolicy(DirtyPolicy.FORCE);

        f.mgr.partitions().forEach(p -> ((Resource) p.resource()).setModified(true)); // all dirty
        f.mgr.partitions().forEach(eviction::touch);

        eviction.onMemoryPressure();
        assertEquals(4, loadedCount(f), "outside an operation, FORCE discards nothing");

        eviction.operation().close();
        assertEquals(1, loadedCount(f), "at the end of an operation, FORCE evicts changed partitions");
    }

    @Test
    void pinnedPartitionIsNeverEvicted() {
        Fixture f = partitioned(3);
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(0); // evict everything possible
        eviction.setProtectRoots(false); // isolate pinning from root protection

        Partition pinned = f.mgr.partitions().stream()
                .filter(p -> !p.id().equals(f.root.id()))
                .findFirst()
                .orElseThrow();
        eviction.pin(pinned);
        f.mgr.partitions().forEach(eviction::touch);

        eviction.onMemoryPressure();

        assertTrue(pinned.isLoaded(), "pinned partition never evicted");
        assertEquals(1, loadedCount(f), "only the pinned partition stays resident");
    }

    @Test
    void inUseModelRootIsProtectedByDefaultButIdleRootIsNot() {
        Fixture f = partitioned(4); // root + 4 branches
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(1);
        // NOTE: no pin(root) — protection is automatic (setProtectRoots defaults to true).

        // Root touched first so it is the LRU (the eviction candidate); branches most-recent.
        eviction.touch(f.root);
        f.mgr.partitions().stream().filter(p -> !p.id().equals(f.root.id())).forEach(eviction::touch);

        eviction.onMemoryPressure();
        assertTrue(f.root.isLoaded(),
                "an in-use model's root stays resident without pinning, even as the LRU");
        assertEquals(1, loadedCount(f), "everything but the protected root evicted to budget");

        // Now the model is idle (only its root resident): the root is no longer protected, so a
        // fleet server can still reclaim it — resident tracks the working set, not the fleet (§10.5).
        eviction.setResidentBudget(0);
        eviction.onMemoryPressure();
        assertFalse(f.root.isLoaded(), "an idle model's lone root is evictable, not pinned");
    }

    @Test
    void protectRootsCanBeDisabled() {
        Fixture f = partitioned(4);
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setResidentBudget(0);
        eviction.setProtectRoots(false); // opt out → pure LRU, the root is a normal candidate

        f.mgr.partitions().forEach(eviction::touch);
        eviction.onMemoryPressure();

        assertEquals(0, loadedCount(f), "with protection off, even an in-use root is evicted");
    }

    // --- fixture ------------------------------------------------------------

    private record Fixture(DefaultPartitionManager mgr, Partition root,
                           Map<String, String> idToName, LibraryMetamodel mm, URI base) {
    }

    private Fixture partitioned(int branchCount) {
        LibraryMetamodel mm = new LibraryMetamodel();
        URI base = URI.createFileURI(tmp.toString());

        DefaultPartitionManager mgr = new DefaultPartitionManager(base);
        mgr.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        mgr.setStrategy(PartitioningStrategy.newBuilder()
                .fragmentOn(mm.branches)
                .fragmentOn(mm.catalogRef)
                .build());

        Resource mono = mgr.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        for (int i = 0; i < branchCount; i++) {
            EObject branch = mm.create(mm.branch);
            mm.setName(branch, "B" + i);
            mm.add(library, mm.branches, branch);
        }
        mono.getContents().add(library);

        Partition root = mgr.partition(mono);

        Map<String, String> idToName = new HashMap<>();
        for (Partition p : mgr.partitions()) {
            if (!p.id().equals(root.id())) {
                idToName.put(p.id(), mm.getName(p.root()));
            }
        }
        return new Fixture(mgr, root, idToName, mm, base);
    }

    private static long loadedCount(Fixture f) {
        return f.mgr.partitions().stream().filter(Partition::isLoaded).count();
    }
}
