// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.eviction.DirtyPolicy;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * Each partition's life as one value ({@link PartitionState}; docs/research/design-review.md, item 4), and what it
 * forbids: losing a partition never saved. The model: branches A to D, a partition each, one shelf each.
 *
 * <p>Since 2.0 a split and a merge save (docs/adr/0012-split-and-merge-save.md). The unsaved cut these tests start
 * from is the one a split or a merge leaves when its own save fails; {@code promoteUnsaved} and {@code inlineUnsaved}
 * make it directly.
 */
class PartitionLifecycleTest {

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
            mm.add(branch, mm.shelves, mm.create(mm.shelf));
        }
        mono.getContents().add(library);
        rootId = builder.partition(mono).id();
        builder.save();

        session = manager();
        eviction = new DefaultEvictionManager();
        session.installEviction(eviction);
        root = session.attachModel(rootId).root();
    }

    @Test
    void aPartitionGoesFromNewToLoadedToEvictedAndBack() {
        DefaultPartition shelf = (DefaultPartition) session.promoteUnsaved(shelfOf(0));
        assertEquals(PartitionState.NEW, shelf.state());
        assertFalse(shelf.isStored());
        session.save();
        assertEquals(PartitionState.LOADED, shelf.state());
        assertTrue(shelf.isStored());
        eviction.setResidentBudget(1);
        eviction.onMemoryPressure();
        assertEquals(PartitionState.EVICTED, shelf.state());
        eviction.setResidentBudget(Long.MAX_VALUE);
        mm.many(shelfOf(0), mm.books); // navigation loads it again
        assertEquals(PartitionState.LOADED, shelf.state());
        session.inlineUnsaved(shelf);
        assertEquals(PartitionState.DELETED, shelf.state());
    }

    /**
     * Finding 30. Under {@code FORCE}, eviction unloaded a partition made in this session and never saved: it had no
     * file to load again, and the save wrote its parent's reference to it, dangling.
     */
    @Test
    void forceNeverEvictsAPartitionNeverSaved() {
        eviction.setDirtyPolicy(DirtyPolicy.FORCE);
        EObject added = mm.create(mm.branch);
        mm.add(root, mm.branches, added);
        EObject shelf = mm.create(mm.shelf);
        mm.add(added, mm.shelves, shelf);
        Partition partition = session.promoteUnsaved(shelf);
        eviction.setResidentBudget(1);
        eviction.onMemoryPressure();
        assertTrue(partition.isLoaded(), "kept: discarding its changes would lose it");

        session.save();
        assertTrue(Files.exists(Path.of(partition.resource().getURI().toFileString())), "and saved");
        EObject again = manager().attachModel(rootId).root();
        EObject reloaded = mm.many(mm.many(again, mm.branches).get(4), mm.shelves).get(0);
        assertFalse(reloaded.eIsProxy(), "its parent's reference to it resolves");
    }

    @Test
    void unloadingAPartitionNeverSavedThrowsAndKeepsIt() {
        Partition partition = session.promoteUnsaved(shelfOf(1));
        IllegalStateException refused = assertThrows(IllegalStateException.class, () -> partition.resource().unload());
        assertTrue(refused.getMessage().contains("never been saved"), refused.getMessage());
        assertTrue(partition.isLoaded());
        assertThrows(IllegalStateException.class, () -> session.refresh(partition), "nothing to refresh from");
    }

    @Test
    void releasedPartitionsAreReleased() {
        DefaultPartition a = (DefaultPartition) session.partitionOf(shelfOf(0));
        session.releaseModel(a);
        assertEquals(PartitionState.RELEASED, a.state());
    }

    @Test
    void aStateThatDisagreesWithTheResourceBreaksTheInvariants() {
        DefaultPartition a = (DefaultPartition) session.partitionOf(shelfOf(0));
        a.moveTo(PartitionState.EVICTED); // while it is loaded
        assertTrue(PartitionInvariants.atRest(session, 10).contains("R10 partition " + a.id() + " is EVICTED but loaded"));
        a.moveTo(PartitionState.LOADED);
        assertEquals(List.of(), PartitionInvariants.saved(session, 10));
        session.promoteUnsaved(shelfOf(2));
        assertTrue(PartitionInvariants.saved(session, 10).stream().anyMatch(v -> v.startsWith("S4 partition")),
                "a new partition before the save");
    }

    private EObject shelfOf(int branch) {
        return mm.many(mm.many(root, mm.branches).get(branch), mm.shelves).get(0);
    }

    private DefaultPartitionManager manager() {
        DefaultPartitionManager m = new DefaultPartitionManager(base);
        m.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        m.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
        return m;
    }
}
