// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.testutil.LibraryManagers;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * The sidecars' memory budget (ADR 0017, step 3): over it, the indexes' derived maps go first, then the least
 * recently used shards that hold no change of this session's; what goes is read again when it is next needed; and
 * the manager trims as the outermost operation closes, and after a load outside any operation.
 */
class SidecarBudgetTest {

    @TempDir
    Path tmp;

    private static final int PARTITIONS = 64;

    /** The three sidecars of one session over the store in {@code tmp}. */
    private record Sidecars(PartitionCatalog catalog, ReverseReferenceIndex references, LocationIndex locations) {

        long held() {
            return SidecarBudget.held(catalog, references, locations);
        }

        long trim(long budget) {
            return SidecarBudget.trim(budget, catalog, references, locations);
        }

        int shardsHeld() {
            return catalog.sidecar().loadedShardsForTesting().size()
                    + references.sidecar().loadedShardsForTesting().size()
                    + locations.sidecar().loadedShardsForTesting().size();
        }

        void save() {
            catalog.save();
            references.save();
            locations.save();
        }
    }

    private Sidecars session() {
        SidecarStore store = new SidecarStore(new ResourceSetImpl().getURIConverter(),
                URI.createFileURI(tmp.toString()), SidecarFormat.XMI);
        return new Sidecars(new PartitionCatalog(store), new ReverseReferenceIndex(store), new LocationIndex(store));
    }

    /** A store of {@value #PARTITIONS} partitions, each holding two objects and referring to the next's first. */
    private void store() {
        Sidecars writing = session();
        for (int i = 0; i < PARTITIONS; i++) {
            writing.catalog().put("p-" + i, "m");
            writing.locations().setPartitionObjects("p-" + i, Set.of("o-" + i + "-a", "o-" + i + "-b"));
            writing.references().setPartitionTargets("p-" + i, Set.of("o-" + (i + 1) % PARTITIONS + "-a"));
        }
        writing.save();
    }

    /** A session that has read both indexes whole and built both derived maps, as a re-home and a missed lookup do. */
    private Sidecars warm() {
        Sidecars session = session();
        session.references().readAll();
        session.locations().readAll();
        assertEquals("p-3", session.locations().partitionOf("o-3-b"));
        assertEquals(Set.of("p-2"), session.references().referrers("o-3-a"));
        for (int i = 0; i < PARTITIONS; i++) {
            session.catalog().modelIdOf("p-" + i);
        }
        return session;
    }

    @Test
    void withinTheBudgetNothingIsDropped() {
        store();
        Sidecars session = warm();
        long held = session.held();
        int shards = session.shardsHeld();
        assertEquals(held, session.trim(held));
        assertEquals(shards, session.shardsHeld());
        assertTrue(session.locations().derivedBytes() > 0 && session.references().derivedBytes() > 0);
    }

    @Test
    void overTheBudgetTheDerivedMapsGoFirst() {
        store();
        Sidecars session = warm();
        int shards = session.shardsHeld();
        long derived = session.locations().derivedBytes() + session.references().derivedBytes();
        assertTrue(derived > 0);

        session.trim(session.held() - 1);
        assertEquals(0, session.locations().derivedBytes() + session.references().derivedBytes());
        assertEquals(shards, session.shardsHeld(), "dropping the derived maps was enough: every shard is kept");
        assertEquals("p-3", session.locations().partitionOf("o-3-b"), "built again, from the shards held");
        assertEquals(Set.of("p-2"), session.references().referrers("o-3-a"));
    }

