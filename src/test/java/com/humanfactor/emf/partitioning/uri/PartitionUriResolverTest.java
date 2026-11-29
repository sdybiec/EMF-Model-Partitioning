// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.uri;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.eclipse.emf.common.util.URI;
import org.junit.jupiter.api.Test;

class PartitionUriResolverTest {

    private final PartitionUriResolver resolver =
            new DefaultPartitionUriResolver(URI.createURI("file:/models"));

    @Test
    void buildsSelfDescribingProxyUri() {
        URI proxy = resolver.proxyUri("branchB-uuid", "book-uuid");
        assertEquals("file:/models/partitions/branchB-uuid.xmi#book-uuid", proxy.toString());
    }

    @Test
    void parsesFragmentRootAndObjectIdBack() {
        URI proxy = resolver.proxyUri("root1", "obj9");
        assertEquals("root1", resolver.fragmentRootIdOf(proxy), "file selects the partition (§9.2)");
        assertEquals("obj9", resolver.objectIdOf(proxy), "fragment selects the object (§9.2)");
    }

    @Test
    void partitionResourceUriHasNoFragment() {
        URI resource = resolver.partitionResourceUri("root1");
        assertEquals("file:/models/partitions/root1.xmi", resource.toString());
        assertEquals("root1", resolver.fragmentRootIdOf(resource));
    }

    @Test
    void roundTripsThroughIds() {
        URI proxy = resolver.proxyUri("aggregate-42", "leaf-7");
        String rootId = resolver.fragmentRootIdOf(proxy);
        String objectId = resolver.objectIdOf(proxy);
        assertEquals(proxy, resolver.proxyUri(rootId, objectId), "URI reconstructable from ids (§9.2)");
    }
}
