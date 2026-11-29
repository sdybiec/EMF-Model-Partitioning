// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.testutil;

import java.util.function.Function;

import org.eclipse.emf.ecore.resource.ResourceSet;

import com.humanfactor.emf.partitioning.access.ModelAccessStrategy;
import com.humanfactor.emf.partitioning.access.PlainModelAccessStrategy;
import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.strategy.PartitioningStrategy;

import org.eclipse.emf.common.util.URI;

/**
 * Factories for the manager-construction boilerplate that every {@link LibraryMetamodel}-based test
 * repeats: create a {@link DefaultPartitionManager} over {@code base}, register the metamodel package,
 * and set a strategy that fragments on {@code Library.branches}. The metamodel is passed in (not
 * created here) so the test builds its model with the same {@code EPackage} instance the manager
 * registered.
 */
public final class LibraryManagers {

    private LibraryManagers() {
    }

    /** A branch-fragmenting manager on the plain-EMF access strategy. */
    public static DefaultPartitionManager branchFragmenting(URI base, LibraryMetamodel mm) {
        return branchFragmenting(base, mm, resourceSet -> new PlainModelAccessStrategy());
    }

    /** A branch-fragmenting manager on the given access strategy (e.g. the EMF Transaction one). */
    public static DefaultPartitionManager branchFragmenting(
            URI base, LibraryMetamodel mm, Function<ResourceSet, ModelAccessStrategy> access) {
        DefaultPartitionManager mgr = new DefaultPartitionManager(base, access);
        mgr.resourceSet().getPackageRegistry().put(mm.pkg.getNsURI(), mm.pkg);
        mgr.setStrategy(PartitioningStrategy.newBuilder().fragmentOn(mm.branches).build());
        return mgr;
    }
}
