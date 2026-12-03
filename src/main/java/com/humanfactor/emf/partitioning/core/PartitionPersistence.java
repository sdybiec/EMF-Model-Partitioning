// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.Resource;

import com.humanfactor.emf.partitioning.concurrency.ConflictException;

/**
 * How {@link DefaultPartitionManager} writes partitions and deletes them (spec §6.3, §7.3, §13.5): the save, a store's
 * conditional writes, the eviction saver, and deletion with the index and catalog entries. Split out of the manager
 * (docs/research/design-review.md, item 6); it works on the manager's registry, sidecars and store.
 */
final class PartitionPersistence {

    private final DefaultPartitionManager m;
    /**
     * Stored copies of deleted partitions whose delete failed, by URI, with the partition's ID: the partition is
     * gone from the model, and the next save deletes its stored copy, before it writes anything.
     */
    private final Map<URI, String> pendingDeletes = new LinkedHashMap<>();

    PartitionPersistence(DefaultPartitionManager manager) {
        this.m = manager;
    }

    /** Persist only dirty partitions and bump their version stamps (§6.3, §10.2). */
    void saveAll() {
        try {
            retryDeletes();
            // Snapshot the entries: persisting a partition can lazily load another (registering it),
            // which would structurally modify the registry mid-iteration.
            for (DefaultPartition partition : m.registry.snapshot()) {
                Resource resource = partition.resource();
                if (!resource.isLoaded()) {
                    continue; // evicted: unloading a tracking resource marks it modified; never
                              // persist an unloaded partition or we would overwrite it with an empty file
                }
                if (!resource.isModified()) {
                    continue; // not dirty — nothing to persist (§6.3)
                }
                try {
                    if (m.store != null) {
                        saveToStore(resource, partition); // conditional write: store ETag CAS (§13.5)
                    } else {
                        resource.save(Collections.emptyMap()); // tracking resets isModified to false
                        partition.setVersion(m.concurrency.verifyAndBump(partition, partition.version()));
                    }
                } catch (IOException | RuntimeException failed) {
                    // EMF marks a resource saved once it has serialized it, before its output stream is closed or
                    // its bytes reach the store: a write that fails after that would leave it looking saved, so the
                    // next save would skip it and eviction could unload it, losing its changes. Keep it dirty.
                    resource.setModified(true);
                    throw failed;
                }
                partition.moveTo(PartitionState.LOADED); // stored now, if it was new
                m.referenceIndex.setPartitionTargets(partition.id(), m.crossReferences.interPartitionTargets(resource));
                m.catalog.put(partition.id(), partition.modelId()); // so it can be re-attached on load
                m.statSaves.increment();
            }
            m.referenceIndex.save();
            m.catalog.save();
        } catch (IOException e) {
            throw new UncheckedIOException("failed to persist partitions", e);
        }
    }

    /**
     * Persist one partition through the store with a compare-and-set on its ETag (spec §13.5,
     * §13.2), giving <b>cross-host</b> optimistic concurrency: the write succeeds only if the
     * object is unchanged since this manager loaded it. A concurrent write from another process
     * fails the CAS with a {@link ConflictException},
     * and the resource stays dirty so the caller can reload and retry.
     */
    private void saveToStore(Resource resource, DefaultPartition partition) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        resource.save(bytes, Collections.emptyMap()); // XMI serialize + reset isModified
        URI uri = resource.getURI();
        try (var out = m.store.openConditionalOutput(uri, partition.storeToken())) {
            out.write(bytes.toByteArray()); // a conflict, or any failure, leaves it dirty: see saveAll
        }
        partition.setStoreToken(m.store.versionToken(uri));   // the new ETag is the next expected token
        partition.setVersion(partition.version() + 1);      // observability; the store token is authoritative
    }

    void deletePartition(DefaultPartition partition) {
        partition.moveTo(PartitionState.DELETED); // first: the delete below unloads it, which is not an eviction
        // Detach a removed partition's content rather than let delete() unload it: unloading would turn the
        // objects into proxies in place, and an undo of the removal (EMF Transaction) puts these very objects
        // back. Detached, they stay whole, and the save after the undo makes them a partition again.
        Resource resource = partition.resource();
        if (resource.isLoaded() && !resource.getContents().isEmpty()) {
            resource.getContents().clear();
        }
        // The model lets go of it before its stored copy is deleted, so a delete that fails leaves no half-deleted
        // partition behind: only a stored copy, which the next save deletes.
        m.registry.remove(partition);
        m.referenceIndex.removePartition(partition.id());
        m.catalog.remove(partition.id());
        m.statAccess.remove(partition.id());
        m.concurrency.forget(partition); // drop version stamp + lock (no leak)
        if (m.eviction != null) {
            m.eviction.forget(partition); // stop counting it against the budget
        }
        m.statDeleted.increment();
        try {
            resource.delete(Collections.emptyMap());
        } catch (IOException | RuntimeException e) { // a store's URI handler reports an I/O failure unchecked
            pendingDeletes.put(resource.getURI(), partition.id());
            resource.unload(); // as delete() would have, once the stored copy was gone
            if (resource.getResourceSet() != null) {
                resource.getResourceSet().getResources().remove(resource);
            }
            throw new UncheckedIOException("failed to delete partition " + partition.id()
                    + "'s stored copy; the next save deletes it", e instanceof IOException io ? io : new IOException(e));
        }
    }

    /**
     * Delete the stored copies earlier deletes failed to, unless the partition has been made again since (a split
     * of the same object): then the save that follows writes it over. One that fails again stays for the next save.
     */
    private void retryDeletes() throws IOException {
        for (Iterator<Map.Entry<URI, String>> it = pendingDeletes.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<URI, String> pending = it.next();
            if (m.registry.byId(pending.getValue()) == null) {
                m.resourceSet.getURIConverter().delete(pending.getKey(), Collections.emptyMap());
            }
            it.remove();
        }
    }

    void deleteUnregisteredPartition(String id) {
        Resource resource = m.resourceSet.getResource(m.resolver.partitionResourceUri(id), false);
        if (resource == null) {
            resource = m.resourceSet.createResource(m.resolver.partitionResourceUri(id));
        }
        try {
            resource.delete(Collections.emptyMap());
        } catch (IOException e) {
            throw new UncheckedIOException("failed to delete partition " + id, e);
        }
        m.referenceIndex.removePartition(id);
        m.catalog.remove(id);
        m.statAccess.remove(id);
    }
}
