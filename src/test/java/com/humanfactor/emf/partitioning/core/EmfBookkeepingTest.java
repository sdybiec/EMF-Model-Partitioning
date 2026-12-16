// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceImpl;
import org.junit.jupiter.api.Test;

import com.humanfactor.emf.partitioning.eviction.DefaultEvictionManager;
import com.humanfactor.emf.partitioning.eviction.EvictionMarks;
import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * What {@link EmfBookkeeping} does beyond {@link BookkeepingContractTest}: it keeps no record nothing needs, holds each
 * registered partition's state in its record, and groups the partitions by model.
 */
class EmfBookkeepingTest {

    private final LibraryMetamodel mm = new LibraryMetamodel();

    private DefaultPartition partition(String id) {
        return partition(id, "model");
    }

    private DefaultPartition partition(String id, String modelId) {
        Resource resource = new XMIResourceImpl(URI.createURI("mem:/" + id + ".xmi"));
        resource.getContents().add(mm.create(mm.branch));
        return new DefaultPartition(id, modelId, resource, resource.getContents().get(0), PartitionState.NEW);
    }

    @Test
    void eachPartitionIsListedOnceHoweverOftenItIsAddedOrTakenOver() {
        EmfBookkeeping bookkeeping = new EmfBookkeeping();
        List<DefaultPartition> partitions = new java.util.ArrayList<>();
        for (int i = 0; i < 20_000; i++) { // many: registering each scanned the whole list before
            DefaultPartition p = partition("p" + i);
            partitions.add(p);
            bookkeeping.add(p);
        }
        bookkeeping.add(partitions.get(7)); // added again: still listed once
        DefaultPartition successor = partition("p11"); // the same ID: takes the record over
        bookkeeping.add(successor);

        assertEquals(20_000, bookkeeping.all().size());
        assertEquals(20_000, Set.copyOf(List.copyOf(bookkeeping.all())).size(), "no partition listed twice");
        assertTrue(bookkeeping.all().contains(successor));
        assertFalse(bookkeeping.all().contains(partitions.get(11)), "the partition it took over is gone");
        assertEquals(20_000, bookkeeping.partitionsOfModel("model").size());

        bookkeeping.remove(successor);
        bookkeeping.add(successor); // removed, then added back: listed once again
        assertEquals(20_000, bookkeeping.all().size());
    }

    @Test
    void registeringMovesThePartitionsStateIntoItsRecordWhichAloneHoldsItFromThen() {
        EmfBookkeeping bookkeeping = new EmfBookkeeping();
        DefaultPartition a = partition("a");
        a.setStoreToken("etag-1");
        a.setVersion(7);
        PartitionCell fields = a.cell();

        bookkeeping.add(a);

        PartitionCell record = a.cell();
        assertNotSame(fields, record, "the record is the cell now");
        assertEquals(PartitionState.NEW, a.state());
        assertEquals("etag-1", a.storeToken());
        assertEquals(7, a.version());
        assertSame(a.resource().getContents().get(0), a.root());

        a.moveTo(PartitionState.LOADED);
        a.setStoreToken("etag-2");
        a.setVersion(8);
        assertEquals(PartitionState.LOADED, record.state(), "written to the record");
        assertEquals("etag-2", record.storeToken());
        assertEquals(8, record.version());
        assertEquals(PartitionState.NEW, fields.state(), "and not to the fields it started with");
    }

    @Test
    void aRemovedPartitionKeepsItsOwnStateAndAPartitionOfTheSameIdTakesOverItsHints() {
        EmfBookkeeping bookkeeping = new EmfBookkeeping();
        DefaultPartition old = partition("p");
        bookkeeping.add(old);
        bookkeeping.recordContainingPartition("child", "p");
        bookkeeping.recordContainingPartition("p", "parent");
        bookkeeping.remove(old);
        old.moveTo(PartitionState.DELETED);

        DefaultPartition next = partition("p");
        bookkeeping.add(next);

        assertSame(next, bookkeeping.byId("p"));
        assertEquals(PartitionState.DELETED, old.state(), "its own record, no longer in the model");
        assertEquals(PartitionState.NEW, next.state());
        assertEquals("p", bookkeeping.containingPartitionId("child"), "the hints name the new record");
        assertEquals("parent", bookkeeping.containingPartitionId("p"));
        assertEquals(3, bookkeeping.recordCount(), "child, p and parent: the old record was replaced");

        bookkeeping.remove(next);
        bookkeeping.add(old); // registered again, with the state it kept
        assertSame(old, bookkeeping.byId("p"));
        assertEquals(PartitionState.DELETED, old.state());
        assertEquals("p", bookkeeping.containingPartitionId("child"));
    }

