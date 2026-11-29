// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.Resource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.humanfactor.emf.partitioning.core.fixtures.tinytree.Node;
import com.humanfactor.emf.partitioning.core.fixtures.tinytree.TinytreeFactory;
import com.humanfactor.emf.partitioning.core.fixtures.tinytree.TinytreePackage;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;

/**
 * Guards the fail-fast for a fragmenting containment that cannot support cross-document containment
 * (spec §9.2). The {@code tinytree} fixture is a <em>generated</em> EMF model built <b>without</b>
 * {@code containmentProxies}, so {@code Node.children} is a non-resolving {@code EObjectContainmentEList}.
 * Fragmenting on it would move each child into its own partition but detach it from its parent —
 * an unnavigable model. The manager must refuse this loudly rather than corrupt silently.
 */
class FragmentingNonResolvingContainmentTest {

    @Test
    void fragmentingANonResolvingContainmentFailsFast(@TempDir Path tmp) {
        URI base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager manager = new DefaultPartitionManager(base);
        manager.resourceSet().getPackageRegistry().put(TinytreePackage.eNS_URI, TinytreePackage.eINSTANCE);
        manager.setStrategy(PartitioningStrategy.newBuilder()
                .fragmentOn(TinytreePackage.eINSTANCE.getNode_Children())
                .build());

        Node root = TinytreeFactory.eINSTANCE.createNode();
        root.setName("root");
        Node child = TinytreeFactory.eINSTANCE.createNode();
        child.setName("child");
        root.getChildren().add(child);

        Resource monolith = manager.resourceSet().createResource(base.appendSegment("tree.xmi"));
        monolith.getContents().add(root);

        IllegalStateException failure =
                assertThrows(IllegalStateException.class, () -> manager.partition(monolith));
        assertTrue(failure.getMessage().contains("Node.children"), "names the offending feature");
        assertTrue(failure.getMessage().contains("containmentProxies"), "points at the fix");
    }

    @Test
    void nonResolvingListReallyDetachesOnMove(@TempDir Path tmp) {
        // Documents the underlying EMF behavior the guard protects against: moving a child of a
        // non-resolving containment into another resource detaches it from its parent.
        URI base = URI.createFileURI(tmp.toString());
        DefaultPartitionManager manager = new DefaultPartitionManager(base);
        manager.resourceSet().getPackageRegistry().put(TinytreePackage.eNS_URI, TinytreePackage.eINSTANCE);

        Node root = TinytreeFactory.eINSTANCE.createNode();
        Node child = TinytreeFactory.eINSTANCE.createNode();
        root.getChildren().add(child);
        assertEquals(1, root.getChildren().size());

        Resource other = manager.resourceSet().createResource(base.appendSegment("other.xmi"));
        other.getContents().add(child); // move
        assertEquals(0, root.getChildren().size(), "non-resolving containment detaches on cross-resource move");
    }
}