    @Test
    void thenTheLeastRecentlyUsedShardsAndWhatGoesIsReadAgain() {
        store();
        Sidecars session = warm();
        session.locations().dropDerived();
        assertEquals(Set.of("o-5-a", "o-5-b"), session.locations().objectsOf("p-5")); // the last shard asked for
        long newest = session.locations().sidecar().heldBytes() / session.locations().sidecar()
                .loadedShardsForTesting().size();

        session.trim(newest * 2);
        String p5 = String.format("%s-%02x", LocationIndex.SIDECAR_PREFIX, ShardedSidecar.shardOf("p-5"));
        assertTrue(session.locations().sidecar().loadedShardsForTesting().contains(p5),
                "the shard asked for last is the last to go: " + session.locations().sidecar().loadedShardsForTesting());
        assertTrue(session.held() <= newest * 2, "within the budget: " + session.held());

        session.trim(0);
        assertEquals(0, session.shardsHeld(), "with nothing of this session's in them, every shard can go");
        assertEquals(0, session.held());
        assertEquals(Set.of("o-9-a", "o-9-b"), session.locations().objectsOf("p-9"), "read again when asked");
        assertEquals("m", session.catalog().modelIdOf("p-9"));
        assertEquals("p-40", session.locations().partitionOf("o-40-a"), "every shard read again for the whole map");
        assertEquals(PARTITIONS, session.catalog().partitionsOf("m").size());
    }

    @Test
    void aShardWithAChangeOfThisSessionsIsKeptWhateverTheBudget() {
        store();
        Sidecars session = warm();
        session.locations().setPartitionObjects("p-7", Set.of("o-7-a", "o-new"));
        session.trim(0);
        String p7 = String.format("%s-%02x", LocationIndex.SIDECAR_PREFIX, ShardedSidecar.shardOf("p-7"));
        assertEquals(List.of(p7), session.locations().sidecar().loadedShardsForTesting(), "only the changed one");
        assertEquals("p-7", session.locations().partitionOf("o-new"), "the change is there to be asked about");

        session.save();
        session.trim(0);
        assertEquals(0, session.shardsHeld(), "saved, it can go too");
        assertEquals(Set.of("o-7-a", "o-new"), session().locations().objectsOf("p-7"), "as saved");
    }

    @Test
    void aShardReadAgainHasAnotherSessionsWritesSince() {
        store();
        Sidecars session = warm();
        assertEquals(Set.of("o-3-a", "o-3-b"), session.locations().objectsOf("p-3"));
        Sidecars other = session();
        other.locations().setPartitionObjects("p-3", Set.of("o-3-a", "o-moved-in"));
        other.save();
        assertEquals(Set.of("o-3-a", "o-3-b"), session.locations().objectsOf("p-3"), "kept: what it first read");

        session.trim(0);
        assertEquals(Set.of("o-3-a", "o-moved-in"), session.locations().objectsOf("p-3"), "read again, as stored now");
    }

    // --- the manager -------------------------------------------------------------------------------------------

    private final LibraryMetamodel mm = new LibraryMetamodel();

    @Test
    void recordingAPartitionsEntryKeepsNothingDerivedFromIt() {
        store();
        Sidecars session = session();
        session.locations().setPartitionObjects("p-1", Set.of("o-1-a", "o-1-b")); // as stored: what a load records
        session.locations().readEntry("p-2");
        assertEquals(0, session.locations().derivedBytes(), "a load's read and record keep no set of the entry");
        assertEquals(Set.of("o-1-a", "o-1-b"), session.locations().objectsOf("p-1"));
        assertTrue(session.locations().derivedBytes() > 0, "a lookup, which a save makes per href, keeps it");
        session.locations().setPartitionObjects("p-1", Set.of("o-1-a", "o-1-b"));
        assertEquals(0, session.locations().derivedBytes(), "until the partition is loaded: then it answers itself");
    }

    @Test
    void loadingPartitionsKeepsNoSetOfTheirObjectsWhateverTheBudget() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persistLibrary(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        session.setSidecarMemoryBudget(Long.MAX_VALUE); // nothing is trimmed: what is kept is what a load keeps
        EObject root = session.attachModel(rootId).root();
        for (EObject branch : mm.many(root, mm.branches)) {
            assertFalse(branch.eIsProxy(), "each branch's partition is loaded");
        }
        assertEquals(0, session.locationIndex.derivedBytes(),
                "resolving a proxy into each partition kept a set of its objects, and loading it did not drop it");
    }

