// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.URIConverter;

import com.humanfactor.emf.partitioning.internal.sidecar.SidecarPackage;

/**
 * A persisted {@code partitionId → modelId} catalog (spec §10.5). Records which
 * model each partition belongs to so a partition can be re-registered with the
 * correct model when it loads — without walking the containment tree — enabling a
 * released (or freshly reloaded) model to be re-attached under full management.
 *
 * <p>Persisted through the {@code ResourceSet}'s {@link URIConverter}, so it lives on whatever
 * store backs the model — the local filesystem, or an object store when one is installed
 * (§13.3) — and survives across manager instances and processes. A {@code null}
 * converter/URI makes it in-memory only.
 *
 * <p><b>Spread over 256 shard files</b> ({@link ShardedSidecar}), because the access this catalog
 * actually gets is one key at a time: a partition loads and asks which model owns it. Held in one
 * file, that answer cost the whole file — which on a 25,312-partition model meant reading 1.2 MB at
 * every cold open, to use one line of it. {@link #partitionsOf} is the exception and reads all 256,
 * which is correct for a reverse lookup that only runs when a model is deleted.
 */
final class PartitionCatalog {

    /** The sidecar's name; shards are {@code partition-catalog-<hh>.properties} beside the partitions. */
    static final String SIDECAR_PREFIX = "partition-catalog";

    private final ShardedSidecar sidecar;

    PartitionCatalog(URIConverter converter, URI directory) {
        this(SidecarStore.fromSwitch(converter, directory));
    }

    /** Stored in {@code store}, in its format (ADR 0017). */
    PartitionCatalog(SidecarStore store) {
        this.sidecar = new ShardedSidecar(store, SIDECAR_PREFIX, SidecarPackage.Literals.CATALOG_ENTRY);
    }

    /** Record that {@code partitionId} belongs to model {@code modelId}. */
    void put(String partitionId, String modelId) {
        sidecar.put(partitionId, modelId);
    }

    void remove(String partitionId) {
        sidecar.remove(partitionId);
    }

    /** The model owning {@code partitionId}, or {@code null} if unknown. */
    String modelIdOf(String partitionId) {
        return (String) sidecar.get(partitionId);
    }

    /**
     * A snapshot of the partition ids belonging to {@code modelId}.
     *
     * <p>Reads every shard: the catalog is keyed by partition and this asks by model, so there is
     * nothing to narrow it to. That is affordable because the one caller is {@code deleteModel} —
     * once per model, not once per save — and sharding the inverse direction as well would double
     * every write on the common path to speed this up.
     */
    Set<String> partitionsOf(String modelId) {
        Set<String> ids = new HashSet<>();
        for (Map.Entry<String, Object> entry : sidecar.entries().entrySet()) {
            if (entry.getValue().equals(modelId)) {
                ids.add(entry.getKey());
            }
        }
        return ids;
    }

    ShardedSidecar sidecar() {
        return sidecar;
    }

    /** Writes the shards that changed, and nothing at all when none did. */
    void save() {
        sidecar.save();
    }

    ShardedSidecar sidecarForTesting() {
        return sidecar;
    }
}
