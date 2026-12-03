// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.URIConverter;

/**
 * Read-only access to the sidecars Tessera has persisted, for the equivalence property's checks
 * (docs/research/experiment-plan.md, workstream 5). Test code, in Tessera's package only to reach its
 * package-private classes: each call opens a fresh catalog or index over the stored shards, the way a
 * new session would, so it reads what was persisted, not what a session holds in memory. Changes nothing.
 */
public final class PersistedSidecars {

    private PersistedSidecars() {
    }

    /** The partitions the persisted catalog lists for the model {@code modelId}. */
    public static Set<String> catalogedPartitions(URIConverter converter, URI base, String modelId) {
        return new TreeSet<>(new PartitionCatalog(converter, base).partitionsOf(modelId));
    }

    /** The persisted reverse-reference index: per referring partition, the IDs it references elsewhere. */
    public static Map<String, Set<String>> indexTargets(URIConverter converter, URI base) {
        Map<String, Set<String>> targets = new TreeMap<>();
        new ReverseReferenceIndex(converter, base).sidecarForTesting().entries().forEach((partition, csv) ->
                targets.put(partition, csv == null || csv.isEmpty() ? Set.of()
                        : new TreeSet<>(Arrays.asList(csv.split(",")))));
        return targets;
    }
}