    @Test
    void aModelHoldsItsRegisteredPartitionsAndItsRootAndGoesWithTheLastOfThem() {
        EmfBookkeeping bookkeeping = new EmfBookkeeping();
        DefaultPartition root = partition("m", "m");
        DefaultPartition child = partition("c", "m");
        DefaultPartition other = partition("o", "n");
        bookkeeping.add(root);
        bookkeeping.add(child);
        bookkeeping.add(other);

        assertEquals(List.of("m", "c"), bookkeeping.partitionsOfModel("m"));
        assertEquals("m", bookkeeping.rootOfModel("m"));
        assertNull(bookkeeping.rootOfModel("n"), "a model whose root is not registered");
        assertEquals(2, bookkeeping.modelCount());

        bookkeeping.remove(root);
        assertEquals(List.of("c"), bookkeeping.partitionsOfModel("m"));
        assertNull(bookkeeping.rootOfModel("m"));
        bookkeeping.remove(child);
        assertEquals(1, bookkeeping.modelCount(), "the model went with its last partition");
    }

    @Test
    void aRecordGoesWhenNothingNeedsItAndStaysWhileAHintOrADeleteNamesIt() {
        EmfBookkeeping bookkeeping = new EmfBookkeeping();
        DefaultPartition a = partition("a");
        bookkeeping.add(a);
        bookkeeping.remove(a);
        assertEquals(0, bookkeeping.recordCount(), "registered, then not: nothing needs it");

        bookkeeping.recordContainingPartition("child", "parent");
        bookkeeping.add(partition("child"));
        bookkeeping.remove(bookkeeping.byId("child"));
        assertEquals(2, bookkeeping.recordCount(), "the hint keeps both ends");

        URI uri = URI.createURI("mem:/merged.xmi");
        bookkeeping.queueDelete(new QueuedDelete(uri, "merged", "model", null, true, "taker", Set.of(), Set.of(), false));
        assertEquals(3, bookkeeping.recordCount(), "the record of the partition it was merged into");
        bookkeeping.dequeueDelete(uri);
        assertEquals(2, bookkeeping.recordCount(), "dequeued: nothing needs the taker's record");
    }

    @Test
    void theEvictionManagersMarksMoveIntoTheModelWithThoseMadeBefore() {
        EmfBookkeeping bookkeeping = new EmfBookkeeping();
        DefaultPartition a = partition("a");
        DefaultPartition b = partition("b");
        bookkeeping.add(a);
        bookkeeping.add(b);
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.pin(a);
        DefaultEvictionManager.Hold held = eviction.hold(b, b);

        eviction.setMarks(bookkeeping.evictionMarks());

        EvictionMarks marks = bookkeeping.evictionMarks();
        assertEquals(List.of(a), marks.pinned(), "the pin made before");
        assertEquals(Map.of(b, 2), marks.holds(), "and the holds, counted");
        eviction.holdResident(a);
        DefaultEvictionManager.Suspension suspension = eviction.suspend();
        DefaultEvictionManager.Operation operation = eviction.operation();
        assertEquals(List.of(a), marks.heldForOperation());
        assertEquals(1, marks.suspensions());
        assertEquals(1, marks.operations());
        assertTrue(eviction.isSuspended() && eviction.isInOperation() && eviction.holdsOperands());

        operation.close();
        suspension.close();
        eviction.releaseHeld();
        held.close();
        eviction.unpin(a);
        assertEquals(List.of(), marks.pinned());
        assertEquals(Map.of(), marks.holds());
        assertFalse(marks.anyHeldForOperation());
        assertEquals(0, marks.operations() + marks.suspensions());
    }

