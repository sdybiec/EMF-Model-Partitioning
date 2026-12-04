// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceImpl;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * What every {@link Bookkeeping} does, as the save, the delete guard, the invariant checks and the manager depend on
 * it: {@link MapBookkeeping}, the maps it was, and {@link EmfBookkeeping}, the EMF model of ADR 0015.
 */
class BookkeepingContractTest {

    static Stream<Arguments> implementations() {
        return Stream.of(Arguments.of("map", (Supplier<Bookkeeping>) MapBookkeeping::new),
                Arguments.of("emf", (Supplier<Bookkeeping>) EmfBookkeeping::new));
    }

    private final LibraryMetamodel mm = new LibraryMetamodel();

    private static QueuedDelete delete(String id, String token) {
        return delete(id, token, null);
    }

    private static QueuedDelete delete(String id, String token, String mergedInto) {
        return new QueuedDelete(URI.createURI("mem:/" + id + ".xmi"), id, "model", token, true, mergedInto,
                Set.of("t-" + id), Set.of("o-" + id), false);
    }

    private DefaultPartition partition(String id) {
        Resource resource = new XMIResourceImpl(URI.createURI("mem:/" + id + ".xmi"));
        resource.getContents().add(mm.create(mm.branch));
        return new DefaultPartition(id, "model", resource, resource.getContents().get(0));
    }

    /** What a reload does to a partition's resource: a new root object in place of the old one. */
    private EObject reload(DefaultPartition partition) {
        EObject fresh = mm.create(mm.branch);
        partition.resource().getContents().set(0, fresh);
        assertSame(fresh, partition.root());
        return fresh;
    }

    private static List<String> ids(List<DefaultPartition> partitions) {
        return partitions.stream().map(DefaultPartition::id).toList();
    }

    // The registry (L6)

