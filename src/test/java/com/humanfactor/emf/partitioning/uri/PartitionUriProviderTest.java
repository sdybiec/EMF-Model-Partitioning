// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.uri;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.junit.jupiter.api.Test;

import com.humanfactor.emf.partitioning.testutil.LibraryMetamodel;

class PartitionUriProviderTest {

    @Test
    void namesPartitionFileFromStableId() {
        LibraryMetamodel mm = new LibraryMetamodel();
        EObject aBranch = mm.pkg.getEFactoryInstance().create(mm.branch);

        PartitionUriResolver resolver = new DefaultPartitionUriResolver(URI.createURI("file:/models"));
        PartitionUriProvider provider =
                new DefaultPartitionUriProvider(resolver, obj -> "branch-1");

        assertEquals("file:/models/partitions/branch-1.xmi",
                provider.resourceUriFor(aBranch).toString());
    }

    @Test
    void providerNamingMatchesResolverNaming() {
        LibraryMetamodel mm = new LibraryMetamodel();
        EObject aBranch = mm.pkg.getEFactoryInstance().create(mm.branch);

        PartitionUriResolver resolver = new DefaultPartitionUriResolver(URI.createURI("file:/models"));
        PartitionUriProvider provider =
                new DefaultPartitionUriProvider(resolver, obj -> "root-x");

        // The provider must place a partition exactly where the resolver expects it.
        assertEquals(resolver.partitionResourceUri("root-x"), provider.resourceUriFor(aBranch));
    }
}