    @Test
    void aLoadOutsideAnyOperationTrimsAndOneInsideWaitsForTheClose() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persistLibrary(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        session.setSidecarMemoryBudget(0);
        EObject root = session.attachModel(rootId).root();
        assertEquals(0, session.sidecarMemoryHeld(), "the root's load, outside any operation, trimmed after it");

        try (DefaultEvictionManager.Operation op = session.operation()) {
            mm.many(root, mm.branches).get(0).eClass(); // loads branch 0's partition, which reads the sidecars
            assertTrue(session.sidecarMemoryHeld() > 0, "inside an operation a load keeps what it read");
        }
        assertEquals(0, session.sidecarMemoryHeld(), "the operation's close trims it");

        mm.many(root, mm.branches).get(1).eClass(); // outside any operation: no close will trim after it
        assertEquals(0, session.sidecarMemoryHeld(), "a load outside any operation trims after itself");
    }

    @Test
    void theManagerTrimsAsTheOutermostOperationClosesAndNotAnInnerOne() {
        URI base = URI.createFileURI(tmp.toString());
        String rootId = persistLibrary(base);
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(base, mm);
        session.setSidecarMemoryBudget(0);
        session.attachModel(rootId);
        String someObject = DefaultPartitionManager.idOf(session.attachModel(rootId).root());

        try (DefaultEvictionManager.Operation outer = session.operation()) {
            try (DefaultEvictionManager.Operation inner = session.operation()) {
                session.locationIndex.partitionOf(someObject);
            }
            assertTrue(session.sidecarMemoryHeld() > 0, "an inner operation's close keeps what was read");
        }
        assertEquals(0, session.sidecarMemoryHeld(), "the outermost's close drops it, within a budget of 0");

        session.setSidecarMemoryBudget(Long.MAX_VALUE);
        try (DefaultEvictionManager.Operation op = session.operation()) {
            session.locationIndex.partitionOf(someObject);
        }
        assertTrue(session.sidecarMemoryHeld() > 0, "with no limit, kept, as before the budget");
        assertTrue(session.locationIndex.derivedBytes() > 0);
    }

    @Test
    void theBudgetIs16MiBByDefaultAndNeverNegative() {
        String before = System.clearProperty(SidecarBudget.SWITCH);
        try {
            assertEquals(16L << 20, SidecarBudget.fromSwitch());
            System.setProperty(SidecarBudget.SWITCH, "0");
            assertEquals(0, SidecarBudget.fromSwitch());
            System.setProperty(SidecarBudget.SWITCH, "-1");
            assertThrows(IllegalStateException.class, SidecarBudget::fromSwitch);
        } finally {
            if (before == null) {
                System.clearProperty(SidecarBudget.SWITCH);
            } else {
                System.setProperty(SidecarBudget.SWITCH, before);
            }
        }
        DefaultPartitionManager session = LibraryManagers.branchFragmenting(URI.createFileURI(tmp.toString()), mm);
        assertThrows(IllegalArgumentException.class, () -> session.setSidecarMemoryBudget(-1));
    }

    /** A library of two branches, a partition each, one book each, saved. */
    private String persistLibrary(URI base) {
        DefaultPartitionManager builder = LibraryManagers.branchFragmenting(base, mm);
        Resource mono = builder.resourceSet().createResource(base.appendSegment("monolith.xmi"));
        EObject library = mm.create(mm.library);
        List<EObject> books = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            EObject branch = mm.create(mm.branch);
            mm.add(library, mm.branches, branch);
            EObject shelf = mm.create(mm.shelf);
            mm.add(branch, mm.shelves, shelf);
            EObject book = mm.create(mm.book);
            mm.setName(book, String.valueOf((char) ('A' + i)));
            mm.add(shelf, mm.books, book);
            books.add(book);
        }
        mono.getContents().add(library);
        String rootId = builder.partition(mono).id();
        builder.save();
        assertFalse(books.isEmpty());
        return rootId;
    }
}