    @ParameterizedTest(name = "{0}")
    @MethodSource("implementations")
    void aPartitionIsFoundByEachKeyInTheOrderRegistered(String name, Supplier<Bookkeeping> make) {
        Bookkeeping bookkeeping = make.get();
        DefaultPartition a = partition("a");
        DefaultPartition b = partition("b");
        bookkeeping.add(a);
        bookkeeping.add(b);
        assertSame(a, bookkeeping.byId("a"));
        assertSame(b, bookkeeping.byResource(b.resource()));
        assertSame(a, bookkeeping.byRoot(a.root()));
        assertTrue(bookkeeping.containsId("b"));
        assertTrue(bookkeeping.containsRoot(b.root()));
        assertFalse(bookkeeping.containsId("c"));
        assertNull(bookkeeping.byId("c"));
        assertNull(bookkeeping.byResource(null));
        assertEquals(List.of("a", "b"), ids(bookkeeping.snapshot()));
        assertEquals(Set.of("a", "b"), Set.copyOf(ids(bookkeeping.everyEntry())), "in no particular order");
        assertEquals(2, bookkeeping.all().size());

        bookkeeping.add(a); // again: it keeps its place
        assertEquals(List.of("a", "b"), ids(List.copyOf(bookkeeping.all())));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("implementations")
    void aRemovedPartitionIsFoundByNoKeyAndComesBackLast(String name, Supplier<Bookkeeping> make) {
        Bookkeeping bookkeeping = make.get();
        DefaultPartition a = partition("a");
        bookkeeping.add(a);
        bookkeeping.add(partition("b"));
        EObject first = a.root();
        EObject second = reload(a);
        bookkeeping.rekeyRoot(a);

        bookkeeping.remove(a);
        assertNull(bookkeeping.byId("a"));
        assertNull(bookkeeping.byResource(a.resource()));
        assertNull(bookkeeping.byRoot(first));
        assertNull(bookkeeping.byRoot(second));
        assertEquals(List.of("b"), ids(bookkeeping.snapshot()));

        bookkeeping.add(a);
        assertEquals(List.of("b", "a"), ids(bookkeeping.snapshot()), "as a map's remove and put");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("implementations")
    void aRekeyMovesThePartitionToItsNewRootAndOffItsOld(String name, Supplier<Bookkeeping> make) {
        Bookkeeping bookkeeping = make.get();
        DefaultPartition a = partition("a");
        DefaultPartition b = partition("b");
        bookkeeping.add(a);
        bookkeeping.add(b);
        EObject oldRoot = a.root();
        EObject newRoot = reload(a);

        bookkeeping.rekeyRoot(a);
        assertSame(a, bookkeeping.byRoot(newRoot));
        assertNull(bookkeeping.byRoot(oldRoot));
        assertSame(b, bookkeeping.byRoot(b.root()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("implementations")
    void anOldRootIsNotKeptAlive(String name, Supplier<Bookkeeping> make) throws InterruptedException {
        Bookkeeping bookkeeping = make.get();
        DefaultPartition a = partition("a");
        bookkeeping.add(a);
        WeakReference<EObject> old = new WeakReference<>(a.root());
        reload(a);
        bookkeeping.rekeyRoot(a);
        for (int i = 0; i < 50 && old.get() != null; i++) {
            System.gc();
            Thread.sleep(10);
        }
        assertNull(old.get(), "the bookkeeping holds no old root");
    }

    // The containing-partition hints (L9)

    @ParameterizedTest(name = "{0}")
    @MethodSource("implementations")
    void theHintsAreKeptForAnyIdAndCopiedOut(String name, Supplier<Bookkeeping> make) {
        Bookkeeping bookkeeping = make.get();
        bookkeeping.recordContainingPartition("child", "parent");
        Map<String, String> copy = bookkeeping.containingPartitions();
        bookkeeping.recordContainingPartition("child", "other");
        assertEquals(Map.of("child", "parent"), copy);
        assertEquals("other", bookkeeping.containingPartitionId("child"));
        assertNull(bookkeeping.containingPartitionId("unknown"));
        assertNull(bookkeeping.containingPartitionId("other"));

        DefaultPartition child = partition("child");
        bookkeeping.add(child);
        bookkeeping.remove(child);
        assertEquals("other", bookkeeping.containingPartitionId("child"), "a hint outlives its partition's removal");
    }

    // The queued deletes (L10)

    @ParameterizedTest(name = "{0}")
    @MethodSource("implementations")
    void theQueueKeepsTheOrderQueuedAndARequeueKeepsItsPlace(String name, Supplier<Bookkeeping> make) {
        Bookkeeping bookkeeping = make.get();
        QueuedDelete a = delete("a", "1");
        bookkeeping.queueDelete(a);
        bookkeeping.queueDelete(delete("b", "1"));
        bookkeeping.queueDeleteIfAbsent(delete("a", "2"));
        assertEquals("1", bookkeeping.queuedDelete(a.uri).token, "if absent: the first one stays");

        bookkeeping.queueDelete(delete("a", "3", "b"));
        QueuedDelete again = bookkeeping.queuedDelete(a.uri);
        assertEquals("3", again.token, "a queue replaces");
        assertEquals("b", again.mergedInto);
        assertEquals(Set.of("t-a"), again.targets);
        assertEquals(Set.of("o-a"), again.objects);
        assertEquals(List.of("a", "b"), bookkeeping.queuedDeletes().stream().map(d -> d.id).toList(),
                "in its place, as a LinkedHashMap's put");
        assertEquals(2, bookkeeping.queuedDeleteCount());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("implementations")
    void theQueueCanBeDequeuedWhileItsCopyIsIterated(String name, Supplier<Bookkeeping> make) {
        Bookkeeping bookkeeping = make.get();
        bookkeeping.queueDelete(delete("a", null));
        bookkeeping.queueDelete(delete("b", null, "a"));
        for (QueuedDelete each : bookkeeping.queuedDeletes()) {
            bookkeeping.dequeueDelete(each.uri);
        }
        assertEquals(0, bookkeeping.queuedDeleteCount());
        assertNull(bookkeeping.queuedDelete(URI.createURI("mem:/a.xmi")));
        bookkeeping.dequeueDelete(URI.createURI("mem:/a.xmi")); // nothing queued: nothing to do
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("implementations")
    void theGuardsViewIsLiveAndReadOnly(String name, Supplier<Bookkeeping> make) {
        Bookkeeping bookkeeping = make.get();
        Set<URI> view = bookkeeping.queuedDeleteUris();
        QueuedDelete a = delete("a", null);
        bookkeeping.queueDelete(a);
        assertTrue(view.contains(a.uri));
        assertTrue(view.contains(URI.createURI("mem:/a.xmi")), "by value");
        assertFalse(view.contains(URI.createURI("mem:/b.xmi")));
        assertEquals(Set.of(a.uri), Set.copyOf(view));
        assertTrue(bookkeeping.isQueuedForDelete(a.uri));
        bookkeeping.dequeueDelete(a.uri);
        assertFalse(view.contains(a.uri));
        assertThrows(UnsupportedOperationException.class, () -> view.add(a.uri));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("implementations")
    void aCommitIsKeptInPlaceAndARecordIsAValue(String name, Supplier<Bookkeeping> make) {
        Bookkeeping bookkeeping = make.get();
        QueuedDelete a = delete("a", null);
        bookkeeping.queueDelete(a);
        bookkeeping.queueDelete(delete("b", null));
        QueuedDelete before = bookkeeping.queuedDelete(a.uri);
        bookkeeping.commitDelete(a.uri);
        bookkeeping.commitDelete(URI.createURI("mem:/c.xmi")); // nothing queued: nothing to do
        assertTrue(bookkeeping.queuedDelete(a.uri).committed());
        assertFalse(a.committed(), "the one queued is not changed");
        assertFalse(before.committed(), "nor one read before");
        assertFalse(bookkeeping.queuedDelete(URI.createURI("mem:/b.xmi")).committed());
        assertEquals(List.of("a", "b"), bookkeeping.queuedDeletes().stream().map(d -> d.id).toList(), "in its place");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("implementations")
    void aDeleteKeepsThePartitionItWasMergedIntoAfterThatOneIsRemoved(String name, Supplier<Bookkeeping> make) {
        Bookkeeping bookkeeping = make.get();
        DefaultPartition taker = partition("taker");
        bookkeeping.add(taker);
        bookkeeping.queueDelete(delete("merged", null, "taker"));
        bookkeeping.remove(taker);
        assertEquals("taker", bookkeeping.queuedDelete(URI.createURI("mem:/merged.xmi")).mergedInto);
        assertFalse(bookkeeping.containsId("taker"));
    }
}
