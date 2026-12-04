// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.eclipse.emf.common.util.URI;
import org.junit.jupiter.api.Test;

/**
 * {@link MapBookkeeping}'s queued deletes and hints behave as the maps they replaced in {@link PartitionPersistence}
 * and {@link DefaultPartitionManager}: the save, the guard and the invariant checks depend on it.
 */
class MapBookkeepingTest {

    private static QueuedDelete delete(String id, String token) {
        return new QueuedDelete(URI.createURI("mem:/" + id + ".xmi"), id, "model", token, true, null, Set.of(),
                Set.of(), false);
    }

    @Test
    void theQueueKeepsTheOrderQueuedAndARequeueKeepsItsPlace() {
        MapBookkeeping bookkeeping = new MapBookkeeping();
        QueuedDelete a = delete("a", "1");
        bookkeeping.queueDelete(a);
        bookkeeping.queueDelete(delete("b", "1"));
        bookkeeping.queueDeleteIfAbsent(delete("a", "2"));
        assertSame(a, bookkeeping.queuedDelete(a.uri), "if absent: the first one stays");

        QueuedDelete again = delete("a", "3");
        bookkeeping.queueDelete(again);
        assertSame(again, bookkeeping.queuedDelete(a.uri), "a queue replaces");
        assertEquals(List.of("a", "b"), bookkeeping.queuedDeletes().stream().map(d -> d.id).toList(),
                "in its place, as a LinkedHashMap's put");
        assertEquals(2, bookkeeping.queuedDeleteCount());
    }

    @Test
    void theQueueCanBeDequeuedWhileItsCopyIsIterated() {
        MapBookkeeping bookkeeping = new MapBookkeeping();
        bookkeeping.queueDelete(delete("a", null));
        bookkeeping.queueDelete(delete("b", null));
        for (QueuedDelete each : bookkeeping.queuedDeletes()) {
            bookkeeping.dequeueDelete(each.uri);
        }
        assertEquals(0, bookkeeping.queuedDeleteCount());
        assertNull(bookkeeping.queuedDelete(URI.createURI("mem:/a.xmi")));
    }

    @Test
    void theGuardsViewIsLiveAndReadOnly() {
        MapBookkeeping bookkeeping = new MapBookkeeping();
        Set<URI> view = bookkeeping.queuedDeleteUris();
        QueuedDelete a = delete("a", null);
        bookkeeping.queueDelete(a);
        assertTrue(view.contains(a.uri));
        assertTrue(bookkeeping.isQueuedForDelete(a.uri));
        bookkeeping.dequeueDelete(a.uri);
        assertFalse(view.contains(a.uri));
        assertThrows(UnsupportedOperationException.class, () -> view.add(a.uri));
    }

    @Test
    void aCommitIsKeptOnTheQueuedRecord() {
        MapBookkeeping bookkeeping = new MapBookkeeping();
        QueuedDelete a = delete("a", null);
        bookkeeping.queueDelete(a);
        bookkeeping.queuedDeletes().forEach(QueuedDelete::commit);
        assertTrue(bookkeeping.queuedDelete(a.uri).committed());
    }

    @Test
    void theHintsAreCopiedOut() {
        MapBookkeeping bookkeeping = new MapBookkeeping();
        bookkeeping.recordContainingPartition("child", "parent");
        Map<String, String> copy = bookkeeping.containingPartitions();
        bookkeeping.recordContainingPartition("child", "other");
        assertEquals("parent", copy.get("child"));
        assertEquals("other", bookkeeping.containingPartitionId("child"));
        assertNull(bookkeeping.containingPartitionId("unknown"));
    }
}