    @Test
    void aPartitionForgottenByTheEvictionManagerKeepsNoMark() {
        EmfBookkeeping bookkeeping = new EmfBookkeeping();
        DefaultPartition a = partition("a");
        bookkeeping.add(a);
        DefaultEvictionManager eviction = new DefaultEvictionManager();
        eviction.setMarks(bookkeeping.evictionMarks());
        eviction.pin(a);
        eviction.hold(a);
        eviction.holdResident(a);

        eviction.forget(a);

        EvictionMarks marks = bookkeeping.evictionMarks();
        assertFalse(marks.isPinned(a) || marks.isHeld(a) || marks.isHeldForOperation(a));
        assertThrows(IllegalArgumentException.class, () -> marks.pin(partition("never-registered")));
    }

    @Test
    void theValidatorFindsNothingWrongWithAConsistentBookkeeping() {
        EmfBookkeeping bookkeeping = new EmfBookkeeping();
        DefaultPartition root = partition("m", "m");
        DefaultPartition child = partition("c", "m");
        bookkeeping.add(root);
        bookkeeping.add(child);
        root.moveTo(PartitionState.LOADED);
        child.moveTo(PartitionState.LOADED);
        bookkeeping.recordContainingPartition("c", "m");

        assertEquals(List.of(), bookkeeping.validate(Map.of(EmfBookkeeping.RESIDENT, List.of(root, child))));
    }

    @Test
    void theValidatorReportsTheLifecycleTheEvictionAccountingAndWhatIsLeftOver() {
        EmfBookkeeping bookkeeping = new EmfBookkeeping();
        DefaultPartition deleted = partition("d", "m");
        DefaultPartition loaded = partition("l", "m");
        bookkeeping.add(deleted);
        bookkeeping.add(loaded);
        deleted.moveTo(PartitionState.DELETED); // still registered: R10
        loaded.moveTo(PartitionState.LOADED);
        DefaultPartition stranger = partition("s", "m");
        EvictionMarks marks = bookkeeping.evictionMarks();
        marks.holdForOperation(loaded);
        marks.setOperations(1);

        List<String> found = bookkeeping.validate(Map.of(EmfBookkeeping.RESIDENT, List.of(stranger)));

        assertEquals(List.of(
                "R10 partition d is registered but DELETED",
                "R6 partition d is loaded but not counted against the budget",
                "R6 partition l is loaded but not counted against the budget",
                "R6 partition s is counted against the budget but not registered",
                "R7 a structural move still holds partitions resident",
                "R7 an operation is still open"), found.stream().sorted().toList());
    }

    @Test
    void anUnknownImplementationIsRefused() {
        withSwitch("neither", () -> assertThrows(IllegalStateException.class, Bookkeeping::create));
    }

    /** ADR 0016: the EMF model unless the switch asks for the maps. */
    @Test
    void theModelIsTheDefaultAndTheMapsAreChosenByName() {
        withSwitch(null, () -> assertInstanceOf(EmfBookkeeping.class, Bookkeeping.create()));
        withSwitch("emf", () -> assertInstanceOf(EmfBookkeeping.class, Bookkeeping.create()));
        withSwitch("map", () -> assertInstanceOf(MapBookkeeping.class, Bookkeeping.create()));
    }

    /** Run {@code body} with {@code tessera.bookkeeping} set to {@code value} (cleared if null), then put it back. */
    private static void withSwitch(String value, Runnable body) {
        String before = System.getProperty("tessera.bookkeeping");
        if (value == null) {
            System.clearProperty("tessera.bookkeeping");
        } else {
            System.setProperty("tessera.bookkeeping", value);
        }
        try {
            body.run();
        } finally {
            if (before == null) {
                System.clearProperty("tessera.bookkeeping");
            } else {
                System.setProperty("tessera.bookkeeping", before);
            }
        }
    }
}
