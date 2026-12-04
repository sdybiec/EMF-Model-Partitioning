// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.ref.WeakReference;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceImpl;
import org.junit.jupiter.api.Test;

import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

/**
 * {@link PartitionRegistry}'s index by root object: a reload replaces a partition's root, and the registry is
 * rekeyed under the new one without scanning every partition (design review, section 14), and still never keeps an
 * old root alive.
 */
class PartitionRegistryTest {

    private final LibraryMetamodel mm = new LibraryMetamodel();

    private DefaultPartition partition(String id) {
        Resource resource = new XMIResourceImpl(URI.createURI("mem:/" + id + ".xmi"));
        EObject root = mm.create(mm.branch);
        resource.getContents().add(root);
        return new DefaultPartition(id, "model", resource, root);
    }

    /** What a reload does to a partition's resource: a new root object in place of the old one. */
    private EObject reload(DefaultPartition partition) {
        EObject fresh = mm.create(mm.branch);
        partition.resource().getContents().set(0, fresh);
        assertSame(fresh, partition.root(), "the partition's root is the reloaded one");
        return fresh;
    }

    @Test
    void aRekeyMovesThePartitionToItsNewRootAndOffItsOld() {
        PartitionRegistry registry = new PartitionRegistry();
        DefaultPartition a = partition("a");
        DefaultPartition b = partition("b");
        registry.add(a);
        registry.add(b);
        EObject oldRoot = a.root();
        EObject newRoot = reload(a);

        registry.rekeyRoot(a);
        assertSame(a, registry.byRoot(newRoot));
        assertNull(registry.byRoot(oldRoot), "the old root is no longer a key");
        assertSame(b, registry.byRoot(b.root()), "another partition keeps its key");

        registry.rekeyRoot(a); // nothing reloaded since: the same key
        assertSame(a, registry.byRoot(newRoot));
    }

    @Test
    void removingAPartitionRemovesItsRootKeyAfterARekeyToo() {
        PartitionRegistry registry = new PartitionRegistry();
        DefaultPartition a = partition("a");
        registry.add(a);
        EObject first = a.root();
        EObject second = reload(a);
        registry.rekeyRoot(a);

        registry.remove(a);
        assertNull(registry.byRoot(first));
        assertNull(registry.byRoot(second));
        assertNull(registry.byId("a"));
    }

    @Test
    void anOldRootIsNotKeptAlive() throws InterruptedException {
        PartitionRegistry registry = new PartitionRegistry();
        DefaultPartition a = partition("a");
        registry.add(a);
        WeakReference<EObject> old = new WeakReference<>(a.root());
        reload(a); // the resource lets go of the old root; only the registry could still hold it
        registry.rekeyRoot(a);

        for (int i = 0; i < 50 && old.get() != null; i++) {
            System.gc();
            Thread.sleep(10);
        }
        assertNull(old.get(), "the registry holds no old root");
        assertTrue(registry.containsRoot(a.root()));
    }
}
