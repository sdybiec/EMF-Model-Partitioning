// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.uri;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.junit.jupiter.api.Test;

class PartitionUriResolverTest {

    private final PartitionUriResolver resolver =
            new DefaultPartitionUriResolver(URI.createURI("file:/models"));

    @Test
    void buildsSelfDescribingProxyUri() {
        URI proxy = resolver.proxyUri("branchB-uuid", "book-uuid");
        assertEquals("file:/models/partitions/branch~b-uuid.xmi#book-uuid", proxy.toString(),
                "the file name is case-safe; the object id is untouched");
        assertEquals("branchB-uuid", resolver.fragmentRootIdOf(proxy));
    }

    @Test
    void fileNamesAreCaseSafeAndReversible() {
        assertEquals("root1", DefaultPartitionUriResolver.fileName("root1"), "no upper case, no change");
        assertEquals("_~og~mz~a~ozl", DefaultPartitionUriResolver.fileName("_OgMzAOzl"));
        assertEquals("a~~b~c", DefaultPartitionUriResolver.fileName("a~bC"), "the escape escapes itself");
        for (String id : List.of("_OgMzAOzlEfGmIOq8lIBbwg", "a~bC", "~", "~~A", "plain", "ZZ")) {
            assertEquals(id, DefaultPartitionUriResolver.idOf(DefaultPartitionUriResolver.fileName(id)), id);
            assertEquals(id, resolver.fragmentRootIdOf(resolver.partitionResourceUri(id)), id);
        }
    }

    @Test
    void idsThatDifferOnlyInCaseGetDistinctFileNamesIgnoringCase() {
        // EMF's time-based UUIDs, made in a burst as a partitioner makes them: many differ only in case.
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 20_000; i++) {
            ids.add(EcoreUtil.generateUUID());
        }
        Set<String> rawFolded = new HashSet<>();
        Set<String> namesFolded = new HashSet<>();
        for (String id : ids) {
            rawFolded.add(id.toLowerCase(Locale.ROOT));
            namesFolded.add(DefaultPartitionUriResolver.fileName(id).toLowerCase(Locale.ROOT));
        }
        assertFalse(rawFolded.size() == ids.size(), "the raw ids do collide ignoring case (else this proves nothing)");
        assertEquals(ids.size(), namesFolded.size(), "the file names never do");
    }

    @Test
    void aLegacyAwareResolverKeepsARawNamedPartitionWhereItIs() {
        URI base = URI.createURI("file:/models");
        URI legacyFile = URI.createURI("file:/models/partitions/_Legacy.xmi");
        DefaultPartitionUriResolver legacyAware = new DefaultPartitionUriResolver(base)
                .withLegacyFileNames(uri -> uri.equals(legacyFile));
        assertEquals(legacyFile, legacyAware.partitionResourceUri("_Legacy"),
                "an existing raw-named file is found where it is");
        assertEquals("_Legacy", legacyAware.fragmentRootIdOf(legacyFile), "and reads back to its id");
        assertEquals(URI.createURI("file:/models/partitions/_~new.xmi"), legacyAware.partitionResourceUri("_New"),
                "a new partition gets the case-safe name");
        assertEquals(URI.createURI("file:/models/partitions/plain.xmi"), legacyAware.partitionResourceUri("plain"));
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
