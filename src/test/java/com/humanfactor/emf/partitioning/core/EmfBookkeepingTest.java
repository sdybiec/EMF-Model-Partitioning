// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Set;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceImpl;
import org.junit.jupiter.api.Test;

import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/** What {@link EmfBookkeeping} does beyond {@link BookkeepingContractTest}: it keeps no record nothing needs. */
class EmfBookkeepingTest {

    private final LibraryMetamodel mm = new LibraryMetamodel();

    private DefaultPartition partition(String id) {
        Resource resource = new XMIResourceImpl(URI.createURI("mem:/" + id + ".xmi"));
        resource.getContents().add(mm.create(mm.branch));
        return new DefaultPartition(id, "model", resource, resource.getContents().get(0));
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
    void anUnknownImplementationIsRefused() {
        String before = System.getProperty("tessera.bookkeeping");
        System.setProperty("tessera.bookkeeping", "neither");
        try {
            assertThrows(IllegalStateException.class, Bookkeeping::create);
        } finally {
            if (before == null) {
                System.clearProperty("tessera.bookkeeping");
            } else {
                System.setProperty("tessera.bookkeeping", before);
            }
        }
    }
}
