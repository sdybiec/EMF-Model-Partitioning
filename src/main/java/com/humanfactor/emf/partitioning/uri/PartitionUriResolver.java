// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.uri;

import org.eclipse.emf.common.util.URI;

/**
 * Builds and parses self-describing partition proxy URIs (spec §9.2), so that
 * "which partition holds object X?" is answered by construction — no catalog
 * (§8.3).
 *
 * <p>Canonical form:
 * <pre>
 *   {base}/partitions/{fragmentRootId}.xmi#{objectId}
 *          └── file ──┘                    └ fragment ┘
 * </pre>
 */
public interface PartitionUriResolver {

    /**
     * Build a proxy URI pointing at {@code objectId} inside the partition rooted
     * at {@code fragmentRootId}.
     *
     * <p>Pseudo-code:
     * <pre>
     *   return partitionResourceUri(fragmentRootId).appendFragment(objectId)
     * </pre>
     */
    URI proxyUri(String fragmentRootId, String objectId);

    /** @return the URI of the partition resource (file) owning {@code fragmentRootId}. */
    URI partitionResourceUri(String fragmentRootId);

    /**
     * Extract the fragment-root id (which selects the partition file) from a
     * proxy URI.
     */
    String fragmentRootIdOf(URI proxyUri);

    /**
     * The fragment-root id if {@code uri} addresses a partition file under this resolver's layout
     * ({@code {base}/partitions/{id}.xmi}), or {@code null} if it does not. Lets callers recognize a
     * managed partition resource without hard-coding the {@code partitions/} segment or extension.
     */
    String fragmentRootIdIfPartition(URI uri);

    /** Extract the target object id (the URI fragment) from a proxy URI. */
    String objectIdOf(URI proxyUri);
}
