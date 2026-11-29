// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.uri;

import java.util.Objects;
import java.util.function.Function;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;

/**
 * Default {@link PartitionUriProvider} that names a partition file from its
 * fragment root's stable id (spec §9.1), delegating the actual URI construction
 * to a {@link PartitionUriResolver} so naming stays consistent with proxy URIs.
 *
 * <p>The stable id (§9.3) is obtained via a supplied function, decoupling naming
 * from how ids are assigned (UUID {@code xmi:id} or an intrinsic id feature).
 */
public final class DefaultPartitionUriProvider implements PartitionUriProvider {

    private final PartitionUriResolver resolver;
    private final Function<EObject, String> idProvider;

    public DefaultPartitionUriProvider(PartitionUriResolver resolver,
                                       Function<EObject, String> idProvider) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.idProvider = Objects.requireNonNull(idProvider, "idProvider");
    }

    @Override
    public URI resourceUriFor(EObject fragmentRoot) {
        String id = idProvider.apply(fragmentRoot);
        Objects.requireNonNull(id, "stable id for fragment root (spec §9.3)");
        return resolver.partitionResourceUri(id);
    }
}
